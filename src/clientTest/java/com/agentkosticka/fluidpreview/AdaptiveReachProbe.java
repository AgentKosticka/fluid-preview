package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** A narrow initial range is deliberately inadequate for this wide, 125-block
 * stepped slope. Inspecting its real visible stopped regions must extend the
 * domain down and sideways without erasing the earlier saved flow. */
final class AdaptiveReachProbe {
    private static final int LOW=170;
    private static final int HIGH=295;
    private int stage,wait,previousRadius,previousDepth,tries,initialMin,lastMin,lastMaxX;
    private int initialCount,extensionWait,totalExtensionTicks,landingFrame;
    private volatile BlockPos base;
    private Pos inspectedFrontier;
    private final Set<Pos> approached=new LinkedHashSet<>();
    private boolean retained;
    private void next(){stage++;wait=0;}
    private static void require(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    private static void aim(Minecraft mc,BlockPos p){mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(p).add(0,-.013,0));}
    private static void lookAt(Minecraft mc,Pos p){mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(Terrain.block(p)));}
    private static int low(){return FluidPreview.result.surface().keySet().stream().mapToInt(Pos::y).min().orElse(Integer.MAX_VALUE);}
    private static int east(){return FluidPreview.result.surface().keySet().stream().mapToInt(Pos::x).max().orElse(Integer.MIN_VALUE);}
    private static void shot(Minecraft mc,String name){net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});}
    private boolean lowerReached() {
        var water=FluidPreview.result.surface().keySet().stream().filter(p->p.y()==LOW&&p.x()>=base.getX()+22).toList();
        return water.stream().map(Pos::z).distinct().limit(3).count()>=3;
    }
    private void approach(Minecraft mc) {
        var candidates=new ArrayList<>(FluidPreview.result.frontier());
        candidates.addAll(FluidPreview.result.uncertainEdges());
        candidates.removeIf(p->approached.stream().anyMatch(a->Math.abs(a.x()-p.x())+Math.abs(a.y()-p.y())+Math.abs(a.z()-p.z())<6));
        candidates.sort(java.util.Comparator.comparingInt(Pos::y).thenComparing(java.util.Comparator.comparingInt(Pos::x).reversed()));
        if(candidates.isEmpty())return;
        inspectedFrontier=candidates.getFirst();approached.add(inspectedFrontier);tries++;extensionWait=0;
        var target=inspectedFrontier;var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        server.execute(()->{
            var sp=server.getPlayerList().getPlayer(id);sp.getAbilities().flying=true;sp.onUpdateAbilities();
            sp.teleportTo(target.x()+2.8,target.y()+2.4,target.z()+.5);
            sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();
        });
    }
    boolean tick(Minecraft mc){
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0){
            previousRadius=FluidPreview.CONFIG.radius;previousDepth=FluidPreview.CONFIG.depth;
            FluidPreview.CONFIG.radius=8;FluidPreview.CONFIG.depth=24;
            FluidPreview.reset();mc.options.keyShift.setDown(false);
            FluidPreview.keys().get(0).setKey(FluidPreview.keys().get(0).getDefaultKey());
            FluidPreview.keys().get(1).setKey(FluidPreview.keys().get(1).getDefaultKey());KeyMapping.resetMapping();
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(id);var level=sp.level();
                var o=new BlockPos(sp.blockPosition().getX()+28,HIGH,sp.blockPosition().getZ()+28);
                for(int x=-5;x<=0;x++)for(int z=-5;z<=5;z++)level.setBlock(o.offset(x,-1,z),Blocks.STONE.defaultBlockState(),2);
                int[] heights={250,224,198,LOW};
                int[] starts={1,8,15,22},ends={7,14,21,39};
                int upper=HIGH;
                for(int i=0;i<heights.length;i++){
                    int y=heights[i];
                    for(int x=starts[i];x<=ends[i];x++)for(int z=-5;z<=5;z++){
                        level.setBlock(new BlockPos(o.getX()+x,y-1,o.getZ()+z),Blocks.STONE.defaultBlockState(),2);
                        if(i<3&&Math.abs(z)==5)level.setBlock(new BlockPos(o.getX()+x,y,o.getZ()+z),Blocks.STONE.defaultBlockState(),2);
                    }
                    for(int j=y;j<upper;j++)for(int z=-5;z<=5;z++)
                        level.setBlock(new BlockPos(o.getX()+starts[i]-1,j,o.getZ()+z),Blocks.STONE.defaultBlockState(),2);
                    upper=y;
                }
                // A genuine leafy overhang partly hides the final sloping
                // surface from above, but does not touch the actual runoff.
                for(int x=25;x<=31;x++)for(int z=2;z<=7;z++)
                    level.setBlock(new BlockPos(o.getX()+x,LOW+15,o.getZ()+z),Blocks.OAK_LEAVES.defaultBlockState(),2);
                sp.getAbilities().flying=true;sp.onUpdateAbilities();
                sp.teleportTo(o.getX()+1.45,o.getY()+.8,o.getZ()+.5);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        Pos source=Terrain.pos(base);
        if(++wait>1500)throw new AssertionError("Adaptive reach stage "+stage+" min="+low()+" east="+east()
                +" anchors="+FluidPreview.extensionCount()+" firstMin="+initialMin+" approached="+approached
                +" frontier="+FluidPreview.result.frontier().stream().limit(12).toList()
                +" uncertain="+FluidPreview.result.uncertainEdges().size()+" limited="+FluidPreview.result.limited()
                +" pending="+FluidPreview.pending+" actual saved="+FluidPreview.SAVED+" display="+FluidPreview.displaySaved());
        switch(stage){
            case 1->{
                aim(mc,base);
                if(wait<12||!source.equals(FluidPreview.displayHover())||!FluidPreview.result.placed().contains(source)
                        ||FluidPreview.result.frontier().isEmpty())return false;
                initialMin=low();lastMin=low();lastMaxX=east();initialCount=FluidPreview.extensionCount();
                require(initialMin>LOW+40&&initialCount==0,"Fixture did not hit its deliberately restricted original-source reach");
                shot(mc,"12-initial-reach-limit");
                KeyMapping.click(FluidPreview.keys().get(0).getDefaultKey());next();
            }
            case 2->{
                if(wait<3||!FluidPreview.SAVED.contains(source)||!FluidPreview.displaySaved().contains(source))return false;
                require(FluidPreview.result.placed().contains(source),"Saving the unfinished waterfall lost its upper flow");
                approach(mc);if(inspectedFrontier==null)return false;
                next();
            }
            case 3->{
                if(inspectedFrontier!=null)lookAt(mc,inspectedFrontier);
                if(!mc.player.getMainHandItem().is(Items.STICK))return false;
                require(FluidPreview.SAVED.contains(source)&&FluidPreview.displaySaved().contains(source)
                        &&FluidPreview.result.placed().contains(source),"Extending the unfinished region erased the earlier saved water");
                if(FluidPreview.pending){retained=true;totalExtensionTicks++;}
                extensionWait++;
                if(lowerReached()&&FluidPreview.extensionCount()>initialCount){
                    require(east()>base.getX()+20&&low()<=LOW,"Extension never crossed the original source's horizontal/vertical range");
                    require(retained,"Probe did not exercise a pending calculation with stable prior display");
                    require(mc.level.getFluidState(base).isEmpty(),"Adaptive preview altered real world fluid");
                    System.out.println("FLUID ADAPTIVE: "+(base.getY()-low())+" block drop, "+(east()-base.getX())+
                            " horizontal blocks, "+FluidPreview.extensionCount()+" adaptive anchors, "+totalExtensionTicks+
                            " pending ticks with earlier overlay retained, "+tries+" approached regions");
                    server.execute(()->{
                        var sp=server.getPlayerList().getPlayer(id);sp.getAbilities().flying=true;sp.onUpdateAbilities();
                        sp.teleportTo(base.getX()+34.5,LOW+6,base.getZ()-9.5);
                    });
                    landingFrame=-1;next();return false;
                }
                boolean progress=low()<lastMin||east()>lastMaxX;
                if(progress){lastMin=Math.min(lastMin,low());lastMaxX=Math.max(lastMaxX,east());}
                if(extensionWait>35&&!FluidPreview.pending&&(progress||extensionWait>90)&&tries<8)
                    approach(mc);
            }
            case 4->{
                mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,new Vec3(base.getX()+24.5,LOW+1,base.getZ()+.5));
                if(Math.abs(mc.player.getX()-base.getX()-34.5)>.5||Math.abs(mc.player.getY()-LOW-6)>.5)return false;
                if(landingFrame<0){landingFrame=ClientProbe.renderedFrames();return false;}
                if(wait<15||ClientProbe.renderedFrames()-landingFrame<10||!lowerReached()||!PreviewRenderer.active())return false;
                require(FluidPreview.result.placed().contains(source),"Visiting lower landing lost source");
                shot(mc,"13-extended-wide-runoff");
                KeyMapping.click(FluidPreview.keys().get(1).getDefaultKey());next();
            }
            case 5->{
                if(wait<4)return false;
                require(FluidPreview.SAVED.isEmpty()&&FluidPreview.extensionCount()==0,"Clear did not reset adaptive session");
                FluidPreview.CONFIG.radius=previousRadius;FluidPreview.CONFIG.depth=previousDepth;
                FluidPreview.invalidate();return true;
            }
        }
        return false;
    }
}
