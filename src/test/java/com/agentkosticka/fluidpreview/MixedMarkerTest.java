package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.agentkosticka.fluidpreview.WaterSpread.*;

class MixedMarkerTest {
    private static final Pos W=new Pos(0,0,0),L=new Pos(3,0,0),M=new Pos(6,0,0);
    private static final LiquidProfile MOD=new LiquidProfile("example:oil",0x669944,2,2,10,false,false,true);

    private static Result forecast() {
        var obsidian=new Pos(0,0,4);var cobble=new Pos(2,0,4);var stone=new Pos(4,0,4);
        var basalt=new Pos(6,0,4);var ice=new Pos(8,0,4);var fire=new Pos(4,1,1);
        var liquids=Map.of(W,LiquidProfile.WATER,L,LiquidProfile.LAVA_OVERWORLD,M,MOD);
        var wet=Map.of(W,new Wet(SOURCE,0,false,new Current(0,0,true),false,LiquidProfile.WATER,null),
            L,new Wet(SOURCE,0,false,new Current(0,0,true),false,LiquidProfile.LAVA_OVERWORLD,null),
            M,new Wet(SOURCE,0,false,new Current(0,0,true),false,MOD,null));
        return new Result(wet,Map.of(),Set.of(ice),Set.of(),Set.of(),false,false,
            Map.of(W,SOURCE,L,SOURCE,M,SOURCE),Map.of(),Map.of(),Map.of(),Map.of(),false,false,
            Set.of(W,L,M),Set.of(),Set.of(),liquids,Map.of(),
            Map.of(obsidian,Reaction.OBSIDIAN,cobble,Reaction.COBBLESTONE,stone,Reaction.STONE,basalt,Reaction.BASALT,ice,Reaction.BRITTLE_ICE),
            Set.of(fire),true);
    }
    private static final class Captured implements GizmoPrimitives {
        final Set<String> glyphs=new HashSet<>();
        final Set<Integer> fills=new HashSet<>();
        final ArrayList<Vec3> firePositions=new ArrayList<>();
        public void addPoint(Vec3 pos,int color,float size){}
        public void addLine(Vec3 from,Vec3 to,int color,float width){}
        public void addTriangleFan(Vec3[] vertices,int color){fills.add(color&0xffffff);}
        public void addQuad(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int color){fills.add(color&0xffffff);}
        public void addText(Vec3 pos,String text,TextGizmo.Style style){
            glyphs.add(text);if(text.equals("!"))firePositions.add(pos);
        }
    }
    private static Captured emit(Settings settings) {
        var out=new Captured();
        for(var tile:PreviewRenderer.mesh(forecast(),Set.of(W,L),null,settings))tile.drawing().emit(out,1);
        return out;
    }
    @Test void visibleMaterialAndFireMarkersUseDistinctGlyphsAndLiquidTints() {
        var settings=new Settings();settings.opacity=40;settings.directions=false;settings.washout=true;
        var out=emit(settings);
        assertTrue(out.fills.containsAll(Set.of(0x488eea,0xe56b27,0x669944)));
        assertEquals(Set.of("O","C","S","B","I","!"),out.glyphs);
        assertEquals(1,out.firePositions.size());
        var fire=out.firePositions.getFirst();
        assertEquals(4.5,fire.x,1e-8);assertEquals(1.5,fire.z,1e-8);
        assertTrue(fire.y>2.5&&fire.y<2.8,"The entire exclamation glyph fits above the known flammable block.");
    }
    @Test void disablingHazardsDoesNotHideSolidReactions() {
        var settings=new Settings();settings.washout=false;
        var out=emit(settings);
        assertFalse(out.glyphs.contains("!"));
        assertTrue(out.glyphs.containsAll(Set.of("O","C","S","B","I")));
    }
}
