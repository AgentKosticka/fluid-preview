package com.agentkosticka.fluidpreview;

import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class PlannerTest {
    private static final Pos O=new Pos(0,0,0);
    private static final View FORK=p->{
        if(p.y()>0)return Cell.of(Type.AIR);
        if(p.z()!=0 || p.y()<-1)return Cell.of(Type.WALL);
        if(p.y()<0)return Cell.of(p.x()==3 || p.x()==-4?Type.AIR:Type.WALL);
        return Cell.of(p.x()==2?Type.WASHABLE:Type.AIR);
    };
    @Test void choosingADamShowsWhereWaterWillGoInsteadAndWhatItSpares() {
        var wall=Set.of(O.step(Step.EAST));
        Result open=predict(FORK,O,12,4),blocked=predict(FORK,O,12,4,wall,true);
        var delta=BarrierComparison.between(open,blocked,wall);
        assertTrue(delta.keptDry()>0 && delta.diverted()>0);
        assertEquals(Set.of(new Pos(2,0,0)),delta.saved());
        var under=Set.of(new Pos(2,0,0));
        assertTrue(BarrierComparison.between(open,predict(FORK,O,12,4,under,true),under).saved().isEmpty());
    }
    @Test void aSliceNeverNeedsTwoExpensiveReadsAfterItsDeadline() {
        int[] reads={0};
        var job=new WaterSpread(p->{reads[0]++;return FORK.read(p);},O,12,4,Set.of(),true);
        Result r=null;int calls=0;
        while(r==null&&calls++<10000) {
            int before=reads[0];r=job.advance(0);assertTrue(reads[0]-before<=1);
        }
        assertNotNull(r);assertEquals(predict(FORK,O,12,4),r);
    }
    @Test void blueIceAffectsAnAdjacentPourNotTheIceFloor() {
        var fill=predict(p->p.equals(O.step(Step.EAST))?Cell.of(Type.BLUE_ICE):FORK.read(p),O,12,4);
        assertEquals(Set.of(O),fill.frozen());assertTrue(fill.wet().isEmpty());
        var floor=predict(p->p.equals(O.step(Step.DOWN))?Cell.of(Type.BLUE_ICE):FORK.read(p),O,12,4);
        assertTrue(floor.frozen().isEmpty());assertNotNull(floor.wet().get(O));
    }
    @Test void aFrozenCellCanStillWashAwayTheWireUnderIt() {
        var r=predict(p->p.equals(O)?Cell.of(Type.WASHABLE):p.equals(O.step(Step.EAST))?Cell.of(Type.BLUE_ICE):FORK.read(p),O,12,4);
        assertEquals(Set.of(O),r.frozen());assertTrue(r.wet().isEmpty());assertEquals(Set.of(O),r.washouts());
    }
    @Test void closedHalfFacesDoNotConnectTwoWaterloggedBlocks() {
        PartialShape half=(side,other)->side==Step.WEST || side==Step.EAST;
        var r=predict(p->{
            if(p.equals(O))return new Cell(Type.CONTAINER,63,0,true,true,half);
            if(p.equals(O.step(Step.EAST)))return new Cell(Type.CONTAINER,63,SOURCE,true,true,half);
            if(p.equals(O.step(Step.WEST)))return Cell.water(SOURCE);
            return Cell.of(p.y()<0 || p.z()!=0?Type.WALL:Type.AIR);
        },O,10,3);
        assertEquals(SOURCE,r.wet().get(O).code());
        assertFalse(r.renewalMatters());
    }
    @Test void aGutterEndingAtABankIsNotAnUnsurveyedRoute() {
        for(var end:java.util.List.of(Type.WALL,Type.AIR,Type.UNKNOWN)) {
            var r=predict(p->{
                if(p.y()>0)return Cell.of(Type.AIR);
                if(p.y()<0 || p.z()!=0 || p.x()<0)return Cell.of(Type.WALL);
                return Cell.of(p.x()==8?end:Type.AIR);
            },O,16,3);
            var expected=end==Type.WALL?ForecastSurface.End.BANK:end==Type.AIR?ForecastSurface.End.DRY:ForecastSurface.End.EDGE;
            assertEquals(expected,ForecastSurface.trace(r,new Pos(1,0,0)).end(),end.name());
        }
    }
    @Test void inspectingAnUndisturbedLakeDoesNotClaimAFallOrSurveyTheLake() {
        int[] reads={0};
        var r=predict(p->{reads[0]++;return p.y()==0 || p.y()==-1?Cell.water(SOURCE):Cell.of(Type.AIR);},O,16,12);
        assertEquals(ForecastSurface.End.STILL,ForecastSurface.trace(r,O).end());
        assertTrue(reads[0]<20);assertEquals(1,r.wet().size());
    }
}
