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
    private int stage,wait;private volatile BlockPos base;private boolean toggled;
    private void next(){stage++;wait=0;}
    private com.mojang.blaze3d.platform.InputConstants.Key add;
    private com.mojang.blaze3d.platform.InputConstants.Key clear;
    private void shot(Minecraft mc,String name){net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});}
    void orderScreen(Minecraft mc,OrderScreen screen){
        if(stage==25||stage==27){
            if(++wait==4)HudPositionProbe.press(screen,HudPositionProbe.button(screen,"fluid-preview.order.delete"));
            if(wait==7){
                if(FluidPreview.SAVED.size()!=2)throw new AssertionError("Delete committed before Done");
                HudPositionProbe.press(screen,HudPositionProbe.button(screen,stage==25?"gui.cancel":"gui.done"));
                next();
            }
            return;
        }
        if(stage!=22)throw new AssertionError("Unexpected order screen");
        if(++wait==4){
            var down=screen.children().stream().filter(n->n instanceof net.minecraft.client.gui.components.Button)
                    .map(n->(net.minecraft.client.gui.components.Button)n)
                    .filter(n->n.getMessage().getString().equals("↓")&&n.active).findFirst().orElseThrow();
            HudPositionProbe.press(screen,down);
        }
        if(wait==8)shot(mc,"09-order");
        if(wait>=10){
            HudPositionProbe.press(screen,HudPositionProbe.button(screen,"gui.done"));
            stage=23;wait=0;
        }
    }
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
        BlockPos aimed=stage<=2?base:stage<=5||stage==24||stage==14||stage==15?base.east(2):base.east(12);
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(aimed).add(0,-.013,0));
        switch(stage) {
            case 1->{
                if(wait<12||!a.equals(FluidPreview.hover)||!FluidPreview.result.placed().contains(a))return false;
                KeyMapping.click(add);next();
            }
            case 2->{
                if(wait<12||!FluidPreview.SAVED.equals(Set.of(a))||!FluidPreview.result.placed().contains(a))return false;
                if(!mc.level.getFluidState(base).isEmpty())throw new AssertionError("Adding committed real water");
                next();
            }
            case 3->{
                if(wait<15||!b.equals(FluidPreview.hover)||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                if(!FluidPreview.SAVED.equals(Set.of(a)))throw new AssertionError("Hover saved implicitly");
                if(!java.util.Objects.equals(FluidPreview.result.surface().get(a.step(Step.EAST)),SOURCE))throw new AssertionError("Fresh saved and aimed water did not form a renewable source together");
                if(!mc.level.getFluidState(base.east()).isEmpty())throw new AssertionError("Preview changed real terrain");
                shot(mc,"03-saved-and-aimed");KeyMapping.click(add);next();
            }
            case 4->{
                if(wait<10||!FluidPreview.SAVED.equals(Set.of(a,b))||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                if(!toggled){KeyMapping.click(add);stage=14;wait=0;return false;}
                shot(mc,"11-numbered");
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(id);sp.getAbilities().flying=true;sp.onUpdateAbilities();sp.teleportTo(base.getX()+1.5,base.getY()+5,base.getZ()+4);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();
                });next();
            }
            case 14->{
                if(wait<12||!FluidPreview.SAVED.equals(Set.of(a))||!FluidPreview.result.placed().contains(a)
                        ||FluidPreview.result.placed().contains(b)||FluidPreview.updating)return false;
                if(FluidPreview.hover!=null||FluidPreview.displayHover()!=null||FluidPreview.displaySaved().contains(b))
                    throw new AssertionError("Removed source immediately reappeared at the still-aimed coordinate");
                KeyMapping.click(add);stage=15;wait=0;
            }
            case 15->{
                if(wait<5||!FluidPreview.SAVED.equals(Set.of(a,b))||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                KeyMapping.click(FluidPreview.keys().get(4).getDefaultKey());
                stage=22;wait=0;
            }
            case 23->{
                if(wait<4)return false;
                if(!java.util.List.copyOf(FluidPreview.SAVED).equals(java.util.List.of(b,a)))throw new AssertionError("Reorder failed");
                KeyMapping.click(FluidPreview.keys().get(2).getDefaultKey());
                stage=21;wait=0;
            }
            case 21->{
                if(wait<3)return false;
                if(!java.util.List.copyOf(FluidPreview.SAVED).equals(java.util.List.of(a,b)))throw new AssertionError("Undo order failed");
                KeyMapping.click(FluidPreview.keys().get(4).getDefaultKey());
                stage=25;wait=0;
            }
            case 26->{
                if(wait<3)return false;
                if(!FluidPreview.SAVED.equals(Set.of(a,b)))throw new AssertionError("Cancel deleted a pour");
                KeyMapping.click(FluidPreview.keys().get(4).getDefaultKey());
                next();
            }
            case 28->{
                if(wait<3)return false;
                if(!FluidPreview.SAVED.equals(Set.of(b)))throw new AssertionError("Delete failed");
                KeyMapping.click(FluidPreview.keys().get(2).getDefaultKey());
                next();
            }
            case 29->{
                if(wait<3)return false;
                if(!java.util.List.copyOf(FluidPreview.SAVED).equals(java.util.List.of(a,b)))throw new AssertionError("Undo delete failed");
                toggled=true;stage=4;wait=0;
            }
            case 5->{
                if(wait<24||!mc.player.getMainHandItem().is(Items.STICK)||!FluidPreview.result.placed().containsAll(Set.of(a,b)))return false;
                if(FluidPreview.hover!=null||!FluidPreview.SAVED.equals(Set.of(a,b)))throw new AssertionError("Tool switch erased or added a pour");
                if(FluidPreview.washoutNames().stream().noneMatch(n->n.getString().contains(Blocks.REDSTONE_WIRE.getName().getString())))
                    throw new AssertionError("Missing redstone in washout list: "+FluidPreview.washoutNames());
                shot(mc,"04-two-saved");
                stage=24;wait=0;
            }
            case 24->{
                if(wait==2)FluidPreview.CONFIG.compact=true;
                if(wait==6)shot(mc,"10-compact");
                if(wait<9)return false;
                FluidPreview.CONFIG.compact=false;
                stage=5;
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
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.teleportTo(base.getX()+1.5,base.getY(),base.getZ()-2);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});
                stage=18;wait=0;
            }
            case 18->{
                mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(base));
                if(wait<8||Math.abs(mc.player.getX()-base.getX()-1.5)>.5||!mc.player.getMainHandItem().is(Items.WATER_BUCKET))return false;
                KeyMapping.click(add);stage=19;wait=0;
            }
            case 19->{
                mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(base));
                if(wait<6||!FluidPreview.SAVED.equals(Set.of(b,c)))return false;
                if(!mc.level.getBlockState(base).is(Blocks.STONE))throw new AssertionError("Removing an occupied planned position changed its real block");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();});
                stage=20;wait=0;
            }
            case 20->{
                if(wait<6||!mc.player.getMainHandItem().is(Items.STICK))return false;
                mc.gui.hud.toggle();stage=9;wait=0;
            }
            case 9->{
                if(wait<4)return false;
                if(PreviewRenderer.active()||!FluidPreview.SAVED.equals(Set.of(b,c)))throw new AssertionError("F1 erased plan or left render active");
                mc.gui.hud.toggle();KeyMapping.click(clear);next();
            }
            case 10->{
                if(wait<6)return false;
                if(!FluidPreview.SAVED.isEmpty()||PreviewRenderer.active())throw new AssertionError("Clear left old sources");
                server.execute(()->{var sp=server.getPlayerList().getPlayer(id);sp.teleportTo(base.getX()+12.5,base.getY(),base.getZ()-2);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 11->{
                if(wait<10||!c.equals(FluidPreview.hover)||!FluidPreview.result.placed().contains(c))return false;
                KeyMapping.click(add);next();
            }
            case 12->{
                if(wait<6||!FluidPreview.SAVED.equals(Set.of(c)))return false;
                KeyMapping.click(add);next();
            }
            case 13->{
                if(wait<8||!FluidPreview.SAVED.isEmpty())return false;
                if(PreviewRenderer.active()||FluidPreview.hover!=null||FluidPreview.calculating())
                    throw new AssertionError("Last removed source remained an aimed preview");
                KeyMapping.click(add);stage=16;wait=0;
            }
            case 16->{
                if(wait<6||!FluidPreview.SAVED.equals(Set.of(c)))return false;
                KeyMapping.click(clear);stage=17;wait=0;
            }
            case 17->{
                if(wait<5||!FluidPreview.SAVED.isEmpty())return false;
                System.out.println("FLUID PLAN real Toggle/Clear, remove one of two, re-add without moving, last-source removal, combined sources, separated pour, tool switch, occupied tile removal, F1 and U cleared passed");
                return true;
            }
        }
        return false;
    }
}
