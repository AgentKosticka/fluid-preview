package com.agentkosticka.fluidpreview;

import java.util.HashSet;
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

/** Client-only controls, tall visible forecast, cached observed terrain, and
 * rapid mixed-liquid aiming against an actual integrated Minecraft world. */
final class ControllerLiquidsProbe {
    private static final int DROP=60;
    private int stage,wait,rapidSamples,sawUpdating;
    private int previousRadius,previousDepth;
    private volatile BlockPos base;
    private final Set<Pos> rapidTargets=new HashSet<>();
    private boolean captured;
    private void next(){stage++;wait=0;}
    private static void shot(Minecraft mc,String name){net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});}
    private static void aim(Minecraft mc,BlockPos p) {
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(p).add(0,-.013,0));
    }
    private static boolean present(Pos p) {
        return FluidPreview.result.placed().contains(p)&&FluidPreview.result.surface().containsKey(p);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static boolean floorCovered(Pos foot) {
        return FluidPreview.result.surface().containsKey(foot)
                &&FluidPreview.result.surface().keySet().stream().anyMatch(p->p.y()==foot.y()&&p.x()>foot.x());
    }
    boolean tick(Minecraft mc) {
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            previousRadius=FluidPreview.CONFIG.radius;previousDepth=FluidPreview.CONFIG.depth;
            FluidPreview.CONFIG.radius=Settings.DEFAULT_RADIUS;FluidPreview.CONFIG.depth=Settings.DEFAULT_DEPTH;
            FluidPreview.reset();
            mc.options.keyShift.setDown(false);
            FluidPreview.keys().get(0).setKey(FluidPreview.keys().get(0).getDefaultKey());
            FluidPreview.keys().get(1).setKey(FluidPreview.keys().get(1).getDefaultKey());
            KeyMapping.resetMapping();
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(id);var level=sp.level();
                var o=new BlockPos(sp.blockPosition().getX()+24,275,sp.blockPosition().getZ()+24);
                // The pour is on the outside lip of a real 60-block cliff.
                // Its nearest downward path is east, along x=1.
                for(int x=-5;x<=0;x++)for(int z=-5;z<=5;z++)
                    level.setBlock(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                for(int y=-DROP;y<0;y++)for(int z=-4;z<=4;z++)
                    level.setBlock(o.offset(0,y,z),Blocks.STONE.defaultBlockState(),2);
                for(int x=1;x<=20;x++)for(int z=-12;z<=12;z++)
                    level.setBlock(o.offset(x,-DROP-1,z),Blocks.STONE.defaultBlockState(),2);
                // This solid ledge occludes the high source from the later
                // observer below, without intersecting the waterfall at x=1.
                for(int x=2;x<=8;x++)for(int z=-5;z<=5;z++)
                    level.setBlock(o.offset(x,-18,z),Blocks.STONE.defaultBlockState(),2);
                sp.getAbilities().flying=true;sp.onUpdateAbilities();
                // Stay just outside the lip: rays to the falling column do
                // not pass through the ridge or the separate overhang.
                sp.teleportTo(o.getX()+1.45,o.getY()+.8,o.getZ()+.5);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        var source=Terrain.pos(base);var foot=Terrain.pos(base.east().below(DROP));
        var b=Terrain.pos(base.offset(9,-DROP,1));var c=Terrain.pos(base.offset(6,-DROP,-2));
        if(++wait>650)throw new AssertionError("Controller liquids stage "+stage+" source="+source
                +" hover="+FluidPreview.hover+" displayed="+FluidPreview.displayHover()+" saved="+FluidPreview.SAVED
                +" placed="+FluidPreview.result.placed()+" partial="+FluidPreview.result.partial()+" limited="+FluidPreview.result.limited()
                +" last-seen="+FluidPreview.lastSeen+" pending="+FluidPreview.pending
                +" lowest visible="+FluidPreview.result.surface().keySet().stream().mapToInt(Pos::y).min().orElse(0)
                +" at "+mc.player.position());
        switch(stage) {
            case 1->{
                aim(mc,base);
                if(wait<12||!source.equals(FluidPreview.hover)||!source.equals(FluidPreview.displayHover())
                        ||!present(source)||!floorCovered(foot))return false;
                require(mc.level.getFluidState(base).isEmpty(),"Preview poured real water");
                KeyMapping.click(FluidPreview.keys().get(0).getDefaultKey());next();
            }
            case 2->{
                aim(mc,base);
                if(wait<3||!FluidPreview.SAVED.contains(source))return false;
                require(FluidPreview.displaySaved().contains(source)&&floorCovered(foot),
                        "Saving a completed tall forecast blanked its overlay");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();
                });
                next();
            }
            case 3->{
                mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(Terrain.block(foot)).add(0,8,0));
                if(wait<14||!mc.player.getMainHandItem().is(Items.STICK)||!floorCovered(foot))return false;
                shot(mc,"09-tall-waterfall");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.getAbilities().flying=false;sp.onUpdateAbilities();
                    sp.teleportTo(base.getX()+6.5,base.getY()-DROP,base.getZ()+.5);
                });next();
            }
            case 4->{
                aim(mc,base.east().below(DROP));
                if(wait<20||Math.abs(mc.player.getY()-(base.getY()-DROP))>1)return false;
                var terrain=new Terrain(mc.level,mc.player,FluidPreview.CONFIG.renewable);
                require(!terrain.sample(source).observed(),"Test cliff failed to hide its source from below");
                require(terrain.sample(foot).observed(),"Test floor is not actually visible from below");
                if(!FluidPreview.lastSeen||!present(source)||!floorCovered(foot))return false;
                shot(mc,"10-remembered-waterfall");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.LAVA_BUCKET));sp.inventoryMenu.broadcastChanges();
                });next();
            }
            case 5->{
                aim(mc,Terrain.block((wait&1)==0?b:c));
                if(wait<4||!mc.player.getMainHandItem().is(Items.LAVA_BUCKET))return false;
                rapidSamples++;
                if(FluidPreview.hover!=null)rapidTargets.add(FluidPreview.hover);
                if(FluidPreview.updating)sawUpdating++;
                require(FluidPreview.displaySaved().contains(source)&&present(source)&&floorCovered(foot),
                        "Moving lava aim interrupted previously saved water");
                require(FluidPreview.displayHover()==null||FluidPreview.displayHover().equals(FluidPreview.hover),
                        "An obsolete aimed liquid was shown instead of the saved baseline");
                if(rapidSamples>=20){require(rapidTargets.containsAll(Set.of(b,c)),"Rapid aim did not visit both actual targets");next();}
            }
            case 6->{
                aim(mc,Terrain.block(b));
                if(wait<5||!b.equals(FluidPreview.hover)||!b.equals(FluidPreview.displayHover())
                        ||!FluidPreview.result.placed().containsAll(Set.of(source,b)))return false;
                require(FluidPreview.displaySaved().contains(source)&&FluidPreview.lastSeen&&floorCovered(foot),
                        "Combined liquid plan lost its saved waterfall");
                var predicted=FluidPreview.result.liquids().get(b);
                require(predicted!=null&&predicted.id().equals(LiquidProfile.LAVA_OVERWORLD.id())
                        ||FluidPreview.result.reactions().containsKey(b),"The lava placement was predicted as ordinary water");
                require(mc.level.getFluidState(Terrain.block(b)).isEmpty(),"Preview poured real lava");
                shot(mc,"11-mixed-liquid-plan");
                KeyMapping.click(FluidPreview.keys().get(0).getDefaultKey());next();
            }
            case 7->{
                aim(mc,Terrain.block(b));
                if(wait<5||!FluidPreview.SAVED.equals(Set.of(source,b))
                        ||!FluidPreview.displaySaved().equals(Set.of(source,b)))return false;
                require(FluidPreview.displayHover()==null,"Saved lava still displayed as a provisional pour");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();
                });next();
            }
            case 8->{
                aim(mc,Terrain.block(b));
                if(wait<5||!mc.player.getMainHandItem().is(Items.WATER_BUCKET))return false;
                KeyMapping.click(FluidPreview.keys().get(0).getDefaultKey());next();
            }
            case 9->{
                if(wait<5)return false;
                require(FluidPreview.SAVED.equals(Set.of(source,b)),"Adding another liquid silently replaced a saved lava source");
                var predicted=FluidPreview.result.liquids().get(b);
                require(predicted!=null&&predicted.id().equals(LiquidProfile.LAVA_OVERWORLD.id())
                        ||FluidPreview.result.reactions().containsKey(b),"Duplicate replacement changed the saved liquid identity");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();
                });next();
            }
            case 10->{
                if(wait<7||!mc.player.getMainHandItem().is(Items.STICK))return false;
                require(FluidPreview.SAVED.equals(Set.of(source,b))&&FluidPreview.displaySaved().equals(Set.of(source,b)),
                        "Changing tools cleared a mixed saved forecast");
                require(mc.level.getFluidState(base).isEmpty()&&mc.level.getFluidState(Terrain.block(b)).isEmpty(),
                        "The client changed its real liquid blocks");
                KeyMapping.click(FluidPreview.keys().get(1).getDefaultKey());next();
            }
            case 11->{
                if(wait<4)return false;
                require(FluidPreview.SAVED.isEmpty()&&FluidPreview.displaySaved().isEmpty()
                        &&FluidPreview.result.wet().isEmpty()&&!FluidPreview.lastSeen,
                        "Clear did not reset the mixed display and remembered terrain");
                FluidPreview.CONFIG.radius=previousRadius;FluidPreview.CONFIG.depth=previousDepth;
                FluidPreview.invalidate();
                System.out.println("FLUID CONTROLLER: 60-block visible waterfall and lower spread; actual source hidden below ledge, retained last-seen flow; " 
                        +rapidSamples+" rapid mixed aims ("+sawUpdating+" updating), K/U and liquid identity passed");
                return true;
            }
        }
        return false;
    }
}
