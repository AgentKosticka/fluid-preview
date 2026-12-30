package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class RealForecastTest {
    private static final Pos O=new Pos(0,0,0);
    private static final RealForecast.Eye EYE=new RealForecast.Eye(0,3,-4);
    private static Result finish(RealForecast.Job job){
        for(int i=0;i<12;i++){
            var r=job.advance(Long.MAX_VALUE);
            if(r!=null)return r;
        }
        throw new AssertionError("real baseline failed to settle within bounded retries");
    }
    private static Cell ground(Pos p){return p.y()<0?Cell.of(Type.WALL):Cell.of(Type.AIR);}

    @Test void visibleRealFlowSettlesBeforePoursAndIsReusedAcrossNearbyAim() {
        var source=new Pos(5,0,0);
        var actual=new HashMap<Pos,Cell>();actual.put(source,Cell.water(SOURCE));
        var seeds=new LinkedHashSet<Pos>();seeds.add(source);
        var cache=new RealForecast.Cache();
        var scope=new RealForecast.Scope(List.of(O),12,8,true,false,false,true);
        Object player=new Object();
        RealForecast.Observer view=p->{
            var c=actual.getOrDefault(p,ground(p));cache.observe(p,c);
            if(c.water()>0)seeds.add(p);
            return new RealForecast.Observation(c,false);
        };
        var first=finish(new RealForecast.Job(cache,scope,player,List.of(new Pour(O,LiquidProfile.WATER)),
                view,()->new ArrayList<>(seeds),()->1,()->EYE));
        assertEquals(SOURCE,first.baselineSurface().get(source));
        assertTrue(first.baselineSurface().containsKey(source.step(Step.WEST)),
                "Real source didn't reach adjacent ground before the hypothetical pour");
        long count=cache.builds();
        var alternate=finish(new RealForecast.Job(cache,scope,player,List.of(new Pour(O.step(Step.NORTH),LiquidProfile.WATER)),
                view,()->new ArrayList<>(seeds),()->2,()->EYE));
        assertEquals(count,cache.builds(),"Change of aim in covered area restarted the real stage");
        assertEquals(first.baselineSurface(),alternate.baselineSurface());
        actual.remove(source);cache.observe(source,Cell.of(Type.AIR));seeds.remove(source);
        var third=finish(new RealForecast.Job(cache,scope,player,List.of(new Pour(O,LiquidProfile.WATER)),
                view,()->new ArrayList<>(seeds),()->3,()->EYE));
        assertTrue(cache.builds()>count,"Genuinely observed real change didn't invalidate the baseline");
        assertFalse(third.baselineSurface().containsKey(source));
    }

    @Test void newRealWetCellDiscoveredByVirtualReachIsSettledBeforePublication(){
        var source=new Pos(10,0,0);
        var seeds=new LinkedHashSet<Pos>();
        var cache=new RealForecast.Cache();
        var scope=new RealForecast.Scope(List.of(O),16,8,true,false,false,false);
        Object player=new Object();
        RealForecast.Observer view=p->{
            var c=p.equals(source)?Cell.water(SOURCE):ground(p);
            cache.observe(p,c);if(c.water()>0)seeds.add(p);
            return new RealForecast.Observation(c,false);
        };
        // Source is outside the initial ring. A second hypothetical centre
        // places it in the reach survey without directly seeding actual liquid.
        var result=finish(new RealForecast.Job(cache,scope,player,List.of(new Pour(O,LiquidProfile.WATER),new Pour(new Pos(3,0,0),LiquidProfile.WATER)),
                view,()->new ArrayList<>(seeds),()->1,()->EYE));
        assertTrue(seeds.contains(source));
        assertTrue(result.baselineSurface().containsKey(source));
        assertTrue(cache.builds()>=1);
    }
}
