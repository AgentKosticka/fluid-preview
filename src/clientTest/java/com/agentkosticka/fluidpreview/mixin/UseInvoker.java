package com.agentkosticka.fluidpreview.mixin;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(Minecraft.class)
public interface UseInvoker {
    @Invoker("startUseItem") void fluidProbe$rightClick();
}
