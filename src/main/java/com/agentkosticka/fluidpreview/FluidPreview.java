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
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class FluidPreview implements ClientModInitializer {
    static final Path FILE=FabricLoader.getInstance().getConfigDir().resolve("fluid-preview.json");
    static final Settings CONFIG=Settings.load(FILE);
    static final Set<WaterSpread.Pos> SAVED=new LinkedHashSet<>();
    static WaterSpread.Result result=WaterSpread.Result.EMPTY;
    static WaterSpread.Pos hover;
    static List<WaterSpread.Pos> requested=List.of();
    static ForecastSurface.Guide guide;
    static boolean pending;
    private static WaterSpread.Result inspectedResult;
    private static WaterSpread.Pos inspectedCell;
    private static KeyMapping add,clear;
    private static ClientLevel lastLevel;
    private static int refresh;
    private static WaterSpread survey;
    static final long SURVEY_SLICE_NS=2_000_000L;

    public void onInitializeClient() {
        var group=KeyMapping.Category.register(Identifier.fromNamespaceAndPath("fluid-preview","main"));
        add=key("add",InputConstants.KEY_K,group);clear=key("clear",InputConstants.KEY_U,group);
        ForecastHud.register();
        ClientTickEvents.END_CLIENT_TICK.register(FluidPreview::tick);
    }
    private static KeyMapping key(String id,int defaultKey,KeyMapping.Category group) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fluid-preview."+id,defaultKey,group));
    }
    static List<KeyMapping> keys() { return List.of(add,clear); }
    static void invalidate() {
        refresh=0;survey=null;pending=false;guide=null;inspectedResult=null;inspectedCell=null;result=WaterSpread.Result.EMPTY;
    }
    static void reset() {
        SAVED.clear();hover=null;requested=List.of();invalidate();
    }
    private static boolean pressed(KeyMapping key) {
        boolean any=false;while(key.consumeClick())any=true;return any;
    }
    private static void tick(Minecraft mc) {
        boolean addClick=pressed(add),clearClick=pressed(clear);
        if(lastLevel!=mc.level) {reset();lastLevel=mc.level;}
        if(mc.level==null||mc.player==null){reset();return;}
        boolean cleared=false;
        if(clearClick&&mc.gui.screen()==null) {
            if(conflicts(mc,clear))say(mc,"key_conflict");
            else {SAVED.clear();invalidate();cleared=true;}
        }
        if(mc.player.isSpectator()||!CONFIG.enabled) {hover=null;requested=List.of();invalidate();return;}
        if(mc.gui.screen()!=null||mc.gui.hud.isHidden()||CONFIG.opacity==0) {
            hover=null;requested=List.of();invalidate();return;
        }
        var pick=mc.player.pick(mc.player.blockInteractionRange(),1,false);
        var hit=pick instanceof BlockHitResult b&&b.getType()==HitResult.Type.BLOCK&&!b.isWorldBorderHit()?b:null;
        if(hit!=null) {
            var eye=mc.player.getEyePosition();var end=hit.getLocation();
            if(!Sightline.loaded(eye.x,eye.z,end.x,end.z,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))hit=null;
        }
        var target=target(mc,hit);
        if(target!=null && mc.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(target)))target=null;
        if(addClick&&!cleared) {
            if(conflicts(mc,add))say(mc,"key_conflict");
            else if(target==null)say(mc,"no_target");
            else if(SAVED.contains(target))say(mc,"duplicate");
            else if(SAVED.size()>=WaterSpread.MAX_SOURCES)say(mc,"limit");
            else if(!new Terrain(mc.level,mc.player).read(target).uncertain()) {
                SAVED.add(target);invalidate();if(!CONFIG.summary)say(mc,"added");
            }else say(mc,"no_target");
        }
        // A saved plan persists while building, exploring, or holding an empty
        // bucket. The provisional pour is included only with a valid held bucket.
        hover=target==null||SAVED.contains(target)||SAVED.size()>=WaterSpread.MAX_SOURCES?null:target;
        var next=new java.util.ArrayList<>(SAVED);if(hover!=null)next.add(hover);
        var proposed=List.copyOf(next);
        if(!proposed.equals(requested)) {requested=proposed;invalidate();}
        if(requested.isEmpty())return;
        if(survey==null) {
            if(--refresh>0){inspect(mc);return;}
            var terrain=new Terrain(mc.level,mc.player);
            // The input list remains intact. Unknown/unloaded portions, including
            // distant saved sources, are explicitly reported rather than travelled
            // to, filled with fake air, or quietly deleted.
            var eye=mc.player.getEyePosition();
            survey=new WaterSpread(p->{
                if(eye.distanceToSqr(Vec3.atCenterOf(Terrain.block(p)))>32*32)
                    return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
                var cell=terrain.read(p);
                if(!cell.uncertain()&&proposed.contains(p)&&mc.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(p)))
                    return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
                return cell;
            },requested,CONFIG.radius,CONFIG.depth,CONFIG.renewable);
            pending=true;
        }
        var done=survey.advance(System.nanoTime()+SURVEY_SLICE_NS);
        if(done!=null) {
            if(!done.equals(result))result=done;
            survey=null;pending=false;refresh=10;
        }
        inspect(mc);
    }
    private static void inspect(Minecraft mc) {
        if (SAVED.isEmpty() || !CONFIG.directions || result.wet().isEmpty()) {
            guide=null; inspectedCell=null; inspectedResult=null; return;
        }
        var player=mc.player;var eye=player.getEyePosition();var v=player.getViewVector(1);
        var hit=player.pick(24,1,false);
        double length=hit.getType()==HitResult.Type.MISS?24:Math.min(24,eye.distanceTo(hit.getLocation()));
        var cell=ForecastSurface.inspect(result,eye.x,eye.y,eye.z,v.x,v.y,v.z,length);
        if(cell!=null && !Sightline.loaded(eye.x,eye.z,cell.x()+.5,cell.z()+.5,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))cell=null;
        if(inspectedResult!=result || !java.util.Objects.equals(cell,inspectedCell)) {
            inspectedResult=result;inspectedCell=cell;guide=cell==null?null:ForecastSurface.trace(result,cell);
        }
    }
    private static ItemStack bucket(Minecraft mc) {
        var main=mc.player.getMainHandItem();
        var off=mc.player.getOffhandItem();
        if (main.is(Items.WATER_BUCKET)) return main;
        if (!off.is(Items.WATER_BUCKET)) return ItemStack.EMPTY;
        // Standard picks, swords and sticks pass a normal click through. A block,
        // hoe or pickaxe with a custom use component might consume that click instead.
        boolean passiveTool=(main.is(ItemTags.PICKAXES) || main.is(ItemTags.SWORDS) || main.is(Items.STICK)) && main.getItem().getClass()==Item.class
                && !main.has(DataComponents.BLOCK_TRANSFORMER) && !main.has(DataComponents.CONSUMABLE)
                && !main.has(DataComponents.EQUIPPABLE) && !main.has(DataComponents.BLOCKS_ATTACKS)
                && !main.has(DataComponents.KINETIC_WEAPON);
        return main.isEmpty() || passiveTool ? off : ItemStack.EMPTY;
    }
    private static boolean handlesClick(Minecraft mc, BlockPos p, BlockState state) {
        // Never call a block's use handler to find out: it could open a menu or change the world.
        return state.getMenuProvider(mc.level,p)!=null || state.getBlock() instanceof AbstractCauldronBlock
                || state.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()
                || (state.is(BlockTags.TRAPDOORS) && !state.is(Blocks.IRON_TRAPDOOR)) || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.BUTTONS) || state.is(BlockTags.BEDS)
                || state.is(Blocks.LEVER) || state.is(Blocks.NOTE_BLOCK)
                || mc.player.mayBuild() && (state.is(Blocks.REPEATER)||state.is(Blocks.COMPARATOR)||state.is(Blocks.DAYLIGHT_DETECTOR))
                || state.is(Blocks.DECORATED_POT) || state.getBlock() instanceof net.minecraft.world.level.block.FlowerPotBlock pot && pot.getPotted()!=Blocks.AIR
                || state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE)>0;
    }
    private static WaterSpread.Pos target(Minecraft mc,BlockHitResult hit) {
        if (hit==null || mc.hitResult!=null && mc.hitResult.getType()==HitResult.Type.ENTITY) return null;
        var p=hit.getBlockPos();
        var adjacent=p.relative(hit.getDirection());
        var stack=bucket(mc);
        if (stack.isEmpty() || mc.player.getCooldowns().isOnCooldown(stack)
                || !mc.level.mayInteract(mc.player,p) || !mc.player.mayUseItemAt(adjacent,hit.getDirection(),stack))
            return null;
        var state=mc.level.getBlockState(p);
        if (!mc.player.isSecondaryUseActive() && handlesClick(mc,p,state)) return null;
        if (!mc.player.isShiftKeyDown() && state.getBlock() instanceof LiquidBlockContainer c
                && c.canPlaceLiquid(mc.player,mc.level,p,state,Fluids.WATER.getSource()))
            return state.getFluidState().isEmpty()?Terrain.pos(p):null;
        if (!mc.level.hasChunkAt(adjacent) || !mc.level.isInsideBuildHeight(adjacent)) return null;
        var next=mc.level.getBlockState(adjacent);
        return next.isAir() || next.canBeReplaced(Fluids.WATER) ||
                next.getBlock() instanceof LiquidBlockContainer c && c.canPlaceLiquid(mc.player,mc.level,adjacent,next,Fluids.WATER.getSource())
                ? Terrain.pos(adjacent):null;
    }
    private static boolean conflicts(Minecraft mc,KeyMapping binding) {
        for(var other:mc.options.keyMappings)if(other!=binding&&binding.same(other))return true;
        return false;
    }
    static List<Component> keyHints(Minecraft mc) {
        if(!CONFIG.hints)return List.of();
        var hints=new java.util.ArrayList<Component>();
        if(add.isUnbound()||conflicts(mc,add))hints.add(Component.translatable("fluid-preview.hud.bind_add"));
        else if(hover!=null&&SAVED.size()<WaterSpread.MAX_SOURCES)hints.add(Component.translatable("fluid-preview.hud.add_key",add.getTranslatedKeyMessage()));
        if(clear.isUnbound()||conflicts(mc,clear))hints.add(Component.translatable("fluid-preview.hud.bind_clear"));
        else if(!SAVED.isEmpty())hints.add(Component.translatable("fluid-preview.hud.clear_key",clear.getTranslatedKeyMessage()));
        return hints;
    }
    private static void say(Minecraft mc,String key) {
        mc.gui.hud.setOverlayMessage(Component.translatable("fluid-preview.notice."+key),false);
    }
}
