package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** A surface shared by the fill, current marks and inspection ray. */
final class ForecastSurface {
    private ForecastSurface() {}
    private record Patch(double nw,double ne,double sw,double se) {
        double at(double x,double z) {
            if(x==0 && z==0)return nw;if(x==1 && z==0)return ne;
            if(x==0 && z==1)return sw;if(x==1 && z==1)return se;
            return (1-z)*((1-x)*nw+x*ne)+z*((1-x)*sw+x*se);
        }
    }
    private record Surface(Patch newWater,Patch oldWater) {}
    private static final class Cache {
        Result result;
        final java.util.Map<Pos,Surface> tiles=new java.util.HashMap<>();
    }
    private static final ThreadLocal<Cache> CACHE=ThreadLocal.withInitial(Cache::new);
    private static Surface surface(Result r,Pos p) {
        var c=CACHE.get();if(c.result!=r){c.tiles.clear();c.result=r;}
        var corners=c.tiles.get(p);
        if(corners==null) {
            var next=measure(r,p,false);
            var prior=r.oldSurface().containsKey(p)?measure(r,p,true):null;
            corners=new Surface(next,prior);c.tiles.put(p,corners);
        }
        return corners;
    }
    private static int sample(Result r,java.util.Map<Pos,Integer> wet,Pos p,int mask) {
        int w=wet.getOrDefault(p,0);
        if(w==0)return (r.openCorners().getOrDefault(p,(byte)0)&mask)!=0?0:-1;
        return wet.containsKey(p.step(Step.UP))?9:amount(w);
    }
    private static Patch measure(Result r,Pos p,boolean before) {
        var wet=before?r.oldSurface():r.surface();int mask=before?1:2;
        int middle=sample(r,wet,p,mask);if(middle==9)return new Patch(1,1,1,1);
        Pos n=p.step(Step.NORTH),s=p.step(Step.SOUTH),w=p.step(Step.WEST),e=p.step(Step.EAST);
        int north=sample(r,wet,n,mask),south=sample(r,wet,s,mask),west=sample(r,wet,w,mask),east=sample(r,wet,e,mask);
        return new Patch(blend(middle,north,west,sample(r,wet,n.step(Step.WEST),mask)),
              blend(middle,north,east,sample(r,wet,n.step(Step.EAST),mask)),
              blend(middle,south,west,sample(r,wet,s.step(Step.WEST),mask)),
              blend(middle,south,east,sample(r,wet,s.step(Step.EAST),mask)));
    }
    // Heights are ninths. Visible dry air contributes zero; solid/unknown samples
    // are omitted. Diagonally adjacent water only joins through a wet side.
    private static double blend(int center,int a,int b,int diag) {
        if(a==9 || b==9 || (a>0||b>0)&&diag==9)return 1;
        if(a<=0&&b<=0)diag=-1;
        int c1=weight(center),c2=weight(a),c3=weight(b),c4=weight(diag),all=c1+c2+c3+c4;
        return all==0?0:(double)(center*c1+a*c2+b*c3+diag*c4)/(9*all);
    }
    private static int weight(int value){return value<0?0:value>=8?10:1;}
    static double corner(Result r,Pos p,int dx,int dz) {return surface(r,p).newWater.at(dx,dz);}
    static double height(Result r,Pos p,double x,double z) {return surface(r,p).newWater.at(x,z);}
    static double markHeight(Result r,Pos p,double x,double z) {
        var c=surface(r,p);double next=c.newWater.at(x,z);
        return c.oldWater==null?next:Math.max(next,c.oldWater.at(x,z));
    }
    static Pos inspect(Result r,double x,double y,double z,double vx,double vy,double vz,double distance) {
        // Sample only the virtual surface above visible foreground blocks. No block or entity picking.
        for(double t=0;t<=distance+.005;t+=.1) {
            double px=x+vx*t,py=y+vy*t,pz=z+vz*t;
            Pos p=new Pos((int)Math.floor(px),(int)Math.floor(py),(int)Math.floor(pz));
            if(r.surface().containsKey(p) && py-p.y()<=height(r,p,px-p.x(),pz-p.z())+.015) return p;
        }
        return null;
    }
    enum End { STILL, DROP, BANK, DRY, EDGE, TURN, RANGE }
    record Guide(List<Pos> points,End end) {}
    static Guide trace(Result r,Pos start) {
        var path=new ArrayList<Pos>();Set<Pos> seen=new HashSet<>();
        Pos p=start; double x=p.x()+.5,z=p.z()+.5;
        for(int i=0;i<32;i++) {
            path.add(p);seen.add(p);
            if(r.surface().getOrDefault(p,0)==FALL)
                return new Guide(List.copyOf(path),End.DROP);
            Current c=r.currents().get(p);
            if(c==null || !c.known()) return new Guide(List.copyOf(path),End.EDGE);
            if(c.still()) return new Guide(List.copyOf(path),End.STILL);
            double norm=Math.hypot(c.x(),c.z()),vx=c.x()/norm,vz=c.z()/norm;
            double tx=vx==0?Double.POSITIVE_INFINITY:((vx>0?p.x()+1:p.x())-x)/vx;
            double tz=vz==0?Double.POSITIVE_INFINITY:((vz>0?p.z()+1:p.z())-z)/vz;
            double dt=Math.max(0,Math.min(tx,tz))+.00001;
            x+=vx*dt;z+=vz*dt;
            Pos next=new Pos((int)Math.floor(x),p.y(),(int)Math.floor(z));
            if(p.x()!=next.x() && p.z()!=next.z() && !r.surface().containsKey(new Pos(p.x(),p.y(),next.z()))
                    && !r.surface().containsKey(new Pos(next.x(),p.y(),p.z()))) return new Guide(List.copyOf(path),End.EDGE);
            if(!r.surface().containsKey(next)) {
                var dry=r.dry().get(next);
                if(dry==Dry.BANK)return new Guide(List.copyOf(path),End.BANK);
                if(dry==Dry.GROUND && r.surface().containsKey(next.step(Step.DOWN)))return new Guide(List.copyOf(path),End.DROP);
                return new Guide(List.copyOf(path),dry==Dry.GROUND?End.DRY:End.EDGE);
            }
            if(seen.contains(next)) return new Guide(List.copyOf(path),End.TURN);
            p=next;
        }
        return new Guide(List.copyOf(path),End.RANGE);
    }
}
