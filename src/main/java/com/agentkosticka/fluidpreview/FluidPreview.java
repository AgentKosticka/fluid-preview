package com.agentkosticka.fluidpreview;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class FluidPreview implements ClientModInitializer {
    static final Path FILE=FabricLoader.getInstance().getConfigDir().resolve("fluid-preview.json");
    static final Settings CONFIG=Settings.load(FILE);
    static final Set<WaterSpread.Pos> DAMS=new LinkedHashSet<>();
    static WaterSpread.Result result=WaterSpread.Result.EMPTY;
    static WaterSpread.Pos source, pinned;
    private static KeyMapping pin, dam;
    private static ClientLevel lastLevel;
    private static int refresh;

    public void onInitializeClient() {
        var group=KeyMapping.Category.register(Identifier.fromNamespaceAndPath("fluid-preview","main"));
        pin=key("pin",group); dam=key("dam",group);
        ClientTickEvents.END_CLIENT_TICK.register(FluidPreview::tick);
    }
    private static KeyMapping key(String id, KeyMapping.Category group) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fluid-preview."+id,InputConstants.UNKNOWN.getValue(),group));
    }
    static List<KeyMapping> keys() { return List.of(pin,dam); }
    static void invalidate() { refresh=0; }
    static void clear() {
        pinned=null; source=null; DAMS.clear(); result=WaterSpread.Result.EMPTY; refresh=0;
    }
    private static boolean pressed(KeyMapping key) {
        boolean any=false; while (key.consumeClick()) any=true; return any;
    }
    private static void tick(Minecraft mc) {
        boolean pinClick=pressed(pin), damClick=pressed(dam);
        if (lastLevel!=mc.level) { clear(); lastLevel=mc.level; }
        if (mc.level==null || mc.player==null || mc.player.isSpectator() || !CONFIG.enabled
                || !bucketActive(mc)) {
            clear(); return;
        }
        if (mc.gui.screen()!=null) { result=WaterSpread.Result.EMPTY; invalidate(); return; }
        var pick=mc.player.pick(mc.player.blockInteractionRange(),1,false);
        var hit=pick instanceof BlockHitResult b && b.getType()==HitResult.Type.BLOCK && !b.isWorldBorderHit()?b:null;
        var target=target(mc,hit);
        if (pinClick) {
            if (pinned!=null) { clear(); say(mc,"unpin"); }
            else if (target!=null) { pinned=target; invalidate(); say(mc,"pin"); }
        }
        if (pinned!=null && mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(Terrain.block(pinned)))>24*24) clear();
        if (damClick && pinned!=null && hit!=null) {
            var p=Terrain.pos(hit.getBlockPos().relative(hit.getDirection()));
            if (!p.equals(pinned) && Math.abs(p.x()-pinned.x())<=CONFIG.radius &&
                    Math.abs(p.z()-pinned.z())<=CONFIG.radius && p.y()<=pinned.y() && p.y()>=pinned.y()-CONFIG.depth) {
                if (DAMS.remove(p)) invalidate();
                else if (DAMS.size()<16 && Terrain.classify(mc.level,Terrain.block(p),mc.level.getBlockState(Terrain.block(p))).admitsFlow()) {
                    DAMS.add(p); invalidate();
                } else if (DAMS.size()>=16) say(mc,"dam_limit");
            }
        }
        var next=pinned!=null?pinned:target;
        if (next==null) { result=WaterSpread.Result.EMPTY; source=null; return; }
        if (next.equals(source) && --refresh>0) return;
        source=next; refresh=10;
        if (mc.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(next))) {
            result=WaterSpread.Result.EMPTY; return;
        }
        result=WaterSpread.predict(new Terrain(mc.level,mc.player,DAMS),next,CONFIG.radius,CONFIG.depth);
    }
    private static boolean bucketActive(Minecraft mc) {
        var main=mc.player.getMainHandItem().getItem();
        return main==Items.WATER_BUCKET || main!=Items.SPONGE && mc.player.getOffhandItem().getItem()==Items.WATER_BUCKET;
    }
    private static WaterSpread.Pos target(Minecraft mc,BlockHitResult hit) {
        if (hit==null) return null;
        var p=hit.getBlockPos();
        var state=mc.level.getBlockState(p);
        if (!mc.player.isShiftKeyDown() && state.getBlock() instanceof AbstractCauldronBlock) return null;
        if (!mc.player.isShiftKeyDown() && state.getBlock() instanceof LiquidBlockContainer c
                && c.canPlaceLiquid(mc.player,mc.level,p,state,Fluids.WATER.getSource()))
            return state.getFluidState().isEmpty()?Terrain.pos(p):null;
        var adjacent=p.relative(hit.getDirection());
        if (!mc.level.hasChunkAt(adjacent) || !mc.level.isInsideBuildHeight(adjacent)) return null;
        var next=mc.level.getBlockState(adjacent);
        return next.isAir() || next.canBeReplaced(Fluids.WATER) ||
                next.getBlock() instanceof LiquidBlockContainer c && c.canPlaceLiquid(mc.player,mc.level,adjacent,next,Fluids.WATER.getSource())
                ? Terrain.pos(adjacent):null;
    }
    private static void say(Minecraft mc,String key) { mc.player.sendSystemMessage(Component.translatable("fluid-preview.notice."+key)); }
}
