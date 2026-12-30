package com.agentkosticka.fluidpreview.mixin;

import com.agentkosticka.fluidpreview.IndicatorProbeState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="com.agentkosticka.fluidpreview.PlanningIndicator",remap=false)
abstract class IndicatorDrawProbe {
    @Inject(method="draw",at=@At("HEAD"))
    private static void before(GuiGraphicsExtractor graphics,CallbackInfo ci){IndicatorProbeState.before();}
    @Inject(method="draw",at=@At("RETURN"))
    private static void after(GuiGraphicsExtractor graphics,CallbackInfo ci){IndicatorProbeState.after();}
    @Inject(method="render",at=@At("TAIL"))
    private static void rendered(GuiGraphicsExtractor graphics,ItemStack bucket,float angle,CallbackInfo ci){IndicatorProbeState.rendered(bucket,angle);}
}
