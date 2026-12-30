package com.agentkosticka.fluidpreview;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LiquidRegistryTest {
    private static int calls;
    private static class Constants {
        int loss(Object view){return 2;}
        int slope(Object view){return 8;}
        int delay(Object view){return 700;}
        boolean renew(Object view){return true;}
        boolean noRenew(Object view){return false;}
        int unsafe(Object view){calls++;return 3;}
        int worldDependent(Object view){return view.hashCode();}
    }
    @Test void constantParametersAreReadWithoutCallingCode(){
        assertEquals(2,LiquidRegistry.constant(Constants.class,"loss",int.class,Object.class));
        assertEquals(8,LiquidRegistry.constant(Constants.class,"slope",int.class,Object.class));
        assertEquals(700,LiquidRegistry.constant(Constants.class,"delay",int.class,Object.class));
        assertEquals(1,LiquidRegistry.constant(Constants.class,"renew",boolean.class,Object.class));
        assertEquals(0,LiquidRegistry.constant(Constants.class,"noRenew",boolean.class,Object.class));
        assertNull(LiquidRegistry.constant(Constants.class,"unsafe",int.class,Object.class));
        assertNull(LiquidRegistry.constant(Constants.class,"worldDependent",int.class,Object.class));
        assertEquals(0,calls);
    }
    @Test void vanillaProfilesRetainNativeFamiliesAndPhysics(){
        assertEquals("minecraft:water",LiquidProfile.WATER.id());
        assertEquals("minecraft:lava",LiquidProfile.LAVA_OVERWORLD.id());
        assertEquals(LiquidProfile.LAVA_OVERWORLD.id(),LiquidProfile.LAVA_NETHER.id());
        assertEquals(1,LiquidProfile.WATER.dropOff());assertEquals(4,LiquidProfile.WATER.slope());assertEquals(5,LiquidProfile.WATER.tickDelay());
        assertEquals(2,LiquidProfile.LAVA_OVERWORLD.dropOff());assertEquals(2,LiquidProfile.LAVA_OVERWORLD.slope());assertEquals(30,LiquidProfile.LAVA_OVERWORLD.tickDelay());
        assertEquals(1,LiquidProfile.LAVA_NETHER.dropOff());assertEquals(4,LiquidProfile.LAVA_NETHER.slope());assertEquals(10,LiquidProfile.LAVA_NETHER.tickDelay());
        assertFalse(LiquidProfile.LAVA_NETHER.renews());assertTrue(LiquidProfile.LAVA_NETHER.hot());
        assertFalse(LiquidProfile.WATER.withRenewal(false).renews());assertFalse(LiquidProfile.WATER.approximate());
    }
}
