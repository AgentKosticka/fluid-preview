package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

final class ForecastHud {
    private ForecastHud() {}
    private static WaterSpread.Result last;
    private static int dry,changed,risk;
    private static List<net.minecraft.util.FormattedCharSequence> laidOut=List.of();
    private static java.lang.ref.WeakReference<net.minecraft.client.multiplayer.ClientLevel> layoutLevel=new java.lang.ref.WeakReference<>(null);
    private static WaterSpread.Result layoutResult;
    private static long layoutTick=Long.MIN_VALUE;
    private static int layoutWidth,statusCount,panelWidth;
    static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,Identifier.fromNamespaceAndPath("fluid-preview","forecast"), ForecastHud::draw);
    }
    private static Component t(String key,Object... values) {return Component.translatable("fluid-preview.hud."+key,values);}
    private static void row(List<net.minecraft.util.FormattedCharSequence> into,List<Component> bits,Font font,int width) {
        MutableComponent line=Component.empty();boolean empty=true;
        for(var bit:bits) {
            var next=empty?Component.empty().append(bit):line.copy().append("  ·  ").append(bit);
            if(!empty && font.width(next)>width) {
                into.add(line.getVisualOrderText());line=Component.empty().append(bit);empty=false;
            }else {line=next;empty=false;}
            if(font.width(line)>width) {into.addAll(font.split(line,width));line=Component.empty();empty=true;}
        }
        if(!empty)into.add(line.getVisualOrderText());
    }
    private static void draw(GuiGraphicsExtractor g) {
        if(!FluidPreview.CONFIG.summary || !PreviewRenderer.active()) return;
        var mc=Minecraft.getInstance();var r=FluidPreview.result;
        long tick=mc.level.getGameTime();
        if(layoutLevel.get()==mc.level && layoutTick==tick && layoutResult==r && layoutWidth==g.guiWidth()) {
            render(g,mc);return;
        }
        if(layoutLevel.get()!=mc.level)layoutLevel=new java.lang.ref.WeakReference<>(mc.level);
        layoutTick=tick;layoutResult=r;layoutWidth=g.guiWidth();
        if(last!=r) {
            last=r;dry=changed=0;risk=r.washouts().size();
            for(var e:r.wet().entrySet()) {
                var cell=e.getValue();
                if(!cell.wasWet()) dry++; else if(cell.changed()) changed++;
            }
        }
        var main=new ArrayList<Component>();
        if(FluidPreview.building) {
            var hints=new ArrayList<Component>();
            if(FluidPreview.CONFIG.hints)hints.add(t("build_return"));
            paint(g,mc,List.of(t("build",FluidPreview.DAMS.size())),List.of(),hints);
            return;
        }
        if(!FluidPreview.DAMS.isEmpty())main.add(t("testing",FluidPreview.DAMS.size()));
        else if(FluidPreview.pinned!=null) main.add(t(FluidPreview.realTerrain?"real_terrain":"pinned"));
        if(dry>0) main.add(t("new",dry));
        if(changed>0) main.add(t("changed",changed));
        if(!r.drained().isEmpty()) main.add(t("dries",r.drained().size()));
        if(!r.frozen().isEmpty())main.add(t("freezes",r.frozen().size()));
        if(dry==0 && changed==0 && r.drained().isEmpty() && r.frozen().isEmpty()) main.add(t("no_change"));
        var controls=new ArrayList<Component>();
        var hint=FluidPreview.keyHint(mc);
        if(FluidPreview.suggestTrace())controls.add(t("aim_trace"));
        if(hint!=null)controls.add(hint);
        var detail=new ArrayList<Component>();
        if(FluidPreview.guide!=null) detail.add(t("trace."+FluidPreview.guide.end().name().toLowerCase(Locale.ROOT)));
        if(risk>0 && FluidPreview.CONFIG.washout) detail.add(t("risk",risk));
        var comparison=FluidPreview.comparison;
        if(!FluidPreview.DAMS.isEmpty()){
            if(comparison.keptDry()>0)detail.add(t("kept",comparison.keptDry()));
            if(comparison.diverted()>0)detail.add(t("diverted",comparison.diverted()));
            if(!comparison.saved().isEmpty() && FluidPreview.CONFIG.washout) detail.add(t("saved",comparison.saved().size()));
            if(!comparison.unconfirmed().isEmpty() && FluidPreview.CONFIG.washout) detail.add(t("unconfirmed"));
        }
        if(r.renewalMatters()) detail.add(t(FluidPreview.CONFIG.renewable?"renew_on":"renew_off"));
        if(r.partial()||comparison.partial()) detail.add(t("partial"));
        paint(g,mc,main,detail,controls);
    }
    private static void paint(GuiGraphicsExtractor g,Minecraft mc,List<Component> main,List<Component> detail,List<Component> controls) {
        var lines=new ArrayList<net.minecraft.util.FormattedCharSequence>();
        int width=Math.max(70,Math.min(240,g.guiWidth()-20));
        row(lines,main,mc.font,width);row(lines,detail,mc.font,width);statusCount=lines.size();
        row(lines,controls,mc.font,width);
        laidOut=List.copyOf(lines);panelWidth=0;
        for(var l:laidOut)panelWidth=Math.max(panelWidth,mc.font.width(l));
        render(g,mc);
    }
    private static void render(GuiGraphicsExtractor g,Minecraft mc) {
        var lines=laidOut;
        int y=7;
        g.fill(5,5,panelWidth+15,8+lines.size()*10,0x990c161b);
        g.fill(5,5,7,8+lines.size()*10,0xff69b8da);
        for(int i=0;i<lines.size();i++) {g.text(mc.font,lines.get(i),10,y,i==0?0xffeff8fc:i>=statusCount?0xffb6c8cf:0xffe6ca9e,false);y+=10;}
    }
}
