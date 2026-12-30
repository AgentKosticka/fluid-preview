package com.agentkosticka.fluidpreview;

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

/** The real client controls and overlay on a dry test platform: lava, fire risk and solidification. */
final class MixedVisualProbe {
    private int stage,wait,ready;private volatile BlockPos base;
    private com.mojang.blaze3d.platform.InputConstants.Key add,clear;
    private void next(){stage++;wait=ready=0;}
    private void shot(Minecraft mc,String name){
        net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});
    }
    private static boolean kind(Result r,Pos p,String id) {
        var family=r.liquids().get(p);return family!=null&&family.id().equals(id)&&r.surface().getOrDefault(p,0)>0;
    }
    private static Vec3 floor(BlockPos p){return Vec3.atBottomCenterOf(p).add(0,-.013,0);}
    boolean tick(Minecraft mc) {
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            add=FluidPreview.keys().get(0).getDefaultKey();clear=FluidPreview.keys().get(1).getDefaultKey();
            FluidPreview.keys().get(0).setKey(add);FluidPreview.keys().get(1).setKey(clear);KeyMapping.resetMapping();
            KeyMapping.click(clear);mc.options.keyShift.setDown(false);
            FluidPreview.CONFIG.enabled=true;FluidPreview.CONFIG.washout=true;FluidPreview.CONFIG.summary=true;
            FluidPreview.CONFIG.opacity=40;
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(id);var w=sp.level();var o=new BlockPos(sp.blockPosition().getX()+28,245,sp.blockPosition().getZ());
                for(int x=-10;x<=10;x++)for(int z=-8;z<=8;z++)
                    w.setBlock(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                // The low real wall keeps the first lava pool independent from the water test.
                for(int z=-8;z<=8;z++)w.setBlock(o.offset(-1,0,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                w.setBlockAndUpdate(o.offset(-3,0,1),Blocks.OAK_PLANKS.defaultBlockState());
                w.setBlockAndUpdate(o.offset(-4,0,0),Blocks.POLISHED_ANDESITE.defaultBlockState());
                sp.getAbilities().flying=true;sp.onUpdateAbilities();
                sp.teleportTo(o.getX()-2.5,o.getY()+1.35,o.getZ()-2.3);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.LAVA_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        mc.gui.hud.getChat().clearMessages(false); // Suppress fixture-only advancement announcements in captures.
        var left=Terrain.pos(base.west(3));var right=Terrain.pos(base.east(2));var water=Terrain.pos(base.east(3));
        var plank=Terrain.pos(base.offset(-3,0,1));var inert=Terrain.pos(base.west(4));var r=FluidPreview.result;
        if(++wait>300)throw new AssertionError("Mixed visual stage "+stage+" at "+mc.player.position()+", saved "+FluidPreview.SAVED+
            ", aimed "+FluidPreview.hover+", shown "+FluidPreview.displayHover()+", reactions "+r.reactions()+", fire "+r.fireRisks()+
            ", left "+r.liquids().get(left)+", right "+r.liquids().get(right)+", water "+r.liquids().get(water));
        var aimed=switch(stage){case 1,2->floor(base.west(3));case 3,4->floor(base.east(2));case 5,6->floor(base.east(3));default->Vec3.atCenterOf(base.offset(0,0,0));};
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,aimed);
        switch(stage) {
            case 1->{
                if(!left.equals(FluidPreview.displayHover())||!kind(r,left,"minecraft:lava")||!r.fireRisks().contains(plank)) {ready=0;return false;}
                if(++ready<18||wait<90)return false; // Let the real chunk mesh and HUD catch up to the completed calculation.
                if(r.fireRisks().contains(inert))throw new AssertionError("Stone was predicted to ignite");
                if(!mc.level.getFluidState(base.west(3)).isEmpty())throw new AssertionError("Forecast placed real lava");
                shot(mc,"09-lava-risk");
                KeyMapping.click(add);next();
            }
            case 2->{
                if(wait<6||!FluidPreview.SAVED.equals(Set.of(left))||!FluidPreview.displaySaved().contains(left))return false;
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.teleportTo(base.getX()+2.1,base.getY()+1.35,base.getZ()-2.1);});next();
            }
            case 3->{
                if(wait<12||!right.equals(FluidPreview.displayHover())||!kind(r,right,"minecraft:lava"))return false;
                KeyMapping.click(add);next();
            }
            case 4->{
                if(wait<6||!FluidPreview.SAVED.equals(Set.of(left,right))||!FluidPreview.displaySaved().contains(right))return false;
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 5->{
                if(wait<12||!water.equals(FluidPreview.displayHover())||!kind(r,water,"minecraft:water")||
                    r.reactions().get(right)!=Reaction.OBSIDIAN)return false;
                KeyMapping.click(add);next();
            }
            case 6->{
                if(wait<8||!FluidPreview.SAVED.equals(Set.of(left,right,water))||!FluidPreview.displaySaved().contains(water))return false;
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.getAbilities().flying=true;sp.onUpdateAbilities();
                    sp.teleportTo(base.getX()+.5,base.getY()+5,base.getZ()-4.2);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 7->{
                if(!mc.player.getMainHandItem().is(Items.STICK)||!kind(r,left,"minecraft:lava")||
                    !kind(r,water,"minecraft:water")||r.reactions().get(right)!=Reaction.OBSIDIAN||!r.fireRisks().contains(plank)){ready=0;return false;}
                if(++ready<18||wait<45)return false;
                if(r.fireRisks().contains(inert))throw new AssertionError("Stone acquired a fire-risk marker in the combined forecast");
                if(!FluidPreview.displaySaved().equals(Set.of(left,right,water))||FluidPreview.displayHover()!=null||!PreviewRenderer.active())
                    throw new AssertionError("Combined saved overlay was lost after a tool switch");
                for(var spot:Set.of(base.west(3),base.east(2),base.east(3)))
                    if(!mc.level.getFluidState(spot).isEmpty())throw new AssertionError("Hypothetical pour changed real fluid");
                if(!mc.level.getBlockState(base.east(2)).is(Blocks.AIR)||!mc.level.getBlockState(base.offset(-3,0,1)).is(Blocks.OAK_PLANKS))
                    throw new AssertionError("Hypothetical reaction or fire marker changed real blocks");
                shot(mc,"10-mixed-reactions");KeyMapping.click(clear);next();
            }
            case 8->{
                if(wait<6||!FluidPreview.SAVED.isEmpty()||PreviewRenderer.active())return false;
                System.out.println("FLUID VISUAL mixed water/lava, actual Add/Clear, obsidian marker and visible fire risk passed");
                return true;
            }
        }
        return false;
    }
}
