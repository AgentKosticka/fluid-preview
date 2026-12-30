package com.agentkosticka.fluidpreview;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** Settled water after all hypothetical buckets are placed, in a bounded read-only survey. */
public final class WaterSpread {
    public enum Step {
        NORTH(0,0,-1), SOUTH(0,0,1), WEST(-1,0,0), EAST(1,0,0), DOWN(0,-1,0), UP(0,1,0);
        final int x, y, z;
        Step(int x,int y,int z) {this.x=x;this.y=y;this.z=z;}
        Step opposite() {return switch(this) {case NORTH->SOUTH;case SOUTH->NORTH;case WEST->EAST;case EAST->WEST;case DOWN->UP;case UP->DOWN;};}
    }
    static final Step[] SIDES={Step.NORTH,Step.EAST,Step.SOUTH,Step.WEST};
    private static final Step[] NEIGHBOURS={Step.WEST,Step.EAST,Step.DOWN,Step.UP,Step.NORTH,Step.SOUTH};
    static final int SOURCE=8, FALL=9;
    static int amount(int water) {return Math.min(water,8);}
    public record Pos(int x,int y,int z) {
        public Pos step(Step d) {return new Pos(x+d.x,y+d.y,z+d.z);}
    }
    public enum Type { AIR, WASHABLE, WALL, CONTAINER, BLUE_ICE, EXISTING_FLUID, UNKNOWN }
    public interface PartialShape {boolean seals(Step side,PartialShape neighbour);}
    public record Cell(Type type,int faces,int water,boolean support,boolean blocksCurrent,PartialShape shape) {
        public Cell(Type type,int faces,int water,boolean support,boolean blocksCurrent) {this(type,faces,water,support,blocksCurrent,null);}
        public Cell(Type type,int faces) {this(type,faces,0,type==Type.WALL,type==Type.WALL);}
        public static Cell of(Type type) {return new Cell(type,63);}
        static Cell water(int code) {return new Cell(Type.AIR,63,code,false,false);}
        boolean open(Step d) {return (faces & 1<<d.ordinal())!=0;}
        boolean admitsFlow() {return type==Type.AIR || type==Type.WASHABLE;}
        boolean uncertain() {return type==Type.UNKNOWN || type==Type.EXISTING_FLUID;}
    }
    public interface View {Cell read(Pos p);}
    /** A zero vector with known=true means the horizontal current stops, not missing data. */
    public record Current(int x,int z,boolean known) {
        static final Current UNKNOWN=new Current(0,0,false);
        boolean still() {return x==0 && z==0;}
        boolean sameHeading(Current other) {
            return known==other.known && (long)x*other.z==(long)z*other.x
                    && (still() ? other.still() : (long)x*other.x+(long)z*other.z>0);
        }
    }
    public record Wet(int code,int before,boolean atRisk,Current current,boolean turned) {
        public int amount() {return WaterSpread.amount(code);}
        public boolean falling() {return code==FALL;}
        boolean wasWet() {return before!=0;}
        boolean changed() {return code!=before || turned;}
    }
    public enum Dry {GROUND, BANK}
    public record Result(Map<Pos,Wet> wet,Map<Pos,Integer> drained,Set<Pos> frozen,Set<Pos> washouts,Set<Pos> uncertainEdges,boolean partial,boolean limited,
            Map<Pos,Integer> surface, Map<Pos,Integer> oldSurface,Map<Pos,Byte> openCorners,Map<Pos,Dry> dry,Map<Pos,Current> currents,boolean renewalMatters,boolean existingSource,Set<Pos> placed,Set<Pos> blockedSources,Set<Pos> unknownSources) {
        public static final Result EMPTY=new Result(Map.of(),Map.of(),Set.of(),Set.of(),Set.of(),false,false,Map.of(),Map.of(),Map.of(),Map.of(),Map.of(),false,false,Set.of(),Set.of(),Set.of());
    }

    static final int MAX_SOURCES=16;
    private static final int NO_DROP=100,SLOPE=4;
    private final int maxLookups,maxChanges,maxTicks;
    private static final Cell UNKNOWN=Cell.of(Type.UNKNOWN),AIR=Cell.of(Type.AIR),ICE=new Cell(Type.WALL,0);
    private final Map<Pos,Cell> cache=new HashMap<>();
    private final Map<Pos,Integer> changes=new LinkedHashMap<>();
    private final Set<Pos> edges=new HashSet<>(), unresolved=new HashSet<>(), bounds=new HashSet<>(), washed=new HashSet<>();
    private final Set<Pos> queued=new HashSet<>(),activeWater=new HashSet<>();
    private final ArrayDeque<Pos> queue=new ArrayDeque<>();
    private final View view;
    private final List<Pos> sources;
    private final Set<Pos> placed=new LinkedHashSet<>(),blockedSources=new LinkedHashSet<>(),unknownSources=new LinkedHashSet<>();
    private int seedIndex;
    private final int radius,depth;
    private final boolean renew;

    private int ticks,readsInSlice;
    private long deadline;
    private final Map<Pos,Integer> pending=new LinkedHashMap<>();
    private final Set<Pos> frozen=new HashSet<>(), pendingIce=new HashSet<>();
    private final ArrayDeque<Pos> vectors=new ArrayDeque<>();
    private final Set<Pos> vectorSeen=new HashSet<>();
    private boolean capturing;
    private static final class Pause extends RuntimeException {
        private Pause(){super(null,null,false,false);}
    }
    private static final Pause PAUSE=new Pause();
    private boolean limited,renewalMatters,initialized,finished,valid;
    private Result result;

    public WaterSpread(View view,List<Pos> sources,int radius,int depth,boolean renew) {
        this.view=view;this.sources=List.copyOf(new LinkedHashSet<>(sources));
        if(this.sources.size()>MAX_SOURCES)throw new IllegalArgumentException("Too many water placements");
        this.radius=Math.clamp(radius,1,16);this.depth=Math.clamp(depth,1,12);this.renew=renew;
        int n=Math.max(1,this.sources.size());maxLookups=Math.min(6400,1600*n);
        maxChanges=Math.min(2048,512*n);maxTicks=Math.min(32768,8192*n);
    }
    public static Result predict(View view,Pos source,int radius,int depth) {
        return predict(view,List.of(source),radius,depth,true);
    }
    public static Result predict(View view,Pos source,int radius,int depth,boolean renew) {
        return predict(view,List.of(source),radius,depth,renew);
    }
    public static Result predict(View view,List<Pos> sources,int radius,int depth,boolean renew) {
        return new WaterSpread(view,sources,radius,depth,renew).advance(Long.MAX_VALUE);
    }
    private boolean inside(Pos p) {return within(p,0);}
    private boolean within(Pos p,int halo) {
        for(int i=0;i<sources.size();i++) {
            Pos source=sources.get(i);
            if(Math.abs(p.y-source.y)<=depth+halo && Math.abs(p.x-source.x)<=radius+halo && Math.abs(p.z-source.z)<=radius+halo)return true;
        }
        return false;
    }
    private Cell read(Pos p) {
        if(!within(p,1)) return UNKNOWN;
        Cell cell=cache.get(p);
        if(cell==null) {
            if(cache.size()>=maxLookups) {if(!capturing)limited=true;return UNKNOWN;}
            if(readsInSlice>0 && System.nanoTime()>=deadline) throw PAUSE;
            readsInSlice++; cell=view.read(p);cache.put(p,cell);
        }
        return cell;
    }
    private Cell land(Pos p) {
        if(frozen.contains(p)||pendingIce.contains(p))return ICE;
        if(washed.contains(p)||pending.getOrDefault(p,0)>0 && read(p).type==Type.WASHABLE)return AIR;
        return read(p);
    }
    private int water(Pos p) {
        Integer changed=pending.get(p);if(changed==null) changed=changes.get(p);
        return changed==null?land(p).water:changed;
    }
    private void schedule(Pos p) {
        if(inside(p) && queued.add(p)) queue.addLast(p);
    }
    private void set(Pos p,int value) {
        if(water(p)==value) return;
        if(!inside(p) || changes.size()+pending.size()>=maxChanges && !changes.containsKey(p) && !pending.containsKey(p)) {limited=true;return;}
        if(value!=0 && land(p).admitsFlow()) {
            for(Step d:SIDES) if(land(p.step(d)).type==Type.BLUE_ICE) {
                pendingIce.add(p);value=0;break;
            }
        }
        pending.put(p,value);
    }
    private void commit() {
        frozen.addAll(pendingIce);
        for(var e:pending.entrySet()) {
            var p=e.getKey();changes.put(p,e.getValue());
            if((e.getValue()!=0 || pendingIce.contains(p)) && cache.get(p).type==Type.WASHABLE) washed.add(p);
            if(e.getValue()!=0)schedule(p);
            for(Step d:NEIGHBOURS) schedule(p.step(d));
        }
        pending.clear();pendingIce.clear();
    }
    private void begin() {
        // Put every accepted bucket down, in key-press order, BEFORE any fluid
        // tick. The insertion index survives a sliced read; each placement commits
        // atomically while the flow queue waits for all the inputs.
        while(seedIndex<sources.size()) {
            Pos p=sources.get(seedIndex);Cell seed=read(p);
            if(seed.uncertain())unknownSources.add(p);
            else if(!(seed.admitsFlow()||seed.type==Type.CONTAINER))blockedSources.add(p);
            else {
                set(p,SOURCE);commit();placed.add(p);valid=true;
            }
            seedIndex++;
        }
        initialized=true;
    }
    /** A slow line-of-sight lookup can yield halfway through a fluid tick. Its edits
     * only become visible together; already surveyed cells stay cached for the retry. */
    public Result advance(long deadlineNanos) {
        if(finished) return result;
        deadline=deadlineNanos;readsInSlice=0;
        try {
            if(!initialized) begin();
            while(!queue.isEmpty() && ticks<maxTicks) {
                var p=queue.element();tick(p);
                queue.removeFirst();queued.remove(p);commit();ticks++;
                if(System.nanoTime()>=deadline && !queue.isEmpty()) return null;
            }
            if(!capturing) {
                limited|=!queue.isEmpty();capturing=true;
                if(valid) {
                    for(var source:placed)offerVector(source);
                    for(Pos p:changes.keySet()) {
                        offerVector(p); for(Step d:NEIGHBOURS) offerVector(p.step(d));
                    }
                }
            }
            while(!vectors.isEmpty()) {
                sampleVector(vectors.element()); vectors.removeFirst();
                if(System.nanoTime()>=deadline && !vectors.isEmpty()) return null;
            }
        } catch(Pause ignore) {pending.clear();pendingIce.clear();return null;}
        finished=true;return result=sources.isEmpty()?Result.EMPTY:finish();
    }
    private void offerVector(Pos p) {
        if(inside(p) && knownWater(p,false)>0 && vectorSeen.size()<maxChanges && vectorSeen.add(p)) vectors.add(p);
    }
    private void sampleVector(Pos p) {
        read(p.step(Step.UP));
        for(Step d:SIDES) {
            var n=p.step(d);var c=read(n);
            if(!c.uncertain() && !c.blocksCurrent && (knownWater(n,false)==0 || c.water==0)) read(n.step(Step.DOWN));
        }
        var c=current(p,false);
        if(c.known()&&!c.still()) {
            int dx=Integer.signum(c.x()),dz=Integer.signum(c.z());
            if(dx!=0)offerVector(new Pos(p.x()+dx,p.y(),p.z()));
            if(dz!=0)offerVector(new Pos(p.x(),p.y(),p.z()+dz));
            if(dx!=0 && dz!=0)offerVector(new Pos(p.x()+dx,p.y(),p.z()+dz));
        }
    }
    private boolean open(Pos p,Step d) {return land(p).open(d);}
    private boolean pass(Pos p,Step d,Pos n) {
        var a=land(p);var b=land(n);
        return a.open(d) && b.open(d.opposite()) && (a.shape==null || b.shape==null || !a.shape.seals(d,b.shape));
    }
    private boolean flowable(Pos q,int code) {
        var c=land(q);
        return c.admitsFlow() || c.type==Type.CONTAINER && code==SOURCE && c.water==0;
    }
    private boolean hole(Pos p,Pos witness) {
        Pos below=p.step(Step.DOWN);Cell floor=land(below);
        if(floor.uncertain()) {if(open(p,Step.DOWN)){edges.add(witness);unresolved.add(below);}return false;}
        return pass(p,Step.DOWN,below) && (water(below)!=0 || flowable(below,FALL));
    }
    private int nextWater(Pos p,Pos witness) {
        int strongest=0,sources=0;
        boolean unknown=false;
        for(Step d:SIDES) {
            Pos n=p.step(d);Cell c=land(n);
            if(c.uncertain()) {if(open(p,d)){unknown=true;unresolved.add(n);}continue;}
            if(!pass(p,d,n)) continue;
            int adjacent=water(n);
            strongest=Math.max(strongest,amount(adjacent));
            if(adjacent==SOURCE) sources++;
        }
        if(sources>=2) {
            Pos below=p.step(Step.DOWN);
            if(land(below).support || water(below)==SOURCE) {
                renewalMatters=true;if(renew) return SOURCE;
            } else if(land(below).uncertain()) {unknown=true;unresolved.add(below);}
        }
        Pos above=p.step(Step.UP);
        if(land(above).uncertain()) {if(open(p,Step.UP)){unknown=true;unresolved.add(above);}}
        else if(water(above)!=0 && pass(p,Step.UP,above)) return FALL;
        int next=Math.max(0,strongest-1);
        // An obscured feeder might sustain water we can already see. Don't claim it dries.
        if(unknown) {edges.add(witness);if(amount(land(p).water)>next) return land(p).water;}
        return next;
    }
    private void tick(Pos p) {
        int here=water(p);
        if(here==0) return;
        activeWater.add(p);
        if(here!=SOURCE) {
            int fresh=nextWater(p,p);
            if(fresh!=here) set(p,fresh);
            here=water(p);if(here==0) return;
        }
        Pos below=p.step(Step.DOWN);
        var floor=land(below);
        if(floor.uncertain() && open(p,Step.DOWN)) {edges.add(p);unresolved.add(below);return;}
        if(water(below)==0 && pass(p,Step.DOWN,below) && (floor.admitsFlow() || floor.type==Type.CONTAINER)) {
            int down=nextWater(below,p);
            if(down!=0 && flowable(below,down)) {
                if(!inside(below)) {edges.add(p);bounds.add(p);return;}
                set(below,down);
                int sources=0;for(Step side:SIDES) if(water(p.step(side))==SOURCE) sources++;
                if(sources<3) return;
            }
        }
        if(here!=SOURCE && hole(p,p) || amount(here)<=1) return;
        int best=NO_DROP+1;
        int[] costs={NO_DROP+1,NO_DROP+1,NO_DROP+1,NO_DROP+1},states=new int[4];
        for(int i=0;i<4;i++) {
            var d=SIDES[i];var n=p.step(d);var target=land(n);
            if(target.uncertain()) {if(open(p,d)){edges.add(p);unresolved.add(n);}continue;}
            if(water(n)==SOURCE || !pass(p,d,n) || !target.admitsFlow() && target.type!=Type.CONTAINER) continue;
            int state=nextWater(n,p);
            if(!flowable(n,state) || state==0) continue;
            // Occupied flow can win the nearest-outlet search but cannot be overwritten by a side spread.
            costs[i]=slope(p,n);states[i]=state;best=Math.min(best,costs[i]);
        }
        if(best<=NO_DROP) for(int i=0;i<4;i++) if(costs[i]==best) {
            Pos n=p.step(SIDES[i]);
            if(!inside(n)) {edges.add(p);bounds.add(p);continue;}
            if(water(n)==0) set(n,states[i]);
        }
    }
    private record Search(Pos p,int steps) {}
    private int slope(Pos origin,Pos entry) {
        var todo=new ArrayDeque<Search>();var visited=new HashSet<Pos>();
        todo.add(new Search(entry,0));visited.add(origin);visited.add(entry);
        while(!todo.isEmpty()) {
            var cur=todo.removeFirst();var p=cur.p;
            if(hole(p,origin)) return cur.steps;
            if(cur.steps>=SLOPE) continue;
            for(var d:SIDES) {
                var n=p.step(d);
                if(visited.contains(n) || !open(p,d)) continue;
                Cell c=land(n);
                if(c.uncertain()) {edges.add(origin);unresolved.add(n);continue;}
                if(flowable(n,FALL) && water(n)!=SOURCE && pass(p,d,n)) {visited.add(n);todo.addLast(new Search(n,cur.steps+1));}
            }
        }
        return NO_DROP;
    }
    private int knownWater(Pos p,boolean before) {
        if(!before && frozen.contains(p)) return 0;
        var c=cache.get(p);
        if(c==null || c.uncertain()) return -1;
        return before?c.water:changes.getOrDefault(p,c.water);
    }
    private Current current(Pos p,boolean before) {
        int h=amount(knownWater(p,before)),x=0,z=0;
        if(h<=0) return Current.UNKNOWN;
        for(var d:SIDES) {
            var n=p.step(d);int w=knownWater(n,before);
            if(w<0) return Current.UNKNOWN;
            int gradient=0;
            if(w!=0) gradient=h-amount(w);
            else if((before || !frozen.contains(n)) && (!cache.get(n).blocksCurrent || !before && washed.contains(n))) {
                int lower=knownWater(n.step(Step.DOWN),before);
                if(lower<0) return Current.UNKNOWN;
                if(lower!=0) gradient=h-amount(lower)+8;
            }
            x+=d.x*gradient;z+=d.z*gradient;
        }
        return new Current(x,z,true);
    }
    private Result finish() {
        // Only the delta is painted. Keep surveyed neighbouring water for surface
        // heights and current traces without flooding an unchanged river with ink.
        Map<Pos,Integer> surface=new HashMap<>(),oldSurface=new HashMap<>(); Map<Pos,Current> currents=new HashMap<>(); Map<Pos,Dry> dry=new HashMap<>(); Map<Pos,Byte> openCorners=new HashMap<>();
        Set<Pos> candidates=new LinkedHashSet<>(changes.keySet());candidates.addAll(placed);
        for(var p:changes.keySet()) for(var d:NEIGHBOURS) candidates.add(p.step(d));
        Map<Pos,Wet> visible=new LinkedHashMap<>();Map<Pos,Integer> drained=new HashMap<>();
        for(var p:cache.keySet()) {
            int old=knownWater(p,true);if(old>0)oldSurface.put(p,old);
            int code=knownWater(p,false);
            int airBits=(old==0 && !cache.get(p).support?1:0) | (code==0 && !land(p).support?2:0);
            if(airBits!=0)openCorners.put(p,(byte)airBits);
            if(code==0 && inside(p))dry.put(p,land(p).admitsFlow()?Dry.GROUND:Dry.BANK);
            if(code<=0) continue;
            surface.put(p,code);if(inside(p))currents.put(p,current(p,false));
        }
        for(var p:candidates) {
            if(!inside(p) || frozen.contains(p)) continue;
            int before=knownWater(p,true),after=knownWater(p,false);
            if(before<0 || after<0) continue;
            if(after==0) {if(before!=0) drained.put(p,before);continue;}
            var flow=currents.get(p);
            var oldFlow=before==0?Current.UNKNOWN:current(p,true);
            boolean turned=flow.known && oldFlow.known && !flow.sameHeading(oldFlow);
            if(placed.contains(p) || before!=after || turned)
                visible.put(p,new Wet(after,before,washed.contains(p),flow,turned));
        }
        // Existing feeders can continue beyond a placement's survey. In that case
        // the preview must not promise a complete result.
        var edited=new HashSet<>(changes.keySet());edited.addAll(activeWater);
        for(var p:edited)for(Step side:NEIGHBOURS) {
            var n=p.step(side);
            if(!inside(n) && knownWater(n,false)!=0) {bounds.add(p);edges.add(p);}
        }
        Set<Pos> caution=new HashSet<>(bounds);caution.retainAll(visible.keySet());
        for(var p:visible.keySet())for(Step side:NEIGHBOURS) if(unresolved.contains(p.step(side)) && open(p,side)){caution.add(p);break;}
        return new Result(Map.copyOf(visible),Map.copyOf(drained),Set.copyOf(frozen),Set.copyOf(washed),Set.copyOf(caution),!edges.isEmpty()||limited||!unknownSources.isEmpty(),limited,
                Map.copyOf(surface),Map.copyOf(oldSurface),Map.copyOf(openCorners),Map.copyOf(dry),Map.copyOf(currents),renewalMatters,
                !placed.isEmpty()&&placed.stream().allMatch(p->knownWater(p,true)==SOURCE),
                Set.copyOf(placed),Set.copyOf(blockedSources),Set.copyOf(unknownSources));
    }
}
