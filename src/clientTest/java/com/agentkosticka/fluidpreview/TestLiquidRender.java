package com.agentkosticka.fluidpreview;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry;
import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.resources.Identifier;

/** Reuse vanilla fluid sprites for the private fixture; no shipping asset or registry changes. */
public final class TestLiquidRender implements ClientModInitializer {
    @Override public void onInitializeClient(){
        FluidRenderingRegistry.register(TestLiquidRegistration.fluid,new FluidModel.Unbaked(
            new Material(Identifier.parse("minecraft:block/water_still")),
            new Material(Identifier.parse("minecraft:block/water_flow")),
            new Material(Identifier.parse("minecraft:block/water_overlay")),
            BlockTintSources.constant(0xff000000|LiquidRegistry.identityColor(TestLiquidRegistration.ID.toString()))));
    }
}
