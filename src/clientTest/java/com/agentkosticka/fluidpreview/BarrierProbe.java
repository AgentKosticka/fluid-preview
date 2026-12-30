package com.agentkosticka.fluidpreview;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class BarrierProbe {
    private int stage,wait;private volatile BlockPos base;
    private com.mojang.blaze3d.platform.InputConstants.Key pin,dam;
    private void advance(){stage++;wait=0;}
    boolean tick(Minecraft mc) {
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            pin=FluidPreview.keys().get(0).getDefaultKey();
            dam=com.mojang.blaze3d.platform.InputConstants.UNKNOWN;
            if(pin.getValue()!=com.mojang.blaze3d.platform.InputConstants.KEY_K)throw new AssertionError("Fresh setup must have one usable planning key");
            FluidPreview.keys().get(0).setKey(pin);FluidPreview.keys().get(1).setKey(dam);net.minecraft.client.KeyMapping.resetMapping();
            s.execute(()->{
                var sp=s.getPlayerList().getPlayer(id);var w=sp.level();var o=sp.blockPosition().above(6);
                for(int x=-7;x<=7;x++)for(int z=-2;z<=2;z++)for(int y=-2;y<=0;y++){
                    var b=o.offset(x,y,z);var block=y<0?Blocks.SMOOTH_STONE:(z!=0 || Math.abs(x)==7)?Blocks.DEEPSLATE_TILES:Blocks.AIR;
                    w.setBlock(b,block.defaultBlockState(),2);
                }
                w.setBlockAndUpdate(o.offset(3,-1,0),Blocks.AIR.defaultBlockState());
                w.setBlockAndUpdate(o.offset(-4,-1,0),Blocks.AIR.defaultBlockState());
                w.setBlockAndUpdate(o.east(2),Blocks.REDSTONE_WIRE.defaultBlockState());
                w.setBlockAndUpdate(o.offset(0,1,1),Blocks.SMOOTH_STONE.defaultBlockState());
                sp.teleportTo(o.getX()+.5,o.getY()+2,o.getZ()+1.12);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();base=o;
            });advance();return false;
        }
        if(base==null)return false;
        if(++wait>230)throw new AssertionError("Barrier comparison stage "+stage+" at "+FluidPreview.source+" expected "+base+"; "+
            FluidPreview.comparison+"; dams "+FluidPreview.DAMS+"; wet "+FluidPreview.result.wet().keySet());
        var target=stage==1?base:base.east();
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(target).add(0,-.015,0));
        switch(stage) {
            case 1->{
                var risk=FluidPreview.result.wet().get(Terrain.pos(base.east(2)));
                if(wait<35 || !Terrain.pos(base).equals(FluidPreview.source) || risk==null || !risk.atRisk())return false;
                net.minecraft.client.KeyMapping.click(pin);advance();
            }
            case 2->{
                if(wait<6 || !Terrain.pos(base).equals(FluidPreview.pinned))return false;
                mc.options.keyShift.setDown(true);advance();
            }
            case 3->{
                if(wait<4 || !mc.player.isShiftKeyDown())return false;
                net.minecraft.client.KeyMapping.click(pin);advance();
            }
            case 4->{
                var delta=FluidPreview.comparison;var wire=Terrain.pos(base.east(2));
                if(wait<25 || !delta.saved().contains(wire)&&!delta.unconfirmed().contains(wire))return false;
                if(delta.partial()) {
                    if(!delta.saved().isEmpty() || delta.keptDry()!=0 || delta.diverted()!=0)throw new AssertionError("Partial view promised dry ground");
                }else if(delta.keptDry()<1||delta.diverted()<1)throw new AssertionError("Complete dam comparison missed the redirected spill");
                if(!mc.level.getBlockState(base.east()).isAir()||!mc.level.getBlockState(base.east(2)).is(Blocks.REDSTONE_WIRE))
                   throw new AssertionError("Virtual barrier changed the real wire or channel");
                System.out.println("FLUID VISUAL dam comparison: "+delta);
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"03-virtual-dam.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                net.minecraft.client.KeyMapping.click(pin);advance();
            }
            case 5->{
                if(wait<10 || !FluidPreview.DAMS.isEmpty() || !FluidPreview.result.wet().containsKey(Terrain.pos(base.east(2))))return false;
                if(!FluidPreview.comparison.equals(BarrierComparison.NONE))throw new AssertionError("Stale dam comparison");
                mc.options.keyShift.setDown(false);
                mc.gui.hud.toggle();
                if(PreviewRenderer.active())throw new AssertionError("F1 left the water overlay visible");
                advance();
            }
            case 6->{
                if(wait<4)return false;
                if(!FluidPreview.result.wet().isEmpty())throw new AssertionError("Hidden HUD continued to run the forecast");
                mc.gui.hud.toggle();net.minecraft.client.KeyMapping.click(pin);advance();
            }
            case 7->{
                if(wait<4 || FluidPreview.pinned!=null)return false;
                System.out.println("FLUID VISUAL dam and wire stayed untouched; comparison certainty and F1 verified");
                return true;
            }
        }
        return false;
    }
}
