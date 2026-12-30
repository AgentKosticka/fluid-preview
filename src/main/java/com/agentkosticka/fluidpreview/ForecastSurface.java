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
    static boolean sameFamily(LiquidProfile a,LiquidProfile b) {
        return a!=null && b!=null && a.id().equals(b.id());
    }
    private static LiquidProfile profile(java.util.Map<Pos,Integer> wet,java.util.Map<Pos,LiquidProfile> liquids,Pos p) {
        // The amount map is authoritative; never invent liquid in a dry cell.
        return wet.getOrDefault(p,0)>0?liquids.getOrDefault(p,LiquidProfile.WATER):null;
    }
    static LiquidProfile liquidAt(Result r,Pos p) {return profile(r.surface(),r.liquids(),p);}
    static boolean sameFluid(Result r,Pos p,Pos q) {return sameFamily(liquidAt(r,p),liquidAt(r,q));}
    private static int sample(Result r,java.util.Map<Pos,Integer> wet,java.util.Map<Pos,LiquidProfile> liquids,Pos p,int mask,LiquidProfile kind) {
        int value=wet.getOrDefault(p,0);
        if(value==0)return (r.openCorners().getOrDefault(p,(byte)0)&mask)!=0?0:-1;
        if(!sameFamily(kind,profile(wet,liquids,p)))return -1; // A neighbouring liquid is not part of this surface.
        return sameFamily(kind,profile(wet,liquids,p.step(Step.UP)))?9:amount(value);
    }
    private static Patch measure(Result r,Pos p,boolean before) {
        var wet=before?r.oldSurface():r.surface();
        var liquids=before?r.oldLiquids():r.liquids();
        var kind=profile(wet,liquids,p);
        if(kind==null)return new Patch(0,0,0,0);
        int mask=before?1:2;
        int middle=sample(r,wet,liquids,p,mask,kind);if(middle==9)return new Patch(1,1,1,1);
        Pos n=p.step(Step.NORTH),s=p.step(Step.SOUTH),w=p.step(Step.WEST),e=p.step(Step.EAST);
        int north=sample(r,wet,liquids,n,mask,kind),south=sample(r,wet,liquids,s,mask,kind),west=sample(r,wet,liquids,w,mask,kind),east=sample(r,wet,liquids,e,mask,kind);
        return new Patch(blend(middle,north,west,sample(r,wet,liquids,n.step(Step.WEST),mask,kind)),
              blend(middle,north,east,sample(r,wet,liquids,n.step(Step.EAST),mask,kind)),
              blend(middle,south,west,sample(r,wet,liquids,s.step(Step.WEST),mask,kind)),
              blend(middle,south,east,sample(r,wet,liquids,s.step(Step.EAST),mask,kind)));
    }
    // Heights are ninths. Visible dry air contributes zero; solid/unknown/other-fluid samples
    // are omitted. Diagonally adjacent liquid of the same family only joins through a wet side.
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
    enum End { STILL, DROP, BANK, DRY, EDGE, TURN, RANGE, CONTACT }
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
            if(r.surface().containsKey(next)&&!sameFluid(r,p,next))return new Guide(List.copyOf(path),End.CONTACT);
            if(p.x()!=next.x() && p.z()!=next.z() && !sameFluid(r,p,new Pos(p.x(),p.y(),next.z()))
                    && !sameFluid(r,p,new Pos(next.x(),p.y(),p.z()))) return new Guide(List.copyOf(path),End.EDGE);
            if(!r.surface().containsKey(next)) {
                var dry=r.dry().get(next);
                if(dry==Dry.BANK)return new Guide(List.copyOf(path),End.BANK);
                if(dry==Dry.GROUND && sameFluid(r,p,next.step(Step.DOWN)))return new Guide(List.copyOf(path),End.DROP);
                return new Guide(List.copyOf(path),dry==Dry.GROUND?End.DRY:End.EDGE);
            }
            if(seen.contains(next)) return new Guide(List.copyOf(path),End.TURN);
            p=next;
        }
        return new Guide(List.copyOf(path),End.RANGE);
    }
}
