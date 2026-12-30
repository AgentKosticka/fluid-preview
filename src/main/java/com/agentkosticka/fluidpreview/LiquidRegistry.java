package com.agentkosticka.fluidpreview;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.entity.LivingEntity;

/**
 * Read the vanilla fluid family, and describe recognizably standard modded
 * FlowingFluid implementations without running their placement or tick logic.
 * Unsupported implementations remain unknown terrain, never empty space.
 */
final class LiquidRegistry {
    private LiquidRegistry() {}
    private static final Map<Fluid,Optional<LiquidProfile>> GENERIC=new IdentityHashMap<>();
    private static final Map<Fluid,List<Block>> STANDARD_BLOCKS=new IdentityHashMap<>();
    private static final Set<String> BLOCK_HOOKS=Set.of("getFluidState","onPlace","neighborChanged","updateShape","tick","randomTick");
    private static final Set<String> ALGORITHM_HOOKS=Set.of(
        "createFluidStateDefinition","makeDefaultState","getFlow","isSolidFace","spread",
        "getNewLiquid","getFlowing","getSource","isSource","isFalling","spreadTo","beforeDestroyingBlock",
        "getSlopeDistance","getSpread","getSpreadDelay","tick","randomTick","getAmount","getHeight",
        "getOwnHeight","getShape","isEmpty"
    );

    static LiquidProfile profile(Fluid fluid,BlockGetter level,boolean renewable){
        return profile(fluid,level,renewable,false);
    }
    static LiquidProfile profile(Fluid fluid,BlockGetter level,boolean renewable,boolean renewableLava){
        if(fluid==null||fluid==Fluids.EMPTY)return null;
        if(fluid==Fluids.WATER)return LiquidProfile.WATER.withRenewal(renewable);
        if(fluid==Fluids.LAVA){
            boolean fast=level instanceof Level l &&
                l.environmentAttributes().getDimensionValue(EnvironmentAttributes.FAST_LAVA);
            boolean renewal=level instanceof ServerLevel server?
                server.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.LAVA_SOURCE_CONVERSION):renewableLava;
            return (fast?LiquidProfile.LAVA_NETHER:LiquidProfile.LAVA_OVERWORLD).withRenewal(renewal);
        }
        // A datapack can assign a special vanilla interaction tag at runtime.
        // Such custom families need an explicit reaction adapter instead of
        // being mistaken for pure water or lava.
        if(fluid.defaultFluidState().is(FluidTags.WATER)||fluid.defaultFluidState().is(FluidTags.LAVA))return null;
        LiquidProfile generic=GENERIC.computeIfAbsent(fluid,f->Optional.ofNullable(generic(f))).orElse(null);
        if(generic==null)return null;
        // 26.4.1's actual FlowingFluid tests WASHED_AWAY_BY_FLUIDS even for
        // occupied fluid blocks during slope lookahead. Mods omitting that tag
        // have different behavior. Do not invent a standard prediction for them.
        var blocks=STANDARD_BLOCKS.computeIfAbsent(fluid,LiquidRegistry::standardBlocks);
        if(blocks.isEmpty()||blocks.stream().anyMatch(b->!b.defaultBlockState().is(BlockTags.WASHED_AWAY_BY_FLUIDS)))return null;
        return generic;
    }

    private static LiquidProfile generic(Fluid fluid){
        if(!(fluid instanceof FlowingFluid))return null;
        try {
            var id=BuiltInRegistries.FLUID.getKey(fluid);
            if(id==null||id.getNamespace().equals("minecraft"))return null;
            // Most standard fluids subclass FlowingFluid only to supply a few
            // constants and their legacy block. Overridden spreading, tick,
            // level or flow algorithms cannot use this generic approximation.
            Class<?> type=fluid.getClass();
            for(Class<?> c=type;c!=FlowingFluid.class;c=c.getSuperclass()){
                if(c==null)return null;
                for(Method m:c.getDeclaredMethods())
                    if(ALGORITHM_HOOKS.contains(m.getName()))return null;
            }
            Integer loss=constant(type,"getDropOff",int.class,LevelReader.class);
            Integer slope=constant(type,"getSlopeFindDistance",int.class,LevelReader.class);
            Integer delay=constant(type,"getTickDelay",int.class,LevelReader.class);
            Integer renew=constant(type,"canConvertToSource",boolean.class,ServerLevel.class);
            if(loss==null||slope==null||delay==null||renew==null||(renew!=0&&renew!=1))return null;
            // No world, fluid tick or arbitrary mod callback is invoked. The
            // class data records these methods as constants. Interactions with
            // other families and custom blocks remain approximate/unknown.
            return new LiquidProfile(id.toString(),identityColor(id.toString()),loss,slope,delay,renew!=0,false,true);
        }catch(RuntimeException|LinkageError ex){return null;}
    }

    private static List<Block> standardBlocks(Fluid fluid){
        try {
            var field=LiquidBlock.class.getDeclaredField("fluid");
            if(!field.trySetAccessible())return List.of();
            var found=new ArrayList<Block>();
            for(Block block:BuiltInRegistries.BLOCK){
                if(!(block instanceof LiquidBlock)||field.get(block)!=fluid)continue;
                for(Class<?> c=block.getClass();c!=LiquidBlock.class;c=c.getSuperclass()){
                    if(c==null)return List.of();
                    for(Method m:c.getDeclaredMethods())if(BLOCK_HOOKS.contains(m.getName()))return List.of();
                }
                found.add(block);
            }
            return List.copyOf(found);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return List.of();}
    }

    /** Inspect, rather than invoke, a tiny constant-return method body. */
    static Integer constant(Class<?> type,String name,Class<?> result,Class<?> argument){
        try {
            Method method=null;
            for(Class<?> c=type;c!=null;c=c.getSuperclass()){
                try{method=c.getDeclaredMethod(name,argument);break;}
                catch(NoSuchMethodException ignored){}
            }
            if(method==null||method.getReturnType()!=result)return null;
            Class<?> owner=method.getDeclaringClass();
            String path="/"+owner.getName().replace('.','/')+".class";
            String descriptor=MethodType.methodType(result,argument).descriptorString();
            try(var in=owner.getResourceAsStream(path)){
                if(in==null)return null;
                var model=ClassFile.of().parse(in.readAllBytes());
                for(var entry:model.methods()){
                    if(!entry.methodName().equalsString(name)||!entry.methodType().equalsString(descriptor))continue;
                    var code=entry.code().orElse(null);
                    if(code==null||!code.exceptionHandlers().isEmpty())return null;
                    var instructions=code.elementStream().filter(Instruction.class::isInstance)
                        .map(Instruction.class::cast).toList();
                    if(instructions.size()==2&&instructions.get(0) instanceof ConstantInstruction constant&&
                        constant.constantValue() instanceof Integer i&&instructions.get(1).opcode()==Opcode.IRETURN)
                        return i;
                    return null;
                }
            }
        }catch(java.io.IOException|RuntimeException|LinkageError ignored){}
        return null;
    }

    static int identityColor(String id) {
        // The fluid renderer may execute mod callbacks or depend on biome
        // tinting. A distinct stable preview tint is safer than invoking it.
        float hue=(Math.floorMod(id.hashCode(),360))/360f;
        return java.awt.Color.HSBtoRGB(hue,.62f,.9f)&0xffffff;
    }

    static Fluid fluid(ItemStack stack){
        if(stack.isEmpty()||!(stack.getItem() instanceof BucketItem bucket))return null;
        try {
            if(bucket.getClass()!=BucketItem.class&&bucket.getClass().getMethod("getContent").getDeclaringClass()!=BucketItem.class)return null;
            Fluid f=bucket.getContent();
            return f==Fluids.EMPTY?null:f;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){return null;}
    }

    static boolean standardBucket(ItemStack stack) {
        if(!(stack.getItem() instanceof BucketItem))return false;
        // Subclasses that change only names or inventory appearance are fine;
        // those changing actual placement or releasing an entity aren't plain buckets.
        Class<?> c=stack.getItem().getClass();
        if(c==BucketItem.class)return true;
        try {
            return c.getMethod("use",Level.class,net.minecraft.world.entity.player.Player.class,net.minecraft.world.InteractionHand.class).getDeclaringClass()==BucketItem.class
                &&c.getMethod("emptyContents",LivingEntity.class,Level.class,BlockPos.class,net.minecraft.world.phys.BlockHitResult.class).getDeclaringClass()==BucketItem.class
                &&c.getMethod("getContent").getDeclaringClass()==BucketItem.class
                &&c.getMethod("getFluidContext").getDeclaringClass()==BucketItem.class
                &&c.getMethod("checkExtraContent",LivingEntity.class,Level.class,ItemStack.class,BlockPos.class).getDeclaringClass()==BucketItem.class;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return false;}
    }

    private static boolean vanillaBlock(BlockState state){
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id!=null&&id.getNamespace().equals("minecraft")&&
            state.getBlock().getClass().getName().startsWith("net.minecraft.");
    }

    /** For non-vanilla blocks read only the geometry Minecraft already cached.
     * Dynamic custom collision callbacks aren't called with a live world. */
    static net.minecraft.world.phys.shapes.VoxelShape collision(BlockState state,BlockGetter level,BlockPos pos,
                      net.minecraft.world.phys.shapes.CollisionContext context){
        if(vanillaBlock(state))
            return context==null?state.getCollisionShape(level,pos):state.getCollisionShape(level,pos,context);
        try{
            var cache=ShapeCache.CACHE;
            if(cache!=null){
                Object cached=cache.get(state);
                if(cached!=null){
                    var field=ShapeCache.COLLISION;
                    Object shape=field==null?null:field.get(cached);
                    if(shape instanceof net.minecraft.world.phys.shapes.VoxelShape voxel)return voxel;
                }
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
        return null;
    }
    private static final class ShapeCache {
        static final java.lang.reflect.Field CACHE=field(net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase.class,"cache");
        static final java.lang.reflect.Field COLLISION=CACHE==null?null:field(CACHE.getType(),"collisionShape");
        private static java.lang.reflect.Field field(Class<?> owner,String name){
            try{
                var f=owner.getDeclaredField(name);return f.trySetAccessible()?f:null;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){return null;}
        }
    }

    static boolean canContain(BlockGetter level,BlockPos p,BlockState state,Fluid fluid){
        if(!(state.getBlock() instanceof LiquidBlockContainer c)||fluid!=Fluids.WATER)
            return false;
        // SimpleWaterloggedBlock's inherited implementation only checks whether
        // the input is a vanilla water source. Its custom overrides aren't called.
        if(!vanillaBlock(state)){
            try{
                Method method=state.getBlock().getClass().getMethod("canPlaceLiquid",
                    LivingEntity.class,BlockGetter.class,BlockPos.class,BlockState.class,FluidState.class);
                if(method.getDeclaringClass()!=SimpleWaterloggedBlock.class)return false;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return false;}
        }
        return c.canPlaceLiquid(null,level,p,state,Fluids.WATER.getSource());
    }

    static boolean knownContainer(BlockState state){
        if(!(state.getBlock() instanceof LiquidBlockContainer))return false;
        if(vanillaBlock(state))return true;
        try{
            Method method=state.getBlock().getClass().getMethod("canPlaceLiquid",
                LivingEntity.class,BlockGetter.class,BlockPos.class,BlockState.class,FluidState.class);
            return method.getDeclaringClass()==SimpleWaterloggedBlock.class;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return false;}
    }

    static boolean canReplaceWithFluid(BlockState state,Fluid fluid){
        if(state.isAir())return true;
        // The inherited vanilla LiquidBlock's replacement query is a pure state
        // query. Other custom replacement callbacks are not evaluated.
        if(vanillaBlock(state))return state.canBeReplaced(fluid);
        try{
            for(Class<?> c=state.getBlock().getClass();c!=null;c=c.getSuperclass()){
                try{
                    Method method=c.getDeclaredMethod("canBeReplaced",BlockState.class,Fluid.class);
                    if(method.getDeclaringClass()!=net.minecraft.world.level.block.state.BlockBehaviour.class)return false;
                    return state.canBeReplaced()||!state.isSolid();
                }catch(NoSuchMethodException ignored){}
            }
        }catch(RuntimeException|LinkageError ignored){}
        return false;
    }
}
