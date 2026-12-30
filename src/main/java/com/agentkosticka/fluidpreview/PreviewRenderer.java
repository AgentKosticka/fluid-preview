package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Draw the proposed water, not a row of boxes over every block in an existing river. */
public final class PreviewRenderer {
    private PreviewRenderer() {}
    private record Tile(AABB bounds,Gizmo drawing) {}
    private static Result cached;
    private static List<Tile> mesh=List.of(),guideMesh=List.of();
    private static ForecastSurface.Guide cachedGuide;
    private static Result guideResult;
    private static int guideOpacity;
    private static final int NEW=0x488eea,CHANGED=0x41d6b7,PALE=0xd4f4ff,AMBER=0xf5bd69,RED=0xff7767;
    public static boolean active() { var gui=net.minecraft.client.Minecraft.getInstance().gui;return gui.screen()==null && !gui.hud.isHidden() && FluidPreview.source!=null && (FluidPreview.building || !FluidPreview.result.wet().isEmpty() || !FluidPreview.result.frozen().isEmpty()) && FluidPreview.CONFIG.opacity>0; }
    public static void draw(Frustum frustum) {
        var r=FluidPreview.result;var config=FluidPreview.CONFIG;
        if(cached!=r) {cached=r; mesh=FluidPreview.building?List.of():mesh(r,FluidPreview.source,config);}
        for(var t:mesh) if(frustum.isVisible(t.bounds)) Gizmos.addGizmo(t.drawing);
        var guide=FluidPreview.guide;
        if(guide==null || !config.directions){cachedGuide=null;guideResult=null;guideMesh=List.of();}
        else {
            if(cachedGuide!=guide||guideResult!=r||guideOpacity!=config.opacity){
                cachedGuide=guide;guideResult=r;guideOpacity=config.opacity;guideMesh=guideMesh(r,guide,guideOpacity);
            }
            for(var t:guideMesh)if(frustum.isVisible(t.bounds))Gizmos.addGizmo(t.drawing);
        }
        for(var p:FluidPreview.DAMS) {
            var b=new AABB(Terrain.block(p)).deflate(.006);
            if(frustum.isVisible(b)) Gizmos.cuboid(b,GizmoStyle.strokeAndFill(color(AMBER,config.opacity*5),1.5f,color(AMBER,config.opacity/2)));
        }
    }
    private static List<Tile> guideMesh(Result r,ForecastSurface.Guide guide,int opacity) {
        var built=new ArrayList<Tile>();Vec3 previous=null;
        // Even 254 alpha selects vanilla’s translucent no-depth-write pass: the real
        // river then tints the path blue. Solid ink stays depth-tested against terrain.
        // Leave the water fill itself translucent, and still allow very faint settings.
        int ink=Math.min(255,opacity*255/20);
        int pale=color(PALE,ink),under=color(0x163448,ink),light=color(0xf5fbff,ink);
        for(var p:guide.points()) {
            Vec3 c=at(r,p,.5,.5,.070);
            if(previous!=null){
                Vec3 from=previous,litFrom=from.add(0,.002,0),litTo=c.add(0,.002,0);
                built.add(new Tile(new AABB(from,c).inflate(.075),(g,f)->{
                    g.addLine(from,c,under,4.3f);g.addLine(litFrom,litTo,light,2.4f);
                }));
            }else{
                var ring=new Vec3[12];
                for(int i=0;i<ring.length;i++){double a=i*Math.PI*2/ring.length;ring[i]=c.add(.17*Math.cos(a),0,.17*Math.sin(a));}
                built.add(new Tile(new AABB(Terrain.block(p)),(g,f)->{for(int i=0;i<ring.length;i++)g.addLine(ring[i],ring[(i+1)%ring.length],pale,2);}));
            }
            previous=c;
        }
        if(previous!=null&&guide.points().size()>1) {
            Vec3 end=previous;built.add(new Tile(new AABB(Terrain.block(guide.points().getLast())),(g,f)->g.addPoint(end,pale,5)));
        }
        return List.copyOf(built);
    }
    private static List<Tile> mesh(Result r,Pos source,Settings settings) {
        int a=settings.opacity*255/100;
        var tiles=new ArrayList<Tile>();
        var cautions=new java.util.ArrayList<>(r.uncertainEdges());
        cautions.sort(java.util.Comparator.comparingInt(Pos::y).thenComparingInt(Pos::z).thenComparingInt(Pos::x));
        var marked=new java.util.ArrayList<Pos>();
        // One small warning per boundary stretch, rather than a yellow grid over the river.
        for(var p:cautions)if(marked.stream().noneMatch(n->n.y()==p.y()&&Math.abs(n.x()-p.x())+Math.abs(n.z()-p.z())<=2))marked.add(p);
        for(var entry:r.wet().entrySet()) {
            Pos p=entry.getKey();Wet w=entry.getValue();
            boolean seed=p.equals(source),noop=seed && r.existingSource() && !w.changed(),risk=w.atRisk() && settings.washout;
            boolean uncertain=settings.boundaries && marked.contains(p);
            int fill=color(w.wasWet()?CHANGED:NEW,a),edge=color(w.wasWet()?0x91f5dd:0x9fcdff,Math.min(255,2*a));
            Vec3[] top={at(r,p,0,0,.012),at(r,p,0,1,.012),at(r,p,1,1,.012),at(r,p,1,0,.012)};
            Vec3[] floor={new Vec3(p.x(),p.y()+.004,p.z()),new Vec3(p.x(),p.y()+.004,p.z()+1),
                new Vec3(p.x()+1,p.y()+.004,p.z()+1),new Vec3(p.x()+1,p.y()+.004,p.z())};
            // W, S, E, N match the top face's four edges.
            Step[] borders={Step.WEST,Step.SOUTH,Step.EAST,Step.NORTH}; boolean[] rim=new boolean[4],side=new boolean[4];
            for(int i=0;i<4;i++) {
                Pos n=p.step(borders[i]); var neighbour=r.wet().get(n);rim[i]=neighbour==null || w.wasWet()&&!neighbour.wasWet();side[i]=!r.surface().containsKey(n);
            }
            boolean cap=!r.surface().containsKey(p.step(Step.UP));
            var lines=new ArrayList<Stroke>(); int ink=color(w.wasWet()&&!seed?0x9feeda:PALE,Math.min(255,2*a));
            if(seed) diamond(r,p,.28,ink,2.4f,lines);
            else if(w.code()==SOURCE && w.before()!=SOURCE) diamond(r,p,.13,edge,1.8f,lines);
            if(risk) {
                lines.add(stroke(r,p,.23,.23,.77,.77,color(RED,Math.min(255,3*a)),2.5f));
                lines.add(stroke(r,p,.77,.23,.23,.77,color(RED,Math.min(255,3*a)),2.5f));
            }
            if(uncertain) {
                int amber=color(AMBER,Math.min(255,3*a));
                lines.add(stroke(r,p,.1,.36,.1,.1,amber,1.8f));lines.add(stroke(r,p,.1,.1,.36,.1,amber,1.8f));
            }
            boolean sparse=(Math.floorMod(p.x()-source.x(),2)==0 && Math.floorMod(p.z()-source.z(),2)==0) || w.wasWet();
            if(settings.directions && !seed && !risk && sparse && cap && w.current().known() && !w.current().still()) {
                var c=w.current();double scale=.18/Math.hypot(c.x(),c.z()),dx=c.x()*scale,dz=c.z()*scale;
                lines.add(stroke(r,p,.5-dx-.62*dz,.5-dz+.62*dx,.5+dx,.5+dz,ink,1.4f));
                lines.add(stroke(r,p,.5-dx+.62*dz,.5-dz-.62*dx,.5+dx,.5+dz,ink,1.4f));
            }
            if(settings.directions && w.falling() && r.surface().containsKey(p.step(Step.UP)) && Math.floorMod(p.y()-source.y(),2)==0) {
                for(int i=0;i<4;i++) if(side[i]) {
                    int j=(i+1)%4;
                    var middle=floor[i].lerp(floor[j],.5).add(0,.38,0);
                    var span=floor[j].subtract(floor[i]).scale(.14);
                    lines.add(new Stroke(middle.add(span).add(0,.18,0),middle,ink,1.4f));
                    lines.add(new Stroke(middle.subtract(span).add(0,.18,0),middle,ink,1.4f));
                }
            }
            // Marks for a lower forecast sit on the current waterline as well: the
            // real river is still drawn and may cover a lowered forecast underneath.
            if(w.wasWet() && amount(w.before())>w.amount()) {
                double old=p.y()+amount(w.before())/9d+.03;
                lines.add(new Stroke(new Vec3(p.x()+.22,old,p.z()+.5),new Vec3(p.x()+.78,old,p.z()+.5),edge,2));
            }
            tiles.add(new Tile(new AABB(Terrain.block(p)).inflate(.035),(g,f)->{
                if(!noop) {
                    if(cap) g.addQuad(top[0],top[1],top[2],top[3],fill);
                    for(int i=0;i<4;i++) {
                        int j=(i+1)%4;
                        if(side[i]) g.addQuad(top[j],top[i],floor[i],floor[j],fill);
                        if(cap && rim[i]) g.addLine(top[i],top[j],edge,1.25f);
                    }
                }
                for(var line:lines) g.addLine(line.start,line.end,line.color,line.width);
            }));
        }
        for(var p:r.frozen()) {
            var b=new AABB(Terrain.block(p)).deflate(.012);
            int ice=color(0xbdeeff,a/2),outline=color(0xe4f7ff,Math.min(255,2*a));
            Vec3 nw=new Vec3(p.x()+.13,p.y()+.993,p.z()+.13),se=nw.add(.74,0,.74);
            Vec3 sw=nw.add(0,0,.74),ne=nw.add(.74,0,0);
            tiles.add(new Tile(b,(g,f)->{
                g.addQuad(nw,sw,se,ne,ice);
                g.addLine(nw,sw,outline,1.3f); g.addLine(sw,se,outline,1.3f);
                g.addLine(ne,se,outline,1.3f); g.addLine(nw,ne,outline,1.3f);
                g.addLine(nw,se,outline,1.6f); g.addLine(ne,sw,outline,1.6f);
            }));
        }
        if(settings.washout)for(Pos p:r.washouts()) {
            if(r.wet().containsKey(p))continue; // Already marked on the water surface.
            double y=p.y()+(r.frozen().contains(p)?1.005:.63);
            Vec3 a1=new Vec3(p.x()+.25,y,p.z()+.25),a2=a1.add(.50,0,.50),b1=a1.add(.50,0,0),b2=a1.add(0,0,.50);
            int c=color(RED,Math.min(255,3*a));
            tiles.add(new Tile(new AABB(Terrain.block(p)).inflate(.02),(g,f)->{g.addLine(a1,a2,c,2.4f);g.addLine(b1,b2,c,2.4f);}));
        }
        if(settings.washout)for(Pos p:FluidPreview.comparison.saved()) {
            var b=new AABB(Terrain.block(p));
            // The component itself is kept, so put the check just above its block, not down inside it.
            Vec3 l=new Vec3(p.x()+.2,p.y()+.72,p.z()+.5),m=l.add(.19,0,.2),n=l.add(.61,0,-.2);
            int c=color(0xadf1b1,Math.min(255,3*a));
            tiles.add(new Tile(b,(g,f)->{g.addLine(l,m,c,2);g.addLine(m,n,c,2);}));
        }
        if(settings.washout)for(Pos p:FluidPreview.comparison.unconfirmed()) {
            double y=p.y()+.72;
            var a1=new Vec3(p.x()+.29,y,p.z()+.39);var a2=a1.add(.10,0,-.12);
            var b1=a2.add(.22,0,0);var b2=b1.add(.07,0,.12);var tip=new Vec3(p.x()+.49,y,p.z()+.57);
            var dot=tip.add(0,0,.14);int c=color(AMBER,Math.min(255,3*a));
            tiles.add(new Tile(new AABB(Terrain.block(p)),(g,f)->{
                g.addLine(a1,a2,c,2);g.addLine(a2,b1,c,2);g.addLine(b1,b2,c,2);
                g.addLine(b2,tip,c,2);g.addPoint(dot,c,3);
            }));
        }
        for(var e:r.drained().entrySet()) {
            var p=e.getKey();double y=p.y()+amount(e.getValue())/9d+.025;
            int c=color(AMBER,Math.min(255,2*a));
            var a1=new Vec3(p.x()+.19,y,p.z()+.54);var a2=new Vec3(p.x()+.47,y,p.z()+.26);
            var b1=new Vec3(p.x()+.53,y,p.z()+.74);var b2=new Vec3(p.x()+.81,y,p.z()+.46);
            tiles.add(new Tile(new AABB(Terrain.block(p)),(g,f)->{g.addLine(a1,a2,c,2);g.addLine(b1,b2,c,2);}));
        }
        return List.copyOf(tiles);
    }
    private record Stroke(Vec3 start,Vec3 end,int color,float width){}
    private static Stroke stroke(Result r,Pos p,double x1,double z1,double x2,double z2,int color,float width) {
        return new Stroke(at(r,p,x1,z1,.027),at(r,p,x2,z2,.027),color,width);
    }
    private static void diamond(Result r,Pos p,double r1,int ink,float w,List<Stroke> lines) {
        lines.add(stroke(r,p,.5-r1,.5,.5,.5-r1,ink,w));lines.add(stroke(r,p,.5,.5-r1,.5+r1,.5,ink,w));
        lines.add(stroke(r,p,.5+r1,.5,.5,.5+r1,ink,w));lines.add(stroke(r,p,.5,.5+r1,.5-r1,.5,ink,w));
    }
    private static Vec3 at(Result r,Pos p,double x,double z,double lift) {
        return new Vec3(p.x()+x,p.y()+ForecastSurface.markHeight(r,p,x,z)+lift,p.z()+z);
    }
    private static int color(int rgb,int alpha) {return rgb | (Math.clamp(alpha,0,255)<<24);}
}
