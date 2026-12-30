package com.agentkosticka.fluidpreview;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Follow a builder's actual controls in an already running three-wide water gutter. */
final class VisualProbe {
    private int stage,wait;
    private Pos best;private volatile BlockPos base;
    private volatile long original=-1;
    private com.mojang.blaze3d.platform.InputConstants.Key pin;
    private void advance() {stage++;wait=0;}
    private void shot(Minecraft mc,String name) {
        net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});
        System.out.println("FLUID VISUAL "+name+" "+mc.getWindow().getWidth()+"x"+mc.getWindow().getHeight()
              +": "+FluidPreview.result.wet().size()+" marked, current="+FluidPreview.guide);
    }
    boolean tick(Minecraft mc) {
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(stage==0) {
            pin=FluidPreview.keys().get(0).getDefaultKey();
            FluidPreview.keys().get(0).setKey(pin);FluidPreview.keys().get(1).setKey(FluidPreview.keys().get(1).getDefaultKey());net.minecraft.client.KeyMapping.resetMapping();
            s.execute(()->{
                var sp=s.getPlayerList().getPlayer(id);var w=sp.level();// The parity rooms occupy several stories. Keep the visual gutter in its own open sky.
                var o=new BlockPos(sp.blockPosition().getX(),160,sp.blockPosition().getZ());
                w.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,false,s);
                for(int x=-7;x<=7;x++)for(int z=-3;z<=3;z++)for(int y=-2;y<=0;y++) {
                    var b=o.offset(x,y,z);
                    var block=y<0?Blocks.SMOOTH_STONE:(Math.abs(x)==7||Math.abs(z)>=2)?Blocks.DEEPSLATE_TILES:Blocks.AIR;
                    w.setBlock(b,block.defaultBlockState(),2);
                }
                w.setBlockAndUpdate(o.offset(-5,0,0),Blocks.WATER.defaultBlockState());
                w.setBlockAndUpdate(o.offset(4,0,-1),Blocks.REDSTONE_WIRE.defaultBlockState());
                // Stand just outside the gutter to save the pour.
                w.setBlockAndUpdate(o.offset(3,1,2),Blocks.SMOOTH_STONE.defaultBlockState());
                // The unobstructed overview uses vanilla creative flight; a support block would hide the pour.
                sp.teleportTo(o.getX()+3.5,o.getY()+2,o.getZ()+2.45);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();base=o;
            });advance();return false;
        }
        if(base==null)return false;
        if(++wait>260)throw new AssertionError("Water gutter interaction failed at stage "+stage+
                    ", target="+FluidPreview.hover+" wanted="+base.east(3)+", cells="+FluidPreview.result.wet().size()+", inspected="+FluidPreview.guide);
        var target=base.east(3);var wanted=Terrain.pos(target);
        var aim=stage<=2?Vec3.atBottomCenterOf(target).add(0,-.015,0):Vec3.atCenterOf(base.offset(1,0,0));
        if(stage==3 && wait>15 && !FluidPreview.result.wet().isEmpty()) {
            var r=FluidPreview.result;
            if(best==null) {
                int longest=0;var eye=mc.player.getEyePosition();
                for(var p:r.wet().keySet()) {
                    var route=ForecastSurface.trace(r,p);
                    if(route.points().size()<=longest)continue;
                    Vec3 at=new Vec3(p.x()+.5,p.y()+ForecastSurface.height(r,p,.5,.5)-.01,p.z()+.5);
                    Vec3 delta=at.subtract(eye).normalize();
                    var actual=ForecastSurface.inspect(r,eye.x,eye.y,eye.z,delta.x,delta.y,delta.z,eye.distanceTo(at)+.2);
                    if(p.equals(actual)){best=p;longest=route.points().size();}
                }
                if(longest<2) best=null;
            }
            if(best!=null)aim=new Vec3(best.x()+.5,best.y()+ForecastSurface.height(r,best,.5,.5)-.02,best.z()+.5);
        }
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,aim);
        switch(stage) {
            case 1-> {
                if(wait<145 || !wanted.equals(FluidPreview.hover)) return false;
                var r=FluidPreview.result;
                if(r.wet().values().stream().noneMatch(Wet::wasWet) || r.wet().values().stream().noneMatch(w->!w.wasWet()) ||
                     r.wet().values().stream().noneMatch(Wet::atRisk))return false;
                shot(mc,"01-merge-and-washout");
                original=sample(mc,base);
                net.minecraft.client.KeyMapping.click(pin);advance();
            }
            case 2-> {
                if(!FluidPreview.SAVED.contains(wanted)||wait<5)return false;
                s.execute(()->{
                    var sp=s.getPlayerList().getPlayer(id);sp.getAbilities().flying=true;sp.onUpdateAbilities();sp.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);sp.inventoryMenu.broadcastChanges();
                    sp.teleportTo(base.getX()+1.6,base.getY()+5,base.getZ()+.6);
                });advance();
            }
            case 3-> {
                if(wait<45||FluidPreview.guide==null || FluidPreview.guide.points().size()<2)return false;
                if(original!=sample(mc,base))throw new AssertionError("The pinned bucket preview changed the real gutter");
                shot(mc,"02-pinned-current");
                s.execute(()->{var sp=s.getPlayerList().getPlayer(id);sp.getAbilities().flying=false;sp.onUpdateAbilities();sp.setItemInHand(InteractionHand.MAIN_HAND,
                     new ItemStack(Items.STICK));sp.inventoryMenu.broadcastChanges();});advance();
            }
            case 4->{
                if(wait<5||!mc.player.getMainHandItem().is(Items.STICK))return false;
                if(!FluidPreview.SAVED.contains(wanted)||!PreviewRenderer.active())throw new AssertionError("Switching tools erased the saved plan");
                net.minecraft.client.KeyMapping.click(FluidPreview.keys().get(1).getDefaultKey());advance();
            }
            case 5->{
                if(wait<4)return false;
                if(!FluidPreview.SAVED.isEmpty()||PreviewRenderer.active())throw new AssertionError("Clear left the saved preview visible");
                return true;
            }
        }
        return false;
    }
    private static long sample(Minecraft mc,BlockPos o) {
        long signature=7;
        for(int x=-6;x<=6;x++)for(int z=-1;z<=1;z++){
            var f=mc.level.getFluidState(o.offset(x,0,z));
            signature=signature*31+(f.isEmpty()?0:f.isSource()?8:f.isFalling()?9:f.getAmount());
        }return signature;
    }
}
