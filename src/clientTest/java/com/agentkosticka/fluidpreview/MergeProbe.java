package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** The second pour happens after the first water has settled in the real world.
 * Compare the differential forecast with a separate native bucket and native ticks. */
final class MergeProbe {
    private static final String[] NAMES={"two ends of a farm gutter","one-block source gap","crossing streams",
        "side inlet above a drop","existing waterlogged slab","waterlogged feeder below the pour","replacing an existing source",
        "opposed hypothetical inlets","split around a corner","torch on a dry bank","two-height basin","dropping past the inlet",
        "freezing beside blue ice","flow over a blue-ice floor","opposed half-faces","open fork and redstone","two proposed fork inlets","two elevated inlets","waterlogged source below a waterfall"};
    private static final int COUNT=72;
    private static String name(int i){return i<NAMES.length?NAMES[i]:"wet terrain seed "+(i-NAMES.length);}
    private record Scene(BlockPos base,int id,List<Pos> pours,Map<Pos,Integer> before,Set<Pos> fragile,Result prediction) {}
    private final List<Scene> scenes=new ArrayList<>();
    private boolean running;
    private volatile String report;private volatile Throwable failure;
    private int stage;private long start;
    private BlockPos base;private boolean renew;
    private static int fluid(ServerLevel w,BlockPos p) {
        var f=w.getFluidState(p);return f.getType()!=Fluids.WATER?0:f.isSource()?SOURCE:f.isFalling()?FALL:f.getAmount();
    }
    boolean tick(Minecraft mc) {
        if(failure!=null) throw new AssertionError("Native wet-channel fixture failed",failure);
        if(stage==6) return true;
        if(running) { if(report!=null) {
            System.out.println("FLUID MERGE "+report); report=null;running=false;stage++;start=mc.level.getGameTime();
        }return false;}
        if((stage%3==1 || stage%3==2) && mc.level.getGameTime()-start<180) return false;
        running=true;
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        s.execute(()->{
            try {
                var sp=s.getPlayerList().getPlayer(id);var w=sp.level();
                if(stage%3==0) {
                    renew=stage==0;w.getGameRules().set(GameRules.WATER_SOURCE_CONVERSION,renew,s);
                    if(base==null)base=sp.blockPosition().above(7);
                    scenes.clear();
                    for(int i=0;i<COUNT;i++) {
                        var o=base.offset((i%5-2)*15,i/20*10+(stage==0?0:44),(i/5%4-2)*13);
                        scenes.add(make(w,o,i));
                    }
                    report="initialized "+scenes.size()+" rooms; source conversion="+renew;
                } else if(stage%3==1) {
                    for(int i=0;i<scenes.size();i++) {
                        var scene=scenes.get(i);var initial=snapshot(w,scene.base);
                        var expected=predict(n->{var b=Terrain.block(n);return Terrain.classify(w,b,w.getBlockState(b));},
                            scene.pours,16,5,renew);
                        if(expected.limited())throw new AssertionError("Test room exceeds forecast budget: "+name(i));
                        if(!expected.placed().containsAll(scene.pours))throw new AssertionError("Fixture target blocked: "+name(i)+" "+expected.blockedSources());
                        var fragile=new java.util.HashSet<Pos>();
                        for(Pos p:initial.keySet()) {
                            var at=Terrain.block(p);if(Terrain.classify(w,at,w.getBlockState(at)).type()==Type.WASHABLE)fragile.add(p);
                        }
                        scenes.set(i,new Scene(scene.base,i,scene.pours,initial,Set.copyOf(fragile),expected));
                        // All bucket placements happen in the same actual server tick.
                        for(var p:scene.pours) {
                            var target=Terrain.block(p);var hit=new BlockHitResult(Vec3.atBottomCenterOf(target),Direction.UP,target.below(),false);
                            if(!((BucketItem)Items.WATER_BUCKET).emptyContents(sp,w,target,hit))throw new AssertionError("Native bucket refused "+name(i));
                        }
                    }
                    report="snapshot and pour; source conversion="+renew;
                } else {
                    int cells=0,currents=0,editCells=0;var errors=new ArrayList<String>();
                    for(var scene:scenes) {
                        var actual=snapshot(w,scene.base);var forecast=scene.prediction;
                        for(var e:actual.entrySet()) {
                            Pos p=e.getKey();int nativeCode=e.getValue();
                            var wet=forecast.wet().get(p);
                            int pred=forecast.drained().containsKey(p)?0:wet!=null?wet.code():scene.before.getOrDefault(p,0);
                            cells++;if(pred!=scene.before.getOrDefault(p,0))editCells++;
                            if(pred!=nativeCode) {if(errors.size()<32)errors.add(name(scene.id)+" "+rel(scene.base,p)+": level "+pred+" != "+nativeCode);continue;}
                            var flow=forecast.currents().get(p);
                            if(pred==0||flow==null||!flow.known())continue;
                            var b=Terrain.block(p);var nativeFlow=w.getFluidState(b).getFlow(w,b);double n=Math.hypot(nativeFlow.x,nativeFlow.z);
                            double length=Math.hypot(flow.x(),flow.z());currents++;
                            if((n<.00001)!=(length==0) || n>.00001 && length>0 && (flow.x()*nativeFlow.x+flow.z()*nativeFlow.z)/(n*length)<.9999)
                               if(errors.size()<32)errors.add(name(scene.id)+" "+rel(scene.base,p)+": current "+flow+" != "+nativeFlow);
                        }
                        for(Pos ice:forecast.frozen())
                            if(!w.getBlockState(Terrain.block(ice)).is(Blocks.BRITTLE_ICE))errors.add("Predicted brittle ice missing: "+name(scene.id));
                        if(scene.id==12 && (!forecast.frozen().contains(scene.pours.getFirst())
                             || !forecast.washouts().contains(scene.pours.getFirst()) || !w.getBlockState(Terrain.block(scene.pours.getFirst())).is(Blocks.BRITTLE_ICE)))
                           errors.add("The directly washed-out wire was missed under the new brittle ice");
                        if(scene.id==13 && !forecast.frozen().isEmpty())errors.add("Blue ice below the gutter should not freeze it");
                        for(Pos p:scene.fragile) {
                            var b=Terrain.block(p);boolean lost=Terrain.classify(w,b,w.getBlockState(b)).type()!=Type.WASHABLE;
                            if(lost!=forecast.washouts().contains(p))errors.add("Washout mismatch: "+name(scene.id)+" "+rel(scene.base,p));
                        }
                        if(scene.id==6 && (!forecast.existingSource() || forecast.wet().size()!=1))errors.add("Existing source repainted");
                        if(scene.id==9 && forecast.wet().values().stream().noneMatch(Wet::atRisk))errors.add("Bank torch missing washout");
                    }
                    if(!errors.isEmpty())throw new AssertionError(errors.toString());
                    if(currents<40 || editCells<30) throw new AssertionError("Fixtures did not exercise enough changed water");
                    report=cells+" settled cell states, "+currents+" checked current headings, "+editCells+" changed cells; source conversion="+renew;
                    if(!renew)w.getGameRules().set(GameRules.WATER_SOURCE_CONVERSION,true,s);
                }
            }catch(Throwable ex) {failure=ex;}
        });return false;
    }
    private static String rel(BlockPos b,Pos p){return (p.x()-b.getX())+","+(p.y()-b.getY())+","+(p.z()-b.getZ());}
    private static Map<Pos,Integer> snapshot(ServerLevel w,BlockPos o) {
        var snapshot=new HashMap<Pos,Integer>();
        for(int x=-5;x<=5;x++)for(int z=-4;z<=4;z++)for(int y=-2;y<=4;y++) {
            var b=o.offset(x,y,z);snapshot.put(Terrain.pos(b),fluid(w,b));
        }return snapshot;
    }
    private static Scene make(ServerLevel w,BlockPos o,int id) {
        for(int x=-6;x<=6;x++)for(int z=-5;z<=5;z++)for(int y=-3;y<=2;y++) {
            boolean wall=y<0 || (Math.abs(x)==6||Math.abs(z)==5) && y<=0;
            if((id==0||id==1||id==7)&&y==0&&z!=0)wall=true;
            var b=o.offset(x,y,z);w.setBlock(b,(wall?Blocks.STONE:Blocks.AIR).defaultBlockState(),2);
        }
        BlockPos first=o.west(5),target=o.east(4);var additional=new ArrayList<Pos>();
        switch(id) {
            case 1->target=o.west(3);
            case 2->{first=o.north(3);target=o.west(4);}
            case 3->{first=o.west(4);target=o.south(2);w.setBlockAndUpdate(o.east().below(),Blocks.AIR.defaultBlockState());}
            case 4->{first=o.west(3);w.setBlockAndUpdate(first,Blocks.STONE_SLAB.defaultBlockState()
                            .setValue(SlabBlock.TYPE,SlabType.BOTTOM).setValue(SlabBlock.WATERLOGGED,true));target=o.east(1);}
            case 5->{first=o.below();w.setBlockAndUpdate(first,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM)
                        .setValue(SlabBlock.WATERLOGGED,true));target=o;}
            case 6->target=first;
            case 7->{additional.add(Terrain.pos(o.west(1)));target=o.east(5);}
            case 8->{for(int z=-3;z<=2;z++)w.setBlockAndUpdate(o.offset(0,0,z),Blocks.STONE.defaultBlockState());target=o.south(3);}
            case 9->{first=o.west(5);target=o.east(5);w.setBlockAndUpdate(o.offset(4,0,2),Blocks.REDSTONE_WIRE.defaultBlockState());}
            case 10->{for(int x=1;x<=5;x++)for(int z=-4;z<=4;z++)for(int y=-2;y<0;y++)w.setBlockAndUpdate(o.offset(x,y,z),Blocks.AIR.defaultBlockState());target=o.south(2);}
            case 11->{for(int z=-1;z<=2;z++)w.setBlockAndUpdate(o.offset(0,-1,z),Blocks.AIR.defaultBlockState());target=o.east(2);}
        }
        if(id==15 || id==16) {
            for(int x=-5;x<=5;x++)for(int z=-4;z<=4;z++)if(z!=0)w.setBlockAndUpdate(o.offset(x,0,z),Blocks.DEEPSLATE_TILES.defaultBlockState());
            for(int x:new int[]{3,-4})w.setBlockAndUpdate(o.offset(x,-1,0),Blocks.AIR.defaultBlockState());
            w.setBlockAndUpdate(o.east(2),Blocks.REDSTONE_WIRE.defaultBlockState());
            first=o.offset(5,0,3);target=o;
            if(id==16)additional.add(Terrain.pos(o.west(2)));
        }
        if(id==17||id==18) {
            for(int x=-5;x<=5;x++)for(int y=0;y<=4;y++)for(int z:new int[]{-1,1})
                w.setBlock(o.offset(x,y,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
            for(int x:new int[]{-1,1})w.setBlock(o.offset(x,3,0),Blocks.SMOOTH_STONE.defaultBlockState(),2);
            if(id==18) {
                for(int x:new int[]{-1,1})w.setBlockAndUpdate(o.offset(x,0,0),Blocks.SMOOTH_STONE.defaultBlockState());
                w.setBlockAndUpdate(o.west().above(),Blocks.REDSTONE_WIRE.defaultBlockState());
            }
            first=o.above(3);target=o.east(4);
            var third=o.west(3).above(2);
            w.setBlockAndUpdate(third.below(),Blocks.SMOOTH_STONE.defaultBlockState());w.setBlockAndUpdate(third,Blocks.AIR.defaultBlockState());
            additional.add(Terrain.pos(third));
        }
        if(id>=NAMES.length) {
            var random=new Random(0x64ed1c33L+(id-NAMES.length)*113L);
            for(int x=-5;x<=5;x++)for(int z=-4;z<=4;z++){
                if(x==-5&&z==0 || x==4&&z==0)continue;
                var b=o.offset(x,0,z);
                int n=random.nextInt(18);
                if(n<3)w.setBlockAndUpdate(b,Blocks.SMOOTH_STONE.defaultBlockState());
                else if(n<6) {
                    w.setBlockAndUpdate(b.below(),Blocks.AIR.defaultBlockState());
                    if(random.nextBoolean())w.setBlockAndUpdate(b.below(2),Blocks.AIR.defaultBlockState());
                }
            }
            if(id%3==0)w.setBlockAndUpdate(o.offset(-2,0,3),Blocks.WATER.defaultBlockState());
        }
        if(id==12){
            w.setBlockAndUpdate(target,Blocks.REDSTONE_WIRE.defaultBlockState());
            w.setBlockAndUpdate(target.south(),Blocks.BLUE_ICE.defaultBlockState());
        }
        if(id==13)for(int x=0;x<=5;x++)w.setBlockAndUpdate(o.offset(x,-1,0),Blocks.BLUE_ICE.defaultBlockState());
        if(id==14) {
            first=o.west();target=o.east();
            w.setBlockAndUpdate(first,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.TOP)
                        .setValue(SlabBlock.WATERLOGGED,true));
            w.setBlockAndUpdate(o,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM));
        }
        if(id>=NAMES.length) {
            var another=o.north(3);
            // Deliberately include 2 and 3 buckets on varied real terrain.
            w.setBlockAndUpdate(another,Blocks.AIR.defaultBlockState());additional.add(Terrain.pos(another));
            if(id%4==0){var third=o.south(2);w.setBlockAndUpdate(third,Blocks.AIR.defaultBlockState());additional.add(Terrain.pos(third));}
        }
        if(id==2||id==10) {var another=o.east(2).north();w.setBlockAndUpdate(another,Blocks.AIR.defaultBlockState());additional.add(Terrain.pos(another));}
        if(id==4) {
            var slab=o.south(3);w.setBlockAndUpdate(slab,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM));
            additional.add(Terrain.pos(slab));
        }
        if(id!=4&&id!=5&&id!=14)w.setBlockAndUpdate(first,Blocks.WATER.defaultBlockState());
        var pours=new ArrayList<Pos>();pours.add(Terrain.pos(target));pours.addAll(additional);
        return new Scene(o,id,List.copyOf(pours),Map.of(),Set.of(),Result.EMPTY);
    }
}
