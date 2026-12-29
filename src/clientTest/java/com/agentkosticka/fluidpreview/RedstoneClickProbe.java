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
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

final class RedstoneClickProbe {
    private int index,stage,wait;private volatile BlockPos base;private Object initial;
    private void next(){stage++;wait=0;}
    private Object property(BlockState state) {
        return switch(index) {
            case 0->state.getValue(RepeaterBlock.DELAY);
            case 1->state.getValue(ComparatorBlock.MODE);
            default->state.getValue(DaylightDetectorBlock.INVERTED);
        };
    }
    boolean tick(Minecraft mc) {
        if(index==3)return true;
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        var block=switch(index){case 0->Blocks.REPEATER;case 1->Blocks.COMPARATOR;default->Blocks.DAYLIGHT_DETECTOR;};
        if(stage==0) {
            base=null;mc.options.keyShift.setDown(false);
            s.execute(()->{
                var sp=s.getPlayerList().getPlayer(id);var w=sp.level();var o=sp.blockPosition().above(5);
                for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)w.setBlockAndUpdate(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState());
                w.setBlockAndUpdate(o,block.defaultBlockState());
                sp.teleportTo(o.getX()+.5,o.getY(),o.getZ()-1.6);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        if(++wait>150)throw new AssertionError("Right-click fixture "+index+" stage "+stage+" at "+base+", preview "+FluidPreview.source);
        var state=mc.level.getBlockState(base);
        double h=index<2?.11:.36;
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(base).add(0,h,0));
        if(stage<4 && (!(mc.hitResult instanceof BlockHitResult pick)||!pick.getBlockPos().equals(base)||pick.getDirection()!=Direction.UP))return false;
        switch(stage) {
            case 1->{
                if(wait<12 || !state.is(block) || mc.player.isShiftKeyDown())return false;
                if(FluidPreview.source!=null)throw new AssertionError("Normal "+block+" interaction displayed a pour");
                initial=property(state);((UseInvoker)mc).fluidProbe$rightClick();next();
            }
            case 2->{
                if(wait<6||!state.is(block)||property(state).equals(initial))return false;
                if(!mc.level.getFluidState(base.above()).isEmpty())throw new AssertionError("Normal click poured over a toggled control");
                mc.options.keyShift.setDown(true);next();
            }
            case 3->{
                if(wait<5||!mc.player.isShiftKeyDown()||!Terrain.pos(base.above()).equals(FluidPreview.source))return false;
                ((UseInvoker)mc).fluidProbe$rightClick();next();
            }
            case 4->{
                if(!mc.level.getFluidState(base.above()).isSource())return false;
                mc.options.keyShift.setDown(false);System.out.println("FLUID CLICK native normal click toggled, crouched click poured at preview: "+block);
                index++;stage=wait=0;
            }
        }
        return false;
    }
}
