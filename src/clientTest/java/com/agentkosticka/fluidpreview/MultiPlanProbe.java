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

final class MultiPlanProbe {
    private int stage,wait;private volatile BlockPos base;
    private void next(){stage++;wait=0;}
    private com.mojang.blaze3d.platform.InputConstants.Key add;
    private com.mojang.blaze3d.platform.InputConstants.Key clear;
    private void shot(Minecraft mc,String name){net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});}
    boolean tick(Minecraft mc) {
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            add=FluidPreview.keys().get(0).getDefaultKey();clear=FluidPreview.keys().get(1).getDefaultKey();
            mc.options.keyShift.setDown(false);FluidPreview.CONFIG.renewable=true;
            FluidPreview.keys().get(0).setKey(add);FluidPreview.keys().get(1).setKey(clear);KeyMapping.resetMapping();
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(id);var w=sp.level();var o=new BlockPos(sp.blockPosition().getX(),210,sp.blockPosition().getZ());
                for(int x=-12;x<=18;x++)for(int z=-6;z<=6;z++)w.setBlock(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                // One floor plate, two independent aim points with a renewable gap.
                w.setBlockAndUpdate(o.offset(0,0,4),Blocks.REDSTONE_WIRE.defaultBlockState());
                sp.getAbilities().flying=false;sp.onUpdateAbilities();sp.teleportTo(o.getX()+1.5,o.getY(),o.getZ()-2.0);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        var a=Terrain.pos(base);var b=Terrain.pos(base.east(2));var c=Terrain.pos(base.east(12));
        if(++wait>230)throw new AssertionError("Multiple placement stage "+stage+" saved "+FluidPreview.SAVED+", hover "+FluidPreview.hover+", placed "+FluidPreview.result.placed()+", partial "+FluidPreview.result.partial()+" blocked "+FluidPreview.result.blockedSources()+" at "+mc.player.position());
        BlockPos aimed=stage<=2?base:stage<=5?base.east(2):base.east(12);
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(aimed).add(0,-.013,0));
        switch(stage) {
            case 1->{
                if(wait<12||!a.equals(FluidPreview.hover)||!FluidPreview.result.placed().contains(a))return false;
                KeyMapping.click(add);next();
            }
            case 2->{
                if(wait<12||!FluidPreview.SAVED.equals(Set.of(a))||!FluidPreview.result.placed().contains(a))return false;
                if(!mc.level.getFluidState(base).isEmpty())throw new AssertionError("Adding committed real water");
                KeyMapping.click(add);next(); // duplicate
            }
            case 3->{
                if(wait<15||!b.equals(FluidPreview.hover)||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                if(!FluidPreview.SAVED.equals(Set.of(a)))throw new AssertionError("Duplicate or hover saved implicitly");
                if(!java.util.Objects.equals(FluidPreview.result.surface().get(a.step(Step.EAST)),SOURCE))throw new AssertionError("Fresh saved and aimed water did not form a renewable source together");
                if(!mc.level.getFluidState(base.east()).isEmpty())throw new AssertionError("Preview changed real terrain");
                shot(mc,"03-saved-and-aimed");KeyMapping.click(add);next();
            }
            case 4->{
                if(wait<10||!FluidPreview.SAVED.equals(Set.of(a,b))||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(id);sp.getAbilities().flying=true;sp.onUpdateAbilities();sp.teleportTo(base.getX()+1.5,base.getY()+5,base.getZ()+4);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();
                });next();
            }
            case 5->{
                if(wait<24||!mc.player.getMainHandItem().is(Items.STICK)||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                if(FluidPreview.hover!=null||!FluidPreview.SAVED.equals(Set.of(a,b)))throw new AssertionError("Tool switch erased or added a pour");
                shot(mc,"04-two-saved");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.getAbilities().flying=false;sp.onUpdateAbilities();sp.teleportTo(base.getX()+12.5,base.getY(),base.getZ()-2);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 6->{
                if(wait<20||!c.equals(FluidPreview.hover)||!FluidPreview.result.placed().contains(c))return false;
                KeyMapping.click(add);next();
            }
            case 7->{
                if(wait<10||!FluidPreview.SAVED.equals(Set.of(a,b,c))||!FluidPreview.result.placed().containsAll(Set.of(a,b,c)))return false;
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.level().setBlockAndUpdate(base,Blocks.STONE.defaultBlockState());sp.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();});next();
            }
            case 8->{
                if(wait<18||!mc.player.getMainHandItem().isEmpty()||!FluidPreview.result.blockedSources().contains(a))return false;
                if(!FluidPreview.SAVED.equals(Set.of(a,b,c))||FluidPreview.result.placed().contains(a)||FluidPreview.result.wet().containsKey(a))throw new AssertionError("Blocked real position was silently removed or painted as water");
                if(!mc.level.getFluidState(base.east(2)).isEmpty()||!mc.level.getFluidState(base.east(12)).isEmpty())throw new AssertionError("Plan modified real water");
                mc.gui.hud.toggle();next();
            }
            case 9->{
                if(wait<4)return false;
                if(PreviewRenderer.active()||!FluidPreview.SAVED.equals(Set.of(a,b,c)))throw new AssertionError("F1 erased plan or left render active");
                mc.gui.hud.toggle();KeyMapping.click(clear);next();
            }
            case 10->{
                if(wait<6)return false;
                if(!FluidPreview.SAVED.isEmpty()||PreviewRenderer.active())throw new AssertionError("Clear left old sources");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 11->{
                if(wait<10||!c.equals(FluidPreview.hover)||!FluidPreview.result.placed().contains(c))return false;
                KeyMapping.click(add);next();
            }
            case 12->{
                if(wait<6||!FluidPreview.SAVED.equals(Set.of(c)))return false;
                KeyMapping.click(clear);next();
            }
            case 13->{
                if(wait<5||!FluidPreview.SAVED.isEmpty())return false;
                System.out.println("FLUID PLAN real Add/Clear, deduplication, combined sources, separated pour, tool switch, occupied tile, F1, clear and re-add passed");
                return true;
            }
        }
        return false;
    }
}
