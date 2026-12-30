package com.agentkosticka.fluidpreview;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** A bounded, reusable real-liquid settling phase, independent of hypothetical bucket contents. */
final class RealForecast {
    record Observation(Cell cell,boolean remembered) {}
    interface Observer {Observation read(Pos p);}
    record Eye(double x,double y,double z) {
        double distance2(Eye other){
            double dx=x-other.x,dy=y-other.y,dz=z-other.z;return dx*dx+dy*dy+dz*dz;
        }
    }
    record Scope(List<Pos> anchors,int radius,int depth,boolean renew,boolean lavaRenew,boolean expanded,boolean allowRemembered) {
        Scope {anchors=List.copyOf(new LinkedHashSet<>(anchors));}
        boolean contains(Pos p) {
            for(Pos a:anchors)if(Math.abs((long)p.x()-a.x())<=radius+4&&Math.abs((long)p.z()-a.z())<=radius+4
                    &&p.y()<=a.y()+Math.min(depth,16)+4&&p.y()>=a.y()-depth-4)return true;
            return false;
        }
    }

    /** At most three normal snapshots, or two larger ones. They never hold live world references once settled. */
    static final class Cache {
        private static final long MOVING_AGE=20,STABLE_AGE=100;
        private final LinkedHashMap<Scope,Entry> entries=new LinkedHashMap<>(4,.75f,true);
        private long builds;
        void clear(){entries.clear();}
        long builds(){return builds;}
        void observe(Pos p,Cell now) {
            for(Entry entry:entries.values()) {
                if(entry.snapshot==null||!entry.scope.contains(p))continue;
                Cell old=entry.cells.get(p);
                if(old!=null?!Objects.equals(old,now):!now.uncertain()&&now.water()>0)entry.dirty=true;
            }
        }
        Entry get(Scope scope,Object owner,Observer observer,Supplier<Collection<Pos>> wetSeeds,
                  List<Pour> pours,long tick,Supplier<Eye> eye) {
            Entry current=entries.get(scope);
            if(current!=null&&current.owner.get()==owner&&!current.dirty
                    &&(current.snapshot==null||tick-current.completedTick<(current.dynamic?MOVING_AGE:STABLE_AGE)))return current;
            var fresh=new Entry(scope,owner,observer,wetSeeds.get(),pours,eye);
            entries.put(scope,fresh);builds++;
            int limit=scope.expanded?2:3;
            while(entries.size()>limit)entries.remove(entries.keySet().iterator().next());
            return fresh;
        }
        void discard(Scope scope,Entry entry){if(entries.get(scope)==entry)entries.remove(scope);}
    }

    private static final class Entry {
        final Scope scope;
        final WeakReference<Object> owner;
        final LinkedHashMap<Pos,Cell> cells=new LinkedHashMap<>();
        final LinkedHashSet<Pos> seeds=new LinkedHashSet<>();
        final List<Pos> probes;
        Observer observer;
        Supplier<Eye> eye;
        WaterSpread settling;
        WaterSpread.Baseline snapshot;
        Eye completedEye;
        long completedTick;
        boolean reused,dirty,discoveryLimited,dynamic;
        List<Pos> validationPoints=List.of();
        int scanned,validationIndex;
        Entry(Scope scope,Object owner,Observer observer,Collection<Pos> wetSeeds,List<Pour> pours,Supplier<Eye> eye) {
            this.scope=scope;this.owner=new WeakReference<>(owner);this.observer=observer;this.eye=eye;
            for(Pos p:wetSeeds)if(scope.contains(p))seeds.add(p);
            var anchors=new LinkedHashSet<Pos>();
            for(Pour pour:pours)anchors.add(pour.pos());
            anchors.addAll(scope.anchors);
            // Probe closest cells first and round-robin the anchors. This
            // isn't a depth*radius volume scan: connected streams are followed
            // by the engine, and late discoveries cause a new baseline.
            var nearby=new LinkedHashSet<Pos>();
            int[] heights={0,-1,1,-2,2};
            int limit=Math.min(scope.expanded?2400:1500,Math.max(1000,400*anchors.size()));
            // First locate same-height real sources out to eight blocks in
            // every direction (a separated source may spread into the pour).
            // Near the anchor also sample a few vertical layers; more distant
            // neighboring heights use compass/diagonal witnesses. Connected
            // real flows then grow from those genuinely observed seeds.
            outer:for(int ring=0;ring<=8;ring++)for(int dy:heights)for(int dx=-ring;dx<=ring;dx++)for(int dz=-ring;dz<=ring;dz++){
                if(Math.max(Math.abs(dx),Math.abs(dz))!=ring)continue;
                if(ring>3&&dy!=0&&(Math.abs(dy)>1||dx!=0&&dz!=0&&Math.abs(dx)!=Math.abs(dz)))continue;
                for(Pos anchor:anchors){
                    Pos p=anchor.offset(dx,dy,dz);
                    if(scope.contains(p))nearby.add(p);
                    if(nearby.size()>=limit){discoveryLimited=true;break outer;}
                }
            }
            probes=List.copyOf(nearby);
        }
        private Cell sample(Pos p) {
            Cell known=cells.get(p);
            if(known!=null)return known;
            var o=observer.read(p);reused|=o.remembered;cells.put(p,o.cell);
            return o.cell;
        }
        boolean advance(long deadline,long tick) {
            if(snapshot!=null)return true;
            while(scanned<probes.size()){
                if(System.nanoTime()>=deadline)return false;
                Pos p=probes.get(scanned++);
                Cell c=sample(p);
                if(!c.uncertain()&&c.water()>0)seeds.add(p);
            }
            if(settling==null)settling=WaterSpread.settled(this::sample,List.of(),List.copyOf(seeds),
                    scope.anchors,scope.radius,scope.depth,scope.renew,scope.expanded);
            if(System.nanoTime()>=deadline)return false;
            Result actual=settling.advance(deadline);
            if(actual==null)return false;
            dynamic=!actual.wet().isEmpty()||!actual.drained().isEmpty()||!actual.reactions().isEmpty();
            var validation=new LinkedHashSet<>(seeds);
            validation.addAll(actual.wet().keySet());validation.addAll(actual.drained().keySet());validation.addAll(actual.reactions().keySet());
            validation.addAll(scope.anchors);validationPoints=List.copyOf(validation);
            snapshot=settling.baseline();completedTick=tick;completedEye=eye.get();
            settling=null;observer=null;eye=null;
            return snapshot!=null;
        }
        void validateOne(Observer current) {
            // Periodic expiry refreshes the whole footprint. This cheap extra
            // check catches a changing nearby actual stream while aim churns.
            if(validationPoints.isEmpty())return;
            Pos pos=validationPoints.get(Math.floorMod(validationIndex++,validationPoints.size()));
            if(pos!=null){
                var seen=current.read(pos);
                if(!seen.remembered&&!seen.cell.uncertain()) {
                    Cell old=cells.get(pos);
                    if(old!=null&&!old.equals(seen.cell))dirty=true;
                }
            }
        }
    }

    static final class Job {
        private static final int MAX_RETRIES=2;
        private final Cache cache;
        private final Scope scope;
        private final Object owner;
        private final List<Pour> pours;
        private final Observer observer;
        private final Supplier<Collection<Pos>> wetSeeds;
        private final LongSupplier ticks;
        private final Supplier<Eye> eye;
        private Entry real;
        private WaterSpread virtual;
        private final boolean sequential;
        private boolean validated,remembered,lateWet;
        private int retries;
        Job(Cache cache,Scope scope,Object owner,List<Pour> pours,Observer observer,
            Supplier<Collection<Pos>> wetSeeds,LongSupplier ticks,Supplier<Eye> eye,boolean sequential) {
            this.sequential=sequential;
            this.cache=cache;this.scope=scope;this.owner=owner;this.pours=List.copyOf(pours);
            this.observer=observer;this.wetSeeds=wetSeeds;this.ticks=ticks;this.eye=eye;
        }
        boolean lastSeen(){return remembered;}
        Result advance(long deadline) {
            long tick=ticks.getAsLong();
            if(real==null)real=cache.get(scope,owner,observer,wetSeeds,pours,tick,eye);
            if(virtual==null&&!validated&&real.snapshot!=null){
                validated=true;real.validateOne(observer);
                if(real.dirty){cache.discard(scope,real);real=null;validated=false;return null;}
            }
            if(!real.advance(deadline,tick))return null;
            if(virtual==null){
                if(System.nanoTime()>=deadline)return null;
                validated=true;
                remembered=real.reused||real.completedEye.distance2(eye.get())>.5;
                virtual=WaterSpread.fromBaseline(p->{
                    var actual=observer.read(p);remembered|=actual.remembered;
                    if(!actual.cell.uncertain()&&actual.cell.water()>0&&!real.cells.containsKey(p))lateWet=true;
                    return actual.cell;
                },real.snapshot,pours,List.of(),scope.radius,scope.depth,scope.renew,scope.expanded,sequential);
            }
            Result done=virtual.advance(deadline);
            if(done==null)return null;
            if((lateWet||real.dirty)&&retries++<MAX_RETRIES){
                // The hypothetical reach revealed a real liquid that wasn't
                // in our baseline, or an observed cell changed. Re-settle it
                // first instead of publishing out-of-order fluid interactions.
                cache.discard(scope,real);real=null;virtual=null;lateWet=false;validated=false;
                return null;
            }
            return lateWet||real.dirty||real.discoveryLimited?partial(done):done;
        }
    }

    private static Result partial(Result r) {
        if(r.partial()&&r.baselinePartial())return r;
        return new Result(r.wet(),r.drained(),r.frozen(),r.washouts(),r.uncertainEdges(),true,r.limited(),
                r.surface(),r.oldSurface(),r.openCorners(),r.dry(),r.currents(),r.renewalMatters(),r.existingSource(),
                r.placed(),r.blockedSources(),r.unknownSources(),r.liquids(),r.oldLiquids(),r.reactions(),r.fireRisks(),r.approximate(),
                r.baselineSurface(),r.baselineLiquids(),r.baselineReactions(),true,r.frontier());
    }
}
