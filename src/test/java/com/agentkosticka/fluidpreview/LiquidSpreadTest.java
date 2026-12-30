package com.agentkosticka.fluidpreview;

import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class LiquidSpreadTest {
    private static final Pos O=new Pos(0,0,0);
    private static final LiquidProfile W=LiquidProfile.WATER,L=LiquidProfile.LAVA_OVERWORLD,N=LiquidProfile.LAVA_NETHER;
    private static Result flat(LiquidProfile liquid){return predictLiquids(p->Cell.of(p.y()<0?Type.WALL:Type.AIR),List.of(new Pour(O,liquid)),16,12,true);}
    @Test void netherAndOverworldLavaHaveDifferentViscosity(){
        var overworld=flat(L);var nether=flat(N);
        assertEquals(6,overworld.surface().get(new Pos(1,0,0)));
        assertEquals(2,overworld.surface().get(new Pos(3,0,0)));
        assertFalse(overworld.surface().containsKey(new Pos(4,0,0)));
        assertEquals(7,nether.surface().get(new Pos(1,0,0)));
        assertEquals(1,nether.surface().get(new Pos(7,0,0)));
        assertEquals(L,overworld.liquids().get(O));assertEquals(N,nether.liquids().get(O));
    }
    @Test void optionalLavaRenewalUsesItsOwnRule(){
        View flat=p->Cell.of(p.y()<0?Type.WALL:Type.AIR);
        var second=O.offset(2,0,0);
        for(boolean enabled:new boolean[]{false,true}){
            var lava=L.withRenewal(enabled);
            var r=predictLiquids(flat,List.of(new Pour(O,lava),new Pour(second,lava)),16,12,false);
            assertEquals(enabled?SOURCE:6,r.surface().get(O.step(Step.EAST)));
            assertTrue(r.renewalMatters());
        }
    }
    @Test void sourceAndFlowingLavaCoolDifferently(){
        var source=new Pos(1,0,0);
        for(int code:new int[]{SOURCE,4}){
            var r=predictLiquids(p->p.equals(source)?Cell.liquid(code,L):Cell.of(p.y()<0?Type.WALL:Type.AIR),
                List.of(new Pour(O,W)),16,12,true);
            assertEquals(code==SOURCE?Reaction.OBSIDIAN:Reaction.COBBLESTONE,r.reactions().get(source));
            assertFalse(r.surface().containsKey(source));
        }
    }
    @Test void pouredLavaAboveWaterMakesStoneBelow(){
        var below=O.step(Step.DOWN);
        var r=predictLiquids(p->p.equals(below)?Cell.water(SOURCE):Cell.of(p.y()<-1?Type.WALL:Type.AIR),List.of(new Pour(O,L)),16,12,true);
        assertEquals(Reaction.STONE,r.reactions().get(below));
    }
    @Test void drainedWaterDoesNotCoolLaterLavaUsingStaleWaterTicks(){
        View pool=p->{
            if(p.y()<0)return Cell.of(Type.WALL);
            int level=8-Math.abs(p.x())-Math.abs(p.z());
            return p.y()==0&&level>0?Cell.water(level):Cell.of(Type.AIR);
        };
        var r=predictLiquids(pool,List.of(new Pour(O.step(Step.UP).step(Step.UP),L)),16,12,true);
        assertEquals(Map.of(O,Reaction.STONE),r.reactions());
        assertEquals(L,r.liquids().get(O.step(Step.EAST)));
    }
    @Test void waterAboveLavaCoolsLavaItself(){
        var below=O.step(Step.DOWN);
        var r=predictLiquids(p->p.equals(below)?Cell.liquid(SOURCE,L):Cell.of(p.y()<-1?Type.WALL:Type.AIR),List.of(new Pour(O,W)),16,12,true);
        assertEquals(Reaction.OBSIDIAN,r.reactions().get(below));
    }
    @Test void lavaAboveSoulSoilAndNextToBlueIceMakesBasalt(){
        var r=predictLiquids(p->p.equals(O.step(Step.DOWN))?Cell.of(Type.SOUL_SOIL):p.equals(O.step(Step.EAST))?Cell.of(Type.BLUE_ICE):Cell.of(p.y()<0?Type.WALL:Type.AIR),List.of(new Pour(O,L)),16,12,true);
        assertEquals(Reaction.BASALT,r.reactions().get(O));assertFalse(r.wet().containsKey(O));
    }
    @Test void flammableBlocksArePotentialRisksNotSolidReactions(){
        Pos oak=O.step(Step.EAST),stone=O.step(Step.WEST);
        View v=p->p.equals(oak)?new Cell(Type.WALL,0,0,true,true,null,null,true,false,true):p.equals(stone)||p.y()<0?new Cell(Type.WALL,0):Cell.of(Type.AIR);
        var r=predictLiquids(v,List.of(new Pour(O,L)),16,12,true);
        assertTrue(r.fireRisks().contains(oak));assertFalse(r.fireRisks().contains(stone));
        assertTrue(r.reactions().isEmpty());assertFalse(r.washouts().contains(oak));
        assertTrue(predictLiquids(v,List.of(new Pour(O,W)),16,12,true).fireRisks().isEmpty());
    }
    @Test void unknownPotentialFireNeighbourMakesTheHazardSurveyPartial(){
        Pos hidden=O.offset(0,3,0);
        var r=predictLiquids(p->Cell.of(p.equals(hidden)?Type.UNKNOWN:p.y()<0?Type.WALL:Type.AIR),List.of(new Pour(O,L)),16,12,true);
        assertTrue(r.partial());assertFalse(r.fireRisks().contains(hidden));
    }
    @Test void tallVisibleWaterfallReachesTheFloorAndSpreads(){
        var bottom=new Pos(0,-60,0);
        var r=predictLiquids(p->Cell.of(p.y()<-60?Type.WALL:Type.AIR),List.of(new Pour(O,W)),16,72,true);
        assertEquals(FALL,r.surface().get(bottom));assertTrue(r.surface().containsKey(bottom.offset(5,0,0)));
        assertFalse(r.limited());
    }
    @Test void snapshotSlicesPreserveMixedReactions(){
        var pours=List.of(new Pour(new Pos(-2,0,0),W),new Pour(new Pos(2,0,0),L));
        View flat=p->Cell.of(p.y()<0?Type.WALL:Type.AIR);
        var job=multi(flat,pours,16,12,true);Result sliced=null;
        for(int n=0;n<20000&&sliced==null;n++)sliced=job.advance(0);
        assertNotNull(sliced);assertEquals(predictLiquids(flat,pours,16,12,true),sliced);
        assertFalse(sliced.reactions().isEmpty());
    }
}
