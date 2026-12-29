package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** A surface shared by the fill, current marks and inspection ray. */
final class ForecastSurface {
    private ForecastSurface() {}
    static double corner(Result r,Pos p,int dx,int dz) {return corner(r.surface(),p,dx,dz);}
    private static double corner(java.util.Map<Pos,Integer> surface, Pos p, int dx, int dz) {
        double sum=0; int weight=0;
        for(int x=dx-1;x<=dx;x++) for(int z=dz-1;z<=dz;z++) {
            Pos n=new Pos(p.x()+x,p.y(),p.z()+z);
            int code=surface.getOrDefault(n,0);
            if(code==0) continue;
            if(surface.containsKey(n.step(Step.UP))) return 1;
            int w=amount(code)>=8?10:1;
            sum+=w*amount(code)/9.0; weight+=w;
        }
        return weight==0?0:sum/weight;
    }
    static double height(Result r,Pos p,double x,double z) {
        return (1-z)*((1-x)*corner(r,p,0,0)+x*corner(r,p,1,0))
              +z*((1-x)*corner(r,p,0,1)+x*corner(r,p,1,1));
    }
    static double markHeight(Result r,Pos p,double x,double z) {
        double forecast=height(r,p,x,z);var old=r.oldSurface();
        if(!old.containsKey(p))return forecast;
        double original=(1-z)*((1-x)*corner(old,p,0,0)+x*corner(old,p,1,0))
              +z*((1-x)*corner(old,p,0,1)+x*corner(old,p,1,1));
        return Math.max(original,forecast);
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
