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
    static final Set<WaterSpread.Pos> DAMS=new LinkedHashSet<>();
    static WaterSpread.Result result=WaterSpread.Result.EMPTY;
    static WaterSpread.Pos source, pinned;
    static boolean building,realTerrain;
    private static final Set<WaterSpread.Pos> observedBuilt=new java.util.HashSet<>();
    static ForecastSurface.Guide guide;
    private static WaterSpread.Result inspectedResult;
    private static WaterSpread.Pos inspectedCell;
    private static KeyMapping pin, dam;
    private static ClientLevel lastLevel;
    private static int refresh;
    private static boolean hadBucket,visibleThisHold,learnedPin,learnedBarrier,learnedTrace;
    private static long showKeysUntil;
    private static WaterSpread survey,withoutBarriers;
    private static WaterSpread.Result completedPlan;
    static BarrierComparison comparison=BarrierComparison.NONE;
    static final long SURVEY_SLICE_NS=2_000_000L;

    public void onInitializeClient() {
        var group=KeyMapping.Category.register(Identifier.fromNamespaceAndPath("fluid-preview","main"));
        pin=key("pin",InputConstants.KEY_K,group); dam=key("dam",InputConstants.UNKNOWN.getValue(),group);
        ForecastHud.register();
        ClientTickEvents.END_CLIENT_TICK.register(FluidPreview::tick);
    }
    private static KeyMapping key(String id,int defaultKey,KeyMapping.Category group) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fluid-preview."+id,defaultKey,group));
    }
    static List<KeyMapping> keys() { return List.of(pin,dam); }
    static void invalidate() { observedBuilt.clear(); refresh=0; survey=null; withoutBarriers=null; completedPlan=null; comparison=BarrierComparison.NONE; guide=null; inspectedResult=null; inspectedCell=null; }
    static void clear() {
        building=false;realTerrain=false; pinned=null; source=null; DAMS.clear(); result=WaterSpread.Result.EMPTY; invalidate();
    }
    private static boolean pressed(KeyMapping key) {
        boolean any=false; while (key.consumeClick()) any=true; return any;
    }
    private static void tick(Minecraft mc) {
        boolean pinClick=pressed(pin), damClick=pressed(dam);
        if (lastLevel!=mc.level) { clear(); hadBucket=false; lastLevel=mc.level; }
        if (mc.level==null || mc.player==null || mc.player.isSpectator() || !CONFIG.enabled) {
            clear(); hadBucket=false; return;
        }
        if (pinned!=null && mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(Terrain.block(pinned)))>24*24) clear();
        if(bucket(mc).isEmpty()) {
            var main=mc.player.getMainHandItem();
            boolean blocks=main.getItem() instanceof net.minecraft.world.item.BlockItem
                || main.isEmpty() && mc.player.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem;
            // Survival empties the selected slot when the last block is placed.
            // Keep an existing blueprint long enough to switch back to the bucket.
            boolean spentStack=building && main.isEmpty();
            if(pinned==null||DAMS.isEmpty()||!blocks&&!spentStack) { clear();hadBucket=false;return; }
            if(!building) {building=true;source=pinned;result=WaterSpread.Result.EMPTY;invalidate();}
            if(pinClick && !mc.player.isShiftKeyDown() && mc.gui.screen()==null && !mc.gui.hud.isHidden()) {
                if(conflicts(mc,pin))say(mc,"key_conflict");else {clear();say(mc,"unpin");}
            }
            return;
        }
        if(building){building=false;result=WaterSpread.Result.EMPTY;invalidate();}
        if(!hadBucket) {visibleThisHold=false;hadBucket=true;}
        if (mc.gui.screen()!=null || mc.gui.hud.isHidden() || CONFIG.opacity==0) { result=WaterSpread.Result.EMPTY; invalidate(); return; }
        var pick=mc.player.pick(mc.player.blockInteractionRange(),1,false);
        var hit=pick instanceof BlockHitResult b && b.getType()==HitResult.Type.BLOCK && !b.isWorldBorderHit()?b:null;
        if(hit!=null) {
            var eye=mc.player.getEyePosition();var end=hit.getLocation();
            if(!Sightline.loaded(eye.x,eye.z,end.x,end.z,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))hit=null;
        }
        var target=target(mc,hit);
        if(pinClick && conflicts(mc,pin)){say(mc,"key_conflict");pinClick=false;}
        if(damClick && conflicts(mc,dam)){say(mc,"key_conflict");damClick=false;}
        if(pinClick && pinned!=null && mc.player.isShiftKeyDown()) {pinClick=false;damClick=true;}
        if(pinClick || damClick)showKeysUntil=mc.level.getGameTime()+100;
        if (pinClick) {
            if (pinned!=null) { clear(); say(mc,"unpin"); }
            else if (target!=null) { pinned=target; learnedPin=true; invalidate(); say(mc,"pin"); }
        }
        if (damClick && pinned!=null && hit!=null) {
            var p=Terrain.pos(hit.getBlockPos().relative(hit.getDirection()));
            if (!p.equals(pinned) && Math.abs(p.x()-pinned.x())<=CONFIG.radius &&
                    Math.abs(p.z()-pinned.z())<=CONFIG.radius && Math.abs(p.y()-pinned.y())<=CONFIG.depth) {
                if (DAMS.remove(p)) { learnedBarrier=true; result=WaterSpread.Result.EMPTY; invalidate(); }
                else if (DAMS.size()<16 && Terrain.classify(mc.level,Terrain.block(p),mc.level.getBlockState(Terrain.block(p))).admitsFlow()) {
                    DAMS.add(p);realTerrain=false; learnedBarrier=true; result=WaterSpread.Result.EMPTY; invalidate();
                } else if (DAMS.size()>=16) say(mc,"dam_limit");
            }
        }
        var next=pinned!=null?pinned:target;
        if (next==null) { result=WaterSpread.Result.EMPTY; source=null; invalidate(); return; }
        if (!next.equals(source)) { source=next; result=WaterSpread.Result.EMPTY; invalidate(); }
        if (survey==null) {
            if (--refresh>0) { inspect(mc); return; }
            if (mc.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(next))) {
                result=WaterSpread.Result.EMPTY; refresh=10; return;
            }
            var terrain=new Terrain(mc.level,mc.player);
            WaterSpread.View view=terrain;
            if(!DAMS.isEmpty()) {
                var sampled=new java.util.HashMap<WaterSpread.Pos,WaterSpread.Cell>();
                view=p->{var cell=sampled.get(p);if(cell!=null)return cell;
                    if(sampled.size()>=1600)return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
                    cell=terrain.read(p);sampled.put(p,cell);
                    if(DAMS.contains(p) && fullBarrier(cell))observedBuilt.add(p);
                    return cell;};
                withoutBarriers=new WaterSpread(view,next,CONFIG.radius,CONFIG.depth,Set.of(),CONFIG.renewable);
            }
            survey=new WaterSpread(view,next,CONFIG.radius,CONFIG.depth,DAMS,CONFIG.renewable);
        }
        long deadline=System.nanoTime()+SURVEY_SLICE_NS;
        if(completedPlan==null)completedPlan=survey.advance(deadline);
        if(completedPlan!=null) {
            var alternative=withoutBarriers==null?null:withoutBarriers.advance(deadline);
            if(withoutBarriers==null || alternative!=null) {
                if(!observedBuilt.isEmpty() && DAMS.removeAll(observedBuilt)) {
                    // Once the real wall is visible, don't keep simulating an imaginary one
                    // in its place. A slab, fence or unseen cell is still a test barrier.
                    realTerrain=DAMS.isEmpty();result=WaterSpread.Result.EMPTY;invalidate();return;
                }
                var compare=alternative==null?BarrierComparison.NONE:BarrierComparison.between(alternative,completedPlan,DAMS);
                if(!completedPlan.equals(result)||!compare.equals(comparison))result=completedPlan;
                comparison=compare;completedPlan=null;survey=null;withoutBarriers=null;refresh=10;
                if(!visibleThisHold && (!result.wet().isEmpty()||!result.frozen().isEmpty())) {
                    visibleThisHold=true;showKeysUntil=mc.level.getGameTime()+120;
                }
            }
        }
        inspect(mc);
    }
    static boolean fullBarrier(WaterSpread.Cell cell) {
        return cell.faces()==0 && cell.water()==0 &&
                (cell.type()==WaterSpread.Type.WALL || cell.type()==WaterSpread.Type.BLUE_ICE);
    }
    private static void inspect(Minecraft mc) {
        if (pinned==null || !CONFIG.directions || result.wet().isEmpty()) {
            guide=null; inspectedCell=null; inspectedResult=null; return;
        }
        var player=mc.player;var eye=player.getEyePosition();var v=player.getViewVector(1);
        var hit=player.pick(24,1,false);
        double length=hit.getType()==HitResult.Type.MISS?24:Math.min(24,eye.distanceTo(hit.getLocation()));
        var cell=ForecastSurface.inspect(result,eye.x,eye.y,eye.z,v.x,v.y,v.z,length);
        if(cell!=null && !Sightline.loaded(eye.x,eye.z,cell.x()+.5,cell.z()+.5,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))cell=null;
        if(inspectedResult!=result || !java.util.Objects.equals(cell,inspectedCell)) {
            inspectedResult=result;inspectedCell=cell;guide=cell==null?null:ForecastSurface.trace(result,cell);
            if(guide!=null && !cell.equals(pinned) && guide.points().size()>1) learnedTrace=true;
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
        for(var other:mc.options.keyMappings)if(other!=binding && binding.same(other))return true;
        return false;
    }
    static Component keyHint(Minecraft mc) {
        if(!CONFIG.hints || mc.level==null)return null;
        if((pinned==null?learnedPin:learnedBarrier) && mc.level.getGameTime()>showKeysUntil)return null;
        if(pin.isUnbound() || conflicts(mc,pin))return Component.translatable("fluid-preview.hud.bind_pin");
        if(pinned==null)return Component.translatable("fluid-preview.hud.pin_key",pin.getTranslatedKeyMessage());
        if(!dam.isUnbound() && !conflicts(mc,dam))return Component.translatable("fluid-preview.hud.dam_key",dam.getTranslatedKeyMessage());
        return Component.translatable("fluid-preview.hud.shift_dam",mc.options.keyShift.getTranslatedKeyMessage(),pin.getTranslatedKeyMessage());
    }
    static boolean suggestTrace() {
        return CONFIG.hints && CONFIG.directions && pinned!=null && guide==null && !learnedTrace;
    }
    private static void say(Minecraft mc,String key) {
        if(CONFIG.summary && (key.equals("pin")||key.equals("unpin")))return;
        mc.gui.hud.setOverlayMessage(Component.translatable("fluid-preview.notice."+key),false);
    }
}
