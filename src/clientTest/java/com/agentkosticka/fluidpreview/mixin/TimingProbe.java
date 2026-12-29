package com.agentkosticka.fluidpreview.mixin;

import com.agentkosticka.fluidpreview.ClientProbe;
import com.agentkosticka.fluidpreview.WaterSpread;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=WaterSpread.class,remap=false)
abstract class TimingProbe {
    @Unique private long probeStart;
    @Inject(method="advance",at=@At("HEAD"))
    private void fluidProbe$start(long deadline,CallbackInfoReturnable<WaterSpread.Result> ci) {probeStart=System.nanoTime();}
    @Inject(method="advance",at=@At("RETURN"))
    private void fluidProbe$stop(long deadline,CallbackInfoReturnable<WaterSpread.Result> ci) {
        if(deadline!=Long.MAX_VALUE)ClientProbe.slice(System.nanoTime()-probeStart);
    }
}
