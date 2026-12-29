package com.agentkosticka.fluidpreview;

import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class WaterSpreadTest {
    private static final Pos O=new Pos(0,0,0);
    private static View flat(Map<Pos,Type> changes) {
        return p->Cell.of(changes.getOrDefault(p,p.y()<0?Type.WALL:Type.AIR));
    }
    private static Result run(View v) { return predict(v,O,16,6); }
    @Test void flatFloorHasSevenRings() {
        var r=run(flat(Map.of()));
        assertEquals(113,r.wet().size());
        for (var e:r.wet().entrySet()) {
            int steps=Math.abs(e.getKey().x())+Math.abs(e.getKey().z());
            assertEquals(8-steps,e.getValue().amount()); assertFalse(e.getValue().falling());
        }
        assertFalse(r.limited());
    }
    @Test void prefersClosestDrop() {
        var r=run(flat(Map.of(new Pos(2,-1,0),Type.AIR,new Pos(-4,-1,0),Type.AIR)));
        assertTrue(r.wet().containsKey(new Pos(2,-1,0)));
        assertFalse(r.wet().containsKey(new Pos(-1,0,0)));
    }
    @Test void equallyCloseHolesSplitTheStream() {
        var r=run(flat(Map.of(new Pos(2,-1,0),Type.AIR,new Pos(-2,-1,0),Type.AIR)));
        assertTrue(r.wet().get(new Pos(2,-1,0)).falling()); assertTrue(r.wet().get(new Pos(-2,-1,0)).falling());
        assertFalse(r.wet().containsKey(new Pos(0,0,1)));
    }
    @Test void barrierOverHoleChangesPreferredOutlet() {
        var r=run(flat(Map.of(new Pos(2,-1,0),Type.AIR,new Pos(2,0,0),Type.WALL,new Pos(-3,-1,0),Type.AIR)));
        assertTrue(r.wet().containsKey(new Pos(-3,-1,0))); assertFalse(r.wet().containsKey(new Pos(2,-1,0)));
    }
    @Test void fallRestoresFullHorizontalReach() {
        var r=run(p->Cell.of(p.y() < -3 || (p.y()<0 && p.x()<4)?Type.WALL:Type.AIR));
        assertEquals(8,r.wet().get(new Pos(4,-3,0)).amount()); assertTrue(r.wet().get(new Pos(4,-3,0)).falling());
        assertEquals(1,r.wet().get(new Pos(11,-3,0)).amount());
    }
    @Test void marksWashoutNotOrdinaryAir() {
        var p=new Pos(2,0,0); var r=run(flat(Map.of(p,Type.WASHABLE)));
        assertTrue(r.wet().get(p).atRisk()); assertFalse(r.wet().get(O).atRisk());
    }
    @Test void unknownAndExistingFluidNeverBecomePredictedBlocks() {
        for (Type t: Set.of(Type.UNKNOWN, Type.EXISTING_FLUID)) {
            var p=new Pos(1,0,0); var r=run(flat(Map.of(p,t)));
            assertFalse(r.wet().containsKey(p)); assertTrue(r.uncertainEdges().contains(O));
            assertTrue(run(o->Cell.of(t)).wet().isEmpty());
        }
    }
    @Test void pouringAboveAHoleFeedsFloorAndHole() {
        var r=run(flat(Map.of(O.step(Step.DOWN),Type.AIR)));
        assertEquals(114,r.wet().size()); assertTrue(r.wet().get(O.step(Step.DOWN)).falling());
    }
    @Test void sourceSlabRestrictsClosedFaces() {
        var r=run(p->p.equals(O)?new Cell(Type.CONTAINER,1<<Step.EAST.ordinal()):Cell.of(p.y()<0||p.z()!=0?Type.WALL:Type.AIR));
        assertTrue(r.wet().containsKey(new Pos(1,0,0))); assertFalse(r.wet().containsKey(new Pos(-1,0,0)));
    }
    @Test void stopsAtConfiguredDepthRangeAndBudget() {
        var r=predict(p->Cell.of(Type.AIR),O,7,3);
        assertTrue(r.wet().keySet().stream().allMatch(p->p.y()>=-3)); assertTrue(r.uncertainEdges().contains(new Pos(0,-3,0)));
        assertTrue(predict(flat(Map.of()),O,4,6).wet().keySet().stream().allMatch(p->Math.abs(p.x())<=4 && Math.abs(p.z())<=4));
        int[] reads={0};
        var c=predict(p->{ reads[0]++; return Cell.of((p.y()+32)%2==0 || (p.x()+p.z())%4==0?Type.AIR:Type.WALL); }, O,16,12);
        assertTrue(reads[0]<=1600); assertTrue(c.wet().size()<=512);
    }
}
