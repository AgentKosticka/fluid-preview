package com.agentkosticka.fluidpreview;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.PriorityQueue;
import java.util.Comparator;

/** Settled liquids after hypothetical buckets, using only the supplied read-only terrain survey. */
public final class WaterSpread {
    public enum Step {
        NORTH(0,0,-1), SOUTH(0,0,1), WEST(-1,0,0), EAST(1,0,0), DOWN(0,-1,0), UP(0,1,0);
        final int x,y,z;
        Step(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
        Step opposite(){return switch(this){case NORTH->SOUTH;case SOUTH->NORTH;case WEST->EAST;case EAST->WEST;case DOWN->UP;case UP->DOWN;};}
    }
    static final Step[] SIDES={Step.NORTH,Step.EAST,Step.SOUTH,Step.WEST};
    private static final Step[] NEIGHBOURS={Step.WEST,Step.EAST,Step.DOWN,Step.UP,Step.NORTH,Step.SOUTH};
    // LiquidBlock checks the cells opposite DOWN, SOUTH, NORTH, EAST, WEST.
    private static final Step[] LAVA_CONTACT={Step.UP,Step.NORTH,Step.SOUTH,Step.WEST,Step.EAST};
    static final int SOURCE=8,FALL=9;
    static int amount(int code){return Math.min(code,8);}
    public record Pos(int x,int y,int z){
        public Pos step(Step d){return new Pos(x+d.x,y+d.y,z+d.z);}
        Pos offset(int a,int b,int c){return new Pos(x+a,y+b,z+c);}
    }
    public record Pour(Pos pos,LiquidProfile liquid,Pos support){
        public Pour(Pos pos,LiquidProfile liquid){this(pos,liquid,null);}
    }
    public enum Type { AIR,WASHABLE,WALL,CONTAINER,BLUE_ICE,SOUL_SOIL,EXISTING_FLUID,UNKNOWN }
    public enum Reaction { OBSIDIAN,COBBLESTONE,STONE,BRITTLE_ICE,BASALT }
    public interface PartialShape {boolean seals(Step side,PartialShape neighbour);}
    public record Cell(Type type,int faces,int water,boolean support,boolean blocksCurrent,PartialShape shape,LiquidProfile liquid,
                       boolean flammable,boolean lavaWashable,boolean blocksLavaFireSpread) {
        public Cell(Type type,int faces,int water,boolean support,boolean blocksCurrent,PartialShape shape,LiquidProfile liquid,boolean flammable,boolean lavaWashable){
            this(type,faces,water,support,blocksCurrent,shape,liquid,flammable,lavaWashable,support);
        }
        public Cell(Type type,int faces,int water,boolean support,boolean blocksCurrent,PartialShape shape){
            this(type,faces,water,support,blocksCurrent,shape,water==0?null:LiquidProfile.WATER,false,type==Type.WASHABLE,support);
        }
        public Cell(Type type,int faces,int water,boolean support,boolean blocksCurrent){this(type,faces,water,support,blocksCurrent,null);}
        public Cell(Type type,int faces){this(type,faces,0,type==Type.WALL||type==Type.SOUL_SOIL,type==Type.WALL||type==Type.SOUL_SOIL);}
        public static Cell of(Type type){return new Cell(type,63);}
        static Cell water(int code){return liquid(code,LiquidProfile.WATER);}
        static Cell liquid(int code,LiquidProfile liquid){return new Cell(Type.AIR,63,code,false,false,null,code==0?null:liquid,false,false,false);}
        boolean open(Step d){return (faces&1<<d.ordinal())!=0;}
        boolean admitsFlow(){return type==Type.AIR||type==Type.WASHABLE;}
        boolean admits(LiquidProfile p){return type==Type.AIR||type==Type.WASHABLE&&(!p.hot()||lavaWashable);}
        boolean uncertain(){return type==Type.UNKNOWN||type==Type.EXISTING_FLUID;}
    }
    public interface View {Cell read(Pos p);}
    public record Current(int x,int z,boolean known) {
        static final Current UNKNOWN=new Current(0,0,false);
        boolean still(){return x==0&&z==0;}
        boolean sameHeading(Current other){return known==other.known&&(long)x*other.z==(long)z*other.x&&(still()?other.still():(long)x*other.x+(long)z*other.z>0);}
    }
    public record Wet(int code,int before,boolean atRisk,Current current,boolean turned,LiquidProfile liquid,LiquidProfile priorLiquid){
        public Wet(int code,int before,boolean atRisk,Current current,boolean turned){
            this(code,before,atRisk,current,turned,LiquidProfile.WATER,before==0?null:LiquidProfile.WATER);
        }
        public int amount(){return WaterSpread.amount(code);}
        public boolean falling(){return code==FALL;}
        boolean wasWet(){return before!=0;}
        boolean changed(){return code!=before||turned||!same(liquid,priorLiquid);}
    }
    public enum Dry {GROUND,BANK}
    public record Result(Map<Pos,Wet> wet,Map<Pos,Integer> drained,Set<Pos> frozen,Set<Pos> washouts,Set<Pos> uncertainEdges,boolean partial,boolean limited,
        Map<Pos,Integer> surface,Map<Pos,Integer> oldSurface,Map<Pos,Byte> openCorners,Map<Pos,Dry> dry,Map<Pos,Current> currents,boolean renewalMatters,boolean existingSource,
        Set<Pos> placed,Set<Pos> blockedSources,Set<Pos> unknownSources,
        Map<Pos,LiquidProfile> liquids,Map<Pos,LiquidProfile> oldLiquids,Map<Pos,Reaction> reactions,Set<Pos> fireRisks,boolean approximate,
        Map<Pos,Integer> baselineSurface,Map<Pos,LiquidProfile> baselineLiquids,Map<Pos,Reaction> baselineReactions,boolean baselinePartial,Set<Pos> frontier){
        public Result(Map<Pos,Wet> wet,Map<Pos,Integer> drained,Set<Pos> frozen,Set<Pos> washouts,Set<Pos> uncertainEdges,boolean partial,boolean limited,
                      Map<Pos,Integer> surface,Map<Pos,Integer> oldSurface,Map<Pos,Byte> openCorners,Map<Pos,Dry> dry,Map<Pos,Current> currents,boolean renewalMatters,boolean existingSource,
                      Set<Pos> placed,Set<Pos> blockedSources,Set<Pos> unknownSources,Map<Pos,LiquidProfile> liquids,Map<Pos,LiquidProfile> oldLiquids,
                      Map<Pos,Reaction> reactions,Set<Pos> fireRisks,boolean approximate){
            this(wet,drained,frozen,washouts,uncertainEdges,partial,limited,surface,oldSurface,openCorners,dry,currents,renewalMatters,existingSource,
                placed,blockedSources,unknownSources,liquids,oldLiquids,reactions,fireRisks,approximate,Map.of(),Map.of(),Map.of(),false,Set.of());
        }
        public static final Result EMPTY=new Result(Map.of(),Map.of(),Set.of(),Set.of(),Set.of(),false,false,
            Map.of(),Map.of(),Map.of(),Map.of(),Map.of(),false,false,Set.of(),Set.of(),Set.of(),Map.of(),Map.of(),Map.of(),Set.of(),false,Map.of(),Map.of(),Map.of(),false,Set.of());
    }
    static final int MAX_SOURCES=16;
    private static final int NO_DROP=100;
    private static final Cell UNKNOWN=Cell.of(Type.UNKNOWN),AIR=Cell.of(Type.AIR),SOLID=new Cell(Type.WALL,0);
    private record Content(int code,LiquidProfile liquid){}
    private static final Content DRY=new Content(0,null);
    private record Task(Pos pos,LiquidProfile liquid,long due,long order){}
    private final Map<Pos,Cell> cache=new HashMap<>();
    private final Map<Pos,Content> changes=new LinkedHashMap<>(),pending=new LinkedHashMap<>();
    private final Map<Pos,Reaction> reactions=new LinkedHashMap<>(),pendingReactions=new LinkedHashMap<>();
    private final Set<Pos> edges=new HashSet<>(),unresolved=new HashSet<>(),bounds=new HashSet<>(),washed=new HashSet<>(),active=new HashSet<>();
    private final PriorityQueue<Task> queue=new PriorityQueue<>(Comparator.comparingLong(Task::due).thenComparingLong(Task::order));
    private final Map<Pos,Task> queued=new HashMap<>();
    private final Set<Pos> placed=new LinkedHashSet<>(),blockedSources=new LinkedHashSet<>(),unknownSources=new LinkedHashSet<>();
    private final Set<Pos> hotCells=new LinkedHashSet<>(),fireRisks=new HashSet<>();
    private final Map<Pos,Boolean> fireAir=new HashMap<>();
    private final ArrayDeque<Pos> vectors=new ArrayDeque<>(),fireQueue=new ArrayDeque<>();
    private final Set<Pos> vectorSeen=new HashSet<>();
    private final View view;
    private final List<Pour> pours;
    private final List<Pos> anchors,observedWetSeeds;
    private final boolean settleExisting;
    private final ArrayDeque<Pos> discoveries=new ArrayDeque<>();
    private final Set<Pos> discovered=new HashSet<>();
    private Map<Pos,Content> baselineChanges=Map.of();
    private Map<Pos,Reaction> baselineReactions=Map.of();
    private int observedSeedIndex;
    private Baseline baselineSnapshot;
    private boolean baselineRunning,baselinePartial;
    private final int radius,depth,maxLookups,maxChanges,maxTicks;
    private final boolean renew;
    private int seedIndex,ticks,readsInSlice;
    private long deadline,virtualTime,enqueueOrder;
    private boolean sequential;
    private boolean capturing,limited,renewalMatters,initialized,finished,valid,approximate;
    private Result result;
    private static final class Pause extends RuntimeException {private Pause(){super(null,null,false,false);}}
    private static final Pause PAUSE=new Pause();

    public WaterSpread(View view,List<Pos> sources,int radius,int depth,boolean renew){
        this(view,sources.stream().map(p->new Pour(p,LiquidProfile.WATER)).toList(),radius,depth,renew,true);
    }
    private WaterSpread(View view,List<Pour> sources,int radius,int depth,boolean renew,boolean typed){
        this(view,sources,List.of(),List.of(),radius,depth,renew,false,false);
    }
    private WaterSpread(View view,List<Pour> sources,List<Pos> observedWetSeeds,List<Pos> surveyAnchors,int radius,int depth,boolean renew,boolean settleExisting,boolean expanded){
        this.view=view;
        this.settleExisting=settleExisting;
        this.baselineRunning=settleExisting;
        var unique=new LinkedHashMap<Pos,Pour>();
        for(Pour pour:sources)if(pour.liquid!=null)unique.putIfAbsent(pour.pos,pour);
        pours=List.copyOf(unique.values());
        if(pours.size()>MAX_SOURCES)throw new IllegalArgumentException("Too many liquid placements");
        var centres=new LinkedHashSet<Pos>();
        for(Pour pour:pours)centres.add(pour.pos);
        centres.addAll(surveyAnchors);
        if(centres.isEmpty()&&!observedWetSeeds.isEmpty())centres.add(observedWetSeeds.getFirst());
        if(centres.size()>MAX_SOURCES*2+2)throw new IllegalArgumentException("Too many forecast centres");
        this.anchors=List.copyOf(centres);
        this.observedWetSeeds=List.copyOf(new LinkedHashSet<>(observedWetSeeds));
        this.radius=Math.clamp(radius,1,expanded?64:32);this.depth=Math.clamp(depth,1,expanded?256:128);this.renew=renew;
        int n=Math.max(1,anchors.size());
        maxLookups=expanded?Math.min(64000,Math.max(8000,this.depth*240)*n):Math.min(16000,Math.max(1600,this.depth*120)*n);
        maxChanges=expanded?Math.min(32768,Math.max(2048,this.depth*128)*n):Math.min(8192,Math.max(512,this.depth*32)*n);
        maxTicks=expanded?Math.min(262144,Math.max(32768,this.depth*1024)*n):Math.min(131072,Math.max(8192,this.depth*160)*n);
        approximate=pours.stream().anyMatch(p->p.liquid.approximate());
    }
    public static WaterSpread multi(View view,List<Pour> sources,int radius,int depth,boolean renew){
        return new WaterSpread(view,sources,radius,depth,renew,true);
    }
    /** Settle known real liquids before placing any hypothetical sources. Observed seeds must
     * come from the client's bounded visible survey, not an unrestricted world scan. */
    public static WaterSpread settled(View view,List<Pour> hypothetical,List<Pos> observedWetSeeds,List<Pos> anchors,int radius,int depth,boolean renew){
        return settled(view,hypothetical,observedWetSeeds,anchors,radius,depth,renew,false);
    }
    public static WaterSpread settled(View view,List<Pour> hypothetical,List<Pos> observedWetSeeds,List<Pos> anchors,int radius,int depth,boolean renew,boolean expanded){
        return new WaterSpread(view,hypothetical,observedWetSeeds,anchors,radius,depth,renew,true,expanded);
    }
    /** A settled read-only snapshot, reusable when only the hypothetical aim changes. */
    public static final class Baseline {
        private final Map<Pos,Cell> original;
        private final Map<Pos,Content> changes;
        private final Map<Pos,Reaction> reactions;
        private final Set<Pos> discovered,washed,active,edges,unresolved,bounds,hotCells;
        private final List<Pos> anchors;
        private final boolean partial,limited,renewalMatters,approximate,valid;
        private Baseline(WaterSpread job){
            original=Map.copyOf(job.cache);changes=job.baselineChanges;reactions=job.baselineReactions;
            discovered=Set.copyOf(job.discovered);washed=Set.copyOf(job.washed);active=Set.copyOf(job.active);
            edges=Set.copyOf(job.edges);unresolved=Set.copyOf(job.unresolved);bounds=Set.copyOf(job.bounds);
            hotCells=Set.copyOf(job.hotCells);anchors=job.anchors;
            partial=job.baselinePartial;limited=job.limited;renewalMatters=job.renewalMatters;
            approximate=job.approximate;valid=job.valid;
        }
    }
    public Baseline baseline(){return baselineSnapshot;}
    public static WaterSpread fromBaseline(View view,Baseline snapshot,List<Pour> hypothetical,List<Pos> additionalAnchors,int radius,int depth,boolean renew){
        return fromBaseline(view,snapshot,hypothetical,additionalAnchors,radius,depth,renew,false);
    }
    public static WaterSpread fromBaseline(View view,Baseline snapshot,List<Pour> hypothetical,List<Pos> additionalAnchors,int radius,int depth,boolean renew,boolean expanded){
        return fromBaseline(view,snapshot,hypothetical,additionalAnchors,radius,depth,renew,expanded,true);
    }
    static WaterSpread fromBaseline(View view,Baseline snapshot,List<Pour> hypothetical,List<Pos> additionalAnchors,
                                    int radius,int depth,boolean renew,boolean expanded,boolean sequential){
        if(snapshot==null)throw new IllegalArgumentException("Baseline is not settled");
        var centres=new LinkedHashSet<>(snapshot.anchors);centres.addAll(additionalAnchors);
        var job=new WaterSpread(view,hypothetical,List.of(),List.copyOf(centres),radius,depth,renew,true,expanded);
        job.sequential=sequential;
        job.baselineRunning=false;job.baselineSnapshot=snapshot;job.baselineChanges=snapshot.changes;job.baselineReactions=snapshot.reactions;
        job.cache.putAll(snapshot.original);job.changes.putAll(snapshot.changes);job.reactions.putAll(snapshot.reactions);
        job.discovered.addAll(snapshot.discovered);job.washed.addAll(snapshot.washed);job.active.addAll(snapshot.active);
        job.edges.addAll(snapshot.edges);job.unresolved.addAll(snapshot.unresolved);job.bounds.addAll(snapshot.bounds);job.hotCells.addAll(snapshot.hotCells);
        job.baselinePartial=snapshot.partial;job.limited=snapshot.limited;job.renewalMatters=snapshot.renewalMatters;
        job.approximate|=snapshot.approximate;job.valid=snapshot.valid;
        return job;
    }
    public static Result predict(View view,Pos source,int radius,int depth){return predict(view,List.of(source),radius,depth,true);}
    public static Result predict(View view,Pos source,int radius,int depth,boolean renew){return predict(view,List.of(source),radius,depth,renew);}
    public static Result predict(View view,List<Pos> sources,int radius,int depth,boolean renew){return new WaterSpread(view,sources,radius,depth,renew).advance(Long.MAX_VALUE);}
    public static Result predictLiquids(View view,List<Pour> sources,int radius,int depth,boolean renew){return multi(view,sources,radius,depth,renew).advance(Long.MAX_VALUE);}
    private static boolean same(LiquidProfile a,LiquidProfile b){return a==b||a!=null&&b!=null&&a.id().equals(b.id());}
    private static boolean water(LiquidProfile p){return p!=null&&p.id().equals(LiquidProfile.WATER.id());}
    private static boolean lava(LiquidProfile p){return p!=null&&p.id().equals(LiquidProfile.LAVA_OVERWORLD.id());}
    private boolean inside(Pos p){return within(p,0);}
    private boolean within(Pos p,int halo){
        for(Pos s:anchors){
            if(p.y<=s.y+Math.min(depth,16)+halo&&p.y>=s.y-depth-halo&&
                Math.abs(p.x-s.x)<=radius+halo&&Math.abs(p.z-s.z)<=radius+halo)return true;
        }
        return false;
    }
    private Cell read(Pos p){
        if(!within(p,4))return UNKNOWN;
        Cell cell=cache.get(p);
        if(cell==null){
            if(cache.size()>=maxLookups){limited=true;return UNKNOWN;}
            if(readsInSlice>0&&System.nanoTime()>=deadline)throw PAUSE;
            readsInSlice++;cell=view.read(p);cache.put(p,cell);
            if(cell.liquid!=null&&cell.liquid.approximate())approximate=true;
            if(settleExisting&&inside(p)&&!cell.uncertain()&&cell.water>0&&cell.liquid!=null){
                if(baselineRunning&&discovered.add(p))discoveries.add(p);
                // A previously unsurveyed live stream outside the settled region
                // cannot be treated as definitely at equilibrium.
                else if(!baselineRunning&&!discovered.contains(p))baselinePartial=true;
            }
        }
        return cell;
    }
    private Cell land(Pos p){
        if(reactions.containsKey(p)||pendingReactions.containsKey(p))return SOLID;
        var change=pending.get(p);
        if(washed.contains(p)||change!=null&&change.code>0&&read(p).type==Type.WASHABLE)return AIR;
        return read(p);
    }
    private Content content(Pos p){
        Content c=pending.get(p);if(c==null)c=changes.get(p);
        if(c!=null)return c;
        var base=land(p);return base.water==0?DRY:new Content(base.water,base.liquid);
    }
    private Content cachedContent(Pos p){
        Content c=changes.get(p);if(c!=null)return c;
        var base=cache.get(p);return base==null||base.water==0?DRY:new Content(base.water,base.liquid);
    }
    private int amountOf(Pos p,LiquidProfile liquid){var c=content(p);return same(c.liquid,liquid)?c.code:0;}
    private void schedule(Pos p){
        if(!inside(p))return;
        var c=cachedContent(p);
        if(c.code==0||c.liquid==null){queued.remove(p);return;}
        long due=virtualTime+Math.max(1,c.liquid.tickDelay());
        var prev=queued.get(p);
        if(prev!=null&&same(prev.liquid,c.liquid)&&prev.due<=due)return;
        var next=new Task(p,c.liquid,due,enqueueOrder++);queued.put(p,next);queue.add(next);
    }
    private void prepareCommit(){
        // Native liquid-block updates only schedule actual liquids, not dry
        // neighbour positions. Read the adjacent cells before committing any
        // edits, so a sliced survey still retries the whole tick atomically.
        for(Pos p:pending.keySet())for(Step side:NEIGHBOURS)read(p.step(side));
    }
    private boolean budget(Pos p){
        if(!inside(p)||changes.size()+pending.size()>=maxChanges&&!changes.containsKey(p)&&!pending.containsKey(p)){
            limited=true;edges.add(p);bounds.add(p);return false;
        }
        return true;
    }
    private void react(Pos p,Reaction reaction){
        if(!budget(p))return;
        pendingReactions.put(p,reaction);pending.put(p,DRY);
    }
    private void maybeReactLava(Pos p){
        var c=content(p);
        if(!lava(c.liquid)||c.code==0||!land(p).admits(c.liquid))return;
        boolean soil=land(p.step(Step.DOWN)).type==Type.SOUL_SOIL;
        for(var d:LAVA_CONTACT){
            Pos n=p.step(d);var block=land(n);var near=content(n);
            if(block.uncertain()){edges.add(p);unresolved.add(n);continue;}
            if(water(near.liquid)){if(virtualTime>0)approximate=true;react(p,c.code==SOURCE?Reaction.OBSIDIAN:Reaction.COBBLESTONE);return;}
            if(soil&&block.type==Type.BLUE_ICE){react(p,Reaction.BASALT);return;}
            if(near.code>0&&!same(c.liquid,near.liquid)&&!water(near.liquid)){approximate=true;edges.add(p);}
        }
    }
    private void set(Pos p,int value,LiquidProfile liquid){
        var old=content(p);
        if(old.code==value&&(value==0||same(old.liquid,liquid)))return;
        if(!budget(p))return;
        if(value==0){pending.put(p,DRY);return;}
        var block=land(p);
        if(water(liquid)&&block.admits(liquid)){
            for(Step d:SIDES) {
                Pos n=p.step(d);var neighbour=land(n);
                if(neighbour.type==Type.BLUE_ICE){react(p,Reaction.BRITTLE_ICE);return;}
                if(neighbour.uncertain()){edges.add(p);unresolved.add(n);}
            }
        }
        pending.put(p,new Content(value,liquid));
        if(lava(liquid))maybeReactLava(p);
        if(water(liquid)){
            // New water beside or above lava immediately cools that lava block.
            for(Step d:SIDES)maybeReactLava(p.step(d));
            maybeReactLava(p.step(Step.DOWN));
        }
    }
    private void commit(){
        reactions.putAll(pendingReactions);
        for(var e:pending.entrySet()){
            Pos p=e.getKey();Content c=e.getValue();changes.put(p,c);
            if((c.code!=0||pendingReactions.containsKey(p))&&cache.get(p).type==Type.WASHABLE)washed.add(p);
            if(c.code>0&&lava(c.liquid))hotCells.add(p);
        }
        for(Pos p:pending.keySet()){
            schedule(p);for(Step d:NEIGHBOURS)schedule(p.step(d));
        }
        pending.clear();pendingReactions.clear();
    }
    private void begin(){
        // Return to advance() between pours so the same queue, elapsed time
        // and terrain changes carry over, even across client tick boundaries.
        while(seedIndex<pours.size()){
            Pour pour=pours.get(seedIndex);Pos p=pour.pos;var profile=pour.liquid;
            if((sequential||pour.support!=null)&&!queue.isEmpty()){
                if(ticks<maxTicks)return;
                // Unsettled flow can change the next placement or its support.
                limited=true;
                while(seedIndex<pours.size())unknownSources.add(pours.get(seedIndex++).pos);
                break;
            }
            if(pour.support!=null){
                Cell support=land(pour.support);
                if(support.uncertain()||limited&&!reactions.containsKey(pour.support)){
                    unknownSources.add(p);seedIndex++;continue;
                }
                if(!reactions.containsKey(pour.support)&&!(support.support&&support.faces==0)){
                    blockedSources.add(p);seedIndex++;continue;
                }
                if(!java.util.Arrays.stream(NEIGHBOURS).anyMatch(d->p.step(d).equals(pour.support))){
                    blockedSources.add(p);seedIndex++;continue;
                }
            }
            Cell seed=land(p);var prior=content(p);
            if(seed.uncertain())unknownSources.add(p);
            else if(reactions.containsKey(p)||!(seed.admits(profile)||seed.type==Type.CONTAINER&&water(profile)))blockedSources.add(p);
            else if(prior.code>0&&!same(prior.liquid,profile)){
                // Native bucket overwrites a replaceable liquid block; custom
                // fluid replacement rules are not assumed.
                if(!seed.admits(profile)||!(water(profile)||lava(profile))||!(water(prior.liquid)||lava(prior.liquid))){
                    unknownSources.add(p);approximate=true;
                }else{set(p,SOURCE,profile);prepareCommit();commit();placed.add(p);valid=true;}
            }else{set(p,SOURCE,profile);prepareCommit();commit();placed.add(p);valid=true;}
            seedIndex++;
        }
        initialized=true;
    }
    private void discoverBaseline(){
        while(observedSeedIndex<observedWetSeeds.size()){
            Pos p=observedWetSeeds.get(observedSeedIndex);
            if(inside(p)){
                Cell c=read(p);
                if(c.uncertain()){edges.add(p);unresolved.add(p);}
            }
            observedSeedIndex++;
            if(System.nanoTime()>=deadline&&observedSeedIndex<observedWetSeeds.size())throw PAUSE;
        }
        while(!discoveries.isEmpty()){
            Pos p=discoveries.element();
            // Follow only known adjacent fluid cells. This discovers upstream,
            // downstream and contacting liquids without scanning arbitrary dry terrain.
            for(Step d:NEIGHBOURS)read(p.step(d));
            if(content(p).code>0){schedule(p);valid=true;if(lava(content(p).liquid))hotCells.add(p);}
            discoveries.removeFirst();
            if(System.nanoTime()>=deadline&&!discoveries.isEmpty())throw PAUSE;
        }
    }
    private void finishBaseline(){
        limited|=!queue.isEmpty();
        baselinePartial=limited||!edges.isEmpty();
        baselineChanges=Map.copyOf(changes);
        baselineReactions=Map.copyOf(reactions);
        baselineRunning=false;
        baselineSnapshot=new Baseline(this);
        // Reset the clock, not the terrain: washed blocks and solid reactions are
        // retained as real settled terrain for the later hypothetical buckets.
        queue.clear();queued.clear();virtualTime=0;enqueueOrder=0;ticks=0;
    }
    /** Each predicted liquid tick and each source placement commits atomically. */
    public Result advance(long deadlineNanos){
        if(finished)return result;
        deadline=deadlineNanos;readsInSlice=0;
        try{
            if(baselineRunning){
                discoverBaseline();
                while(!queue.isEmpty()&&ticks<maxTicks){
                    Task task=queue.peek();
                    if(queued.get(task.pos)!=task){queue.remove();continue;}
                    virtualTime=task.due;tick(task.pos);prepareCommit();
                    queue.remove();queued.remove(task.pos);commit();ticks++;
                    discoverBaseline();
                    if(System.nanoTime()>=deadline&&!queue.isEmpty())return null;
                }
                finishBaseline();
            }
            do {
            if(!initialized)begin();
            while(!queue.isEmpty()&&ticks<maxTicks){
                Task task=queue.peek();
                if(queued.get(task.pos)!=task){queue.remove();continue;}
                virtualTime=task.due;tick(task.pos);prepareCommit();
                queue.remove();queued.remove(task.pos);commit();ticks++;
                if(System.nanoTime()>=deadline&&!queue.isEmpty())return null;
            }
            }while(!initialized);
            if(!capturing){
                limited|=!queue.isEmpty();capturing=true;
                if(valid){
                    for(var source:placed)offerVector(source);
                    if(settleExisting)for(Pos p:discovered)offerVector(p);
                    for(Pos p:changes.keySet()){
                        offerVector(p);for(Step d:NEIGHBOURS)offerVector(p.step(d));
                    }
                    for(Pos p:hotCells)if(lava(cachedContent(p).liquid))fireQueue.add(p);
                }
            }
            while(!vectors.isEmpty()){
                sampleVector(vectors.element());vectors.removeFirst();
                if(System.nanoTime()>=deadline&&!vectors.isEmpty())return null;
            }
            while(!fireQueue.isEmpty()){
                sampleFire(fireQueue.element());fireQueue.removeFirst();
                if(System.nanoTime()>=deadline&&!fireQueue.isEmpty())return null;
            }
        }catch(Pause ignored){pending.clear();pendingReactions.clear();return null;}
        finished=true;return result=pours.isEmpty()&&!settleExisting?Result.EMPTY:finish();
    }
    private void offerVector(Pos p){
        if(inside(p)&&knownWater(p,false)>0&&vectorSeen.size()<maxChanges&&vectorSeen.add(p))vectors.add(p);
    }
    private void sampleVector(Pos p){
        read(p.step(Step.UP));
        for(Step d:SIDES){
            var n=p.step(d);var cell=read(n);
            if(!cell.uncertain()&&!cell.blocksCurrent&&(knownWater(n,false)==0||cell.water==0))read(n.step(Step.DOWN));
        }
        var c=current(p,false);
        if(c.known()&&!c.still()){
            int dx=Integer.signum(c.x()),dz=Integer.signum(c.z());
            var profile=knownLiquid(p,false);
            if(dx!=0){Pos n=p.offset(dx,0,0);if(same(profile,knownLiquid(n,false)))offerVector(n);}
            if(dz!=0){Pos n=p.offset(0,0,dz);if(same(profile,knownLiquid(n,false)))offerVector(n);}
            if(dx!=0&&dz!=0){Pos n=p.offset(dx,0,dz);if(same(profile,knownLiquid(n,false)))offerVector(n);}
        }
    }
    private boolean open(Pos p,Step d){return land(p).open(d);}
    private boolean pass(Pos p,Step d,Pos n){
        var a=land(p);var b=land(n);
        return a.open(d)&&b.open(d.opposite())&&(a.shape==null||b.shape==null||!a.shape.seals(d,b.shape));
    }
    private boolean flowable(Pos q,int code,LiquidProfile profile){
        var c=land(q);var here=content(q);
        if(here.code>0&&!same(here.liquid,profile))return false;
        return c.admits(profile)||c.type==Type.CONTAINER&&water(profile)&&code==SOURCE&&here.code==0;
    }
    private boolean hole(Pos p,Pos witness,LiquidProfile profile){
        Pos below=p.step(Step.DOWN);Cell floor=land(below);
        if(floor.uncertain()){if(open(p,Step.DOWN)){edges.add(witness);unresolved.add(below);}return false;}
        var b=content(below);
        return pass(p,Step.DOWN,below)&&(b.code>0&&same(b.liquid,profile)||flowable(below,FALL,profile)||
            // The slope search counts a drop onto the other liquid even
            // when contact will solidify it before the next downward tick.
            (lava(profile)&&water(b.liquid)||water(profile)&&lava(b.liquid))&&floor.admitsFlow());
    }
    private int nextWater(Pos p,Pos witness,LiquidProfile profile){
        int strongest=0,sources=0;boolean unknown=false;
        for(Step d:SIDES){
            Pos n=p.step(d);Cell c=land(n);
            if(c.uncertain()){if(open(p,d)){unknown=true;unresolved.add(n);}continue;}
            if(!pass(p,d,n))continue;
            var near=content(n);
            if(near.code>0&&!same(profile,near.liquid)){
                if(!(water(profile)&&lava(near.liquid)||lava(profile)&&water(near.liquid))){unknown=true;approximate=true;unresolved.add(n);}
                continue;
            }
            int adjacent=near.code;strongest=Math.max(strongest,amount(adjacent));
            if(adjacent==SOURCE)sources++;
        }
        boolean canRenew=water(profile)?renew:profile.renews();
        if(sources>=2&&(water(profile)||lava(profile)||canRenew)){
            Pos below=p.step(Step.DOWN);
            if(land(below).support||amountOf(below,profile)==SOURCE){renewalMatters=true;if(canRenew)return SOURCE;}
            else if(land(below).uncertain()){unknown=true;unresolved.add(below);}
        }
        Pos above=p.step(Step.UP);
        if(land(above).uncertain()){if(open(p,Step.UP)){unknown=true;unresolved.add(above);}}
        else if(amountOf(above,profile)!=0&&pass(p,Step.UP,above))return FALL;
        int next=Math.max(0,strongest-profile.dropOff());
        if(unknown){edges.add(witness);var prior=land(p);if(same(prior.liquid,profile)&&amount(prior.water)>next)return prior.water;}
        return next;
    }
    private void tick(Pos p){
        var original=content(p);if(original.code==0||original.liquid==null)return;
        LiquidProfile profile=original.liquid;
        active.add(p);
        if(lava(profile)){maybeReactLava(p);if(content(p).code==0)return;}
        int here=original.code;
        if(here!=SOURCE){
            int fresh=nextWater(p,p,profile);
            if(fresh!=here)set(p,fresh,profile);
            here=content(p).code;if(here==0)return;
        }
        Pos below=p.step(Step.DOWN);var floor=land(below);var b=content(below);
        if(floor.uncertain()&&open(p,Step.DOWN)){edges.add(p);unresolved.add(below);return;}
        if(lava(profile)&&water(b.liquid)&&floor.admitsFlow()&&pass(p,Step.DOWN,below)){
            // Lava cannot enter a waterlogged block. It can replace an
            // ordinary water block below with stone.
            // The game's additional random lava spread delay can shift later
            // contacts with receding water; the settled prediction is a
            // normal-delay estimate in this mixed case.
            approximate=true;react(below,Reaction.STONE);
            int sources=0;for(Step side:SIDES)if(amountOf(p.step(side),profile)==SOURCE)sources++;
            if(sources<3)return;
        }
        if(b.code==0&&pass(p,Step.DOWN,below)&&(floor.admits(profile)||floor.type==Type.CONTAINER&&water(profile))){
            int down=nextWater(below,p,profile);
            if(down!=0&&flowable(below,down,profile)){
                if(!inside(below)){edges.add(p);bounds.add(p);return;}
                set(below,down,profile);
                int sources=0;for(Step side:SIDES)if(amountOf(p.step(side),profile)==SOURCE)sources++;
                if(sources<3)return;
            }
        }
        if(here!=SOURCE&&hole(p,p,profile)||amount(here)<=profile.dropOff())return;
        int best=NO_DROP+1;
        int[] costs={NO_DROP+1,NO_DROP+1,NO_DROP+1,NO_DROP+1},states=new int[4];
        for(int i=0;i<4;i++){
            Step d=SIDES[i];Pos n=p.step(d);Cell target=land(n);var neighbour=content(n);
            if(target.uncertain()){if(open(p,d)){edges.add(p);unresolved.add(n);}continue;}
            if(neighbour.code>0&&!same(profile,neighbour.liquid)){
                if(!(water(profile)&&lava(neighbour.liquid)||lava(profile)&&water(neighbour.liquid))){approximate=true;edges.add(p);}
                continue;
            }
            if(neighbour.code==SOURCE||!pass(p,d,n)||!target.admits(profile)&&!(target.type==Type.CONTAINER&&water(profile)))continue;
            int state=nextWater(n,p,profile);
            if(!flowable(n,state,profile)||state==0)continue;
            costs[i]=slope(p,n,profile);states[i]=state;best=Math.min(best,costs[i]);
        }
        if(best<=NO_DROP)for(int i=0;i<4;i++)if(costs[i]==best){
            Pos n=p.step(SIDES[i]);if(!inside(n)){edges.add(p);bounds.add(p);continue;}
            if(content(n).code==0)set(n,states[i],profile);
        }
    }
    private record Search(Pos p,int steps){}
    private int slope(Pos origin,Pos entry,LiquidProfile profile){
        var todo=new ArrayDeque<Search>();var visited=new HashSet<Pos>();
        todo.add(new Search(entry,0));visited.add(origin);visited.add(entry);
        while(!todo.isEmpty()){
            var cur=todo.removeFirst();var p=cur.p;
            if(hole(p,origin,profile))return cur.steps;
            if(cur.steps>=profile.slope())continue;
            for(var d:SIDES){
                var n=p.step(d);if(visited.contains(n)||!open(p,d))continue;
                Cell c=land(n);if(c.uncertain()){edges.add(origin);unresolved.add(n);continue;}
                if(flowable(n,FALL,profile)&&amountOf(n,profile)!=SOURCE&&pass(p,d,n)){visited.add(n);todo.addLast(new Search(n,cur.steps+1));}
            }
        }
        return NO_DROP;
    }
    // A native lava random tick can check nearby flammable ground with air
    // above, or take one/two upward steps to air next to a flammable block.
    // These are reachable ignition risks, not predictions of fire timing.
    private boolean fireKnown(Pos p,Cell cell){
        if(!cell.uncertain())return true;edges.add(p);unresolved.add(p);return false;
    }
    private boolean isAir(Pos p){var cell=land(p);return fireKnown(p,cell)&&cell.type==Type.AIR&&content(p).code==0;}
    private boolean markFireNeighbours(Pos p){
        Boolean known=fireAir.get(p);if(known!=null)return known;
        boolean found=false;
        if(isAir(p)){
            for(Step d:NEIGHBOURS){
                Pos n=p.step(d);var cell=land(n);
                if(fireKnown(n,cell)&&cell.flammable&&content(n).code==0){fireRisks.add(n);found=true;}
            }
        }
        fireAir.put(p,found);return found;
    }
    private void sampleFire(Pos p){
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            Pos ground=p.offset(x,0,z);var block=land(ground);
            if(fireKnown(ground,block)&&block.flammable&&content(ground).code==0&&isAir(ground.step(Step.UP)))fireRisks.add(ground);
            Pos first=p.offset(x,1,z);var c=land(first);
            if(!fireKnown(first,c))continue;
            if(markFireNeighbours(first)||c.blocksLavaFireSpread)continue;
            for(int a=-1;a<=1;a++)for(int b=-1;b<=1;b++)markFireNeighbours(first.offset(a,1,b));
        }
    }
    private int knownWater(Pos p,boolean before){
        var c=cache.get(p);
        if(c==null||c.uncertain())return -1;
        if(before)return c.water;
        var delta=changes.get(p);return delta==null?c.water:delta.code;
    }
    private LiquidProfile knownLiquid(Pos p,boolean before){
        var c=cache.get(p);if(c==null||c.uncertain())return null;
        if(before)return c.water>0?c.liquid:null;
        var delta=changes.get(p);return delta==null?(c.water>0?c.liquid:null):delta.liquid;
    }
    private Current current(Pos p,boolean before){
        int h=amount(knownWater(p,before)),x=0,z=0;
        if(h<=0)return Current.UNKNOWN;
        var profile=knownLiquid(p,before);
        for(var d:SIDES){
            Pos n=p.step(d);int w=knownWater(n,before);
            if(w<0)return Current.UNKNOWN;
            int gradient=0;
            if(w!=0&&same(profile,knownLiquid(n,before)))gradient=h-amount(w);
            else if(w==0&&(before||!reactions.containsKey(n))&&(!cache.get(n).blocksCurrent||!before&&washed.contains(n))){
                Pos lower=n.step(Step.DOWN);int low=knownWater(lower,before);
                if(low<0)return Current.UNKNOWN;
                if(low!=0&&same(profile,knownLiquid(lower,before)))gradient=h-amount(low)+8;
            }
            x+=d.x*gradient;z+=d.z*gradient;
        }
        return new Current(x,z,true);
    }
    private Result finish(){
        var surface=new HashMap<Pos,Integer>();var oldSurface=new HashMap<Pos,Integer>();
        var liquids=new HashMap<Pos,LiquidProfile>();var oldLiquids=new HashMap<Pos,LiquidProfile>();
        var baselineSurface=new HashMap<Pos,Integer>();var baselineLiquids=new HashMap<Pos,LiquidProfile>();
        var currents=new HashMap<Pos,Current>();var dry=new HashMap<Pos,Dry>();var openCorners=new HashMap<Pos,Byte>();
        Set<Pos> candidates=new LinkedHashSet<>(changes.keySet());candidates.addAll(placed);
        for(var p:changes.keySet())for(var d:NEIGHBOURS)candidates.add(p.step(d));
        var visible=new LinkedHashMap<Pos,Wet>();var drained=new HashMap<Pos,Integer>();
        for(Pos p:cache.keySet()){
            int old=knownWater(p,true);if(old>0){oldSurface.put(p,old);oldLiquids.put(p,knownLiquid(p,true));}
            if(settleExisting){
                var baseline=baselineChanges.get(p);
                if(baseline==null&&old>0)baseline=new Content(old,knownLiquid(p,true));
                if(baseline!=null&&baseline.code>0){baselineSurface.put(p,baseline.code);baselineLiquids.put(p,baseline.liquid);}
            }
            int code=knownWater(p,false);
            int airBits=(old==0&&!cache.get(p).support?1:0)|(code==0&&!land(p).support?2:0);
            if(airBits!=0)openCorners.put(p,(byte)airBits);
            if(code==0&&inside(p))dry.put(p,land(p).admitsFlow()?Dry.GROUND:Dry.BANK);
            if(code<=0)continue;
            surface.put(p,code);liquids.put(p,knownLiquid(p,false));if(inside(p))currents.put(p,current(p,false));
        }
        for(var p:candidates){
            if(!inside(p)||reactions.containsKey(p))continue;
            int before=knownWater(p,true),after=knownWater(p,false);if(before<0||after<0)continue;
            if(after==0){if(before!=0)drained.put(p,before);continue;}
            var family=knownLiquid(p,false);var oldFamily=knownLiquid(p,true);var flow=currents.get(p);
            var prior=before==0?Current.UNKNOWN:current(p,true);
            boolean turned=flow.known&&prior.known&&!flow.sameHeading(prior);
            if(placed.contains(p)||before!=after||!same(family,oldFamily)||turned)
                visible.put(p,new Wet(after,before,washed.contains(p),flow,turned,family,oldFamily));
        }
        var edited=new HashSet<>(changes.keySet());edited.addAll(active);
        for(var p:edited)for(Step side:NEIGHBOURS){
            Pos n=p.step(side);if(!inside(n)&&knownWater(n,false)!=0){bounds.add(p);edges.add(p);}
        }
        Set<Pos> cautions=new HashSet<>(bounds);cautions.retainAll(visible.keySet());
        for(var p:visible.keySet())for(Step side:NEIGHBOURS)if(unresolved.contains(p.step(side))&&open(p,side)){cautions.add(p);break;}
        var frontier=new HashSet<Pos>(bounds);
        if(limited){
            // A work-limit stop can leave scheduled known liquid cells untouched.
            // These are legitimate extension witnesses, unlike arbitrary hidden cells.
            for(Task task:queued.values())if(cachedContent(task.pos).code>0)frontier.add(task.pos);
            for(Pos p:edges)if(knownWater(p,false)>0)frontier.add(p);
        }
        frontier.removeIf(p->!inside(p)||!cache.containsKey(p)||cache.get(p).uncertain());
        var frozen=new HashSet<Pos>();for(var e:reactions.entrySet())if(e.getValue()==Reaction.BRITTLE_ICE)frozen.add(e.getKey());
        boolean already=!placed.isEmpty()&&placed.stream().allMatch(p->knownWater(p,true)==SOURCE&&same(knownLiquid(p,true),knownLiquid(p,false)));
        return new Result(Map.copyOf(visible),Map.copyOf(drained),Set.copyOf(frozen),Set.copyOf(washed),Set.copyOf(cautions),
            !edges.isEmpty()||limited||baselinePartial||!unknownSources.isEmpty(),limited,Map.copyOf(surface),Map.copyOf(oldSurface),Map.copyOf(openCorners),Map.copyOf(dry),Map.copyOf(currents),
            renewalMatters,already,Set.copyOf(placed),Set.copyOf(blockedSources),Set.copyOf(unknownSources),Map.copyOf(liquids),Map.copyOf(oldLiquids),Map.copyOf(reactions),Set.copyOf(fireRisks),approximate,Map.copyOf(baselineSurface),Map.copyOf(baselineLiquids),baselineReactions,baselinePartial,Set.copyOf(frontier));
    }
}
