package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class ExistingLiquidSpreadTest {
    private static final Pos O=new Pos(0,0,0);
    private static final LiquidProfile W=LiquidProfile.WATER,L=LiquidProfile.LAVA_OVERWORLD;
    private static View flat(Map<Pos,Cell> overrides){return p->overrides.getOrDefault(p,Cell.of(p.y()<0?Type.WALL:Type.AIR));}
    private static Result run(View v,List<Pour> pours,List<Pos> seen){return settled(v,pours,seen,List.of(O),16,12,true).advance(Long.MAX_VALUE);}
    @Test void visibleRealSourceSettlesWithoutAnyHypotheticalPour(){
        var r=run(flat(Map.of(O,Cell.water(SOURCE))),List.of(),List.of(O));
        assertEquals(113,r.surface().size());assertEquals(r.surface(),r.baselineSurface());
        assertEquals(Map.of(O,SOURCE),r.oldSurface());assertEquals(112,r.wet().size());
        assertTrue(r.placed().isEmpty());assertFalse(r.baselinePartial());
    }
    @Test void disconnectedRealFlowRecedesBeforeLavaPlacement(){
        Pos east=O.step(Step.EAST);
        View v=flat(Map.of(O,Cell.water(7),east,Cell.water(6)));
        var r=run(v,List.of(new Pour(east.step(Step.EAST),L)),List.of(O,east));
        assertTrue(r.baselineSurface().isEmpty());assertTrue(r.reactions().isEmpty());
        assertEquals(L,r.liquids().get(east));
    }
    @Test void realFlowRecedesWithAnUnknownUpstreamMarkedPartial(){
        var r=run(flat(Map.of(O,Cell.water(5),O.step(Step.UP),Cell.of(Type.UNKNOWN))),List.of(),List.of(O));
        assertTrue(r.baselinePartial());assertTrue(r.partial());assertEquals(5,r.baselineSurface().get(O));
    }
    @Test void registeredExistingSourcesDiscoverNeighboursAndRenew(){
        Pos east=O.offset(2,0,0),middle=O.step(Step.EAST);
        View v=flat(Map.of(O,Cell.water(SOURCE),middle,Cell.water(7),east,Cell.water(SOURCE)));
        var r=run(v,List.of(),List.of(O));
        assertEquals(SOURCE,r.baselineSurface().get(middle));assertTrue(r.renewalMatters());
    }
    @Test void reusableBaselineMatchesDirectCombinedAndDoesNotMutateSnapshot(){
        View v=flat(Map.of(O,Cell.water(SOURCE)));
        var baselineJob=settled(v,List.of(),List.of(O),List.of(O),16,12,true);
        Result natural=baselineJob.advance(Long.MAX_VALUE);
        var target=new Pour(O.offset(3,0,0),L);
        var direct=run(v,List.of(target),List.of(O));
        var baseline=baselineJob.baseline();assertNotNull(baseline);
        var reuse=fromBaseline(v,baseline,List.of(target),List.of(O),16,12,true).advance(Long.MAX_VALUE);
        assertEquals(direct.surface(),reuse.surface());assertEquals(direct.liquids(),reuse.liquids());
        assertEquals(direct.reactions(),reuse.reactions());assertEquals(natural.surface(),reuse.baselineSurface());
        assertEquals(natural.surface(),fromBaseline(v,baseline,List.of(),List.of(O),16,12,true).advance(Long.MAX_VALUE).surface());
    }
    @Test void dependentPourRequiresActuallyGeneratedAdjacentSolid(){
        Pos support=O.offset(2,0,0),above=support.step(Step.UP);
        var pours=List.of(new Pour(O,W),new Pour(support,L),new Pour(above,W,support));
        var r=run(flat(Map.of()),pours,List.of());
        assertEquals(Reaction.OBSIDIAN,r.reactions().get(support));assertTrue(r.placed().contains(above));
        var invalid=run(flat(Map.of()),List.of(new Pour(above,W,support)),List.of());
        assertTrue(invalid.blockedSources().contains(above));assertFalse(invalid.placed().contains(above));
    }
    @Test void tinySliceDoesNotDropBaselineEditsOrDependentPour(){
        View v=flat(Map.of(O,Cell.water(SOURCE)));
        Pos support=O.offset(2,0,0),above=support.step(Step.UP);
        List<Pour> pours=List.of(new Pour(support,L),new Pour(above,W,support));
        var direct=run(v,pours,List.of(O));var job=settled(v,pours,List.of(O),List.of(O),16,12,true);
        Result sliced=null;for(int n=0;n<20000&&sliced==null;n++)sliced=job.advance(0);
        assertNotNull(sliced);assertEquals(direct,sliced);
    }
    @Test void expandedSurveyCanExtendAnApproachedWaterfallWithoutLosingItsSource(){
        Pos floor=O.offset(0,-160,0);
        View v=p->Cell.of(p.y()<-160?Type.WALL:Type.AIR);
        var sources=List.of(new Pour(O,W));
        var shortResult=settled(v,sources,List.of(),List.of(O),16,96,true).advance(Long.MAX_VALUE);
        assertFalse(shortResult.surface().containsKey(floor));assertFalse(shortResult.frontier().isEmpty());
        var r=settled(v,sources,List.of(),List.of(O,O.offset(0,-96,0)),16,192,true,true).advance(Long.MAX_VALUE);
        assertEquals(FALL,r.surface().get(floor));assertTrue(r.surface().containsKey(floor.offset(5,0,0)));
        assertEquals(SOURCE,r.surface().get(O));assertFalse(r.limited());
    }
}
