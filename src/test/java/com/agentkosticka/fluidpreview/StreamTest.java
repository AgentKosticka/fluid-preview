package com.agentkosticka.fluidpreview;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class StreamTest {
    private static Pos p(int x) {return new Pos(x,0,0);}
    /** A 12-block farm channel, initially fed only from the west. */
    private static View channel(int end) {
        return q->{
            if(q.y()>0) return Cell.of(Type.AIR);
            if(q.z()!=0 || q.y()<0 || q.x()<0 || q.x()>end) return Cell.of(Type.WALL);
            return Cell.water(Math.max(0,8-q.x()));
        };
    }
    private static int code(Result r,View v,Pos q) {
        return r.drained().containsKey(q)?0:r.wet().containsKey(q)?r.wet().get(q).code():v.read(q).water();
    }
    @Test void newEndSourceChangesOnlyTheStreamAndTurnsItsCurrent() {
        var before=channel(10);
        var r=predict(before,p(10),14,4);
        for(int x=0;x<=10;x++) assertEquals(Math.max(8-x,8-(10-x)),code(r,before,p(x)),"level at "+x);
        assertFalse(r.wet().containsKey(p(1)),"unchanged water is not an edit");
        assertTrue(r.wet().get(p(8)).current().x()<0);
        assertTrue(r.currents().get(p(5)).still(),"opposing streams meet at rest");
        var guide=ForecastSurface.trace(r,p(8));assertEquals(ForecastSurface.End.STILL,guide.end());
        assertEquals(List.of(p(8),p(7),p(6),p(5)),guide.points());
    }
    @Test void middleCellRenewsOnlyWithItsRuleAndSupport() {
        var before=channel(10);
        var on=predict(before,p(2),14,4,Set.of(),true);
        var off=predict(before,p(2),14,4,Set.of(),false);
        assertEquals(SOURCE,code(on,before,p(1)));
        assertEquals(7,code(off,before,p(1)));
        assertTrue(on.renewalMatters() && off.renewalMatters());
        var drops=(View)(q->q.equals(p(1).step(Step.DOWN))?Cell.of(Type.AIR):before.read(q));
        assertNotEquals(SOURCE,code(predict(drops,p(2),14,4),drops,p(1)));
    }
    @Test void barrierCutsOffTheOldFeederWithoutTouchingTheMap() {
        View before=channel(16);
        var r=predict(before,p(16),16,4,Set.of(p(2)),true);
        for(int x=3;x<=7;x++) assertEquals(0,code(r,before,p(x)),"stranded water at "+x);
        assertEquals(7,before.read(p(1)).water());assertEquals(6,before.read(p(2)).water());
        assertFalse(r.wet().containsKey(p(2)));
        assertEquals(Integer.valueOf(5),r.drained().get(p(3)));
    }
    @Test void existingSourceIsANoOp() {
        var r=predict(channel(12),p(0),16,4);
        assertTrue(r.existingSource());assertEquals(Set.of(p(0)),r.wet().keySet());assertTrue(r.drained().isEmpty());
    }
    @Test void incrementalJobAndFullPourGiveTheSameResult() {
        var view=channel(10);var job=new WaterSpread(view,p(10),15,4,Set.of(),true);
        Result sliced=null; int n=0;while(sliced==null && n++<9000) sliced=job.advance(0);
        assertTrue(n>1 && n<9000);assertEquals(predict(view,p(10),15,4),sliced);
    }
    @Test void currentInspectionStopsAtActualObstructionAndNeverUsesTerrain() {
        var r=predict(channel(10),p(10),15,4);
        assertNull(ForecastSurface.inspect(r,8.5,2,.5,0,-1,0,.4));
        assertEquals(p(8),ForecastSurface.inspect(r,8.5,2,.5,0,-1,0,4));
        double east=ForecastSurface.height(r,p(7),1,.5),west=ForecastSurface.height(r,p(8),0,.5);assertEquals(east,west,.00001);
    }
    @Test void unsurveyedFeederDoesNotBecomeADrynessClaim() {
        var ch=channel(16);
        var r=predict(q->q.equals(new Pos(4,0,1))?Cell.of(Type.UNKNOWN):ch.read(q),p(16),16,4,Set.of(p(2)),true);
        assertFalse(r.drained().containsKey(p(4)));
    }
}
