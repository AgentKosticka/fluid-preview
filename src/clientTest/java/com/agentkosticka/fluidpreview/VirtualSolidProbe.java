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

/** A third real preview input aims against an obsidian cube that only the first two pours create. */
final class VirtualSolidProbe {
    private int stage,wait;private volatile BlockPos base;
    private com.mojang.blaze3d.platform.InputConstants.Key add,clear;
    private void next(){stage++;wait=0;}
    private static Vec3 floor(BlockPos p){return Vec3.atBottomCenterOf(p).add(0,-.013,0);}
    private static boolean kind(Result r,Pos p,String id) {
        var family=r.liquids().get(p);return family!=null&&family.id().equals(id)&&r.surface().getOrDefault(p,0)>0;
    }
    private static void unchanged(Minecraft mc,BlockPos origin) {
        for(var p:Set.of(origin,origin.east(),origin.above()))
            if(!mc.level.getBlockState(p).is(Blocks.AIR)||!mc.level.getFluidState(p).isEmpty())
                throw new AssertionError("Hypothetical support or its liquid changed the real world at "+p);
    }
    boolean tick(Minecraft mc) {
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            add=FluidPreview.keys().get(0).getDefaultKey();clear=FluidPreview.keys().get(1).getDefaultKey();
            FluidPreview.keys().get(0).setKey(add);FluidPreview.keys().get(1).setKey(clear);KeyMapping.resetMapping();
            KeyMapping.click(clear);mc.options.keyShift.setDown(false);
            FluidPreview.CONFIG.enabled=true;FluidPreview.CONFIG.washout=true;FluidPreview.CONFIG.summary=true;
            FluidPreview.CONFIG.opacity=40;
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(id);var w=sp.level();var o=new BlockPos(sp.blockPosition().getX(),285,sp.blockPosition().getZ());
                for(int x=-9;x<=9;x++)for(int z=-9;z<=9;z++)
                    w.setBlock(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                sp.getAbilities().flying=true;sp.onUpdateAbilities();
                sp.teleportTo(o.getX()+.5,o.getY()+1.10,o.getZ()-2.0);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.LAVA_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        var support=Terrain.pos(base);var water=Terrain.pos(base.east());var third=Terrain.pos(base.above());
        var r=FluidPreview.result;
        if(++wait>300)throw new AssertionError("Virtual support stage "+stage+" at "+mc.player.position()+", saved "+FluidPreview.SAVED+
            ", aimed "+FluidPreview.hover+", shown "+FluidPreview.displayHover()+", reaction "+r.reactions().get(support)+
            ", blocked "+r.blockedSources()+", unknown "+r.unknownSources()+", upper "+r.surface().get(third));
        // Keep the exact virtual face under the gaze through removal, refresh,
        // and re-add. Only then aim at the original saved water's real floor.
        Vec3 aim=switch(stage){
            case 1->floor(base);case 2,3->floor(base.east());
            case 4,5,6,7->floor(base.above());
            default->floor(base.east());
        };
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,aim);
        switch(stage){
            case 1->{
                if(wait<12||!support.equals(FluidPreview.displayHover())||!kind(r,support,"minecraft:lava"))return false;
                KeyMapping.click(add);next();
            }
            case 2->{
                if(wait<8||!FluidPreview.SAVED.equals(Set.of(support)))return false;
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 3->{
                if(wait<12||!water.equals(FluidPreview.displayHover())||r.reactions().get(support)!=Reaction.OBSIDIAN||!kind(r,water,"minecraft:water"))return false;
                unchanged(mc,base);KeyMapping.click(add);next();
            }
            case 4->{
                if(wait<8||!FluidPreview.SAVED.equals(Set.of(support,water))||!FluidPreview.displaySaved().equals(Set.of(support,water)))return false;
                // This point is on the virtual cube's upward face, a full block
                // above the actual floor. A normal terrain ray hits lower.
                if(!third.equals(FluidPreview.displayHover())||!kind(r,third,"minecraft:water")||
                    r.reactions().get(support)!=Reaction.OBSIDIAN)return false;
                unchanged(mc,base);KeyMapping.click(add);next();
            }
            case 5->{
                if(wait<8||!FluidPreview.SAVED.equals(Set.of(support,water,third))||!FluidPreview.displaySaved().equals(Set.of(support,water,third))||
                    r.reactions().get(support)!=Reaction.OBSIDIAN||!kind(r,third,"minecraft:water"))return false;
                unchanged(mc,base);
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"11-virtual-support.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                // Remove the dependent pour without moving the reticle.
                KeyMapping.click(add);next();
            }
            case 6->{
                if(wait<80||!FluidPreview.SAVED.equals(Set.of(support,water))||
                    !FluidPreview.displaySaved().equals(Set.of(support,water))||FluidPreview.updating)return false;
                if(r.reactions().get(support)!=Reaction.OBSIDIAN||!kind(r,water,"minecraft:water"))return false;
                if(FluidPreview.displayHover()!=null||r.placed().contains(third)||r.surface().getOrDefault(third,0)>0)
                    throw new AssertionError("Removed dependent pour reappeared during a saved-only refresh with unchanged gaze");
                unchanged(mc,base);
                // The exact same face must remain eligible to deliberately re-add.
                KeyMapping.click(add);next();
            }
            case 7->{
                if(wait<8||!FluidPreview.SAVED.equals(Set.of(support,water,third))||
                    !FluidPreview.displaySaved().equals(Set.of(support,water,third))||!kind(r,third,"minecraft:water"))return false;
                unchanged(mc,base);
                // Settled lava also makes cobblestone between the original eye
                // and the water. Approach from above to reach its floor directly.
                server.execute(()->server.getPlayerList().getPlayer(id).teleportTo(
                        base.getX()+1.5,base.getY()+1.5,base.getZ()+.5));
                next();
            }
            case 8->{
                // K on the original saved water removes the cause of the obsidian.
                if(wait<8||Math.abs(mc.player.getZ()-base.getZ()-.5)>.1)return false;
                KeyMapping.click(add);next();
            }
            case 9->{
                if(wait<15||!FluidPreview.SAVED.equals(Set.of(support,third))||!FluidPreview.displaySaved().equals(Set.of(support,third)))return false;
                if(r.reactions().containsKey(support)||(!r.blockedSources().contains(third)&&!r.unknownSources().contains(third)))return false;
                if(r.surface().getOrDefault(third,0)>0)throw new AssertionError("A dependent pour floated after its prerequisite was removed");
                if(!kind(r,support,"minecraft:lava"))return false;
                unchanged(mc,base);
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 10->{
                if(wait<8||!mc.player.getMainHandItem().is(Items.STICK))return false;
                KeyMapping.click(clear);next();
            }
            case 11->{
                if(wait<6||!FluidPreview.SAVED.isEmpty()||PreviewRenderer.active())return false;
                unchanged(mc,base);
                System.out.println("FLUID VIRTUAL SUPPORT native saved reaction face, third dependent pour, same-gaze removal and re-add, prerequisite removal, and read-only world passed");
                return true;
            }
        }
        return false;
    }
}
