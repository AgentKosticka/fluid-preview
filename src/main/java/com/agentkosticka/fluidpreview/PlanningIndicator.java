package com.agentkosticka.fluidpreview;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A small, fixed reticle indicator while a forecast is still being calculated. */
final class PlanningIndicator {
    private static final long REVOLUTION_NS=850_000_000L;
    private static final float TURN=(float)(2*Math.PI);
    private static final int SPOKES=8;
    private static ItemStack fallback;
    private PlanningIndicator() {}

    static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
            Identifier.fromNamespaceAndPath("fluid-preview","calculating"),PlanningIndicator::draw);
    }

    private static void draw(GuiGraphicsExtractor graphics) {
        var mc=Minecraft.getInstance();var settings=FluidPreview.CONFIG;
        if(!FluidPreview.calculating()||!settings.enabled||settings.opacity==0||mc.level==null||
            mc.player==null||mc.player.isSpectator()||mc.gui.screen()!=null||mc.gui.hud.isHidden()||
            !mc.options.getCameraType().isFirstPerson())return;
        var bucket=FluidPreview.calculatingBucket();
        if(bucket.isEmpty()) {
            if(fallback==null)fallback=new ItemStack(Items.WATER_BUCKET);
            bucket=fallback;
        }
        render(graphics,bucket,phase(System.nanoTime()));
    }

    static float phase(long nanos) {
        return TURN*Math.floorMod(nanos,REVOLUTION_NS)/REVOLUTION_NS;
    }

    private static void render(GuiGraphicsExtractor g,ItemStack bucket,float angle) {
        float x=g.guiWidth()/2f,y=g.guiHeight()/2f-18;
        // A 12-pixel native item and a separate 10-pixel spinner, centered
        // as a pair above the vanilla crosshair. Neither follows the movable HUD.
        var pose=g.pose();
        pose.pushMatrix().translate(x-12,y-6).scale(.75f);
        g.fakeItem(bucket,0,0);
        pose.popMatrix();
        pose.pushMatrix().translate(x+7,y).rotate(angle);
        for(int i=0;i<SPOKES;i++) {
            // Dark backing remains readable over snow or a bright sky.
            g.fill(-1,-6,1,-2,0xa0142028);
            int alpha=255-i*25;
            g.fill(-1,-5,1,-3,(alpha<<24)|0xe8f5fb);
            pose.rotate(-TURN/SPOKES);
        }
        pose.popMatrix();
    }
}
