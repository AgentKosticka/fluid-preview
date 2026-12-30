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
    @Test void aHiddenBypassCannotAwardAGreenCheck() {
        var fragile=new Pos(3,0,0);var walls=Set.of(new Pos(1,0,0));var hidden=new Pos(1,0,2);
        var path=Set.of(O,new Pos(1,0,0),new Pos(2,0,0),fragile,new Pos(0,0,1),new Pos(0,0,2),hidden,
                new Pos(2,0,2),new Pos(3,0,2),new Pos(3,0,1));
        View visible=p->Cell.of(p.y()>0?Type.AIR:p.equals(fragile)?Type.WASHABLE:path.contains(p)?Type.AIR:Type.WALL);
        View obscured=p->p.equals(hidden)?Cell.of(Type.UNKNOWN):visible.read(p);
        var reality=predict(visible,O,10,3,walls,true);assertTrue(reality.washouts().contains(fragile));
        var open=predict(obscured,O,10,3);var blocked=predict(obscured,O,10,3,walls,true);
        var estimated=BarrierComparison.between(open,blocked,walls);
        assertTrue(estimated.partial());assertTrue(estimated.saved().isEmpty());assertEquals(0,estimated.keptDry());
        assertTrue(estimated.unconfirmed().contains(fragile));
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
    @Test void aDamCanRedirectTheExistingWaterfallAboveTheBucketAndWashAWire() {
        var shelf=new Pos(-1,1,0);var target=new Pos(4,0,0);
        View channel=p->{
            if(p.z()!=0 || p.y()<0 || Math.abs(p.x())>5 || Math.abs(p.x())==1 && (p.y()==3||p.y()==0))return Cell.of(Type.WALL);
            if(p.x()==0 && p.y()<=3)return Cell.water(p.y()==3?SOURCE:FALL);
            if(p.equals(shelf))return Cell.of(Type.WASHABLE);
            return Cell.of(Type.AIR);
        };
        var r=predict(channel,target,12,4,Set.of(O),true);
        assertEquals(7,r.wet().get(shelf).amount());assertTrue(r.washouts().contains(shelf));
        assertTrue(r.wet().get(new Pos(-2,0,0)).falling());
        var cropped=predict(channel,target,12,1,Set.of(O),true);
        assertTrue(cropped.partial(),"A live feeder beyond the top cannot be reported as a complete survey");
    }
    @Test void cornerAtAnOpenEdgeSlopesIntoDryAirNotThroughAWall() {
        var p=new Pos(7,0,0);
        var open=predict(q->Cell.of(q.y()<0?Type.WALL:Type.AIR),O,15,4);
        assertEquals(1d/27,ForecastSurface.corner(open,p,1,1),.000001);
        var wall=predict(q->Cell.of(q.y()<0 || q.equals(p.step(Step.EAST)) || q.equals(p.step(Step.SOUTH))?Type.WALL:Type.AIR),O,15,4);
        assertEquals(1d/9,ForecastSurface.corner(wall,p,1,1),.000001);
        assertEquals(1d/27,ForecastSurface.corner(open,p,1,1),.000001,"Cache leaked across forecasts");
    }
    @Test void theSurveyCannotLookAcrossAMissingChunkColumn() {
        assertFalse(Sightline.loaded(1,.5,34,.5,(x,z)->x!=1));
        assertFalse(Sightline.loaded(-15.5,-15.5,17.5,17.5,(x,z)->x!=0||z!=0));
        assertTrue(Sightline.loaded(-15.5,-15.5,17.5,17.5,(x,z)->x!=-1||z!=1),"An unrelated bounding-box corner is not on this ray");
        assertTrue(Sightline.loaded(1,.5,34,.5,(x,z)->true));
        assertFalse(Sightline.loaded(16,1,16,34,(x,z)->x!=0||z!=1));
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
