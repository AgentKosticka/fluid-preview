package com.agentkosticka.fluidpreview;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Compare the generic adapter to actual registered, native fluid ticks in a closed test basin. */
final class ModLiquidProbe {
    private int stage;
    private volatile long settleUntil=Long.MAX_VALUE;
    private volatile Throwable failure;
    private volatile boolean done;
    private Result prediction;
    private BlockPos origin;

    boolean tick(Minecraft mc){
        if(failure!=null)throw new AssertionError("Modded fluid probe failed",failure);
        if(done)return true;
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0){
            var allowed=LiquidRegistry.profile(net.minecraft.world.level.material.Fluids.LAVA,mc.level,true,true);
            var disabled=LiquidRegistry.profile(net.minecraft.world.level.material.Fluids.LAVA,mc.level,true,false);
            if(allowed==null||!allowed.renews()||disabled==null||disabled.renews())
                throw new AssertionError("Client lava renewal toggle not reflected in profile");
            stage=1;
            s.execute(()->{
                try{
                    var sp=s.getPlayerList().getPlayer(id);var world=sp.level();
                    var rule=net.minecraft.world.level.gamerules.GameRules.LAVA_SOURCE_CONVERSION;
                    boolean oldRule=world.getGameRules().get(rule);
                    try {
                        world.getGameRules().set(rule,true,s);
                        if(!LiquidRegistry.profile(net.minecraft.world.level.material.Fluids.LAVA,world,true,false).renews())
                            throw new AssertionError("Server's actual lava source conversion not read");
                        world.getGameRules().set(rule,false,s);
                        if(LiquidRegistry.profile(net.minecraft.world.level.material.Fluids.LAVA,world,true,true).renews())
                            throw new AssertionError("Server's actual false lava rule not read");
                    }finally{world.getGameRules().set(rule,oldRule,s);}
                    var f=TestLiquidRegistration.fluid;
                    var bucket=TestLiquidRegistration.bucket;
                    var profile=LiquidRegistry.profile(f,world,true);
                    if(!TestLiquidRegistration.block.defaultBlockState().is(net.minecraft.tags.BlockTags.WASHED_AWAY_BY_FLUIDS))
                        throw new AssertionError("Native standard fluid-block tag missing");
                    if(profile==null||profile.color()!=LiquidRegistry.identityColor(profile.id())||!profile.approximate()||profile.dropOff()!=2||profile.slope()!=2||
                        profile.tickDelay()!=7||profile.renews()||profile.hot()||!profile.id().equals(TestLiquidRegistration.ID.toString()))
                        throw new AssertionError("Unexpected registered profile "+profile);
                    var item=new ItemStack(bucket);
                    if(!LiquidRegistry.standardBucket(item)||LiquidRegistry.fluid(item)!=f)
                        throw new AssertionError("Modded ordinary bucket was not discovered");
                    origin=sp.blockPosition().above(11);
                    for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++)for(int y=-1;y<=1;y++){
                        var p=origin.offset(x,y,z);
                        var state=y<0||Math.abs(x)==7||Math.abs(z)==7?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();
                        world.setBlockAndUpdate(p,state);
                    }
                    // Nearest drop and an obstacle exercise actual slope choice.
                    world.setBlockAndUpdate(origin.offset(-5,-1,0),Blocks.AIR.defaultBlockState());
                    world.setBlockAndUpdate(origin.offset(-5,-2,0),Blocks.STONE.defaultBlockState());
                    world.setBlockAndUpdate(origin.offset(3,0,1),Blocks.STONE.defaultBlockState());
                    var first=origin.offset(-4,0,0);var second=origin.offset(3,0,-1);
                    prediction=WaterSpread.predictLiquids(p->{
                        var b=Terrain.block(p);return Terrain.classify(world,b,world.getBlockState(b));
                    },List.of(new Pour(Terrain.pos(first),profile),new Pour(Terrain.pos(second),profile)),12,4,true);
                    if(prediction.limited()||!prediction.approximate()||prediction.placed().size()!=2)
                        throw new AssertionError("Modded forecast not usable");
                    for(var pos:List.of(first,second)){
                        if(!bucket.emptyContents(sp,world,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos.below(),false)))
                            throw new AssertionError("Native modded bucket refused");
                    }
                    settleUntil=world.getGameTime()+180;
                }catch(Throwable ex){failure=ex;}
            });
            return false;
        }
        if(stage==1&&mc.level.getGameTime()>=settleUntil){
            stage=2;
            s.execute(()->{
                try{
                    var world=s.getPlayerList().getPlayer(id).level();var f=TestLiquidRegistration.fluid;
                    int count=0,wet=0;
                    var differences=new java.util.ArrayList<String>();
                    for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++)for(int y=-2;y<=0;y++){
                        var p=origin.offset(x,y,z);var at=Terrain.pos(p);var state=world.getFluidState(p);
                        int nativeCode=state.getType()!=f?0:state.isSource()?SOURCE:state.isFalling()?FALL:state.getAmount();
                        int predicted=prediction.surface().getOrDefault(at,0);
                        if(nativeCode!=predicted)
                            differences.add(x+","+y+","+z+" forecast "+predicted+" != native "+nativeCode);
                        if(nativeCode!=0){
                            wet++;
                            var cell=Terrain.classify(world,p,world.getBlockState(p));
                            if(cell.liquid()==null||!cell.liquid().id().equals(TestLiquidRegistration.ID.toString())||cell.water()!=nativeCode)
                                throw new AssertionError("Registered fluid state not classified");
                        }
                        count++;
                    }
                    if(!differences.isEmpty())
                        throw new AssertionError("Registered fluid discrepancies "+differences.size()+"/"+count+": "+differences.stream().limit(32).toList());
                    if(wet<12)throw new AssertionError("Brine did not spread in the native world");
                    System.out.println("FLUID MODDED "+count+" native settled states, "+wet+" flowing/source cells matched for registered brine (drop 2, slope 2, delay 7)");
                    done=true;
                }catch(Throwable ex){failure=ex;}
            });
        }
        return false;
    }
}
