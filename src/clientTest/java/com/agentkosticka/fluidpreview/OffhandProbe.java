package com.agentkosticka.fluidpreview;

import com.agentkosticka.fluidpreview.mixin.UseInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

final class OffhandProbe {
    private int index,stage,wait;private volatile BlockPos base;
    boolean tick(Minecraft mc) {
        if(index==3)return true;
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        var item=switch(index){case 0->Items.IRON_SWORD;case 1->Items.STICK;default->Items.COBBLESTONE;};
        if(stage==0) {
            base=null;mc.options.keyShift.setDown(false);
            s.execute(()->{
                var sp=s.getPlayerList().getPlayer(id);var w=sp.level();var o=sp.blockPosition().above(5);
                for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)w.setBlockAndUpdate(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState());
                sp.teleportTo(o.getX()+.5,o.getY(),o.getZ()-1.6);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(item));
                sp.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();base=o;
            });stage++;wait=0;return false;
        }
        if(base==null)return false;
        if(++wait>160)throw new AssertionError("Offhand "+item+" stage "+stage+" forecast="+FluidPreview.source+", expected "+base+"; actual="+mc.level.getBlockState(base)+"; held="+mc.player.getMainHandItem());
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(base).add(0,-.012,0));
        if(stage==1) {
            if(wait<12 || !(mc.hitResult instanceof BlockHitResult pick)||!pick.getBlockPos().equals(base.below())||pick.getDirection()!=Direction.UP || !mc.player.getMainHandItem().is(item))return false;
            if(index<2&&!Terrain.pos(base).equals(FluidPreview.source))return false;
            if(index==2&&FluidPreview.source!=null)throw new AssertionError("Placeable main hand must take priority over an offhand bucket");
            ((UseInvoker)mc).fluidProbe$rightClick();stage++;wait=0;
        }else {
            if(index<2?!mc.level.getFluidState(base).isSource():!mc.level.getBlockState(base).is(Blocks.COBBLESTONE))return false;
            System.out.println("FLUID CLICK native offhand with "+item+": "+(index<2?"water poured at the forecast":"main-hand block placed, no pour forecast"));
            index++;stage=wait=0;
        }
        return false;
    }
}
