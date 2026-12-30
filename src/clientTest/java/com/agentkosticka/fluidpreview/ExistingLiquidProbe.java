package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Forecast the future of real, unsettled liquid, then add a hypothetical pour only after it settles. */
final class ExistingLiquidProbe {
    private record Before(Cell cell,Block block){}
    private record Scene(String name, BlockPos origin,int height,List<Pour> hypothetical){}
    private record Fixture(Scene scene,Map<Pos,Before> original,Result result){}
    private final List<Fixture> forecasts=new ArrayList<>();
    private boolean running;
    private volatile String report;
    private volatile Throwable failure;
    private int stage,round,compared;
    private long start;
    private static LiquidProfile profile(ServerLevel w,boolean lava,boolean renew){
        return LiquidRegistry.profile(lava?Fluids.LAVA:Fluids.WATER,w,renew,false);
    }
    private static Pour pour(ServerLevel w,BlockPos p,boolean lava,boolean renew){return new Pour(Terrain.pos(p),profile(w,lava,renew));}
    private static Map<Pos,Before> snapshot(ServerLevel w,Scene s,boolean renew){
        var data=new HashMap<Pos,Before>();
        for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++)for(int y=-1;y<=s.height+1;y++){
            var p=s.origin.offset(x,y,z);var state=w.getBlockState(p);
            data.put(Terrain.pos(p),new Before(Terrain.classify(w,p,state,renew,false),state.getBlock()));
        }
        return data;
    }
    private static Reaction solid(Block block){
        if(block==Blocks.OBSIDIAN)return Reaction.OBSIDIAN;
        if(block==Blocks.COBBLESTONE)return Reaction.COBBLESTONE;
        if(block==Blocks.STONE)return Reaction.STONE;
        if(block==Blocks.BASALT)return Reaction.BASALT;
        if(block==Blocks.BRITTLE_ICE)return Reaction.BRITTLE_ICE;
        return null;
    }
    private static void place(ServerPlayer sp,ServerLevel w,Pour pour){
        var p=Terrain.block(pour.pos());var bucket=(BucketItem)(pour.liquid().id().equals(LiquidProfile.LAVA_OVERWORLD.id())?Items.LAVA_BUCKET:Items.WATER_BUCKET);
        if(!bucket.emptyContents(sp,w,p,new BlockHitResult(Vec3.atBottomCenterOf(p),Direction.UP,p.below(),false)))
            throw new AssertionError("Native bucket refused "+p);
    }
    boolean tick(Minecraft mc){
        if(failure!=null)throw new AssertionError("Existing-liquid fixture failed",failure);
        if(round==2)return true;
        if(running){
            if(report!=null){
                System.out.println("FLUID EXISTING "+report);report=null;running=false;start=mc.level.getGameTime();
                if(++stage==3){stage=0;round++;}
            }
            return false;
        }
        if(stage!=0&&mc.level.getGameTime()-start<450)return false;
        running=true;
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        server.execute(()->{
            try{
                var sp=server.getPlayerList().getPlayer(id);var w=sp.level();boolean renew=round==0;
                if(stage==0){
                    forecasts.clear();
                    w.getGameRules().set(GameRules.RANDOM_TICK_SPEED,0,server);
                    w.getGameRules().set(GameRules.WATER_SOURCE_CONVERSION,renew,server);
                    w.getGameRules().set(GameRules.LAVA_SOURCE_CONVERSION,false,server);
                    var base=new BlockPos(sp.blockPosition().getX(),125+round*85,sp.blockPosition().getZ());
                    for(int i=0;i<6;i++){
                        Scene s=room(sp,w,base.offset((i%3-1)*17,(i/3)*36,0),i,renew);
                        var original=snapshot(w,s,renew);
                        var seeds=original.entrySet().stream().filter(e->e.getValue().cell.water()>0)
                            .map(Map.Entry::getKey).sorted(java.util.Comparator.comparingInt(Pos::y).reversed().thenComparingInt(Pos::x).thenComparingInt(Pos::z)).toList();
                        if(seeds.isEmpty())throw new AssertionError("No actual liquid "+s.name);
                        var anchors=new ArrayList<>(seeds);
                        s.hypothetical.forEach(p->anchors.add(p.pos()));
                        View view=p->{Before b=original.get(p);return b==null?Cell.of(Type.UNKNOWN):b.cell;};
                        WaterSpread job=WaterSpread.settled(view,s.hypothetical,seeds,anchors,16,56,renew);
                        Result r=job.advance(Long.MAX_VALUE);
                        if(r==null||r.limited()||r.baselinePartial())
                            throw new AssertionError("Known bounded fixture unexpectedly partial "+s.name+" "+r);
                        if(!r.placed().containsAll(s.hypothetical.stream().map(Pour::pos).toList()))
                            throw new AssertionError("Hypothetical source blocked "+s.name+" "+r.blockedSources());
                        if(s.name.equals("fresh waterfall")){
                            Pos hidden=Terrain.pos(s.origin.above(16));
                            Result masked=WaterSpread.settled(p->p.equals(hidden)?Cell.of(Type.UNKNOWN):view.read(p),List.of(),seeds,anchors,16,56,renew).advance(Long.MAX_VALUE);
                            if(!masked.baselinePartial()||masked.baselineSurface().containsKey(hidden))
                                throw new AssertionError("Forecast guessed hidden terrain "+hidden);
                        }
                        var unchanged=snapshot(w,s,renew);
                        for(var e:original.entrySet()){
                            Before b=unchanged.get(e.getKey());
                            if(e.getValue().block!=b.block||e.getValue().cell.water()!=b.cell.water())
                                throw new AssertionError("Prediction changed the real world "+s.name+" "+e.getKey());
                        }
                        if(s.name.equals("fresh waterfall")&&(!r.baselineSurface().containsKey(Terrain.pos(s.origin))||!r.baselineSurface().containsKey(Terrain.pos(s.origin.east(4)))))
                            throw new AssertionError("Unsettled tall waterfall failed to reach floor");
                        if(s.name.equals("settled real reaction support")&&r.baselineReactions().get(Terrain.pos(s.origin))!=Reaction.OBSIDIAN)
                            throw new AssertionError("Real reaction support was not settled before the hypothetical pour");
                        if(s.name.equals("unsupported falling flow")&&r.baselineSurface().containsKey(Terrain.pos(s.origin.above(3))))
                            throw new AssertionError("Unsupported falling flow persisted");
                        forecasts.add(new Fixture(s,original,r));
                    }
                    report="captured unsettled real liquids and computed settle-first forecasts (renewal="+renew+")";
                }else if(stage==1){
                    for(Fixture f:forecasts){
                        compare(w,f,true,renew);
                        for(Pour pour:f.scene.hypothetical)place(sp,w,pour);
                    }
                    report="native real liquids settled exactly as forecast; placed hypothetical sources with actual buckets (renewal="+renew+")";
                }else{
                    for(Fixture f:forecasts)compare(w,f,false,renew);
                    report="native combined settled liquids equal the forecast (renewal="+renew+"), cumulative "+compared+" states";
                }
            }catch(Throwable ex){failure=ex;}
        });return false;
    }
    private void compare(ServerLevel w,Fixture f,boolean baseline,boolean renew){
        var after=snapshot(w,f.scene,renew);var r=f.result;
        var surface=baseline?r.baselineSurface():r.surface();
        var liquids=baseline?r.baselineLiquids():r.liquids();
        var reactions=baseline?r.baselineReactions():r.reactions();
        var errors=new ArrayList<String>();int differences=0;
        for(var e:after.entrySet()){
            Pos p=e.getKey();Before actual=e.getValue();Before prior=f.original.get(p);
            int code=surface.getOrDefault(p,0);
            String family=code==0?"":liquids.get(p).id();
            int actualCode=actual.cell.water();String actualFamily=actualCode==0?"":actual.cell.liquid().id();
            Reaction actualReaction=actual.block!=prior.block?solid(actual.block):null;
            Reaction predicted=reactions.get(p);
            compared++;
            if(code!=actualCode||!family.equals(actualFamily)||predicted!=actualReaction){
                differences++;
                if(errors.size()<16)errors.add(p+" forecast "+family+":"+code+"/"+predicted+" actual "+actualFamily+":"+actualCode+"/"+actualReaction);
            }
        }
        if(differences!=0)throw new AssertionError(f.scene.name+" "+(baseline?"baseline":"combined")+" "+differences+" mismatches: "+errors);
        System.out.println("FLUID EXISTING "+f.scene.name+" "+(baseline?"baseline":"combined")+" "+surface.size()+" wet, "+reactions.size()+" solid reactions, zero differences");
    }
    private static Scene room(ServerPlayer sp,ServerLevel w,BlockPos o,int id,boolean renew){
        int height=id==0?32:6;
        for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++)for(int y=-1;y<=height+1;y++){
            var block=y<0||y==height+1||Math.abs(x)==7||Math.abs(z)==7?Blocks.SMOOTH_STONE:Blocks.AIR;
            w.setBlock(o.offset(x,y,z),block.defaultBlockState(),2);
        }
        String name;var hypothetical=new ArrayList<Pour>();
        switch(id){
            case 0->{
                name="fresh waterfall";place(sp,w,pour(w,o.above(32),false,renew));
                hypothetical.add(pour(w,o.east(4).above(),false,renew));
            }
            case 1->{
                name="unsupported falling flow";
                var p=o.above(3);var state=Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL,8);
                w.setBlockAndUpdate(p,state);w.scheduleTick(p,state.getFluidState().getType(),5);
                hypothetical.add(pour(w,o.west(2),false,renew));
            }
            case 2->{
                name="existing source renewal";
                place(sp,w,pour(w,o.west(),false,renew));place(sp,w,pour(w,o.east(),false,renew));
                hypothetical.add(pour(w,o.south(2).above(),false,renew));
            }
            case 3->{
                name="unsettled real lava over water";
                place(sp,w,pour(w,o,false,renew));place(sp,w,pour(w,o.above(3),true,renew));
                hypothetical.add(pour(w,o.east(3),false,renew));
            }
            case 4->{
                name="unsettled mixed channel";
                for(int x=-6;x<=6;x++)for(int z:new int[]{-1,1})for(int y=0;y<=1;y++)
                    w.setBlock(o.offset(x,y,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                place(sp,w,pour(w,o.west(4),true,renew));place(sp,w,pour(w,o.east(4),false,renew));
                // A position in its own dry lane at the side of the channel.
                hypothetical.add(pour(w,o.south(3),false,renew));
            }
            default->{
                name="settled real reaction support";
                place(sp,w,pour(w,o,true,renew));place(sp,w,pour(w,o.above(3),false,renew));
                hypothetical.add(new Pour(Terrain.pos(o.east()),profile(w,false,renew),Terrain.pos(o)));
            }
        }
        return new Scene(name,o,height,List.copyOf(hypothetical));
    }
}
