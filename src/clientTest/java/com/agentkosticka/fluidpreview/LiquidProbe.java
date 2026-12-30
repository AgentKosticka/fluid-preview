package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Compare our untouched forecast with native bucket placement and native settled liquid ticks. */
final class LiquidProbe {
    private record Before(int code,String id,Block block){}
    private record Scene(String name,ServerLevel world,BlockPos origin,int r,int minY,int maxY,List<Pour> pours){}
    private record Forecast(Scene scene,Map<Pos,Before> before,Result result){}
    private final List<Scene> scenes=new ArrayList<>();
    private final List<Forecast> expected=new ArrayList<>();
    private Scene hill;
    private boolean running;
    private volatile String report;private volatile Throwable failure;
    private int stage;private long start;
    private static LiquidProfile profile(ServerLevel w,boolean lava){return LiquidRegistry.profile(lava?Fluids.LAVA:Fluids.WATER,w,true);}
    private static Pour pour(ServerLevel w,BlockPos p,boolean lava){return new Pour(Terrain.pos(p),profile(w,lava));}
    private static boolean lava(LiquidProfile p){return p.id().equals(LiquidProfile.LAVA_OVERWORLD.id());}
    private static Before before(ServerLevel w,BlockPos p){
        var f=w.getFluidState(p);var profile=f.isEmpty()?null:LiquidRegistry.profile(f.getType(),w,true);
        return new Before(profile==null?0:f.isSource()?SOURCE:f.isFalling()?FALL:f.getAmount(),profile==null?"":profile.id(),w.getBlockState(p).getBlock());
    }
    private static Map<Pos,Before> snapshot(Scene scene){
        Map<Pos,Before> data=new HashMap<>();
        for(int x=-scene.r;x<=scene.r;x++)for(int z=-scene.r;z<=scene.r;z++)for(int y=scene.minY;y<=scene.maxY;y++){
            var p=scene.origin.offset(x,y,z);data.put(Terrain.pos(p),before(scene.world,p));
        }
        return data;
    }
    private static Reaction solid(Block block){
        if(block==Blocks.OBSIDIAN)return Reaction.OBSIDIAN;if(block==Blocks.COBBLESTONE)return Reaction.COBBLESTONE;
        if(block==Blocks.STONE)return Reaction.STONE;if(block==Blocks.BASALT)return Reaction.BASALT;
        if(block==Blocks.BRITTLE_ICE)return Reaction.BRITTLE_ICE;return null;
    }
    boolean tick(Minecraft mc){
        if(failure!=null)throw new AssertionError("Native liquid fixture failed",failure);
        if(stage==3)return true;
        if(running){if(report!=null){System.out.println("FLUID LIQUID "+report);report=null;running=false;stage++;start=mc.level.getGameTime();}return false;}
        if(stage==1&&mc.level.getGameTime()-start<480||stage==2&&mc.level.getGameTime()-start<450)return false;
        running=true;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        server.execute(()->{
            try{
                var sp=server.getPlayerList().getPlayer(id);var w=sp.level();var nether=server.getLevel(Level.NETHER);
                if(stage==0){
                    w.getGameRules().set(GameRules.RANDOM_TICK_SPEED,0,server);
                    w.getGameRules().set(GameRules.WATER_SOURCE_CONVERSION,true,server);
                    w.getGameRules().set(GameRules.LAVA_SOURCE_CONVERSION,false,server);
                    var base=new BlockPos(sp.blockPosition().getX(),125,sp.blockPosition().getZ());
                    for(int i=0;i<10;i++)scenes.add(room(w,base.offset((i%5-2)*16,(i/5)*17,0),i));
                    if(nether==null)throw new AssertionError("Missing native Nether");
                    nether.getGameRules().set(GameRules.RANDOM_TICK_SPEED,0,server);nether.getGameRules().set(GameRules.LAVA_SOURCE_CONVERSION,false,server);
                    for(int cx=-1;cx<=1;cx++)for(int cz=-1;cz<=1;cz++)nether.setChunkForced(cx,cz,true);
                    scenes.add(room(nether,new BlockPos(7,111,7),0));
                    BlockPos bottom=base.offset(0,0,20);
                    for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++){
                        w.setBlock(bottom.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                        for(int y=0;y<=60;y++)w.setBlock(bottom.offset(x,y,z),Blocks.AIR.defaultBlockState(),2);
                    }
                    scenes.add(new Scene("60-block waterfall",w,bottom,8,0,60,List.of(pour(w,bottom.above(60),false))));
                    // Forecast both buckets on dry ground, then let native lava settle before adding water.
                    var ledge=base.offset(0,0,-28);
                    for(int x=-16;x<=16;x++)for(int z=-16;z<=16;z++)
                        for(int y=-4;y<(x<0?3:x<3?0:-3);y++)
                            w.setBlock(ledge.offset(x,y,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                    var lava=ledge.east();
                    var water=ledge.west().above(3);
                    hill=new Scene("lava before water",w,ledge,15,-3,3,List.of(pour(w,lava,true),pour(w,water,false)));
                    View terrain=p->Terrain.classify(w,Terrain.block(p),w.getBlockState(Terrain.block(p)));
                    var dry=WaterSpread.settled(terrain,List.of(),List.of(),List.of(Terrain.pos(ledge)),32,12,true);
                    dry.advance(Long.MAX_VALUE);
                    var prediction=WaterSpread.fromBaseline(terrain,dry.baseline(),hill.pours,List.of(),32,12,true).advance(Long.MAX_VALUE);
                    if(prediction.reactions().size()!=20)throw new AssertionError("Unexpected hill forecast "+prediction.reactions());
                    expected.add(new Forecast(hill,snapshot(hill),prediction));
                    if(!((BucketItem)Items.LAVA_BUCKET).emptyContents(sp,w,lava,new BlockHitResult(Vec3.atBottomCenterOf(lava),Direction.UP,lava.below(),false)))
                        throw new AssertionError("Hill lava placement failed");
                    report="initialized "+scenes.size()+" rooms in Overworld and Nether";
                }else if(stage==1){
                    var water=Terrain.block(hill.pours.getLast().pos());
                    if(!((BucketItem)Items.WATER_BUCKET).emptyContents(sp,w,water,new BlockHitResult(Vec3.atBottomCenterOf(water),Direction.UP,water.below(),false)))
                        throw new AssertionError("Hill water placement failed");
                    for(var scene:scenes){
                        var actual=snapshot(scene);
                        var r=predictLiquids(p->{
                            BlockPos b=Terrain.block(p);return Terrain.classify(scene.world,b,scene.world.getBlockState(b));
                        },scene.pours,16,72,true);
                        if(r.limited())throw new AssertionError("Fixture reached work limit "+scene.name);
                        if(!r.placed().containsAll(scene.pours.stream().map(Pour::pos).toList()))
                            throw new AssertionError("Blocked test pour "+scene.name+" "+r.blockedSources()+" "+r.unknownSources());
                        if(scene.name.equals("lava and flammable blocks")){
                            Pos oak=Terrain.pos(scene.origin.east());Pos stone=Terrain.pos(scene.origin.west());
                            if(!r.fireRisks().contains(oak)||r.fireRisks().contains(stone))throw new AssertionError("Incorrect real-block fire hazard tags "+r.fireRisks());
                        }
                        expected.add(new Forecast(scene,actual,r));
                        for(var pour:scene.pours){
                            var p=Terrain.block(pour.pos());var bucket=(BucketItem)(lava(pour.liquid())?Items.LAVA_BUCKET:Items.WATER_BUCKET);
                            if(!bucket.emptyContents(sp,scene.world,p,new BlockHitResult(Vec3.atBottomCenterOf(p),Direction.UP,p.below(),false)))
                                throw new AssertionError("Native bucket refused "+scene.name+" at "+p);
                        }
                    }
                    report="forecast then placed actual buckets";
                }else{
                    int compared=0,headings=0,solids=0;var errors=new ArrayList<String>();
                    for(var fixture:expected){
                        var scene=fixture.scene;var r=fixture.result;var actual=snapshot(scene);
                        int beforeErrors=errors.size();
                        for(var e:actual.entrySet()){
                            Pos p=e.getKey();var after=e.getValue();var prior=fixture.before.get(p);
                            var wet=r.wet().get(p);var reaction=r.reactions().get(p);
                            int code=reaction!=null||r.drained().containsKey(p)?0:wet!=null?wet.code():prior.code;
                            String family=code==0?"":wet==null?prior.id:wet.liquid().id();
                            Reaction realReaction=after.block!=prior.block?solid(after.block):null;
                            compared++;
                            if(reaction!=realReaction){if(errors.size()<70)errors.add(scene.name+" "+relative(scene,p)+" reaction "+reaction+" != "+realReaction);}
                            if(reaction!=null)solids++;
                            if(code!=after.code||!family.equals(after.id)){
                                if(errors.size()<70)errors.add(scene.name+" "+relative(scene,p)+" liquid "+family+":"+code+" != "+after.id+":"+after.code);
                                continue;
                            }
                            var current=r.currents().get(p);
                            if(code==0||current==null||!current.known())continue;
                            var b=Terrain.block(p);var flow=scene.world.getFluidState(b).getFlow(scene.world,b);
                            double n=Math.hypot(flow.x,flow.z),m=Math.hypot(current.x(),current.z());headings++;
                            if(((n<.00001)!=(m<.00001))||(n>.00001&&m>.00001&&(flow.x*current.x()+flow.z*current.z())/(n*m)<.9999))
                                if(errors.size()<70)errors.add(scene.name+" "+relative(scene,p)+" heading "+current+" != "+flow);
                        }
                        if(scene.name.equals("60-block waterfall")&&(!r.surface().containsKey(Terrain.pos(scene.origin))||!r.surface().containsKey(Terrain.pos(scene.origin.east(4)))))
                            errors.add("Forecast stopped before native floor spread");
                        if(errors.size()>beforeErrors)System.out.println("FLUID LIQUID mismatch "+scene.name+" "+(errors.size()-beforeErrors));
                    }
                    for(int cx=-1;cx<=1;cx++)for(int cz=-1;cz<=1;cz++)nether.setChunkForced(cx,cz,false);
                    if(!errors.isEmpty())throw new AssertionError(errors.toString());
                    report=compared+" actual liquid/block states, "+headings+" headings, "+solids+" solid reactions and verified fire risk; tall fall and Nether passed";
                }
            }catch(Throwable ex){failure=ex;}
        });return false;
    }
    private static String relative(Scene s,Pos p){return (p.x()-s.origin.getX())+","+(p.y()-s.origin.getY())+","+(p.z()-s.origin.getZ());}
    private static Scene room(ServerLevel w,BlockPos o,int id){
        for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++)for(int y=-2;y<=4;y++){
            var block=y<0?Blocks.SMOOTH_STONE:(Math.abs(x)==7||Math.abs(z)==7)?Blocks.DEEPSLATE_TILES:Blocks.AIR;
            w.setBlock(o.offset(x,y,z),block.defaultBlockState(),2);
        }
        var pours=new ArrayList<Pour>();String name;
        switch(id){
            case 0->{name="flat lava "+w.dimension().identifier();pours.add(pour(w,o,true));}
            case 1->{name="lava source beside existing water";w.setBlockAndUpdate(o.east(),Blocks.WATER.defaultBlockState());pours.add(pour(w,o.west(),true));}
            case 2->{name="water meets flowing lava";for(int x=-6;x<=6;x++)for(int z:new int[]{-1,1})w.setBlockAndUpdate(o.offset(x,0,z),Blocks.STONE.defaultBlockState());w.setBlockAndUpdate(o.west(4),Blocks.LAVA.defaultBlockState());pours.add(pour(w,o,false));}
            case 3->{name="lava drops onto water";w.setBlockAndUpdate(o,Blocks.WATER.defaultBlockState());pours.add(pour(w,o.above(2),true));}
            case 4->{name="water drops onto source lava";w.setBlockAndUpdate(o,Blocks.LAVA.defaultBlockState());pours.add(pour(w,o.above(),false));}
            case 5->{name="simultaneous opposite liquids";pours.add(pour(w,o.west(2),false));pours.add(pour(w,o.east(2),true));}
            case 6->{name="basalt";w.setBlockAndUpdate(o.below(),Blocks.SOUL_SOIL.defaultBlockState());w.setBlockAndUpdate(o.east(),Blocks.BLUE_ICE.defaultBlockState());pours.add(pour(w,o,true));}
            case 7->{name="lava and flammable blocks";w.setBlockAndUpdate(o.east(),Blocks.OAK_PLANKS.defaultBlockState());w.setBlockAndUpdate(o.west(),Blocks.STONE.defaultBlockState());pours.add(pour(w,o,true));}
            case 8->{name="lava over waterlogged slab";w.setBlockAndUpdate(o,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM).setValue(SlabBlock.WATERLOGGED,true));pours.add(pour(w,o.above(),true));}
            default->{name="separated water and lava";pours.add(pour(w,o.west(4),false));pours.add(pour(w,o.east(4),true));}
        }
        return new Scene(name,w,o,7,-1,4,List.copyOf(pours));
    }
}
