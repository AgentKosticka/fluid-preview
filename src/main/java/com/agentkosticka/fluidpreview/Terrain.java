package com.agentkosticka.fluidpreview;


import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

final class Terrain implements WaterSpread.View {
    private final ClientLevel world;
    private final LocalPlayer player;
    private Vec3 eye;
    private final boolean renewable,renewableLava;
    private final java.util.Map<Long,Boolean> columns=new java.util.HashMap<>();
    private long checkedAt=Long.MIN_VALUE;

    Terrain(ClientLevel world, LocalPlayer player) { this(world,player,true); }
    Terrain(ClientLevel world,LocalPlayer player,boolean renewable){this(world,player,renewable,false);}
    Terrain(ClientLevel world,LocalPlayer player,boolean renewable,boolean renewableLava){
        this.world=world; this.player=player; this.eye=player.getEyePosition();this.renewable=renewable;this.renewableLava=renewableLava;
    }
    static WaterSpread.Pos pos(BlockPos p) { return new WaterSpread.Pos(p.getX(),p.getY(),p.getZ()); }
    static BlockPos block(WaterSpread.Pos p) { return new BlockPos(p.x(),p.y(),p.z()); }

    record Sample(WaterSpread.Cell cell,boolean observed,net.minecraft.world.level.block.Block block){}
    @Override public WaterSpread.Cell read(WaterSpread.Pos k){ return sample(k).cell(); }
    Sample sample(WaterSpread.Pos k){
        eye=player.getEyePosition();
        BlockPos p=block(k);
        if(!world.isInsideBuildHeight(p)||!world.hasChunkAt(p)||!world.getWorldBorder().isWithinBounds(p)||!surveyed(p))
            return new Sample(WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN),false,null);
        var state=world.getBlockState(p);
        return new Sample(classify(world,p,state,renewable,renewableLava),true,state.getBlock());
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
        var context=net.minecraft.world.phys.shapes.CollisionContext.of(player);
        // Keep vanilla's voxel traversal, but do not call dynamic custom shape
        // providers against the live level. An unknown intervening shape
        // obstructs the survey; a cached shape can establish clear line of sight.
        return net.minecraft.world.level.BlockGetter.traverseBlocks(eye,target,p,(dest,at)->{
            if(at.equals(dest))return Boolean.TRUE;
            var state=world.getBlockState(at);
            var shape=LiquidRegistry.collision(state,world,at,context);
            if(shape==null)return Boolean.FALSE;
            return shape.clip(eye,target,at)==null?null:Boolean.FALSE;
        },dest->Boolean.TRUE);
    }

    static WaterSpread.Cell classify(net.minecraft.world.level.BlockGetter level, BlockPos p, BlockState state) {
        return classify(level,p,state,true);
    }

    static WaterSpread.Cell classify(net.minecraft.world.level.BlockGetter level,BlockPos p,BlockState state,boolean renewable){
        return classify(level,p,state,renewable,false);
    }
    static WaterSpread.Cell classify(net.minecraft.world.level.BlockGetter level,BlockPos p,BlockState state,boolean renewable,boolean renewableLava){
        var fluid=state.getFluidState();
        LiquidProfile liquid=fluid.isEmpty()?null:LiquidRegistry.profile(fluid.getType(),level,renewable,renewableLava);
        if(!fluid.isEmpty()&&liquid==null)return WaterSpread.Cell.of(WaterSpread.Type.EXISTING_FLUID);

        int water=fluid.isEmpty()?0:fluid.isSource()?WaterSpread.SOURCE:fluid.isFalling()?WaterSpread.FALL:fluid.getAmount();
        var type=WaterSpread.Type.WALL;
        boolean lavaWashable=false;
        if(state.isAir()||state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock){
            // The native flow algorithm checks this tag even for empty air
            // and occupied liquid blocks. Honor unusual datapack definitions
            // conservatively rather than silently treating them as passable.
            if(!state.is(BlockTags.WASHED_AWAY_BY_FLUIDS))
                return WaterSpread.Cell.of(water==0?WaterSpread.Type.UNKNOWN:WaterSpread.Type.EXISTING_FLUID);
            type=WaterSpread.Type.AIR;
        }
        else if(water!=0){
            if(state.getBlock() instanceof LiquidBlockContainer&&!LiquidRegistry.knownContainer(state))
                return WaterSpread.Cell.of(WaterSpread.Type.EXISTING_FLUID);
            type=WaterSpread.Type.CONTAINER;
        }
        else if(state.getBlock() instanceof LiquidBlockContainer c){
            // Only vanilla waterloggable contracts are modeled. A custom
            // LiquidBlockContainer's placement callback never sees our world.
            if(!LiquidRegistry.knownContainer(state))type=WaterSpread.Type.UNKNOWN;
            else if(LiquidRegistry.canContain(level,p,state,Fluids.WATER))type=WaterSpread.Type.CONTAINER;
        }else if(state.is(BlockTags.WASHED_AWAY_BY_FLUIDS)){
            type=WaterSpread.Type.WASHABLE;
            lavaWashable=true;
        }
        if(state.is(net.minecraft.world.level.block.Blocks.BLUE_ICE))type=WaterSpread.Type.BLUE_ICE;
        if(state.is(net.minecraft.world.level.block.Blocks.SOUL_SOIL))type=WaterSpread.Type.SOUL_SOIL;
        int open=63;
        WaterSpread.PartialShape boundary=null;
        if(type!=WaterSpread.Type.AIR){
            var shape=LiquidRegistry.collision(state,level,p,null);
            if(shape==null)return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
            if(!shape.isEmpty()){
                if(shape!=Shapes.block())boundary=new Boundary(shape);
                open=0;
                for(var side:WaterSpread.Step.values())
                    if(!Shapes.mergedFaceOccludes(shape,Shapes.empty(),Direction.valueOf(side.name())))
                        open|=1<<side.ordinal();
            }
        }
        return new WaterSpread.Cell(type,open,water,state.isSolid(),state.is(BlockTags.BLOCKS_FLUID_FLOW),boundary,
             liquid,state.ignitedByLava(),lavaWashable,state.is(BlockTags.BLOCKS_LAVA_FIRE_SPREAD));
    }
    // Two individually open half-faces can close a passage together.
    private record Boundary(net.minecraft.world.phys.shapes.VoxelShape shape) implements WaterSpread.PartialShape {
        public boolean seals(WaterSpread.Step side,WaterSpread.PartialShape other) {
            return other instanceof Boundary b && Shapes.mergedFaceOccludes(shape,b.shape,Direction.valueOf(side.name()));
        }
    }
}
