package com.agentkosticka.fluidpreview;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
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
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class FluidPreview implements ClientModInitializer {
    static final Path FILE=FabricLoader.getInstance().getConfigDir().resolve("fluid-preview.json");
    static final Settings CONFIG=Settings.load(FILE);
    static final Set<WaterSpread.Pos> SAVED=new LinkedHashSet<>();
    private record SavedLiquid(Fluid fluid,LiquidProfile profile) {}
    private static final Map<WaterSpread.Pos,SavedLiquid> savedLiquids=new LinkedHashMap<>();
    static WaterSpread.Result result=WaterSpread.Result.EMPTY;
    static WaterSpread.Pos hover;
    static List<WaterSpread.Pos> requested=List.of();
    static ForecastSurface.Guide guide;
    static boolean pending,updating,lastSeen,unsupportedHeld;
    private static WaterSpread.Result inspectedResult;
    private static WaterSpread.Pos inspectedCell;
    private static KeyMapping add,clear;
    private static ClientLevel lastLevel;
    private static long tickNumber;
    static final long SURVEY_SLICE_NS=2_000_000L;
    // The survey grows along known fluid paths; this is only an outer visibility
    // guard, not a shallow box around a bucket. No unloaded chunk is requested.
    private static final double MAX_VIEW_DISTANCE=160;
    private static final int MAX_REMEMBERED=16_000;
    // Session-local union of cells actually surveyed from a player's real eye.
    // It never reads newly hidden terrain. The result indicates when a cell
    // came from this last-seen snapshot rather than the current viewpoint.
    private static final LinkedHashMap<WaterSpread.Pos,WaterSpread.Cell> remembered=
            new LinkedHashMap<>(256,.75f,true);
    private static Set<WaterSpread.Pos> shownSaved=Set.of();

    private record Plan(List<WaterSpread.Pour> saved,WaterSpread.Pour aimed) {
        Plan {
            saved=List.copyOf(saved);
        }
        List<WaterSpread.Pour> pours() {
            if(aimed==null)return saved;
            var list=new ArrayList<>(saved);list.add(aimed);return List.copyOf(list);
        }
    }
    private record Completed(Plan plan,WaterSpread.Result result,long finishedTick,boolean lastSeen) {}
    private static final class SurveyMemory {
        boolean reused;
    }
    private record Job(Plan plan,WaterSpread survey,SurveyMemory memory) {}
    private static Completed baseline,displayed;
    private static Job job;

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
    static Set<WaterSpread.Pos> displaySaved() {return shownSaved;}
    static WaterSpread.Pos displayHover() {
        return displayed==null||displayed.plan.aimed==null?null:displayed.plan.aimed.pos();
    }
    private static void show(Completed complete) {
        if(displayed!=complete) {
            var positions=new LinkedHashSet<WaterSpread.Pos>();
            if(complete!=null)for(var pour:complete.plan.saved)positions.add(pour.pos());
            shownSaved=Set.copyOf(positions);
        }
        displayed=complete;
        lastSeen=complete!=null&&complete.lastSeen;
        var replacement=complete==null?WaterSpread.Result.EMPTY:complete.result;
        // The mesh builder caches by result identity. Identical refreshes should
        // not force it to rebuild the whole forecast.
        if(!replacement.equals(result))result=replacement;
        if(complete==null) {
            guide=null;inspectedResult=null;inspectedCell=null;
        }
    }
    private static void hide() {
        job=null;pending=false;updating=false;unsupportedHeld=false;show(null);
    }
    static void invalidate() {
        baseline=null;
        if(SAVED.isEmpty())remembered.clear();
        // Config changes invalidate physics and geometry, not the actual
        // observations in a saved world session. Water renewal is recalculated
        // by the new survey using the current setting.
        hide();
    }
    static void reset() {
        SAVED.clear();savedLiquids.clear();hover=null;requested=List.of();invalidate();
    }
    private static void remember(WaterSpread.Pos pos,WaterSpread.Cell cell) {
        if(cell.uncertain()) {
            // We have a newer visible observation, even if its custom fluid or
            // interaction is unsupported. Do not retain a formerly known cell.
            remembered.remove(pos);return;
        }
        remembered.put(pos,cell);
        if(remembered.size()>MAX_REMEMBERED) {
            var it=remembered.keySet().iterator();
            while(it.hasNext()) {
                if(!SAVED.contains(it.next())) {it.remove();break;}
            }
        }
    }
    private static boolean pressed(KeyMapping key) {
        boolean any=false;while(key.consumeClick())any=true;return any;
    }
    private static boolean water(LiquidProfile profile) {
        return profile.id().equals(LiquidProfile.WATER.id());
    }
    private static WaterSpread.Cell currentRules(WaterSpread.Cell cell) {
        var liquid=cell.liquid();
        if(liquid==null)return cell;
        var adjusted=water(liquid)?liquid.withRenewal(CONFIG.renewable):
                liquid.id().equals(LiquidProfile.LAVA_OVERWORLD.id())?liquid.withRenewal(CONFIG.renewableLava):liquid;
        if(adjusted==liquid)return cell;
        // A changed gamerule assumption changes the liquid profile, not the
        // physical shape or liquid levels that the player actually observed.
        return new WaterSpread.Cell(cell.type(),cell.faces(),cell.water(),cell.support(),cell.blocksCurrent(),
                cell.shape(),adjusted,cell.flammable(),cell.lavaWashable(),cell.blocksLavaFireSpread());
    }
    private static List<WaterSpread.Pour> savedPours(ClientLevel level) {
        var pours=new ArrayList<WaterSpread.Pour>(SAVED.size());
        for(var pos:SAVED) {
            var stored=savedLiquids.get(pos);
            if(stored==null)continue;
            var current=LiquidRegistry.profile(stored.fluid,level,CONFIG.renewable,CONFIG.renewableLava);
            // Profiles have already been validated when saved; re-read their
            // dimension/config parameters after a settings change.
            if(current!=null)pours.add(new WaterSpread.Pour(pos,current));
        }
        return List.copyOf(pours);
    }
    private static boolean legalWater(Minecraft mc,WaterSpread.Pos pos,LiquidProfile profile) {
        return !water(profile)||!mc.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(pos));
    }
    private static Job survey(Minecraft mc,Plan plan) {
        var level=mc.level;
        var terrain=new Terrain(level,mc.player,CONFIG.renewable,CONFIG.renewableLava);
        var pours=plan.pours();
        var climates=new LinkedHashMap<WaterSpread.Pos,LiquidProfile>();
        for(var pour:pours)climates.put(pour.pos(),pour.liquid());
        var memory=new SurveyMemory();
        var solver=WaterSpread.multi(p->{
            var eye=mc.player.getEyePosition();
            if(eye.distanceToSqr(Vec3.atCenterOf(Terrain.block(p)))<=MAX_VIEW_DISTANCE*MAX_VIEW_DISTANCE) {
                var sample=terrain.sample(p);
                if(sample.observed()) {
                    var cell=sample.cell();
                    remember(p,cell);
                    var planned=climates.get(p);
                    if(!cell.uncertain()&&planned!=null&&water(planned)
                            &&level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(p)))
                        return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
                    return cell;
                }
            }
            if(!plan.saved.isEmpty()) {
                var old=remembered.get(p);
                if(old!=null) {
                    memory.reused=true;
                    return currentRules(old);
                }
            }
            return WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN);
        },pours,CONFIG.radius,CONFIG.depth,CONFIG.renewable);
        return new Job(plan,solver,memory);
    }
    private static boolean same(Completed complete,Plan plan) {
        return complete!=null&&complete.plan.equals(plan);
    }
    private static void tick(Minecraft mc) {
        tickNumber++;
        boolean addClick=pressed(add),clearClick=pressed(clear);
        if(lastLevel!=mc.level) {reset();lastLevel=mc.level;}
        if(mc.level==null||mc.player==null){reset();return;}
        boolean cleared=false;
        if(clearClick&&mc.gui.screen()==null) {
            if(conflicts(mc,clear))say(mc,"key_conflict");
            else {SAVED.clear();savedLiquids.clear();invalidate();cleared=true;}
        }
        if(mc.player.isSpectator()||!CONFIG.enabled
                ||mc.gui.screen()!=null||mc.gui.hud.isHidden()||CONFIG.opacity==0) {
            hover=null;requested=List.of();hide();return;
        }

        var stack=bucket(mc);
        var liquid=LiquidRegistry.fluid(stack);
        var profile=liquid==null||liquid==Fluids.EMPTY||!LiquidRegistry.standardBucket(stack)
                ?null:LiquidRegistry.profile(liquid,mc.level,CONFIG.renewable,CONFIG.renewableLava);
        unsupportedHeld=!stack.isEmpty()&&profile==null;
        var pick=mc.player.pick(mc.player.blockInteractionRange(),1,false);
        var hit=pick instanceof BlockHitResult b&&b.getType()==HitResult.Type.BLOCK&&!b.isWorldBorderHit()?b:null;
        if(hit!=null) {
            var eye=mc.player.getEyePosition();var end=hit.getLocation();
            if(!Sightline.loaded(eye.x,eye.z,end.x,end.z,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))hit=null;
        }
        var target=profile==null?null:target(mc,hit,stack,liquid);
        if(target!=null&&!legalWater(mc,target,profile))target=null;
        if(addClick&&!cleared) {
            if(conflicts(mc,add))say(mc,"key_conflict");
            else if(unsupportedHeld)say(mc,"unsupported_liquid");
            else if(target==null)say(mc,"no_target");
            else if(SAVED.contains(target)) {
                var old=savedLiquids.get(target);
                say(mc,old!=null&&!old.profile.id().equals(profile.id())?"different_liquid":"duplicate");
            }
            else if(SAVED.size()>=WaterSpread.MAX_SOURCES)say(mc,"limit");
            else {
                var inspected=new Terrain(mc.level,mc.player,CONFIG.renewable,CONFIG.renewableLava).sample(target);
                if(!inspected.observed()||inspected.cell().uncertain())say(mc,"no_target");
                else {
                    SAVED.add(target);savedLiquids.put(target,new SavedLiquid(liquid,profile));
                    // A newly saved origin is already an actual observation.
                    // Preserve it even if the player immediately turns away
                    // before a multi-source solver has time to reach that seed.
                    remember(target,inspected.cell());
                    job=null;
                    // Saving the currently displayed combined pour changes a
                    // source marker, not its hydraulics. Promote that exact
                    // completed calculation immediately instead of blanking it.
                    var promoted=new Plan(savedPours(mc.level),null);
                    if(displayed!=null&&displayed.plan.pours().equals(promoted.pours())) {
                        baseline=new Completed(promoted,displayed.result,displayed.finishedTick,displayed.lastSeen);
                        show(baseline);
                    }
                    if(!CONFIG.summary)say(mc,"added");
                }
            }
        }
        hover=target==null||SAVED.contains(target)||SAVED.size()>=WaterSpread.MAX_SOURCES?null:target;
        var basePlan=new Plan(savedPours(mc.level),null);
        var wanted=hover==null?basePlan:new Plan(basePlan.saved,new WaterSpread.Pour(hover,profile));
        requested=wanted.pours().stream().map(WaterSpread.Pour::pos).toList();
        if(requested.isEmpty()) {
            boolean unsupported=unsupportedHeld;
            invalidate();
            unsupportedHeld=unsupported;return;
        }

        // A hover survey for an old aim can never be published. A saved-only
        // survey, however, keeps progressing while the cursor continually moves.
        if(job!=null&&!job.plan.equals(wanted)&&!job.plan.equals(basePlan))job=null;

        if(!same(displayed,wanted)) {
            if(same(baseline,basePlan))show(baseline);
            else if(baseline!=null)show(baseline);
            else if(displayed!=null&&displayed.plan.aimed!=null&&
                    (wanted.aimed==null||!wanted.aimed.liquid().id().equals(displayed.plan.aimed.liquid().id())))
                show(null);
        }
        if(job==null) {
            boolean hasSaved=!basePlan.saved.isEmpty();
            if(hasSaved&&!same(baseline,basePlan))job=survey(mc,basePlan);
            else if(wanted.aimed==null) {
                if(!same(baseline,basePlan)||tickNumber-baseline.finishedTick>=10)job=survey(mc,basePlan);
            } else if(hasSaved&&tickNumber-baseline.finishedTick>=30) {
                // A continually moving aim must not starve the saved baseline.
                // Keep any completed combined overlay while refreshing it.
                job=survey(mc,basePlan);
            } else if(!same(displayed,wanted)||tickNumber-displayed.finishedTick>=10)job=survey(mc,wanted);
        }
        if(job!=null) {
            var done=job.survey.advance(System.nanoTime()+SURVEY_SLICE_NS);
            if(done!=null) {
                var complete=new Completed(job.plan,done,tickNumber,job.memory.reused);
                boolean savedOnly=job.plan.aimed==null;
                job=null;
                if(savedOnly) {
                    baseline=complete;
                    if(wanted.aimed==null||!same(displayed,wanted))show(complete);
                } else if(complete.plan.equals(wanted))show(complete);
            }
        }
        pending=job!=null;
        // This is a semantic, not a frame-by-frame, indicator: ordinary
        // periodic refreshes of the same visible plan do not make HUD text jump.
        updating=!same(displayed,wanted);
        inspect(mc);
    }
    private static void inspect(Minecraft mc) {
        if (displaySaved().isEmpty() || !CONFIG.directions || result.wet().isEmpty()) {
            guide=null; inspectedCell=null; inspectedResult=null; return;
        }
        var player=mc.player;var eye=player.getEyePosition();var v=player.getViewVector(1);
        var hit=player.pick(64,1,false);
        double length=hit.getType()==HitResult.Type.MISS?64:Math.min(64,eye.distanceTo(hit.getLocation()));
        var cell=ForecastSurface.inspect(result,eye.x,eye.y,eye.z,v.x,v.y,v.z,length);
        if(cell!=null && !Sightline.loaded(eye.x,eye.z,cell.x()+.5,cell.z()+.5,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))cell=null;
        if(inspectedResult!=result || !Objects.equals(cell,inspectedCell)) {
            inspectedResult=result;inspectedCell=cell;guide=cell==null?null:ForecastSurface.trace(result,cell);
        }
    }
    private static boolean filledBucket(ItemStack stack) {
        if(stack.isEmpty()||!(stack.getItem() instanceof BucketItem))return false;
        // A custom subclass might override getContent or release an entity.
        // Recognize the held item, but never execute that custom callback
        // just to guess its fluid. Unsupported buckets get an explicit notice.
        if(!LiquidRegistry.standardBucket(stack))return !stack.is(Items.BUCKET);
        var fluid=LiquidRegistry.fluid(stack);
        return fluid!=null&&fluid!=Fluids.EMPTY;
    }
    private static ItemStack bucket(Minecraft mc) {
        var main=mc.player.getMainHandItem();
        var off=mc.player.getOffhandItem();
        if (filledBucket(main)) return main;
        if (!filledBucket(off)) return ItemStack.EMPTY;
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
        var block=state.getBlock();
        var id=BuiltInRegistries.BLOCK.getKey(block);
        boolean ordinary=block.getClass()==Block.class||block.getClass()==LiquidBlock.class;
        boolean vanilla=id!=null&&id.getNamespace().equals("minecraft")&&block.getClass().getName().startsWith("net.minecraft.");
        // Mods also register ordinary, inert Block instances. Those are safe
        // to aim at normally; unknown interactive subclasses need crouch.
        if(!ordinary&&!vanilla)return true;
        return state.getMenuProvider(mc.level,p)!=null || state.getBlock() instanceof AbstractCauldronBlock
                || state.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()
                || (state.is(BlockTags.TRAPDOORS) && !state.is(Blocks.IRON_TRAPDOOR)) || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.BUTTONS) || state.is(BlockTags.BEDS)
                || state.is(Blocks.LEVER) || state.is(Blocks.NOTE_BLOCK)
                || mc.player.mayBuild() && (state.is(Blocks.REPEATER)||state.is(Blocks.COMPARATOR)||state.is(Blocks.DAYLIGHT_DETECTOR))
                || state.is(Blocks.DECORATED_POT) || state.getBlock() instanceof net.minecraft.world.level.block.FlowerPotBlock pot && pot.getPotted()!=Blocks.AIR
                || state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE)>0;
    }
    private static WaterSpread.Pos target(Minecraft mc,BlockHitResult hit,ItemStack stack,Fluid fluid) {
        if (hit==null || mc.hitResult!=null && mc.hitResult.getType()==HitResult.Type.ENTITY) return null;
        var p=hit.getBlockPos();
        var adjacent=p.relative(hit.getDirection());
        if (stack.isEmpty() || mc.player.getCooldowns().isOnCooldown(stack)
                || !mc.level.mayInteract(mc.player,p) || !mc.player.mayUseItemAt(adjacent,hit.getDirection(),stack))
            return null;
        var state=mc.level.getBlockState(p);
        if (!mc.player.isSecondaryUseActive() && handlesClick(mc,p,state)) return null;
        if (!mc.player.isShiftKeyDown() && LiquidRegistry.canContain(mc.level,p,state,fluid))
            return state.getFluidState().isEmpty()?Terrain.pos(p):null;
        if (!mc.level.hasChunkAt(adjacent) || !mc.level.isInsideBuildHeight(adjacent)) return null;
        var next=mc.level.getBlockState(adjacent);
        return next.isAir() || LiquidRegistry.canReplaceWithFluid(next,fluid) ||
                LiquidRegistry.canContain(mc.level,adjacent,next,fluid)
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
