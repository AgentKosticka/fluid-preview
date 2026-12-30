package com.agentkosticka.fluidpreview;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FlowingFluid;

/** A real, test-only modded fluid whose normal FlowingFluid physics differ from water. */
public final class TestLiquidRegistration implements ModInitializer {
    static final Identifier ID=Identifier.fromNamespaceAndPath("fluid-preview-probe","brine");
    private static final ResourceKey<Block> BLOCK_KEY=ResourceKey.create(Registries.BLOCK,ID);
    private static final ResourceKey<Item> BUCKET_KEY=ResourceKey.create(Registries.ITEM,
        Identifier.fromNamespaceAndPath("fluid-preview-probe","brine_bucket"));
    static FlowingFluid fluid;
    static LiquidBlock block;
    static BucketItem bucket;
    @Override public void onInitialize(){
        fluid=Registry.register(BuiltInRegistries.FLUID,ID,new Brine(Fluid.Properties.of().bucketItem(BUCKET_KEY).explosionResistance(100f)));
        block=Registry.register(BuiltInRegistries.BLOCK,BLOCK_KEY,new BrineBlock(fluid,
            BlockBehaviour.Properties.of().setId(BLOCK_KEY).noCollision().noOcclusion().liquid().replaceable()
                .strength(100f).noLootTable()));
        bucket=Registry.register(BuiltInRegistries.ITEM,BUCKET_KEY,new BucketItem(fluid,
            new Item.Properties().setId(BUCKET_KEY).stacksTo(1)));
    }
    private static final class BrineBlock extends LiquidBlock {
        BrineBlock(FlowingFluid f,BlockBehaviour.Properties properties){super(f,properties);}
    }
    private static final class Brine extends FlowingFluid {
        Brine(Fluid.Properties p){super(p);}
        @Override protected boolean canConvertToSource(ServerLevel level){return false;}
        @Override protected int getSlopeFindDistance(LevelReader level){return 2;}
        @Override protected int getDropOff(LevelReader level){return 2;}
        @Override public int getTickDelay(LevelReader level){return 7;}
        @Override protected boolean canBeReplacedWith(FluidState mine,BlockGetter level,BlockPos p,FluidState other,Direction direction){return false;}
        @Override protected BlockState createLegacyBlock(FluidState state){
            return block.defaultBlockState().setValue(LiquidBlock.LEVEL,getLegacyLevel(state));
        }
    }
}
