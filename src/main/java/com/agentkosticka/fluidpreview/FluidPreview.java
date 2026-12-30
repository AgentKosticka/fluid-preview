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
    private static final PlanHistory<WaterSpread.Pos,SavedLiquid> history=new PlanHistory<>();
    static final Set<WaterSpread.Pos> SAVED=history.view().keySet();
    private record SavedLiquid(Fluid fluid,LiquidProfile profile,WaterSpread.Pos support) {}
    private record Aim(WaterSpread.Pos pos,WaterSpread.Pos support) {}
    private static final Map<WaterSpread.Pos,SavedLiquid> savedLiquids=history.view();
    static WaterSpread.Result result=WaterSpread.Result.EMPTY;
    static WaterSpread.Pos hover;
    // A removed pour must not turn straight back into the ordinary bucket preview.
    private static WaterSpread.Pos aimedTarget,suppressedHover,suppressedSupport;
    private static Vec3 suppressedEye,suppressedDirection;
    private static WaterSpread.Reaction suppressedReaction;
    private static ItemStack aimedBucket=ItemStack.EMPTY;
    static List<WaterSpread.Pos> requested=List.of();
    static ForecastSurface.Guide guide;
    static boolean pending,updating,lastSeen,unsupportedHeld;
    private static WaterSpread.Result inspectedResult;
    private static WaterSpread.Pos inspectedCell;
    private static KeyMapping add,clear,undo,redo,order;
    private static ClientLevel lastLevel;
    private static long tickNumber;
    static long clientTick(){return tickNumber;}
    static final long SURVEY_SLICE_NS=2_000_000L;
    // The survey grows along known fluid paths; this is only an outer visibility
    // guard, not a shallow box around a bucket. No unloaded chunk is requested.
    private static final double MAX_VIEW_DISTANCE=160;
    private static final int MAX_REMEMBERED=16_000,MAX_EXPANDED_REMEMBERED=64_000;
    private static final int MAX_EXTENSION_ANCHORS=12;
    private static final RealForecast.Cache realForecasts=new RealForecast.Cache();
    private static final LinkedHashSet<WaterSpread.Pos> extensionAnchors=new LinkedHashSet<>();
    private static Set<WaterSpread.Pos> extendedSaved=Set.of();
    private static int expandedRadius,expandedDepth;
    private static long nextExtensionCheck;
    private static boolean reachDirty;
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
    private record Completed(Plan plan,WaterSpread.Result result,long finishedTick,boolean lastSeen,List<Component> names) {}
    static List<Component> washoutNames(){return displayed==null?List.of():displayed.names;}
    private static List<Component> namesFor(WaterSpread.Result forecast){
        var counts=new java.util.HashMap<Block,Integer>();
        for(var pos:forecast.washouts()){
            var block=observedBlocks.get(pos);
            if(block!=null)counts.merge(block,1,Integer::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<Block,Integer>comparingByValue().reversed()
                        .thenComparing(e->BuiltInRegistries.BLOCK.getKey(e.getKey()).toString()))
                .map(e->(Component)Component.literal(e.getValue()+" × ").append(e.getKey().getName()))
                .toList();
    }
    private record Job(Plan plan,RealForecast.Job survey) {}
    private static Completed baseline,displayed;
    private static Job job;

    public void onInitializeClient() {
        var group=KeyMapping.Category.register(Identifier.fromNamespaceAndPath("fluid-preview","main"));
        add=key("add",InputConstants.KEY_K,group);clear=key("clear",InputConstants.KEY_U,group);
        undo=key("undo",InputConstants.KEY_LBRACKET,group);
        redo=key("redo",InputConstants.KEY_RBRACKET,group);
        order=key("order",InputConstants.KEY_J,group);
        ForecastHud.register();
        PlanningIndicator.register();
        ClientTickEvents.END_CLIENT_TICK.register(FluidPreview::tick);
    }
    private static KeyMapping key(String id,int defaultKey,KeyMapping.Category group) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fluid-preview."+id,defaultKey,group));
    }
    static List<KeyMapping> keys() { return List.of(add,clear,undo,redo,order); }
    static String liquidId(WaterSpread.Pos p){return savedLiquids.get(p).profile.id();}
    static void applyDraft(List<WaterSpread.Pos> positions){
        if(history.applyDraft(positions)){clearSuppression();invalidate();}
    }
    static Set<WaterSpread.Pos> displaySaved() {return shownSaved;}
    static WaterSpread.Pos displayHover() {
        if(displayed==null||displayed.plan.aimed==null)return null;
        var pos=displayed.plan.aimed.pos();
        return Objects.equals(pos,suppressedHover)?null:pos;
    }
    private static void show(Completed complete) {
        // Old geometry may remain visible during a recalculation, but a
        // removed source must immediately lose its saved/aimed marker.
        var positions=new LinkedHashSet<WaterSpread.Pos>();
        if(complete!=null)for(var pour:complete.plan.saved)
            if(SAVED.contains(pour.pos()))positions.add(pour.pos());
        shownSaved=Set.copyOf(positions);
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
        baseline=null;realForecasts.clear();resetExtensions();
        if(SAVED.isEmpty()){remembered.clear();observedBlocks.clear();}
        // Config changes invalidate physics and geometry, not the actual
        // observations in a saved world session. Water renewal is recalculated
        // by the new survey using the current setting.
        hide();
    }
    static void reset() {
        history.reset();hover=null;aimedTarget=null;clearSuppression();aimedBucket=ItemStack.EMPTY;requested=List.of();invalidate();
    }
    private static void clearSuppression() {
        suppressedHover=null;suppressedSupport=null;suppressedEye=null;suppressedDirection=null;suppressedReaction=null;
    }
    private static boolean holdingSuppressionRay(Minecraft mc) {
        return suppressedEye!=null&&suppressedDirection!=null
                &&mc.player.getEyePosition().distanceToSqr(suppressedEye)<.0225
                &&mc.player.getViewVector(1).dot(suppressedDirection)>.9998;
    }
    private static final Map<WaterSpread.Pos,Block> observedBlocks=new java.util.HashMap<>();
    private static void remember(WaterSpread.Pos pos,Terrain.Sample sample) {
        var cell=sample.cell();
        if(cell.type()!=WaterSpread.Type.WASHABLE)observedBlocks.remove(pos);
        else observedBlocks.put(pos,sample.block());
        realForecasts.observe(pos,cell);
        if(cell.uncertain()) {
            // We have a newer visible observation, even if its custom fluid or
            // interaction is unsupported. Do not retain a formerly known cell.
            remembered.remove(pos);return;
        }
        remembered.put(pos,cell);
        if(remembered.size()>(extensionAnchors.isEmpty()?MAX_REMEMBERED:MAX_EXPANDED_REMEMBERED)) {
            var it=remembered.keySet().iterator();
            while(it.hasNext()) {
                var key=it.next();
                if(!SAVED.contains(key)) {it.remove();observedBlocks.remove(key);break;}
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
            if(current!=null)pours.add(new WaterSpread.Pour(pos,current,stored.support));
        }
        return List.copyOf(pours);
    }
    private static boolean legalWater(Minecraft mc,WaterSpread.Pos pos,LiquidProfile profile) {
        return !water(profile)||!mc.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES,Terrain.block(pos));
    }
    private static WaterSpread.Pos scopeCentre(WaterSpread.Pos p) {
        return new WaterSpread.Pos(Math.floorDiv(p.x(),4)*4+2,Math.floorDiv(p.y(),4)*4+2,Math.floorDiv(p.z(),4)*4+2);
    }
    private static void resetExtensions() {
        extensionAnchors.clear();extendedSaved=Set.of();expandedRadius=expandedDepth=0;
        nextExtensionCheck=0;reachDirty=false;
    }
    static int extensionCount(){return extensionAnchors.size();}
    static long realBaselineBuilds(){return realForecasts.builds();}
    private static int refreshDelay(Completed complete) {
        if(complete==null)return 10;
        int cells=complete.result.surface().size()+complete.result.oldSurface().size();
        return Math.clamp(10+cells/256,10,80);
    }
    private static void checkFocusedEdit(Minecraft mc) {
        if(job!=null||remembered.isEmpty()||tickNumber%4!=0
                ||!(mc.hitResult instanceof BlockHitResult hit))return;
        var terrain=new Terrain(mc.level,mc.player,CONFIG.renewable,CONFIG.renewableLava);
        var p=new WaterSpread.Pos(hit.getBlockPos().getX(),hit.getBlockPos().getY(),hit.getBlockPos().getZ());
        var positions=new ArrayList<WaterSpread.Pos>();positions.add(p);
        for(var direction:WaterSpread.Step.values())positions.add(p.step(direction));
        long deadline=System.nanoTime()+SURVEY_SLICE_NS;
        for(var candidate:positions){
            var old=remembered.get(candidate);
            if(old!=null){
                var seen=terrain.sample(candidate);
                if(seen.observed()&&(!old.equals(seen.cell())||
                        old.type()==WaterSpread.Type.WASHABLE&&observedBlocks.get(candidate)!=seen.block())){
                    remember(candidate,seen);reachDirty=true;
                }
            }
            if(System.nanoTime()>=deadline)return;
        }
    }
    private static void considerExtension(Minecraft mc) {
        if(!SAVED.containsAll(extendedSaved)){
            resetExtensions();realForecasts.clear();reachDirty=true;job=null;
        }
        if(SAVED.isEmpty()||displayed==null||!displaySaved().equals(SAVED)||job!=null
                ||result.frontier().isEmpty()&&result.uncertainEdges().isEmpty()
                ||tickNumber<nextExtensionCheck)return;
        nextExtensionCheck=tickNumber+10;
        var eye=mc.player.getEyePosition();var direction=mc.player.getViewVector(1);
        // Select a handful of nearby/aimed frontier cells first. Merely being
        // inside a larger arbitrary box never authorizes a hidden-terrain read.
        var candidates=new ArrayList<Map.Entry<WaterSpread.Pos,Double>>();
        var edges=new LinkedHashSet<>(result.frontier());edges.addAll(result.uncertainEdges());
        for(var p:edges) {
            boolean geometry=result.frontier().contains(p)&&extensionAnchors.size()<MAX_EXTENSION_ANCHORS;
            if(geometry)for(var a:extensionAnchors)if(Math.abs(a.x()-p.x())+Math.abs(a.y()-p.y())+Math.abs(a.z()-p.z())<8){geometry=false;break;}
            if(!geometry&&!result.uncertainEdges().contains(p))continue;
            Vec3 delta=Vec3.atCenterOf(Terrain.block(p)).subtract(eye);
            double distance=delta.lengthSqr();
            if(distance>96*96||distance>24*24&&delta.normalize().dot(direction)<.96)continue;
            int index=0;
            while(index<candidates.size()&&candidates.get(index).getValue()<=distance)index++;
            if(index<4){
                candidates.add(index,Map.entry(p,distance));
                if(candidates.size()>4)candidates.removeLast();
            }
        }
        if(candidates.isEmpty())return;
        var terrain=new Terrain(mc.level,mc.player,CONFIG.renewable,CONFIG.renewableLava);
        long deadline=System.nanoTime()+SURVEY_SLICE_NS;
        for(var choice:candidates) {
            var p=choice.getKey();var observed=terrain.sample(p);
            if(!observed.observed()||observed.cell().uncertain())continue;
            remember(p,observed);
            boolean geometry=result.frontier().contains(p)&&extensionAnchors.size()<MAX_EXTENSION_ANCHORS;
            if(geometry)for(var a:extensionAnchors)if(Math.abs(a.x()-p.x())+Math.abs(a.y()-p.y())+Math.abs(a.z()-p.z())<8){geometry=false;break;}
            if(geometry){
                // The new anchor shifts the domain downstream; unlike merely
                // increasing the old source's reach this can follow a long river.
                extensionAnchors.add(p);extendedSaved=Set.copyOf(SAVED);
                expandedRadius=Math.min(64,Math.max(CONFIG.radius*2,expandedRadius+8));
                expandedDepth=Math.min(256,Math.max(CONFIG.depth*2,expandedDepth+48));
                reachDirty=true;realForecasts.clear();
                return;
            }
            // An occlusion edge alone shouldn't raise the reach caps. It
            // warrants fresh work only when approaching it reveals new data.
            for(var side:WaterSpread.Step.values()) {
                var n=p.step(side);var prior=remembered.get(n);var seen=terrain.sample(n);
                if(seen.observed()&&!seen.cell().uncertain()&&(prior==null||!prior.equals(seen.cell()))){
                    remember(n,seen);reachDirty=true;realForecasts.clear();return;
                }
                if(System.nanoTime()>=deadline)return;
            }
            if(System.nanoTime()>=deadline)return;
        }
    }
    private static Job survey(Minecraft mc,Plan plan) {
        var terrain=new Terrain(mc.level,mc.player,CONFIG.renewable,CONFIG.renewableLava);
        var anchors=new LinkedHashSet<WaterSpread.Pos>();
        for(var pour:plan.saved)anchors.add(pour.pos());
        anchors.addAll(extensionAnchors);
        // Nearby aim positions share the same actual baseline. A saved-only
        // job also reserves the currently aimed region, so subsequent hover
        // calculations can reuse the work already started.
        var focus=plan.aimed==null?hover:plan.aimed.pos();
        if(focus!=null)anchors.add(scopeCentre(focus));
        if(anchors.isEmpty())for(var pour:plan.pours())anchors.add(pour.pos());
        boolean expanded=!extensionAnchors.isEmpty();
        var scope=new RealForecast.Scope(List.copyOf(anchors),
                Math.min(expanded?64:32,Math.max(CONFIG.radius,expandedRadius)+3),
                Math.min(expanded?256:128,Math.max(CONFIG.depth,expandedDepth)+3),
                CONFIG.renewable,CONFIG.renewableLava,expanded,!plan.saved.isEmpty());
        RealForecast.Observer observer=p->{
            var eye=mc.player.getEyePosition();
            if(eye.distanceToSqr(Vec3.atCenterOf(Terrain.block(p)))<=MAX_VIEW_DISTANCE*MAX_VIEW_DISTANCE) {
                var sample=terrain.sample(p);
                if(sample.observed()) {
                    remember(p,sample);
                    return new RealForecast.Observation(sample.cell(),false);
                }
            }
            if(scope.allowRemembered()) {
                var old=remembered.get(p);
                if(old!=null)return new RealForecast.Observation(currentRules(old),true);
            }
            return new RealForecast.Observation(WaterSpread.Cell.of(WaterSpread.Type.UNKNOWN),false);
        };
        var solver=new RealForecast.Job(realForecasts,scope,mc.player,plan.pours(),observer,()->{
            var seeds=new ArrayList<WaterSpread.Pos>();
            for(var entry:remembered.entrySet())if(!entry.getValue().uncertain()&&entry.getValue().water()>0&&scope.contains(entry.getKey()))
                seeds.add(entry.getKey());
            return seeds;
        },()->tickNumber,()->{
            var eye=mc.player.getEyePosition();
            return new RealForecast.Eye(eye.x,eye.y,eye.z);
        },CONFIG.sequential);
        return new Job(plan,solver);
    }
    private static boolean same(Completed complete,Plan plan) {
        return complete!=null&&complete.plan.equals(plan);
    }
    private static void tick(Minecraft mc) {
        tickNumber++;
        boolean addClick=pressed(add);
        KeyMapping action=null;
        if(pressed(order))action=order;
        if(pressed(undo))action=undo;
        if(pressed(redo))action=redo;
        if(pressed(clear))action=clear;
        if(lastLevel!=mc.level) {reset();lastLevel=mc.level;}
        if(mc.level==null||mc.player==null){reset();return;}
        if(mc.player.isSpectator()||!CONFIG.enabled
                ||mc.gui.screen()!=null||mc.gui.hud.isHidden()||CONFIG.opacity==0) {
            hover=null;aimedTarget=null;aimedBucket=ItemStack.EMPTY;requested=List.of();hide();return;
        }
        if(action!=null) {
            if(conflicts(mc,action))say(mc,"key_conflict");
            else if(action==order) {
                if(!SAVED.isEmpty()){
                    mc.gui.setScreen(new OrderScreen(List.copyOf(SAVED)));
                    return;
                }
                say(mc,"empty");
            } else if(action==clear) {
                history.clear();
                clearSuppression();
                invalidate();
            } else if(history.step(action==redo)) {
                clearSuppression();
                invalidate();
                say(mc,action==redo?"redone":"undone");
            } else say(mc,action==redo?"no_redo":"no_undo");
        }
        var stack=bucket(mc);
        var liquid=LiquidRegistry.fluid(stack);
        var profile=liquid==null||liquid==Fluids.EMPTY||!LiquidRegistry.standardBucket(stack)
                ?null:LiquidRegistry.profile(liquid,mc.level,CONFIG.renewable,CONFIG.renewableLava);
        unsupportedHeld=!stack.isEmpty()&&profile==null;
        if(profile==null&&SAVED.isEmpty()&&!addClick&&requested.isEmpty()&&suppressedHover==null)return;
        var pick=profile==null?null:mc.player.pick(mc.player.blockInteractionRange(),1,false);
        var hit=pick instanceof BlockHitResult b&&b.getType()==HitResult.Type.BLOCK&&!b.isWorldBorderHit()?b:null;
        if(hit!=null) {
            var eye=mc.player.getEyePosition();var end=hit.getLocation();
            if(!Sightline.loaded(eye.x,eye.z,end.x,end.z,(x,z)->mc.level.hasChunkAt(x<<4,z<<4)))hit=null;
        }
        Aim aim=null;
        if(profile!=null) {
            var virtual=virtualSupport(mc,pick,stack,liquid);
            if(virtual!=null)aim=virtual;
            else {
                var occupied=hit==null?null:Terrain.pos(hit.getBlockPos());
                if(occupied!=null&&SAVED.contains(occupied)&&
                        (result.blockedSources().contains(occupied)||result.unknownSources().contains(occupied)))
                    aim=new Aim(occupied,null);
                else {
                    var real=target(mc,hit,stack,liquid);
                    if(real!=null)aim=new Aim(real,null);
                }
            }
        }
        var target=aim==null?null:aim.pos;
        if(target!=null&&!SAVED.contains(target)&&!legalWater(mc,target,profile)){target=null;aim=null;}
        if(suppressedHover!=null&&!Objects.equals(target,suppressedHover)) {
            // A virtual face can briefly cease to resolve while the saved
            // plan settles again. That is not an aim change by the player.
            if(profile!=null&&holdingSuppressionRay(mc)){aim=null;target=null;}
            else clearSuppression();
        }
        aimedTarget=target;
        if(addClick&&action==null) {
            if(conflicts(mc,add))say(mc,"key_conflict");
            else if(unsupportedHeld)say(mc,"unsupported_liquid");
            else if(target==null)say(mc,"no_target");
            else if(SAVED.contains(target)) {
                history.remove(target);
                suppressedHover=target;suppressedSupport=aim.support;
                suppressedReaction=suppressedSupport==null?null:result.reactions().get(suppressedSupport);
                suppressedEye=mc.player.getEyePosition();suppressedDirection=mc.player.getViewVector(1);
                invalidate();
                if(!CONFIG.summary||SAVED.isEmpty())say(mc,"removed");
            }
            else if(SAVED.size()>=WaterSpread.MAX_SOURCES)say(mc,"limit");
            else {
                var inspected=new Terrain(mc.level,mc.player,CONFIG.renewable,CONFIG.renewableLava).sample(target);
                if(!inspected.observed()||inspected.cell().uncertain())say(mc,"no_target");
                else {
                    history.add(target,new SavedLiquid(liquid,profile,aim.support));clearSuppression();
                    // A newly saved origin is already an actual observation.
                    // Preserve it even if the player immediately turns away
                    // before a multi-source solver has time to reach that seed.
                    remember(target,inspected);
                    job=null;
                    // Saving the currently displayed combined pour changes a
                    // source marker, not its hydraulics. Promote that exact
                    // completed calculation immediately instead of blanking it.
                    var promoted=new Plan(savedPours(mc.level),null);
                    if(displayed!=null&&displayed.plan.pours().equals(promoted.pours())) {
                        baseline=new Completed(promoted,displayed.result,displayed.finishedTick,displayed.lastSeen,displayed.names);
                        show(baseline);
                    }
                    if(!CONFIG.summary)say(mc,"added");
                }
            }
        }
        hover=target==null||Objects.equals(target,suppressedHover)||SAVED.contains(target)||SAVED.size()>=WaterSpread.MAX_SOURCES?null:target;
        aimedBucket=hover==null?ItemStack.EMPTY:stack;
        var basePlan=new Plan(savedPours(mc.level),null);
        var wanted=hover==null?basePlan:new Plan(basePlan.saved,new WaterSpread.Pour(hover,profile,aim.support));
        requested=wanted.pours().stream().map(WaterSpread.Pour::pos).toList();
        if(requested.isEmpty()) {
            boolean unsupported=unsupportedHeld;
            invalidate();
            unsupportedHeld=unsupported;return;
        }

        checkFocusedEdit(mc);
        considerExtension(mc);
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
            if(reachDirty){job=survey(mc,hasSaved?basePlan:wanted);reachDirty=false;}
            else if(hasSaved&&!same(baseline,basePlan))job=survey(mc,basePlan);
            else if(wanted.aimed==null) {
                if(!same(baseline,basePlan)||tickNumber-baseline.finishedTick>=refreshDelay(baseline))job=survey(mc,basePlan);
            } else if(hasSaved&&tickNumber-baseline.finishedTick>=Math.max(30,refreshDelay(baseline)*2)) {
                // A continually moving aim must not starve the saved baseline.
                // Keep any completed combined overlay while refreshing it.
                job=survey(mc,basePlan);
            } else if(!same(displayed,wanted)||tickNumber-displayed.finishedTick>=refreshDelay(displayed))job=survey(mc,wanted);
        }
        if(job!=null) {
            var done=job.survey.advance(System.nanoTime()+SURVEY_SLICE_NS);
            if(done!=null) {
                var complete=new Completed(job.plan,done,tickNumber,job.survey.lastSeen(),namesFor(done));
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
    static boolean calculating() {
        // There can be a one-tick gap between finishing a saved-only survey
        // and starting the requested combined forecast.
        return !requested.isEmpty()&&(pending||updating);
    }
    static ItemStack calculatingBucket() {return aimedBucket;}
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
    /**
     * A reaction established by settled real liquids or earlier saved pours
     * is a valid construction prerequisite. An ordinary moving hover cannot
     * create a support that disappears as soon as the player aims at it.
     * The same block-ray hit used by real bucket placement wins any tie.
     */
    private static Aim virtualSupport(Minecraft mc,HitResult real,ItemStack stack,Fluid fluid) {
        if(mc.hitResult!=null&&mc.hitResult.getType()==HitResult.Type.ENTITY
                ||mc.player.getCooldowns().isOnCooldown(stack))return null;
        boolean current=same(baseline,new Plan(savedPours(mc.level),null));
        var solids=new LinkedHashMap<WaterSpread.Pos,WaterSpread.Reaction>();
        // Real baseline reactions do not depend on the previously aimed pour.
        for(var entry:result.baselineReactions().entrySet())
            if(result.reactions().get(entry.getKey())==entry.getValue())solids.put(entry.getKey(),entry.getValue());
        if(current)for(var entry:baseline.result.reactions().entrySet())
            if(result.reactions().get(entry.getKey())==entry.getValue())solids.put(entry.getKey(),entry.getValue());
        // Retain only the just-removed support on an unchanged ray. The
        // engine will validate that prerequisite again if K restores it,
        // even if the last saved pour left no displayed overlay.
        boolean restoring=suppressedSupport!=null&&suppressedReaction!=null&&holdingSuppressionRay(mc);
        if(restoring)solids.putIfAbsent(suppressedSupport,suppressedReaction);
        if(solids.isEmpty())return null;
        var eye=mc.player.getEyePosition();var direction=mc.player.getViewVector(1);
        double reach=mc.player.blockInteractionRange();
        if(real.getType()!=HitResult.Type.MISS)reach=Math.min(reach,eye.distanceTo(real.getLocation()));
        var virtual=VirtualSolidHit.nearest(solids,eye.x,eye.y,eye.z,direction.x,direction.y,direction.z,reach,
                (x,z)->mc.level.hasChunkAt(x<<4,z<<4));
        if(virtual==null)return null;
        var support=Terrain.block(virtual.pos());
        var face=net.minecraft.core.Direction.valueOf(virtual.face().name());
        var adjacent=support.relative(face);
        var pos=Terrain.pos(adjacent);
        // Only the just-removed pour can be toggled back while the updated
        // saved-only forecast is pending; no new support is inferred.
        boolean natural=result.baselineReactions().get(virtual.pos())==solids.get(virtual.pos());
        if(!current&&!natural&&!pos.equals(suppressedHover))return null;
        if(solids.containsKey(pos)||!mc.level.hasChunkAt(adjacent)||!mc.level.isInsideBuildHeight(adjacent)
                ||!mc.level.mayInteract(mc.player,support)||!mc.player.mayUseItemAt(adjacent,face,stack))return new Aim(null,virtual.pos());
        var next=mc.level.getBlockState(adjacent);
        if(!(next.isAir()||LiquidRegistry.canReplaceWithFluid(next,fluid)||LiquidRegistry.canContain(mc.level,adjacent,next,fluid)))return new Aim(null,virtual.pos());
        return new Aim(pos,virtual.pos());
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
        else if(aimedTarget!=null&&SAVED.contains(aimedTarget))
            hints.add(Component.translatable("fluid-preview.hud.remove_key",add.getTranslatedKeyMessage()));
        else if(aimedTarget!=null&&SAVED.size()<WaterSpread.MAX_SOURCES)
            hints.add(Component.translatable("fluid-preview.hud.add_key",add.getTranslatedKeyMessage()));
        if(!SAVED.isEmpty()&&!order.isUnbound()&&!conflicts(mc,order))
            hints.add(Component.translatable("fluid-preview.hud.order",order.getTranslatedKeyMessage()));
        if(clear.isUnbound()||conflicts(mc,clear))hints.add(Component.translatable("fluid-preview.hud.bind_clear"));
        else if(!SAVED.isEmpty())hints.add(Component.translatable("fluid-preview.hud.clear_key",clear.getTranslatedKeyMessage()));
        return hints;
    }
    private static void say(Minecraft mc,String key) {
        mc.gui.hud.setOverlayMessage(Component.translatable("fluid-preview.notice."+key),false);
    }
}
