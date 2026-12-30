package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashSet;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** Draw the proposed liquid surface and local block interactions, not every existing fluid cell. */
public final class PreviewRenderer {
    private PreviewRenderer() {}
    record Tile(AABB bounds,Gizmo drawing) {}
    private static Result cached;
    private static Set<Pos> cachedSaved=Set.of();
    private static Pos cachedAimed;
    private record Style(int opacity,boolean washout,boolean directions,boolean boundaries) {}
    private static Style cachedStyle;
    private static List<Tile> mesh=List.of(),guideMesh=List.of();
    private static ForecastSurface.Guide cachedGuide;
    private static Result guideResult;
    private static int guideOpacity;
    private static final Long2ByteOpenHashMap loaded=new Long2ByteOpenHashMap();
    private static final int NEW=0x488eea,CHANGED=0x41d6b7,PALE=0xd4f4ff,AMBER=0xf5bd69,RED=0xff7767;
    public static boolean active() {
        var gui=net.minecraft.client.Minecraft.getInstance().gui;
        return gui.screen()==null&&!gui.hud.isHidden()&&FluidPreview.CONFIG.enabled&&FluidPreview.CONFIG.opacity>0&&
            (!FluidPreview.displaySaved().isEmpty()||!FluidPreview.result.wet().isEmpty()||!FluidPreview.result.frozen().isEmpty()||!FluidPreview.result.reactions().isEmpty()||
             !FluidPreview.result.fireRisks().isEmpty()||!FluidPreview.result.drained().isEmpty()||!FluidPreview.result.washouts().isEmpty());
    }
    public static void draw(Frustum frustum,net.minecraft.client.Camera camera) {
        var r=FluidPreview.result;var config=FluidPreview.CONFIG;
        var shownSaved=FluidPreview.displaySaved();var aimed=FluidPreview.displayHover();
        var style=new Style(config.opacity,config.washout,config.directions,config.boundaries);
        if(cached!=r||!cachedSaved.equals(shownSaved)||!java.util.Objects.equals(cachedAimed,aimed)||!style.equals(cachedStyle)) {
            cached=r;cachedSaved=Set.copyOf(shownSaved);cachedAimed=aimed;cachedStyle=style;mesh=mesh(r,cachedSaved,aimed,config);
        }
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null)return;
        var eye=mc.player.getEyePosition();
        loaded.clear();
        for(var t:mesh)if(visible(t,frustum,mc,eye,loaded,false))Gizmos.addGizmo(t.drawing);
        if(!shownSaved.isEmpty())drawNumbers(camera,frustum,mc,shownSaved,config.opacity);
        var guide=FluidPreview.guide;
        if(guide==null || !config.directions){cachedGuide=null;guideResult=null;guideMesh=List.of();}
        else {
            if(cachedGuide!=guide||guideResult!=r||guideOpacity!=config.opacity){
                cachedGuide=guide;guideResult=r;guideOpacity=config.opacity;guideMesh=guideMesh(r,guide,guideOpacity);
            }
            for(var t:guideMesh)if(visible(t,frustum,mc,eye,loaded,true))Gizmos.addGizmo(t.drawing);
        }
    }
    private static void drawNumbers(net.minecraft.client.Camera camera,Frustum frustum,Minecraft mc,Set<Pos> saved,int opacity){
        // Keep the label clear of the diamond even when looking straight down.
        var up=new Vec3(camera.upVector());
        var left=new Vec3(camera.leftVector());
        var towards=new Vec3(camera.forwardVector()).scale(-.012);
        int number=0;
        for(var p:FluidPreview.SAVED){
            number++;
            if(!saved.contains(p))continue;
            var center=new Vec3(p.x()+.5,p.y()+.96,p.z()+.5);
            double distance=center.distanceTo(camera.position());
            float scale=(float)Math.clamp(distance*.082,.32,.88);
            var point=center.add(up.scale(.30+.25*scale));
            var style=TextGizmo.Style.forColorAndCentered(color(0xffffff,opacity*8)).withScale(scale);
            String label=Integer.toString(number);
            var x=left.scale((number<10?.23:.41)*scale);
            var y=up.scale(.32*scale);
            var back=point.add(up.scale(-.22*scale));
            int bg=color(0x101b26,Math.min(210,opacity*6));
            var tile=new Tile(new AABB(Terrain.block(p)).inflate(.6,1,.6),(g,f)->{
                g.addQuad(back.add(x).add(y),back.add(x).subtract(y),back.subtract(x).subtract(y),back.subtract(x).add(y),bg);
                g.addText(point.add(towards),label,style);
            });
            if(visible(tile,frustum,mc,camera.position(),loaded,false))Gizmos.addGizmo(tile.drawing);
        }
    }
    private static boolean visible(Tile tile,Frustum frustum,Minecraft mc,Vec3 eye,Long2ByteOpenHashMap loaded,boolean whole) {
        var b=tile.bounds;
        if(!frustum.isVisible(b))return false;
        double x=(b.minX+b.maxX)*.5,y=(b.minY+b.maxY)*.5,z=(b.minZ+b.maxZ)*.5;
        if(eye.distanceToSqr(x,y,z)>160*160)return false;
        // A retained survey may predate a chunk unload while the player moves.
        // Query column presence only; depth testing still governs occlusion.
        int cx=(int)Math.floor(x/16),cz=(int)Math.floor(z/16);
        if(whole) {
            int minX=(int)Math.floor(b.minX/16),maxX=(int)Math.floor(b.maxX/16);
            int minZ=(int)Math.floor(b.minZ/16),maxZ=(int)Math.floor(b.maxZ/16);
            for(int i=minX;i<=maxX;i++)for(int j=minZ;j<=maxZ;j++)if(!columnLoaded(mc,loaded,i,j))return false;
            return true;
        }
        return columnLoaded(mc,loaded,cx,cz);
    }
    private static boolean columnLoaded(Minecraft mc,Long2ByteOpenHashMap loaded,int cx,int cz) {
        long key=((long)cx<<32)^(cz&0xffffffffL);
        byte known=loaded.get(key);
        if(known==0){known=(byte)(mc.level.hasChunkAt(cx<<4,cz<<4)?1:-1);loaded.put(key,known);}
        return known==1;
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
    static List<Tile> mesh(Result r,Set<Pos> saved,Pos aimed,Settings settings) {
        int a=settings.opacity*255/100;
        var tiles=new ArrayList<Tile>();
        var cautions=new java.util.ArrayList<>(r.uncertainEdges());
        cautions.sort(java.util.Comparator.comparingInt(Pos::y).thenComparingInt(Pos::z).thenComparingInt(Pos::x));
        var marked=new HashSet<Pos>();var suppressed=new HashSet<Pos>();
        // One small warning per boundary stretch, without a quadratic scan of
        // earlier marks when a large waterfall reaches the survey edge.
        for(var p:cautions)if(!suppressed.contains(p)) {
            marked.add(p);
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)
                if(Math.abs(x)+Math.abs(z)<=2)suppressed.add(new Pos(p.x()+x,p.y(),p.z()+z));
        }
        for(var entry:r.wet().entrySet()) {
            Pos p=entry.getKey();Wet w=entry.getValue();
            boolean seed=r.placed().contains(p),noop=seed && w.before()==SOURCE && !w.changed(),risk=w.atRisk() && settings.washout;
            boolean uncertain=settings.boundaries && marked.contains(p);
            var palette=palette(w.liquid(),w.wasWet());
            boolean naturalOnly=!seed&&!w.turned()
                    &&r.baselineSurface().getOrDefault(p,0)==w.code()
                    &&ForecastSurface.sameFamily(r.baselineLiquids().get(p),w.liquid());
            int cellAlpha=naturalOnly?a*2/3:a;
            int fill=color(palette.fill,cellAlpha),edge=color(palette.edge,Math.min(255,2*cellAlpha));
            Vec3[] top={surfaceAt(r,p,0,0,.012),surfaceAt(r,p,0,1,.012),surfaceAt(r,p,1,1,.012),surfaceAt(r,p,1,0,.012)};
            Vec3[] floor={new Vec3(p.x(),p.y()+.004,p.z()),new Vec3(p.x(),p.y()+.004,p.z()+1),
                new Vec3(p.x()+1,p.y()+.004,p.z()+1),new Vec3(p.x()+1,p.y()+.004,p.z())};
            // W, S, E, N match the top face's four edges.
            Step[] borders={Step.WEST,Step.SOUTH,Step.EAST,Step.NORTH}; boolean[] rim=new boolean[4],side=new boolean[4];
            for(int i=0;i<4;i++) {
                Pos n=p.step(borders[i]); var neighbour=r.wet().get(n);rim[i]=!ForecastSurface.sameFluid(r,p,n)||neighbour==null||w.wasWet()&&!neighbour.wasWet();side[i]=!r.surface().containsKey(n);
            }
            boolean cap=!ForecastSurface.sameFluid(r,p,p.step(Step.UP));
            var lines=new ArrayList<Stroke>(); int ink=color(palette.ink,Math.min(255,2*a));
            if(seed&&(saved.contains(p)||p.equals(aimed))) {
                int sourceInk=saved.contains(p)?color(0xffffff,Math.min(255,3*a)):ink;
                diamond(r,p,.30,sourceInk,2.4f,lines);
                // Inner diamond is a saved pour; the single outline belongs to
                // the bucket's current aim and moves with it.
                if(saved.contains(p))diamond(r,p,.13,sourceInk,1.8f,lines);
            }
            else if(!seed && w.code()==SOURCE && w.before()!=SOURCE) diamond(r,p,.13,edge,1.8f,lines);
            if(risk) {
                lines.add(stroke(r,p,.23,.23,.77,.77,color(RED,Math.min(255,3*a)),2.5f));
                lines.add(stroke(r,p,.77,.23,.23,.77,color(RED,Math.min(255,3*a)),2.5f));
            }
            if(uncertain) {
                int amber=color(AMBER,Math.min(255,3*a));
                lines.add(stroke(r,p,.1,.36,.1,.1,amber,1.8f));lines.add(stroke(r,p,.1,.1,.36,.1,amber,1.8f));
            }
            boolean sparse=(Math.floorMod(p.x(),2)==0 && Math.floorMod(p.z(),2)==0) || w.wasWet();
            if(settings.directions && !seed && !risk && sparse && cap && w.current().known() && !w.current().still()) {
                var c=w.current();double scale=.18/Math.hypot(c.x(),c.z()),dx=c.x()*scale,dz=c.z()*scale;
                lines.add(stroke(r,p,.5-dx-.62*dz,.5-dz+.62*dx,.5+dx,.5+dz,ink,1.4f));
                lines.add(stroke(r,p,.5-dx+.62*dz,.5-dz-.62*dx,.5+dx,.5+dz,ink,1.4f));
            }
            if(settings.directions && w.falling() && ForecastSurface.sameFluid(r,p,p.step(Step.UP)) && Math.floorMod(p.y(),2)==0) {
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
            if(w.wasWet() && ForecastSurface.sameFamily(w.liquid(),w.priorLiquid()) && amount(w.before())>w.amount()) {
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
        for(var entry:r.reactions().entrySet())addReaction(tiles,r,entry.getKey(),entry.getValue(),a);
        for(var p:r.frozen())if(!r.reactions().containsKey(p))addReaction(tiles,r,p,Reaction.BRITTLE_ICE,a);
        if(settings.washout)for(var p:r.fireRisks()) {
            // Risk, not a forecast fire block. Face the player, with ordinary depth testing.
            var b=new AABB(Terrain.block(p)).inflate(.08,.75,.08);
            var point=new Vec3(p.x()+.5,p.y()+1.60,p.z()+.5);
            var label=TextGizmo.Style.forColorAndCentered(color(0xffd26c,Math.min(255,4*a))).withScale(.85f);
            tiles.add(new Tile(b,(g,f)->g.addText(point,"!",label)));
        }
        if(settings.washout)for(Pos p:r.washouts()) {
            if(r.wet().containsKey(p))continue; // Already marked on the water surface.
            double y=p.y()+((r.frozen().contains(p)||r.reactions().containsKey(p))?1.045:.63);
            Vec3 a1=new Vec3(p.x()+.25,y,p.z()+.25),a2=a1.add(.50,0,.50),b1=a1.add(.50,0,0),b2=a1.add(0,0,.50);
            int c=color(RED,Math.min(255,3*a));
            tiles.add(new Tile(new AABB(Terrain.block(p)).inflate(.02),(g,f)->{g.addLine(a1,a2,c,2.4f);g.addLine(b1,b2,c,2.4f);}));
        }
        for(var e:r.drained().entrySet()) {
            var p=e.getKey();if(r.reactions().containsKey(p))continue;double y=p.y()+amount(e.getValue())/9d+.025;
            int c=color(AMBER,Math.min(255,2*a));
            var a1=new Vec3(p.x()+.19,y,p.z()+.54);var a2=new Vec3(p.x()+.47,y,p.z()+.26);
            var b1=new Vec3(p.x()+.53,y,p.z()+.74);var b2=new Vec3(p.x()+.81,y,p.z()+.46);
            tiles.add(new Tile(new AABB(Terrain.block(p)),(g,f)->{g.addLine(a1,a2,c,2);g.addLine(b1,b2,c,2);}));
        }
        return List.copyOf(tiles);
    }
    private record Palette(int fill,int edge,int ink) {}
    private static Palette palette(LiquidProfile liquid,boolean changed) {
        if(liquid==null||liquid.id().equals("minecraft:water"))
            return changed?new Palette(CHANGED,0x91f5dd,0x9feeda):new Palette(NEW,0x9fcdff,PALE);
        if(liquid.id().equals("minecraft:lava"))
            return changed?new Palette(0xf09c43,0xffcb88,0xffdfae):new Palette(0xe56b27,0xffb779,0xffe6c6);
        int rgb=liquid.color()&0xffffff;
        return new Palette(changed?mix(rgb,0xffffff,.18):rgb,mix(rgb,0xffffff,.58),mix(rgb,0xffffff,.76));
    }
    private static int mix(int a,int b,double t) {
        int r=(int)Math.round((a>>16&255)*(1-t)+(b>>16&255)*t);
        int g=(int)Math.round((a>>8&255)*(1-t)+(b>>8&255)*t);
        int v=(int)Math.round((a&255)*(1-t)+(b&255)*t);
        return r<<16|g<<8|v;
    }
    private static void addReaction(List<Tile> tiles,Result r,Pos p,Reaction reaction,int alpha) {
        // Solid predictions are small hatched blocks, differentiated by tint and
        // a glyph matching the reaction name in the HUD. They never replace real blocks.
        int rgb=switch(reaction) {
            case OBSIDIAN->0x53476e;case COBBLESTONE->0x8c9791;case STONE->0xb9c2c8;
            case BASALT->0x625e61;case BRITTLE_ICE->0xbdeeff;
        };
        String glyph=switch(reaction){case OBSIDIAN->"O";case COBBLESTONE->"C";case STONE->"S";case BASALT->"B";case BRITTLE_ICE->"I";};
        int tint=color(rgb,Math.min(255,alpha+alpha/3)),ink=color(mix(rgb,0xffffff,.72),Math.min(255,3*alpha));
        var b=new AABB(Terrain.block(p)).inflate(.025);
        Vec3 nw=new Vec3(p.x()+.015,p.y()+1.014,p.z()+.015),sw=nw.add(0,0,.970),se=nw.add(.970,0,.970),ne=nw.add(.970,0,0);
        Vec3[] top={nw,sw,se,ne};
        var floor=new Vec3[]{nw.add(0,-1.01,0),sw.add(0,-1.01,0),se.add(0,-1.01,0),ne.add(0,-1.01,0)};
        Step[] borders={Step.WEST,Step.SOUTH,Step.EAST,Step.NORTH};
        boolean cap=!r.reactions().containsKey(p.step(Step.UP));
        boolean[] sides=new boolean[4];
        int adjacent=0;
        for(int i=0;i<4;i++){var n=r.reactions().get(p.step(borders[i]));sides[i]=n==null;if(n==reaction)adjacent++;}
        boolean label=cap&&(adjacent==0||Math.floorMod(p.x()+p.z(),2)==0);
        var text=TextGizmo.Style.forColorAndCentered(ink).withScale(.39f);
        var labelAt=new Vec3(p.x()+.5,p.y()+1.16,p.z()+.5);
        var hatchA=nw.add(.19,.012,.19);var hatchB=nw.add(.79,.012,.79);
        var hatchC=nw.add(.19,.012,.79);var hatchD=nw.add(.79,.012,.19);
        tiles.add(new Tile(b.inflate(0,.35,0),(g,f)->{
            if(cap){
                g.addQuad(nw,sw,se,ne,tint);
                g.addLine(hatchA,hatchB,ink,1.3f);
                if(reaction==Reaction.BRITTLE_ICE)g.addLine(hatchC,hatchD,ink,1.3f);
            }
            for(int i=0;i<4;i++)if(sides[i]) {
                int j=(i+1)%4;g.addQuad(top[j],top[i],floor[i],floor[j],tint);
                if(cap)g.addLine(top[i],top[j],ink,1.35f);
            }
            if(label)g.addText(labelAt,glyph,text);
        }));
    }
    private static Vec3 surfaceAt(Result r,Pos p,double x,double z,double lift) {
        return new Vec3(p.x()+x,p.y()+ForecastSurface.height(r,p,x,z)+lift,p.z()+z);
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
    private static int color(int rgb,int alpha) {return (rgb&0xffffff) | (Math.clamp(alpha,0,255)<<24);}
}
