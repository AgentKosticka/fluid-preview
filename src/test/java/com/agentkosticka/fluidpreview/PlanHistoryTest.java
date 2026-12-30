package com.agentkosticka.fluidpreview;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanHistoryTest {
    private final PlanHistory<Integer,String> history=new PlanHistory<>();
    private final java.util.Map<Integer,String> plan=history.view();

    @Test void undoClearRestoresOrderAndContents(){
        history.add(3,"lava");
        history.add(1,"water");
        history.clear();
        history.clear();
        assertTrue(history.step(false));
        assertEquals(List.of(3,1),List.copyOf(plan.keySet()));
        assertEquals(List.of("lava","water"),List.copyOf(plan.values()));
        assertTrue(history.step(true));
        assertTrue(plan.isEmpty());
    }

    @Test void moveIsOneEditAndDoesNotChangeValues(){
        history.add(1,"water");
        history.add(2,"lava");
        assertTrue(history.applyDraft(List.of(2,1)));
        assertEquals(List.of("lava","water"),List.copyOf(plan.values()));
        assertTrue(history.step(false));
        assertEquals(List.of(1,2),List.copyOf(plan.keySet()));
        assertTrue(history.step(true));
        assertEquals(List.of(2,1),List.copyOf(plan.keySet()));
    }

    @Test void invalidAndUnchangedOrdersLeaveRedoIntact(){
        history.add(1,"water");
        history.add(2,"lava");
        history.remove(2);
        history.step(false);
        assertFalse(history.applyDraft(List.of(1,2)));
        assertFalse(history.applyDraft(List.of(1,2,2)));
        assertFalse(history.applyDraft(List.of(1,3)));
        assertTrue(history.step(true));
        assertEquals(List.of(1),List.copyOf(plan.keySet()));
    }

    @Test void newEditDropsRedoAndWorldChangeDropsBothStacks(){
        history.add(1,"water");
        history.step(false);
        history.add(2,"lava");
        assertFalse(history.step(true));
        history.add(3,"water");
        history.step(false);
        history.reset();
        assertTrue(plan.isEmpty());
        assertFalse(history.step(true));
        assertFalse(history.step(false));
    }

    @Test void deleteAndMoveTogetherAndDeleteLastPour(){
        history.add(1,"lava");
        history.add(2,"water");
        history.add(3,"brine");
        assertTrue(history.applyDraft(List.of(3,1)));
        assertEquals(List.of("brine","lava"),List.copyOf(plan.values()));
        assertTrue(history.step(false));
        assertEquals(List.of(1,2,3),List.copyOf(plan.keySet()));
        assertTrue(history.step(true));
        assertTrue(history.applyDraft(List.of()));
        assertTrue(plan.isEmpty());
        assertTrue(history.step(false));
        assertEquals(List.of(3,1),List.copyOf(plan.keySet()));
    }

    @Test void boundedHistory(){
        for(int i=0;i<33;i++){
            history.add(i,"water");
            history.remove(i);
        }
        for(int i=0;i<64;i++)assertTrue(history.step(false));
        assertFalse(history.step(false));
    }
}
