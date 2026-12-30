package com.agentkosticka.fluidpreview;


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
    private final java.util.Map<Long,Boolean> columns=new java.util.HashMap<>();
    private long checkedAt=Long.MIN_VALUE;

    Terrain(ClientLevel world, LocalPlayer player) {
        this.world=world; this.player=player; this.eye=player.getEyePosition();
    }
    static WaterSpread.Pos pos(BlockPos p) { return new WaterSpread.Pos(p.getX(),p.getY(),p.getZ()); }
    static BlockPos block(WaterSpread.Pos p) { return new BlockPos(p.x(),p.y(),p.z()); }

    @Override public WaterSpread.Cell read(WaterSpread.Pos k) {
        BlockPos p=block(k);
        if (!world.isInsideBuildHeight(p) || !world.hasChunkAt(p) || !world.getWorldBorder().isWithinBounds(p))
            return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
        if (!surveyed(p)) return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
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
        long time=world.getGameTime();if(checkedAt!=time){columns.clear();checkedAt=time;}
        if(!Sightline.loaded(eye.x,eye.z,target.x,target.z,(x,z)->columns.computeIfAbsent(
                 ((long)x<<32)^(z&0xffffffffL), k->world.hasChunkAt(x<<4,z<<4))))return false;
        var hit=world.clip(new ClipContext(eye,target,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        return hit.getType()==HitResult.Type.MISS || hit.getBlockPos().equals(p);
    }

    static WaterSpread.Cell classify(net.minecraft.world.level.BlockGetter level, BlockPos p, BlockState state) {
        var fluid=state.getFluidState();
        if (!fluid.isEmpty() && fluid.getType()!=Fluids.WATER)
            return WaterSpread.Cell.of(WaterSpread.Type.EXISTING_FLUID);
        int water=fluid.isEmpty()?0:fluid.isSource()?WaterSpread.SOURCE:fluid.isFalling()?WaterSpread.FALL:fluid.getAmount();
        var type=WaterSpread.Type.WALL;
        if (state.isAir() || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)
            type=WaterSpread.Type.AIR;
        else if (water!=0) type=WaterSpread.Type.CONTAINER;
        else if (state.getBlock() instanceof LiquidBlockContainer c) {
            // Vanilla waterlogs a slab with a source, not a passing horizontal stream.
            if (c.canPlaceLiquid(null,level,p,state,Fluids.WATER.getFlowing(7))) type=WaterSpread.Type.UNKNOWN;
            else if (c.canPlaceLiquid(null,level,p,state,Fluids.WATER.getSource())) type=WaterSpread.Type.CONTAINER;
        } else if (state.is(BlockTags.WASHED_AWAY_BY_FLUIDS)) type=WaterSpread.Type.WASHABLE;
        if(state.is(net.minecraft.world.level.block.Blocks.BLUE_ICE))type=WaterSpread.Type.BLUE_ICE;
        int open=63;
        WaterSpread.PartialShape boundary=null;
        if(type!=WaterSpread.Type.AIR) {
            var shape=state.getCollisionShape(level,p);
            if(!shape.isEmpty()) {
                if(shape!=Shapes.block())boundary=new Boundary(shape);
                open=0;
                for(var side:WaterSpread.Step.values())
                    if (!Shapes.mergedFaceOccludes(shape,Shapes.empty(),Direction.valueOf(side.name())))
                        open|=1<<side.ordinal();
            }
        }
        return new WaterSpread.Cell(type,open,water,state.isSolid(),state.is(BlockTags.BLOCKS_FLUID_FLOW),boundary);
    }
    // Two individually open half-faces can close a passage together.
    private record Boundary(net.minecraft.world.phys.shapes.VoxelShape shape) implements WaterSpread.PartialShape {
        public boolean seals(WaterSpread.Step side,WaterSpread.PartialShape other) {
            return other instanceof Boundary b && Shapes.mergedFaceOccludes(shape,b.shape,Direction.valueOf(side.name()));
        }
    }
}
