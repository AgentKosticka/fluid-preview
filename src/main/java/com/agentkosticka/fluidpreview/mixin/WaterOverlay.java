package com.agentkosticka.fluidpreview.mixin;

import com.agentkosticka.fluidpreview.PreviewRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
abstract class WaterOverlay {
    @Inject(method="extractVisibleEntities",at=@At("TAIL"))
    private void fluidPreview$draw(Camera camera, Frustum frustum, DeltaTracker time, LevelRenderState state, CallbackInfo ci) {
        if (!PreviewRenderer.active()) return;
        try (var collector=((LevelExtractor)(Object)this).collectPerFrameMainThreadGizmos()) {
            PreviewRenderer.draw(frustum,camera);
        }
    }
}
