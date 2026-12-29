package com.agentkosticka.fluidpreview;

import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

final class Terrain implements WaterSpread.View {
    private final ClientLevel world;
    private final LocalPlayer player;
    private final Vec3 eye;
    private final Set<WaterSpread.Pos> barriers;
    Terrain(ClientLevel world, LocalPlayer player, Set<WaterSpread.Pos> barriers) {
        this.world=world; this.player=player; this.eye=player.getEyePosition(); this.barriers=barriers;
    }
    static WaterSpread.Pos pos(BlockPos p) { return new WaterSpread.Pos(p.getX(),p.getY(),p.getZ()); }
    static BlockPos block(WaterSpread.Pos p) { return new BlockPos(p.x(),p.y(),p.z()); }

    @Override public WaterSpread.Cell read(WaterSpread.Pos k) {
        BlockPos p=block(k);
        if (!world.isInsideBuildHeight(p) || !world.hasChunkAt(p) || !world.getWorldBorder().isWithinBounds(p))
            return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
        if (!surveyed(p)) return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
        if (barriers.contains(k)) return WaterSpread.Cell.of(WaterSpread.Type.WALL);
        return classify(world,p,world.getBlockState(p));
    }

    private boolean surveyed(BlockPos p) {
        // At grazing angles a ray to the middle of a solid floor block enters a
        // neighbour first, even though its whole top face is in plain view.
        Vec3 c=Vec3.atCenterOf(p);
        if (eye.y>p.getY()+1 && clear(p,c.add(0,.499,0))) return true;
        if (eye.y<p.getY() && clear(p,c.add(0,-.499,0))) return true;
        if (clear(p,c)) return true;
        boolean x=Math.abs(eye.x-c.x)>=Math.abs(eye.z-c.z);
        return (x ? Math.abs(eye.x-c.x) : Math.abs(eye.z-c.z))>.5
                && clear(p,c.add(x?Math.copySign(.499,eye.x-c.x):0,0,x?0:Math.copySign(.499,eye.z-c.z)));
    }

    private boolean clear(BlockPos p,Vec3 target) {
        var hit=world.clip(new ClipContext(eye,target,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        return hit.getType()==HitResult.Type.MISS || hit.getBlockPos().equals(p);
    }

    static WaterSpread.Cell classify(net.minecraft.world.level.BlockGetter level, BlockPos p, BlockState state) {
        if (!state.getFluidState().isEmpty()) return WaterSpread.Cell.of(WaterSpread.Type.EXISTING_FLUID);
        if (state.isAir()) return WaterSpread.Cell.of(WaterSpread.Type.AIR);
        if (state.getBlock() instanceof LiquidBlockContainer c) {
            // In 26.4.1 dry slabs take a source from a bucket, not horizontal flowing water.
            // Non-vanilla containers that accept flowing water require their own state model.
            if (c.canPlaceLiquid(null,level,p,state,Fluids.WATER.getFlowing(7)))
                return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
            if (!c.canPlaceLiquid(null,level,p,state,Fluids.WATER.getSource()))
                return WaterSpread.Cell.of(WaterSpread.Type.WALL);
            return withShape(level,p,state,WaterSpread.Type.CONTAINER);
        }
        if (state.is(BlockTags.WASHED_AWAY_BY_FLUIDS)) return withShape(level,p,state,WaterSpread.Type.WASHABLE);
        return WaterSpread.Cell.of(WaterSpread.Type.WALL);
    }

    private static WaterSpread.Cell withShape(net.minecraft.world.level.BlockGetter level, BlockPos p, BlockState state, WaterSpread.Type type) {
        var shape=state.getCollisionShape(level,p);
        if (shape.isEmpty()) return WaterSpread.Cell.of(type);
        int open=0;
        for(var side:WaterSpread.Step.values()) if (!Shapes.mergedFaceOccludes(shape,Shapes.empty(),Direction.valueOf(side.name())))
            open|=1<<side.ordinal();
        return new WaterSpread.Cell(type,open);
    }
}
