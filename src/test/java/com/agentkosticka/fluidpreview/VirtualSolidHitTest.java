package com.agentkosticka.fluidpreview;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class VirtualSolidHitTest {
    private static final Pos P=new Pos(0,0,0);
    private static final Map<Pos,Reaction> ONE=Map.of(P,Reaction.OBSIDIAN);
    private static VirtualSolidHit.Hit cast(double ox,double oy,double oz,double dx,double dy,double dz,double range) {
        return VirtualSolidHit.nearest(ONE,ox,oy,oz,dx,dy,dz,range,(x,z)->true);
    }
    @Test void allSixEntryFacesAndDistanceAreCorrect() {
        var rays=new double[][]{{-3,.5,.5,2,0,0},{4,.5,.5,-2,0,0},{.5,-3,.5,0,2,0},{.5,4,.5,0,-2,0},{.5,.5,-3,0,0,2},{.5,.5,4,0,0,-2}};
        Step[] directions={Step.WEST,Step.EAST,Step.DOWN,Step.UP,Step.NORTH,Step.SOUTH};
        for(int i=0;i<rays.length;i++){
            double[] v=rays[i];var hit=cast(v[0],v[1],v[2],v[3],v[4],v[5],4);
            assertNotNull(hit);assertEquals(P,hit.pos());assertEquals(directions[i],hit.face());
            assertEquals(3,hit.distance(),1e-9);
        }
    }
    @Test void actualOpaqueTerrainWinsBeforeOrAtVirtualFace() {
        assertNull(cast(-3,.5,.5,1,0,0,2.9));
        assertNull(cast(-3,.5,.5,1,0,0,3));
        assertNotNull(cast(-3,.5,.5,1,0,0,3.01));
    }
    @Test void rejectsInsideBehindParallelMissAndGrazing() {
        assertNull(cast(.5,.5,.5,1,0,0,20));
        assertNull(cast(0,.5,.5,1,0,0,20));
        assertNull(cast(-3,.5,.5,-1,0,0,20));
        assertNull(cast(-3,1.001,.5,1,0,0,20));
        // Touches just one corner, then moves away instead of entering the cube.
        assertNull(cast(-1,0,.5,1,1,0,20));
        assertNull(cast(-3,.5,.5,0,0,0,20));
        assertNull(cast(Double.NaN,.5,.5,1,0,0,20));
    }
    @Test void nearestAndEdgeTiesDoNotDependOnMapInsertionOrder(){
        Pos near=new Pos(0,0,0),far=new Pos(4,0,0),edge=new Pos(0,1,0);
        var a=new LinkedHashMap<Pos,Reaction>();a.put(far,Reaction.STONE);a.put(edge,Reaction.BASALT);a.put(near,Reaction.COBBLESTONE);
        var b=new LinkedHashMap<Pos,Reaction>();b.put(near,Reaction.COBBLESTONE);b.put(edge,Reaction.BASALT);b.put(far,Reaction.STONE);
        var hitA=VirtualSolidHit.nearest(a,-2,1,.5,1,0,0,20,(x,z)->true);
        var hitB=VirtualSolidHit.nearest(b,-2,1,.5,1,0,0,20,(x,z)->true);
        assertEquals(hitA,hitB);assertEquals(near,hitA.pos());
        assertEquals(Step.WEST,cast(-1,-1,.5,1,1,0,10).face());
    }
    @Test void refusesMissingIntermediateAndSupportChunk() {
        var distant=Map.of(new Pos(32,0,0),Reaction.OBSIDIAN);
        assertNull(VirtualSolidHit.nearest(distant,1,.5,.5,1,0,0,40,(x,z)->x!=1));
        assertNotNull(VirtualSolidHit.nearest(distant,1,.5,.5,1,0,0,40,(x,z)->true));
        // The entered east face is exactly x=16: the support lives in chunk zero,
        // even when the ray reaches the boundary from a loaded chunk one.
        var boundary=Map.of(new Pos(15,0,0),Reaction.BASALT);
        assertNull(VirtualSolidHit.nearest(boundary,18,.5,.5,-1,0,0,10,(x,z)->x!=0));
    }
    @Test void allPredictedFullSolidMaterialsCanBeSelected(){
        for(Reaction type:Reaction.values()){
            var hit=VirtualSolidHit.nearest(Map.of(P,type),.5,3,.5,0,-1,0,4,(x,z)->true);
            assertNotNull(hit,type.name());assertEquals(Step.UP,hit.face());
        }
    }
}
