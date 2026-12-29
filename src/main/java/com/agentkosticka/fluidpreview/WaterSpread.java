package com.agentkosticka.fluidpreview;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** A single bucket in stationary terrain. Off-world work has no reference to a client or server. */
public final class WaterSpread {
    public enum Step {
        NORTH(0,0,-1), SOUTH(0,0,1), WEST(-1,0,0), EAST(1,0,0), DOWN(0,-1,0), UP(0,1,0);
        final int x, y, z;
        Step(int x, int y, int z) { this.x=x; this.y=y; this.z=z; }
        Step opposite() { return switch(this) { case NORTH->SOUTH; case SOUTH->NORTH; case EAST->WEST; case WEST->EAST; case DOWN->UP; case UP->DOWN; }; }
    }
    private static final Step[] SIDES = {Step.NORTH, Step.SOUTH, Step.WEST, Step.EAST};
    public record Pos(int x, int y, int z) {
        public Pos step(Step d) { return new Pos(x+d.x, y+d.y, z+d.z); }
    }
    public enum Type { AIR, WASHABLE, WALL, CONTAINER, EXISTING_FLUID, UNKNOWN }
    public record Cell(Type type, int faces) {
        public static Cell of(Type type) { return new Cell(type, 63); }
        boolean open(Step d) { return (faces & (1<<d.ordinal()))!=0; }
        boolean admitsFlow() { return type == Type.AIR || type == Type.WASHABLE; }
        boolean uncertain() { return type == Type.UNKNOWN || type == Type.EXISTING_FLUID; }
    }
    public interface View { Cell read(Pos p); }
    public record Wet(int amount, boolean falling, boolean atRisk, Step from) {}
    public record Result(Map<Pos, Wet> wet, Set<Pos> uncertainEdges, boolean limited) {
        public static final Result EMPTY = new Result(Map.of(), Set.of(), false);
    }

    private static final int NO_HOLE = 99, SLOPE = 4;
    private static final int MAX_LOOKUPS = 1600, MAX_WET = 512;
    private final Map<Pos,Cell> cache = new HashMap<>();
    private final Map<Pos,Wet> wet = new LinkedHashMap<>();
    private final Set<Pos> edges = new HashSet<>();
    private final ArrayDeque<Pos> pending = new ArrayDeque<>();
    private final View view;
    private final Pos source;
    private final int radius, depth;
    private boolean limited;

    private WaterSpread(View view, Pos source, int radius, int depth) {
        this.view=view; this.source=source;
        this.radius=Math.clamp(radius, 1, 16); this.depth=Math.clamp(depth, 1, 12);
    }

    public static Result predict(View view, Pos source, int radius, int depth) {
        return new WaterSpread(view, source, radius, depth).run();
    }

    private Cell read(Pos p) {
        if (p.y > source.y || p.y < source.y-depth ||
            Math.abs(p.x-source.x) > radius || Math.abs(p.z-source.z) > radius) return Cell.of(Type.UNKNOWN);
        var cell = cache.get(p);
        if (cell != null) return cell;
        if (cache.size() >= MAX_LOOKUPS) { limited=true; return Cell.of(Type.UNKNOWN); }
        cell = view.read(p); cache.put(p, cell); return cell;
    }

    private boolean exit(Pos from, Step dir) {
        var c=read(from);
        return (wet.containsKey(from) && !(from.equals(source) && c.type==Type.CONTAINER)) || c.open(dir);
    }

    private boolean enter(Pos to, Step dir, Cell c) {
        return c.admitsFlow() && (wet.containsKey(to) || c.open(dir.opposite()));
    }

    private Result run() {
        var seed = read(source);
        if (!seed.admitsFlow() && seed.type != Type.CONTAINER) return Result.EMPTY;
        add(source, 8, false, null);
        while (!pending.isEmpty()) {
            Pos p = pending.removeFirst(); Wet here = wet.get(p);
            Pos below=p.step(Step.DOWN);
            if (exit(p, Step.DOWN)) {
                Cell floor = read(below);
                if (floor.uncertain()) { edges.add(p); continue; }
                if (enter(below,Step.DOWN,floor)) {
                    add(below, 8, true, Step.DOWN);
                    // The newly filled block schedules its source again. A source
                    // then spreads sideways even though the block below contains water.
                    if (!p.equals(source)) continue;
                }
            }
            int next=here.amount-1;
            if (next <= 0) continue;
            int[] cost = {NO_HOLE+1,NO_HOLE+1,NO_HOLE+1,NO_HOLE+1};
            int best=NO_HOLE+1;
            for (int i=0;i<SIDES.length;i++) {
                Step side=SIDES[i]; Pos n=p.step(side);
                if (!exit(p,side) || n.equals(source)) continue;
                Cell c=read(n);
                if (c.uncertain()) { edges.add(p); continue; }
                if (!enter(n,side,c)) continue;
                int distance=nearestHole(p,n);
                cost[i]=distance; best=Math.min(best,distance);
            }
            if (best<=NO_HOLE) for (int i=0;i<SIDES.length;i++) if (cost[i]==best)
                add(p.step(SIDES[i]),next,false,SIDES[i]);
        }
        return new Result(Map.copyOf(wet),Set.copyOf(edges),limited);
    }

    private record Search(Pos pos, int steps) {}
    private int nearestHole(Pos origin, Pos entry) {
        var queue=new ArrayDeque<Search>(); var visited=new HashSet<Pos>();
        queue.add(new Search(entry,0)); visited.add(origin); visited.add(entry); visited.add(source);
        while (!queue.isEmpty()) {
            var node=queue.removeFirst(); Pos p=node.pos;
            Cell below=read(p.step(Step.DOWN));
            if (exit(p,Step.DOWN) && enter(p.step(Step.DOWN),Step.DOWN,below)) return node.steps;
            // An unknown branch could hide a closer outlet. Mark the known preview,
            // not the concealed block, and never search beyond it.
            if (below.uncertain()) edges.add(origin);
            if (node.steps>=SLOPE) continue;
            for (Step d: SIDES) {
                Pos n=p.step(d);
                if (visited.contains(n) || !exit(p,d)) continue;
                var cell=read(n);
                if (enter(n,d,cell)) { visited.add(n); queue.addLast(new Search(n,node.steps+1)); }
                else if (cell.uncertain()) edges.add(origin);
            }
        }
        return NO_HOLE;
    }

    private void add(Pos p, int amount, boolean falling, Step from) {
        var old=wet.get(p);
        if (old!=null && old.amount>=amount) return;
        if (wet.size()>=MAX_WET && old==null) { limited=true; if (from!=null) edges.add(p.step(from.opposite())); return; }
        wet.put(p,new Wet(amount,falling,read(p).type==Type.WASHABLE,from));
        pending.addLast(p);
    }
}
