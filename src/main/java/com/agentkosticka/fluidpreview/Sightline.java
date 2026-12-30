package com.agentkosticka.fluidpreview;

/** Which chunk columns does a ray cross? A missing intermediate chunk is not an empty window. */
final class Sightline {
    interface Loaded {boolean at(int x,int z);}
    private Sightline(){}
    static boolean loaded(double ax,double az,double bx,double bz,Loaded loaded) {
        int x=(int)Math.floor(ax/16),z=(int)Math.floor(az/16);
        int targetX=(int)Math.floor(bx/16),targetZ=(int)Math.floor(bz/16);
        double dx=bx-ax,dz=bz-az;
        int sx=Double.compare(dx,0),sz=Double.compare(dz,0);
        // A ray exactly on a boundary touches both columns; be conservative.
        boolean alongX=dx==0 && ax==x*16d,alongZ=dz==0 && az==z*16d;
        if(!column(loaded,x,z,alongX,alongZ))return false;
        while(x!=targetX||z!=targetZ) {
            double tx=x==targetX?Double.POSITIVE_INFINITY:(((sx>0?x+1:x)*16d)-ax)/dx;
            double tz=z==targetZ?Double.POSITIVE_INFINITY:(((sz>0?z+1:z)*16d)-az)/dz;
            if(Math.abs(tx-tz)<1e-12) {
                if(!loaded.at(x+sx,z)||!loaded.at(x,z+sz))return false;
                x+=sx;z+=sz;
            }else if(tx<tz)x+=sx;else z+=sz;
            if(!column(loaded,x,z,alongX,alongZ))return false;
        }
        return true;
    }
    private static boolean column(Loaded loaded,int x,int z,boolean alongX,boolean alongZ) {
        return loaded.at(x,z) && (!alongX||loaded.at(x-1,z)) && (!alongZ||loaded.at(x,z-1))
                && (!alongX||!alongZ||loaded.at(x-1,z-1));
    }
}
