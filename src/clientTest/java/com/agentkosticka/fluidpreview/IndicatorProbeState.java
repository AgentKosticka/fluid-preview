package com.agentkosticka.fluidpreview;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Records actual indicator extraction, rather than a synthetic draw. */
public final class IndicatorProbeState {
    static int water,lava,finished,active;
    private static int before;
    private static boolean expected;
    private static float last=-1;
    static boolean spun;
    public static void before() {
        var mc=Minecraft.getInstance();
        expected=FluidPreview.calculating()&&FluidPreview.CONFIG.enabled&&FluidPreview.CONFIG.opacity>0&&
            mc.level!=null&&mc.player!=null&&!mc.player.isSpectator()&&mc.gui.screen()==null&&!mc.gui.hud.isHidden()&&
            mc.options.getCameraType().isFirstPerson();
        before=active;
    }
    public static void rendered(ItemStack bucket,float angle) {
        if(!expected||!Float.isFinite(angle))throw new AssertionError("Idle/hidden forecast extracted a loading indicator");
        active++;
        if(bucket.is(Items.WATER_BUCKET))water++;
        if(bucket.is(Items.LAVA_BUCKET))lava++;
        if(last>=0&&Math.abs(last-angle)>.015f)spun=true;
        last=angle;
    }
    public static void after() {
        if(expected&&active!=before+1||!expected&&active!=before)
            throw new AssertionError("Loading indicator extraction does not match pending forecast");
        if(!expected)finished++;
    }
    static void report() {
        if(water==0||lava==0||finished==0||!spun)throw new AssertionError("Missing real pending/settled rotating indicator: water "+water+", lava "+lava+", idle "+finished+", spun "+spun);
        System.out.println("FLUID INDICATOR "+water+" water frames, "+lava+" lava frames, "+finished+" idle/hidden frames; smoothly time-based spin");
    }
}
