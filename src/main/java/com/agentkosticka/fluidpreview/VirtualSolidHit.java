package com.agentkosticka.fluidpreview;

import java.util.Map;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Client-only ray selection of full cubes already established by a saved liquid plan. */
final class VirtualSolidHit {
    private static final double EPS=1e-9;
    @FunctionalInterface interface ColumnLoaded {boolean at(int chunkX,int chunkZ);}
    record Hit(Pos pos,Step face,double distance) {}
    private VirtualSolidHit(){}

    /**
     * Distance is in blocks, even when the supplied direction is not normalized.
     * The cutoff is exclusive: an actual block hit at the same distance wins.
     * The caller supplies only reactions that can currently be used as supports.
     * No block states, fluid states, or unloaded chunks are queried here.
     */
    static Hit nearest(Map<Pos,Reaction> solids,double ox,double oy,double oz,double dx,double dy,double dz,double maxDistance,ColumnLoaded loaded) {
        if(solids.isEmpty()||!Double.isFinite(ox)||!Double.isFinite(oy)||!Double.isFinite(oz)||
                !Double.isFinite(dx)||!Double.isFinite(dy)||!Double.isFinite(dz)||!Double.isFinite(maxDistance)||maxDistance<=EPS)return null;
        double length=Math.hypot(Math.hypot(dx,dy),dz);
        if(!Double.isFinite(length)||length<=EPS)return null;
        dx/=length;dy/=length;dz/=length;
        Hit best=null;
        for(var entry:solids.entrySet()) {
            Pos p=entry.getKey();
            if(p==null||entry.getValue()==null||!fullCube(entry.getValue()))continue;
            Hit hit=intersect(p,ox,oy,oz,dx,dy,dz,maxDistance);
            if(hit==null||best!=null&&compare(hit,best)>=0)continue;
            // An east/south face may lie exactly in the next chunk even though
            // the support itself is in the previous one. Check both occupancy
            // and the actual ray's traversed columns.
            if(!loaded.at(Math.floorDiv(p.x(),16),Math.floorDiv(p.z(),16)))continue;
            double t=hit.distance;
            if(!Sightline.loaded(ox,oz,ox+dx*t,oz+dz*t,loaded::at))continue;
            best=hit;
        }
        return best;
    }
    private static boolean fullCube(Reaction type) {
        return switch(type){case OBSIDIAN,COBBLESTONE,STONE,BRITTLE_ICE,BASALT->true;};
    }

    private static Hit intersect(Pos p,double ox,double oy,double oz,double dx,double dy,double dz,double limit) {
        double x=p.x(),y=p.y(),z=p.z();
        // There is no meaningful outward face to place against from inside an
        // imaginary cube. Do not select it just because the player walks through it.
        if(inside(ox,x)&&inside(oy,y)&&inside(oz,z))return null;
        double near=0,far=limit;
        Step face=null;
        // Slabs are examined x, then y, then z: exact corner ties keep that priority.
        if(Math.abs(dx)<=EPS) {if(!inside(ox,x))return null;}
        else {
            double a=(x-ox)/dx,b=(x+1-ox)/dx,t0=Math.min(a,b),t1=Math.max(a,b);
            if(t0>near){near=t0;face=dx>0?Step.WEST:Step.EAST;}
            far=Math.min(far,t1);if(far<near)return null;
        }
        if(Math.abs(dy)<=EPS) {if(!inside(oy,y))return null;}
        else {
            double a=(y-oy)/dy,b=(y+1-oy)/dy,t0=Math.min(a,b),t1=Math.max(a,b);
            if(t0>near){near=t0;face=dy>0?Step.DOWN:Step.UP;}
            far=Math.min(far,t1);if(far<near)return null;
        }
        if(Math.abs(dz)<=EPS) {if(!inside(oz,z))return null;}
        else {
            double a=(z-oz)/dz,b=(z+1-oz)/dz,t0=Math.min(a,b),t1=Math.max(a,b);
            if(t0>near){near=t0;face=dz>0?Step.NORTH:Step.SOUTH;}
            far=Math.min(far,t1);if(far<near)return null;
        }
        // Reject grazing contacts with zero depth and ties with the real-world cutoff.
        return face==null||near<=EPS||near+EPS>=limit||far-near<=EPS?null:new Hit(p,face,near);
    }
    private static boolean inside(double v,double min){return v>=min&&v<=min+1;}
    private static int compare(Hit a,Hit b){
        int c=Double.compare(a.distance,b.distance);if(c!=0)return c;
        c=Integer.compare(a.pos.x(),b.pos.x());if(c!=0)return c;
        c=Integer.compare(a.pos.y(),b.pos.y());if(c!=0)return c;
        c=Integer.compare(a.pos.z(),b.pos.z());if(c!=0)return c;
        return Integer.compare(a.face.ordinal(),b.face.ordinal());
    }
}
