package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class ClientProbe implements ClientModInitializer {
    private static int frames;
    public static void rendered() { frames++; }
    static int renderedFrames(){return frames;}
    private static final long[] timings=new long[32768];
    private static int measured;
    public static void slice(long nanos){if(measured<timings.length)timings[measured++]=nanos;}
    private static String timing() {
        var times=java.util.Arrays.copyOf(timings,measured);java.util.Arrays.sort(times);
        return measured==0?"no visible survey":measured+" visible survey slices; median "+
            times[measured/2]/1000+" us, p95 "+times[Math.min(measured-1,measured*95/100)]/1000+" us, max "+times[measured-1]/1000+" us";
    }
    private final String[] cases={"flat floor","nearest drop","slab over one outlet","two-height spill","redstone washout","drop below the source","waterlogged slab source","two equally close outlets","source over open air"};
    private boolean started;
    private final MergeProbe merges=new MergeProbe();
    private final LiquidProbe liquids=new LiquidProbe();
    private final ExistingLiquidProbe existing=new ExistingLiquidProbe();
    private boolean existingDone;
    private boolean liquidsDone,modLiquidDone,controllerDone,mixedVisualDone;
    private final ControllerLiquidsProbe controller=new ControllerLiquidsProbe();
    private final MixedVisualProbe mixedVisual=new MixedVisualProbe();
    private final VirtualSolidProbe virtualSolid=new VirtualSolidProbe();
    private final AdaptiveReachProbe adaptive=new AdaptiveReachProbe();
    private boolean adaptiveDone;
    private final RealControllerProbe realController=new RealControllerProbe();
    private boolean realControllerDone;
    private boolean virtualSolidDone;
    private final ModLiquidProbe modLiquid=new ModLiquidProbe();
    private final VisualProbe visual=new VisualProbe();
    private final RedstoneClickProbe redstone=new RedstoneClickProbe();
    private final MultiPlanProbe plans=new MultiPlanProbe();
    private final HudPositionProbe hud=new HudPositionProbe();
    private boolean hudDone;
    private final OffhandProbe offhand=new OffhandProbe();
    private boolean handsDone,mergesDone,visualDone,plansDone,redstoneDone;
    private int index,tick,waited,keyStage,handStage,handTicks;
    private com.mojang.blaze3d.platform.InputConstants.Key addKey,clearKey;
    private BlockPos base;
    private volatile BlockPos origin;
    private volatile WaterSpread.Result expected;
    private volatile String checked;
    private volatile boolean pour;
    private final List<String> passed=new ArrayList<>();

    public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private static void require(boolean value,String error) { if (!value) throw new AssertionError(error); }
    private void tick(Minecraft mc) {
        if (!started && mc.gui.screen() instanceof TitleScreen && mc.gui.overlay()==null) {
            started=true; ClientTestWorld.open(mc); return;
        }
        if(mc.level==null||mc.player==null)return;
        if(!hudDone&&("all".equals(System.getProperty("fluid.preview.probe","all"))||"hud".equals(System.getProperty("fluid.preview.probe")))){
            hudDone=hud.tick(mc);
            if(hudDone&&"hud".equals(System.getProperty("fluid.preview.probe"))){System.out.println("FLUID PREVIEW PASS HUD");mc.stop();}
            return;
        }
        if(mc.gui.screen() instanceof OrderScreen screen){plans.orderScreen(mc,screen);return;}
        if(mc.gui.screen()!=null)return;
        mc.gui.toastManager().clear(); // Disposable fixtures unlock recipes; keep those toasts out of the screenshots.
        var server=mc.getSingleplayerServer(); if (server==null || server.isPublished()) throw new AssertionError("Local integrated world required");
        if("nativeflow".equals(System.getProperty("fluid.preview.probe"))){
            if(!realControllerDone)realControllerDone=realController.tick(mc);
            else if(adaptive.tick(mc)){System.out.println("FLUID PREVIEW PASS actual settle-first and rendered adaptive reach");mc.stop();}
            return;
        }
        if("realcontroller".equals(System.getProperty("fluid.preview.probe"))){
            if(realController.tick(mc)){System.out.println("FLUID PREVIEW PASS actual client settle-first controller");mc.stop();}return;
        }
        if("adaptive".equals(System.getProperty("fluid.preview.probe"))){
            if(adaptive.tick(mc)){System.out.println("FLUID PREVIEW PASS source-independent adaptive reach");mc.stop();}return;
        }
        if("controls".equals(System.getProperty("fluid.preview.probe"))){
            if(!controllerDone)controllerDone=controller.tick(mc);
            else if(!virtualSolidDone)virtualSolidDone=virtualSolid.tick(mc);
            else if(plans.tick(mc)){System.out.println("FLUID PREVIEW PASS pending indicator, dependent and ordinary K controls");mc.stop();}
            return;
        }
        if("virtualsolid".equals(System.getProperty("fluid.preview.probe"))){
            if(virtualSolid.tick(mc)){System.out.println("FLUID PREVIEW PASS virtual reaction support");mc.stop();}return;
        }
        if("mixedvisual".equals(System.getProperty("fluid.preview.probe"))){
            if(mixedVisual.tick(mc)){System.out.println("FLUID PREVIEW PASS mixed liquid visual");mc.stop();}return;
        }
        if("controller".equals(System.getProperty("fluid.preview.probe"))){
            if(controller.tick(mc)){System.out.println("FLUID PREVIEW PASS persistent tall and mixed plan");mc.stop();}return;
        }
        if("modded".equals(System.getProperty("fluid.preview.probe"))){
            if(modLiquid.tick(mc)){System.out.println("FLUID PREVIEW PASS registered modded liquid");mc.stop();}return;
        }
        if("existing".equals(System.getProperty("fluid.preview.probe"))){
            if(existing.tick(mc)){System.out.println("FLUID PREVIEW PASS native existing liquid settlement");mc.stop();}return;
        }
        if("liquids".equals(System.getProperty("fluid.preview.probe"))){
            if(liquids.tick(mc)){System.out.println("FLUID PREVIEW PASS native mixed liquids");mc.stop();}return;
        }
        if ("clicks".equals(System.getProperty("fluid.preview.probe"))) {
            if(!redstoneDone)redstoneDone=redstone.tick(mc);
            else if(offhand.tick(mc)){System.out.println("FLUID PREVIEW PASS native redstone and offhand clicks");mc.stop();}return;
        }
        if ("trace".equals(System.getProperty("fluid.preview.probe"))) {
            if(visual.tick(mc)){System.out.println("FLUID PREVIEW PASS native current trace");mc.stop();}return;
        }
        if ("visual".equals(System.getProperty("fluid.preview.probe"))) {
            if(!visualDone)visualDone=visual.tick(mc);
            else if(plans.tick(mc)){System.out.println("FLUID PREVIEW PASS visual workflow | "+timing());mc.stop();}return;
        }
        if ("plan".equals(System.getProperty("fluid.preview.probe"))) {
            if(plans.tick(mc)){System.out.println("FLUID PREVIEW PASS multi-source controls | "+timing());mc.stop();}return;
        }
        if ("merges".equals(System.getProperty("fluid.preview.probe"))) {
            if(merges.tick(mc)) {System.out.println("FLUID PREVIEW PASS native merge suite");mc.stop();}return;
        }
        if (index==cases.length) {
            if(!handsDone) handsDone=testHands(mc);
            else if(!mergesDone) mergesDone=merges.tick(mc);
            else if(!liquidsDone)liquidsDone=liquids.tick(mc);
            else if(!existingDone)existingDone=existing.tick(mc);
            else if(!modLiquidDone)modLiquidDone=modLiquid.tick(mc);
            else if(!controllerDone)controllerDone=controller.tick(mc);
            else if(!mixedVisualDone)mixedVisualDone=mixedVisual.tick(mc);
            else if(!virtualSolidDone)virtualSolidDone=virtualSolid.tick(mc);
            else if(!adaptiveDone)adaptiveDone=adaptive.tick(mc);
            else if(!realControllerDone)realControllerDone=realController.tick(mc);
            else if(!visualDone)visualDone=visual.tick(mc);
            else if(!plansDone)plansDone=plans.tick(mc);
            else if(!redstoneDone)redstoneDone=redstone.tick(mc);
            else if(offhand.tick(mc)) {
                System.out.println("FLUID PREVIEW PASS "+passed+" | rendered "+frames+" frames | bucket eligibility passed | "+timing());
                mc.stop();
            }
            return;
        }
        tick++;
        if (tick==1) {
            expected=null; checked=null; pour=false; origin=null; waited=0;
            if (index==0) {
                var screen=new Menu().getModConfigScreenFactory().create(mc.gui.screen());
                require(screen instanceof me.shedaniel.clothconfig2.gui.AbstractConfigScreen,"Cloth screen missing");
                require(FluidPreview.keys().size()==5,"Missing controls");
                base=mc.player.blockPosition().above(8); frames=0;
                addKey=FluidPreview.keys().get(0).getDefaultKey();
                clearKey=FluidPreview.keys().get(1).getDefaultKey();
                FluidPreview.keys().get(0).setKey(addKey); FluidPreview.keys().get(1).setKey(clearKey);
                net.minecraft.client.KeyMapping.resetMapping();
            }
            final var p=base.above(index*7);
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(mc.player.getUUID());
                make(sp.level(),p,index);
                if (index==8) wPerch(sp.level(),p);
                if (index==1) {
                    sp.level().setBlockAndUpdate(p.offset(0,1,-2),Blocks.STONE.defaultBlockState());
                    sp.teleportTo(p.getX()+.5,p.getY()+2,p.getZ()-1.6);
                } else sp.teleportTo(p.getX()+.5,p.getY(),p.getZ()-1.6);
                sp.getInventory().setItem(0,new ItemStack(Items.WATER_BUCKET)); sp.inventoryMenu.broadcastChanges();
                expected=full(p,sp.level()); origin=p;
            });
            return;
        }
        if (origin==null) return;
        var center=Vec3.atBottomCenterOf(origin).add(0,-.02,0);
        var second=origin.east();
        var aim=index==0 && keyStage>=1 && keyStage<=7 ? Vec3.atBottomCenterOf(second).add(0,-.02,0):center;
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES,aim);
        if (!pour && tick>24 && expected!=null && mc.player.getMainHandItem().getItem()==Items.WATER_BUCKET) {
            if (index==0) {
                if (keyStage==0 && (!Terrain.pos(origin).equals(FluidPreview.hover) || FluidPreview.result.wet().size()<5 || frames==0)) {
                    if(++waited>180) throw new AssertionError("Aiming a real bucket didn't render the floor: source="+FluidPreview.hover+" wanted="+origin+" result="+FluidPreview.result.wet().size()+" frames="+frames);
                    return;
                }
                if(keyStage==0) {
                    require(FluidPreview.result.wet().keySet().equals(expected.wet().keySet()),"The visible floor preview missed open floor: "+FluidPreview.result.wet().size()+"/"+expected.wet().size());
                    net.minecraft.client.Screenshot.grab(mc,false);
                    net.minecraft.client.KeyMapping.click(addKey); keyStage++; return;
                }
                if(keyStage==1) {require(FluidPreview.SAVED.contains(Terrain.pos(origin)),"Add key failed");keyStage++;return;}
                if(keyStage==2) {mc.gui.hud.toggle();net.minecraft.client.KeyMapping.click(clearKey);keyStage++;return;}
                if(keyStage==3) {
                    require(!FluidPreview.SAVED.isEmpty(),"F1 allowed clear");
                    mc.gui.hud.toggle();FluidPreview.CONFIG.enabled=false;
                    net.minecraft.client.KeyMapping.click(clearKey);keyStage++;return;
                }
                if(keyStage==4) {
                    require(!FluidPreview.SAVED.isEmpty(),"Disabled mod allowed clear");
                    FluidPreview.CONFIG.enabled=true;
                    net.minecraft.client.KeyMapping.click(clearKey);keyStage++;return;
                }
                if(keyStage==5||keyStage==6) {
                    require(FluidPreview.SAVED.isEmpty()==(keyStage==5),"Clear or undo failed");
                    net.minecraft.client.KeyMapping.click(FluidPreview.keys().get(keyStage-3).getDefaultKey());
                    keyStage++;return;
                }
                if(keyStage==7) {require(FluidPreview.SAVED.isEmpty(),"Redo failed");keyStage++;return;}
                if(!Terrain.pos(origin).equals(FluidPreview.hover))return;
                mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);
            } else {
                if (index==1) {
                    // Looking down into this channel from a perch leaves the nearer outlet visible.
                    var cells=FluidPreview.result.wet();
                    if (!Terrain.pos(origin).equals(FluidPreview.hover) || !cells.containsKey(Terrain.pos(origin.east(2).below()))) {
                        if (++waited<90) return;
                        throw new AssertionError("Aimed channel preview missed visible drop: "+cells);
                    }
                    require(!cells.containsKey(Terrain.pos(origin.west(2))),"Aimed preview sent flow to farther outlet");
                }
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(mc.player.getUUID());
                    var hit=new BlockHitResult(center, Direction.UP,origin.below(),false);
                    require(((BucketItem)Items.WATER_BUCKET).emptyContents(sp,sp.level(),origin,hit),"vanilla bucket refused source");
                });
            }
            pour=true; tick=25; return;
        }
        if (pour && tick==165) {
            var p=origin; var prediction=expected; final int fixture=index;
            server.execute(()->{
                var level=server.getPlayerList().getPlayer(mc.player.getUUID()).level();
                var mismatch=new ArrayList<String>(); int actual=0;
                for(int x=-5;x<=5;x++) for(int z=-4;z<=4;z++) for(int y=-2;y<=0;y++) {
                    var q=p.offset(x,y,z); var w=prediction.wet().get(Terrain.pos(q)); var f=level.getFluidState(q);
                    boolean water=f.getType()==Fluids.WATER; if(water) actual++;
                    if((w!=null)!=water || water&&(w.amount()!=f.getAmount()||w.falling()!=f.isFalling()))
                        mismatch.add(x+","+y+","+z+" predicted="+w+" actual="+f);
                }
                if(fixture==4 && !prediction.wet().get(Terrain.pos(p.east(2))).atRisk()) mismatch.add("wire not marked at risk");
                checked=cases[fixture]+": "+actual+" wet cells, "+mismatch.size()+" differences"+(mismatch.isEmpty()?"":" "+mismatch.stream().limit(12).toList());
            });
        }
        if(checked!=null) {
            String result=checked; checked=null; System.out.println("FLUID FIXTURE "+result);
            require(result.endsWith(", 0 differences") && !result.contains(": 0 wet cells,"),result);
            passed.add(result);
            index++;
            tick=0;
        } else if(tick>400) throw new AssertionError("Fixture timed out: "+cases[index]);
    }
    private boolean testHands(Minecraft mc) {
        BlockPos table=base.above(cases.length*7).below();
        var player=mc.player;
        var server=mc.getSingleplayerServer();
        if (handStage==0) {
            server.execute(()->{
                var sp=server.getPlayerList().getPlayer(player.getUUID());
                sp.level().setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
                sp.level().setBlockAndUpdate(table.north(2),Blocks.STONE.defaultBlockState());
                sp.teleportTo(table.getX()+.5,table.getY()+1,table.getZ()-1.6);
                sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WATER_BUCKET));
                sp.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
                sp.inventoryMenu.broadcastChanges();
            });
            handStage++;
            return false;
        }
        player.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(table).add(0,.499,0));
        boolean tableAimed=player.pick(player.blockInteractionRange(),1,false) instanceof BlockHitResult pick
                && pick.getBlockPos().equals(table) && pick.getDirection()==Direction.UP;
        handTicks++;
        if (handTicks<8) return false;
        require(handTicks<140,"Hand fixture timed out at stage "+handStage+"; aimed="+tableAimed+" source="+FluidPreview.hover);
        if (!tableAimed) return false;
        var predicted=Terrain.pos(table.above()).equals(FluidPreview.hover);
        switch (handStage) {
            case 1 -> {
                if (!player.getMainHandItem().is(Items.WATER_BUCKET) || player.isShiftKeyDown()) return false;
                require(!predicted,"A normal table click opens crafting; it does not pour water");
                mc.options.keyShift.setDown(true);
            }
            case 2 -> {
                if (!player.isShiftKeyDown() || !predicted) return false;
                var stack=player.getMainHandItem();
                player.getCooldowns().addCooldown(stack,100);
            }
            case 3 -> {
                require(!predicted,"Bucket on cooldown still has a target");
                player.getCooldowns().removeCooldown(player.getCooldowns().getCooldownGroup(player.getMainHandItem()));
                mc.options.keyShift.setDown(false);
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(player.getUUID());
                    sp.level().setBlockAndUpdate(table,Blocks.STONE.defaultBlockState());
                    sp.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                    sp.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.WATER_BUCKET));
                    sp.inventoryMenu.broadcastChanges();
                });
            }
            case 4 -> {
                if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().is(Items.WATER_BUCKET) || !predicted) return false;
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(player.getUUID());
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STONE));
                    sp.inventoryMenu.broadcastChanges();
                });
            }
            case 5 -> {
                if (!player.getMainHandItem().is(Items.STONE) || predicted) return false;
                require(player.getOffhandItem().is(Items.WATER_BUCKET),"Offhand test lost its bucket");
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(player.getUUID());
                    sp.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.DIAMOND_PICKAXE));
                    sp.inventoryMenu.broadcastChanges();
                });
            }
            case 6 -> {
                if (!player.getMainHandItem().is(Items.DIAMOND_PICKAXE) || !predicted) return false;
                FluidPreview.CONFIG.opacity=0;
            }
            case 7 -> {
                require(FluidPreview.result.wet().isEmpty(),"Hidden preview still ran a terrain survey");
                FluidPreview.CONFIG.opacity=40;
            }
            case 8 -> {
                if (FluidPreview.result.wet().isEmpty()) return false;
                return true;
            }
        }
        handStage++; handTicks=0;
        return false;
    }
    private static WaterSpread.Result full(BlockPos p,ServerLevel world) {
        return WaterSpread.predict(k->{
            var b=Terrain.block(k); return Terrain.classify(world,b,world.getBlockState(b));
        },Terrain.pos(p),15,5);
    }
    private static void wPerch(ServerLevel w,BlockPos o) {
        w.setBlockAndUpdate(o.offset(0,-1,-2),Blocks.STONE.defaultBlockState());
    }
    private static void make(ServerLevel w,BlockPos o,int fixture) {
        for(int x=-5;x<=5;x++) for(int z=-4;z<=4;z++) for(int y=-3;y<=2;y++) {
            boolean wall=y<0 || (Math.abs(x)==5 || Math.abs(z)==4) && y<=0;
            w.setBlock(o.offset(x,y,z),(wall?Blocks.STONE:Blocks.AIR).defaultBlockState(),3);
        }
        if(fixture==1 || fixture==2) {
            w.setBlockAndUpdate(o.offset(2,-1,0),Blocks.AIR.defaultBlockState());
            w.setBlockAndUpdate(o.offset(-3,-1,0),Blocks.AIR.defaultBlockState());
        }
        if(fixture==2) w.setBlockAndUpdate(o.offset(2,-1,0),Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM));
        if(fixture==3) for(int x=2;x<5;x++) for(int z=-3;z<=3;z++) for(int y=-2;y<0;y++)
            w.setBlockAndUpdate(o.offset(x,y,z),Blocks.AIR.defaultBlockState());
        if(fixture==5) w.setBlockAndUpdate(o.below(),Blocks.AIR.defaultBlockState());
        if(fixture==6) w.setBlockAndUpdate(o,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM));
        if(fixture==8) for(int x=-4;x<=4;x++) for(int z=-3;z<=3;z++) for(int y=-2;y<0;y++) w.setBlockAndUpdate(o.offset(x,y,z),Blocks.AIR.defaultBlockState());
        if(fixture==7) for(int x:new int[]{-2,2}) w.setBlockAndUpdate(o.offset(x,-1,0),Blocks.AIR.defaultBlockState());
        if(fixture==4) w.setBlockAndUpdate(o.east(2),Blocks.REDSTONE_WIRE.defaultBlockState());
    }
}
