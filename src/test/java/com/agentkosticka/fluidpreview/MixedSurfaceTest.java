package com.agentkosticka.fluidpreview;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class MixedSurfaceTest {
    private static final Pos P=new Pos(0,0,0);
    private static final LiquidProfile W=LiquidProfile.WATER,L=LiquidProfile.LAVA_OVERWORLD;

    private static Result result(Map<Pos,Integer> water,Map<Pos,LiquidProfile> fluids,Map<Pos,Integer> prior,Map<Pos,LiquidProfile> priorFluids,Map<Pos,Current> currents,Map<Pos,Dry> dry) {
        return new Result(Map.of(),Map.of(),Set.of(),Set.of(),Set.of(),false,false,
            water,prior,Map.of(),dry,currents,false,false,Set.of(),Set.of(),Set.of(),
            fluids,priorFluids,Map.of(),Set.of(),false);
    }
    @Test void foreignFluidCannotRaiseAWaterSurface() {
        var east=P.step(Step.EAST);var upper=P.step(Step.UP);var eastUpper=east.step(Step.UP);
        var r=result(Map.of(P,1,east,SOURCE,upper,SOURCE,eastUpper,SOURCE),Map.of(P,W,east,L,upper,L,eastUpper,L),Map.of(),Map.of(),Map.of(),Map.of());
        assertEquals(1d/9,ForecastSurface.height(r,P,.5,.5),1e-8);
        assertFalse(ForecastSurface.sameFluid(r,P,east));
        assertEquals(1d,ForecastSurface.height(r,east,0,0),1e-8,"Lava under lava remains full height.");
    }
    @Test void eachFamilyUsesItsOwnOldAndNewHeight() {
        var east=P.step(Step.EAST);var upper=P.step(Step.UP);
        var r=result(Map.of(P,2,east,SOURCE),Map.of(P,L,east,W),Map.of(P,7,upper,SOURCE),Map.of(P,W,upper,L),Map.of(),Map.of());
        assertEquals(2d/9,ForecastSurface.height(r,P,.7,.5),1e-8);
        assertEquals(7d/9,ForecastSurface.markHeight(r,P,.7,.5),1e-8);
    }
    @Test void dimensionProfilesDoNotDivideTheSameRegisteredLiquid() {
        var east=P.step(Step.EAST);
        var r=result(Map.of(P,SOURCE,east,2),Map.of(P,L,east,LiquidProfile.LAVA_NETHER),Map.of(),Map.of(),Map.of(),Map.of());
        assertTrue(ForecastSurface.sameFluid(r,P,east));
        // Source height carries the same high-fluid weight at the shared edge.
        assertEquals(ForecastSurface.corner(r,P,1,0),ForecastSurface.corner(r,east,0,0),1e-8);
    }
    @Test void currentInspectionNeverCrossesLiquidFamilies() {
        var east=P.step(Step.EAST);
        var r=result(Map.of(P,7,east,2),Map.of(P,W,east,L),Map.of(),Map.of(),Map.of(P,new Current(1,0,true),east,new Current(1,0,true)),Map.of());
        var path=ForecastSurface.trace(r,P);
        assertEquals(List.of(P),path.points());
        assertEquals(ForecastSurface.End.CONTACT,path.end());
    }
    @Test void diagonalRouteRequiresAtLeastOneMatchingLiquidSide() {
        var east=P.step(Step.EAST);var south=P.step(Step.SOUTH);var diagonal=east.step(Step.SOUTH);
        var r=result(Map.of(P,7,east,3,south,3,diagonal,6),Map.of(P,L,east,W,south,W,diagonal,L),Map.of(),Map.of(),Map.of(P,new Current(1,1,true)),Map.of());
        assertEquals(List.of(P),ForecastSurface.trace(r,P).points());
    }
}
