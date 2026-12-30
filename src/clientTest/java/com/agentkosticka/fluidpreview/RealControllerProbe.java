package com.agentkosticka.fluidpreview;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** A real source separated by seven blocks must settle even before any of its
 * water reaches the proposed pour. Freeze native fluid ticks to make the
 * otherwise fleeting newly-placed source available to the actual controller. */
final class RealControllerProbe {
    private volatile BlockPos base;
    private int stage,wait,observationTicks,pendingTicks,previousRadius,previousDepth;
    private long initialBuilds;
    private static void require(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    boolean tick(Minecraft mc) {
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0){
            FluidPreview.reset();
            previousRadius=FluidPreview.CONFIG.radius;previousDepth=FluidPreview.CONFIG.depth;
            FluidPreview.CONFIG.radius=16;FluidPreview.CONFIG.depth=24;
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(id);var w=sp.level();
                var o=new BlockPos(Math.floorDiv(sp.blockPosition().getX(),16)*16+8,241,
                        Math.floorDiv(sp.blockPosition().getZ(),16)*16+8);
                server.tickRateManager().setFrozen(true);
                for(int x=-8;x<=15;x++)for(int z=-9;z<=9;z++){
                    w.setBlock(o.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                    for(int y=0;y<4;y++)w.setBlock(o.offset(x,y,z),Blocks.AIR.defaultBlockState(),2);
                }
                var source=o.east(7);w.setBlockAndUpdate(source,Blocks.WATER.defaultBlockState());
                w.scheduleTick(source,Fluids.WATER,5);
                sp.getAbilities().flying=true;sp.onUpdateAbilities();
                sp.teleportTo(o.getX()-1.6,o.getY()+.8,o.getZ()+.5);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });
            stage=1;return false;
        }
        if(base==null)return false;
        if(++wait>900)throw new AssertionError("Real controller stage "+stage+" aimed="+FluidPreview.hover
                +" displayed="+FluidPreview.displayHover()+" baseline="+FluidPreview.result.baselineSurface().size()
                +" pending="+FluidPreview.pending+" actual source="+mc.level.getFluidState(base.east(7)));
        var target=Terrain.pos(base);var source=Terrain.pos(base.east(7));var between=Terrain.pos(base.east(3));
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atBottomCenterOf(base).add(0,-.013,0));
        if(stage==1){
            if(!mc.level.getFluidState(base.east(7)).isSource()
                    ||!target.equals(FluidPreview.displayHover())||!FluidPreview.result.placed().contains(target))return false;
            require(mc.level.getFluidState(base.east(3)).isEmpty(),"The real source already flowed; the settle-first test is invalid");
            require(FluidPreview.result.baselineSurface().getOrDefault(source,0)==SOURCE,
                    "Controller did not discover the visible actual source seven blocks away");
            require(FluidPreview.result.baselineSurface().containsKey(between)
                    &&FluidPreview.result.surface().containsKey(between),
                    "Controller simulated the aimed pour without first allowing the actual source to flow");
            require(mc.level.getFluidState(base).isEmpty(),"Forecast changed the actual target");
            initialBuilds=FluidPreview.realBaselineBuilds();stage=2;wait=0;return false;
        }
        if(stage==2){
            observationTicks++;if(FluidPreview.calculating())pendingTicks++;
            require(target.equals(FluidPreview.displayHover())&&FluidPreview.result.baselineSurface().containsKey(between),
                    "Periodic refresh erased or replaced the completed real baseline");
            require(mc.level.getFluidState(base.east(3)).isEmpty(),"Preview changed the frozen world");
            if(observationTicks<100)return false;
            System.out.println("FLUID REAL CONTROLLER: discovered source seven blocks away; baseline settled before pour; "
                    +FluidPreview.result.baselineSurface().size()+" predicted actual wet cells; "
                    +(FluidPreview.realBaselineBuilds()-initialBuilds)+" baseline rebuilds and "+pendingTicks+
                    " pending ticks in 100 unchanged-aim ticks; previous overlay preserved; real world unchanged");
            FluidPreview.CONFIG.radius=previousRadius;FluidPreview.CONFIG.depth=previousDepth;
            FluidPreview.reset();
            server.execute(()->server.tickRateManager().setFrozen(false));
            stage=3;wait=0;return false;
        }
        return wait>=3;
    }
}
