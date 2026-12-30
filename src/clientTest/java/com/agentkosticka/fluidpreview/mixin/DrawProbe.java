package com.agentkosticka.fluidpreview.mixin;
import com.agentkosticka.fluidpreview.ClientProbe;
import com.agentkosticka.fluidpreview.PreviewRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=PreviewRenderer.class,remap=false)
abstract class DrawProbe {
    @Inject(method="draw",at=@At("HEAD"))
    private static void draw(Frustum frustum, net.minecraft.client.Camera camera, CallbackInfo ci) { ClientProbe.rendered(); }
}
