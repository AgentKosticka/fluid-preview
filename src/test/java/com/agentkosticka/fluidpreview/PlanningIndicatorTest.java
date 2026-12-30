package com.agentkosticka.fluidpreview;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PlanningIndicatorTest {
    @Test void rotatesContinuouslyAndWraps() {
        assertEquals(0,PlanningIndicator.phase(0),.00001);
        assertEquals(Math.PI/2,PlanningIndicator.phase(212_500_000),.00001);
        assertEquals(Math.PI,PlanningIndicator.phase(425_000_000),.00001);
        assertEquals(0,PlanningIndicator.phase(850_000_000),.00001);
        assertTrue(PlanningIndicator.phase(5_000_000)>PlanningIndicator.phase(1_000_000));
        assertTrue(PlanningIndicator.phase(Long.MIN_VALUE)>=0);
    }
}
