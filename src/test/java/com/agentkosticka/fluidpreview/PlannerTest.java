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
    @Test void savedPoursCanJoinAndShareSourceConversion() {
        View flat=p->Cell.of(p.y()<0?Type.WALL:Type.AIR);
        var second=new Pos(2,0,0);var gap=O.step(Step.EAST);
        for(boolean renew:new boolean[]{false,true}) {
            var r=predict(flat,java.util.List.of(O,second,O),12,4,renew);
            assertEquals(Set.of(O,second),r.placed());assertEquals(renew?SOURCE:7,r.surface().get(gap));
            assertTrue(r.renewalMatters());assertTrue(r.blockedSources().isEmpty());
        }
    }
    @Test void hiddenAndBlockedSavedTargetsAreNotFakeWater() {
        var hidden=new Pos(12,1,1);var blocked=new Pos(10,0,2);
        View v=p->Cell.of(p.equals(hidden)?Type.UNKNOWN:p.equals(blocked)||p.y()<0?Type.WALL:Type.AIR);
        var r=predict(v,java.util.List.of(O,hidden,blocked),12,4,true);
        assertEquals(Set.of(O),r.placed());assertEquals(Set.of(blocked),r.blockedSources());assertEquals(Set.of(hidden),r.unknownSources());
        assertTrue(r.partial());assertFalse(r.wet().containsKey(hidden));assertFalse(r.wet().containsKey(blocked));
    }
    @Test void nonoverlappingSavedSourcesAreBothVisited() {
        var far=new Pos(42,0,-13);View v=p->Cell.of(p.y()<0?Type.WALL:Type.AIR);
        var combined=predict(v,java.util.List.of(O,far),12,4,false);
        assertEquals(Set.of(O,far),combined.placed());
        var expected=new java.util.HashSet<>(predict(v,O,12,4,false).wet().keySet());expected.addAll(predict(v,far,12,4,false).wet().keySet());
        assertEquals(expected,combined.wet().keySet());assertFalse(combined.limited());
    }
    @Test void fullPlanBalancesACommonBoundAndDoesNotMutateSourceInput() {
        var inputs=new java.util.ArrayList<Pos>();
        for(int i=0;i<MAX_SOURCES;i++)inputs.add(new Pos(i*24,0,(i%3)*24));
        var job=new WaterSpread(p->Cell.of(p.y()<0?Type.WALL:Type.AIR),inputs,16,6,true);
        var original=Set.copyOf(inputs);inputs.clear();
        Result result=job.advance(Long.MAX_VALUE);
        assertEquals(original,result.placed());
        assertFalse(result.limited(),"The larger adaptive budget can now complete 16 ordinary separated pours");
        var tall=predict(p->Cell.of(Type.AIR),java.util.List.copyOf(original),32,128,true);
        assertTrue(tall.partial(),"A continuing fall at a true range/work boundary is incomplete");
        assertThrows(IllegalArgumentException.class,()->new WaterSpread(FORK,
             java.util.stream.IntStream.range(0,MAX_SOURCES+1).mapToObj(i->new Pos(i,0,0)).toList(),12,6,true));
    }
    @Test void aSliceNeverNeedsTwoExpensiveReadsAfterItsDeadline() {
        int[] reads={0};
        var job=new WaterSpread(p->{reads[0]++;return FORK.read(p);},java.util.List.of(O,new Pos(2,0,0)),12,4,true);
        Result r=null;int calls=0;
        while(r==null&&calls++<10000) {
            int before=reads[0];r=job.advance(0);assertTrue(reads[0]-before<=1);
        }
        assertNotNull(r);assertEquals(predict(FORK,java.util.List.of(O,new Pos(2,0,0)),12,4,true),r);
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
    @Test void waterfallAndLowerBucketShareTheSameSurvey() {
        var upper=new Pos(0,3,0);var lower=new Pos(4,0,0);var wire=new Pos(-1,0,0);
        View channel=p->Cell.of(p.z()!=0 || p.y()<0 || Math.abs(p.x())>5 || Math.abs(p.x())==1&&p.y()>0?Type.WALL:
                                 p.equals(wire)?Type.WASHABLE:Type.AIR);
        var r=predict(channel,java.util.List.of(upper,lower),12,4,true);
        assertEquals(Set.of(upper,lower),r.placed());assertEquals(FALL,r.surface().get(O));assertTrue(r.washouts().contains(wire));
        assertEquals(SOURCE,r.surface().get(lower));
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
