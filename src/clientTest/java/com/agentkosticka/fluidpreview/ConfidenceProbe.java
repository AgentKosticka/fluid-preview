package com.agentkosticka.fluidpreview;

import com.agentkosticka.fluidpreview.mixin.UseInvoker;
import net.minecraft.client.KeyMapping;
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

/** On an open platform, place a planned dam by hand, then check it with the original bucket. */
final class ConfidenceProbe {
    private int stage,wait;private boolean testedSlab;private volatile BlockPos base;
    private void next(){stage++;wait=0;}
    private final com.mojang.blaze3d.platform.InputConstants.Key pin=com.mojang.blaze3d.platform.InputConstants.getKey("key.keyboard.k");
    boolean tick(Minecraft mc) {
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            mc.options.keyShift.setDown(false);FluidPreview.keys().get(0).setKey(pin);KeyMapping.resetMapping();
            s.execute(()->{
                var sp=s.getPlayerList().getPlayer(id);var w=sp.level();var o=sp.blockPosition().above(8);
                for(int x=-14;x<=14;x++)for(int z=-14;z<=14;z++)w.setBlock(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                w.setBlockAndUpdate(o.east(7),Blocks.REDSTONE_WIRE.defaultBlockState());
                sp.getAbilities().flying=false;sp.onUpdateAbilities();
                sp.teleportTo(o.getX()+1.8,o.getY(),o.getZ()+1.6);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
                sp.inventoryMenu.broadcastChanges();base=o;
            });next();return false;
        }
        if(base==null)return false;
        if(++wait>210)throw new AssertionError("Open dam stage "+stage+" at "+mc.player.position()+" survey="+FluidPreview.source+"; "+FluidPreview.comparison+"; dams "+FluidPreview.DAMS+"; wet "+FluidPreview.result.wet().size()+"; view partial "+FluidPreview.result.partial()+"; risk "+FluidPreview.result.washouts()+"; hand "+mc.player.getMainHandItem());
        var dam=base.east(4);var wire=base.east(7);var aimed=stage<=2?base:dam;
        // Once the first slab is down, aim at its upper face to add the second half.
        double height=testedSlab && (stage==6||stage==7)?.496:-.013;
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(aimed).add(0,height,0));
        switch(stage) {
            case 1->{
                if(wait<12 || !Terrain.pos(base).equals(FluidPreview.source) || !FluidPreview.result.washouts().contains(Terrain.pos(wire)))return false;
                KeyMapping.click(pin);next();
            }
            case 2->{
                if(wait<4||FluidPreview.pinned==null)return false;
                mc.options.keyShift.setDown(true);next();
            }
            case 3->{
                if(wait<4||!mc.player.isShiftKeyDown()||!(mc.hitResult instanceof BlockHitResult pick)||!pick.getBlockPos().equals(dam.below()) || pick.getDirection()!=Direction.UP)return false;
                KeyMapping.click(pin);next();
            }
            case 4->{
                if(wait<4||!FluidPreview.DAMS.contains(Terrain.pos(dam)))return false;
                mc.options.keyShift.setDown(false);
                s.execute(()->{var sp=s.getPlayerList().getPlayer(id);sp.getAbilities().flying=true;sp.onUpdateAbilities();sp.teleportTo(base.getX()+3.6,base.getY()+4,base.getZ()+4.4);});next();
            }
            case 5->{
                var delta=FluidPreview.comparison;
                if(wait<40||delta.partial()||!delta.saved().contains(Terrain.pos(wire))||delta.keptDry()<1)return false;
                if(!mc.level.getBlockState(dam).isAir()||!mc.level.getBlockState(wire).is(Blocks.REDSTONE_WIRE))throw new AssertionError("Preview interfered with the real platform");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"04-confirmed-protection.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                System.out.println("FLUID VISUAL confirmed protection from a real visible viewpoint: "+delta);
                s.execute(()->{var sp=s.getPlayerList().getPlayer(id);
                    sp.getAbilities().flying=false;sp.onUpdateAbilities();sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);sp.teleportTo(base.getX()+2.1,base.getY(),base.getZ()+1.4);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STONE_SLAB));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 6->{
                if(wait<9 || !mc.player.getMainHandItem().is(Items.STONE_SLAB)||!FluidPreview.building)return false;
                if(!Terrain.pos(base).equals(FluidPreview.pinned)||!FluidPreview.DAMS.contains(Terrain.pos(dam))||FluidPreview.result!=WaterSpread.Result.EMPTY||!PreviewRenderer.active())throw new AssertionError("Switching to stone discarded the construction outline or simulated a pour");
                if(!(mc.hitResult instanceof BlockHitResult pick)||!pick.getBlockPos().equals(testedSlab?dam:dam.below())||pick.getDirection()!=Direction.UP)return false;
                if(!testedSlab&&!mc.level.getBlockState(dam).isAir())throw new AssertionError("Mod placed the barrier");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"05-building-the-dam.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                ((UseInvoker)mc).fluidProbe$rightClick();next();
            }
            case 7->{
                var part=mc.level.getBlockState(dam);
                if(wait<8||!part.is(Blocks.STONE_SLAB)||!part.hasProperty(net.minecraft.world.level.block.SlabBlock.TYPE))return false;
                var type=part.getValue(net.minecraft.world.level.block.SlabBlock.TYPE);
                if(type!=(testedSlab?net.minecraft.world.level.block.state.properties.SlabType.DOUBLE:net.minecraft.world.level.block.state.properties.SlabType.BOTTOM))return false;
                if(!mc.player.getMainHandItem().isEmpty())return false;
                if(!FluidPreview.building||FluidPreview.pinned==null)throw new AssertionError("Using the last slab in Survival discarded the pinned plan");
                s.execute(()->{var sp=s.getPlayerList().getPlayer(id);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));sp.inventoryMenu.broadcastChanges();});next();
            }
            case 8->{
                if(wait<10||FluidPreview.building||!Terrain.pos(base).equals(FluidPreview.source)||FluidPreview.result.wet().isEmpty())return false;
                if(!testedSlab) {
                    if(!FluidPreview.DAMS.contains(Terrain.pos(dam)) || FluidPreview.realTerrain)throw new AssertionError("A half slab was credited as a finished full wall");
                    testedSlab=true;
                    s.execute(()->{var sp=s.getPlayerList().getPlayer(id);sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STONE_SLAB));sp.inventoryMenu.broadcastChanges();});
                    stage=6;wait=0;return false;
                }
                if(!FluidPreview.DAMS.isEmpty()||!FluidPreview.realTerrain)return false;
                if(FluidPreview.comparison.saved().contains(Terrain.pos(wire)) || !mc.level.getFluidState(base).isEmpty())throw new AssertionError("Built dam still credited as imaginary, or preview poured a real bucket");
                KeyMapping.click(pin);next();
            }
            case 9->{
                if(wait<5||FluidPreview.pinned!=null||!FluidPreview.DAMS.isEmpty())return false;
                s.execute(()->s.getPlayerList().getPlayer(id).setGameMode(net.minecraft.world.level.GameType.CREATIVE));
                System.out.println("FLUID VISUAL Survival: both empty stacks retained the plan, half slab stayed hypothetical, double slab was checked against real terrain");return true;
            }
        }
        return false;
    }
}
