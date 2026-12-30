package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.EnumMap;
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
import net.minecraft.util.FormattedCharSequence;

final class ForecastHud {
    private ForecastHud() {}
    private record Line(FormattedCharSequence text,int color) {}
    record Panel(int width,int height,List<Line> lines) {
        void draw(GuiGraphicsExtractor g,Font font,int x,int y) {
            g.fill(x,y,x+width,y+height,0x990c161b);
            g.fill(x,y,x+2,y+height,0xff69b8da);
            for(var line:lines){g.text(font,line.text,x+5,y+2,line.color,false);y+=10;}
        }
    }
    private static WaterSpread.Result last,laidOut;
    private static Panel panel;
    private static java.lang.ref.WeakReference<net.minecraft.client.multiplayer.ClientLevel> level=new java.lang.ref.WeakReference<>(null);
    private static long tick=Long.MIN_VALUE;
    private static int layoutWidth,wet,changed,natural;
    private static boolean waterPresent,lavaPresent,customPresent;
    private static final EnumMap<WaterSpread.Reaction,Integer> reactions=new EnumMap<>(WaterSpread.Reaction.class);
    static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,Identifier.fromNamespaceAndPath("fluid-preview","forecast"),ForecastHud::draw);
    }
    private static Component t(String key,Object... values){return Component.translatable("fluid-preview.hud."+key,values);}
    private static void row(List<Line> into,List<Component> bits,Font font,int width,int color) {
        MutableComponent line=Component.empty();boolean empty=true;
        for(var bit:bits) {
            var next=empty?Component.empty().append(bit):line.copy().append("  ·  ").append(bit);
            if(!empty&&font.width(next)>width) {
                into.add(new Line(line.getVisualOrderText(),color));line=Component.empty().append(bit);
            }else line=next;
            empty=false;
            if(font.width(line)>width) {
                for(var fragment:font.split(line,width))into.add(new Line(fragment,color));
                line=Component.empty();empty=true;
            }
        }
        if(!empty)into.add(new Line(line.getVisualOrderText(),color));
    }
    private static Panel layout(Font font,int guiWidth,List<Component> main,List<Component> info,List<Component> hints) {
        int width=Math.max(1,Math.min(240,guiWidth-20));var lines=new ArrayList<Line>();
        row(lines,main,font,width,0xffeff8fc);row(lines,info,font,width,0xffe6ca9e);row(lines,hints,font,width,0xffb6c8cf);
        int w=0;for(var line:lines)w=Math.max(w,font.width(line.text));
        return new Panel(w+10,3+lines.size()*10,List.copyOf(lines));
    }
    static Panel sample(Font font,int guiWidth) {
        return layout(font,guiWidth,List.of(t("saved",2),t("aimed")),
            List.of(t("new",28),t("changed",9),t("risk",1),t("fire",2)),
            FluidPreview.CONFIG.compact?List.of():List.of(t("add_key",FluidPreview.keys().get(0).getTranslatedKeyMessage()),t("clear_key",FluidPreview.keys().get(1).getTranslatedKeyMessage())));
    }
    private static void draw(GuiGraphicsExtractor g) {
        var mc=Minecraft.getInstance();var r=FluidPreview.result;var s=FluidPreview.CONFIG;
        if(!s.summary||!s.enabled||s.opacity==0||mc.level==null||mc.player==null||mc.player.isSpectator()||
            mc.gui.screen()!=null||mc.gui.hud.isHidden()||(FluidPreview.requested.isEmpty()&&r==WaterSpread.Result.EMPTY&&!FluidPreview.unsupportedHeld))return;
        long now=FluidPreview.clientTick();
        if(panel==null||tick!=now||level.get()!=mc.level||laidOut!=r||layoutWidth!=g.guiWidth()) {
            if(level.get()!=mc.level)level=new java.lang.ref.WeakReference<>(mc.level);
            tick=now;layoutWidth=g.guiWidth();laidOut=r;
            if(last!=r){
                last=r;wet=changed=natural=0;
                // The baseline describes naturally spreading or receding real
                // liquids separately from the hypothetical pours.
                for(var entry:r.oldSurface().entrySet()) {
                    var pos=entry.getKey();
                    if(!java.util.Objects.equals(entry.getValue(),r.baselineSurface().get(pos))||
                        !ForecastSurface.sameFamily(r.oldLiquids().get(pos),r.baselineLiquids().get(pos))||
                        r.baselineReactions().containsKey(pos))natural++;
                }
                for(var pos:r.baselineSurface().keySet())if(!r.oldSurface().containsKey(pos))natural++;
                for(var pos:r.baselineReactions().keySet())
                    if(!r.oldSurface().containsKey(pos)&&!r.baselineSurface().containsKey(pos))natural++;
                for(var cell:r.wet().values())if(!cell.wasWet())wet++;else if(cell.changed())changed++;
                waterPresent=lavaPresent=customPresent=false;
                for(var liquid:r.liquids().values())switch(liquid.id()){
                    case "minecraft:water"->waterPresent=true;
                    case "minecraft:lava"->lavaPresent=true;
                    default->customPresent=true;
                }
                reactions.clear();
                r.reactions().values().forEach(type->reactions.merge(type,1,Integer::sum));
                for(var p:r.frozen())if(!r.reactions().containsKey(p))reactions.merge(WaterSpread.Reaction.BRITTLE_ICE,1,Integer::sum);
            }
            var main=new ArrayList<Component>();var info=new ArrayList<Component>();
            if(!FluidPreview.SAVED.isEmpty())main.add(t("saved",FluidPreview.SAVED.size()));
            if(FluidPreview.displayHover()!=null||r==WaterSpread.Result.EMPTY&&FluidPreview.hover!=null)main.add(t("aimed"));
            if(FluidPreview.updating&&r!=WaterSpread.Result.EMPTY)main.add(t("updating"));
            if(FluidPreview.pending&&r==WaterSpread.Result.EMPTY)info.add(t("surveying"));
            else {
                if(wet>0)info.add(t("new",wet));
                if(changed>0)info.add(t("changed",changed));
                if(!s.compact&&natural>0)info.add(t("natural",natural));
                if(!r.drained().isEmpty())info.add(t("dries",r.drained().size()));
                for(var type:WaterSpread.Reaction.values()) {
                    int count=reactions.getOrDefault(type,0);
                    if(count>0)info.add(t("reaction."+type.name().toLowerCase(Locale.ROOT),count));
                }
                if(!r.washouts().isEmpty()&&s.washout){
                    info.add(t("risk",r.washouts().size()));
                    if(!s.compact)info.addAll(FluidPreview.washoutNames());
                }
                if(!r.fireRisks().isEmpty()&&s.washout)info.add(t("fire",r.fireRisks().size()));
                if(!r.blockedSources().isEmpty())info.add(t("blocked",r.blockedSources().size()));
                if(!r.unknownSources().isEmpty())info.add(t("unsurveyed",r.unknownSources().size()));
                if(r.existingSource()&&wet==0&&changed==0&&r.reactions().isEmpty()&&r.frozen().isEmpty())info.add(t("no_change"));
                if(!s.compact&&r.renewalMatters()) {
                    if(waterPresent)info.add(t(s.renewable?"renew_on":"renew_off"));
                    if(lavaPresent)info.add(t(s.renewableLava?"renew_lava_on":"renew_lava_off"));
                    if(customPresent&&!waterPresent&&!lavaPresent)info.add(t("renew_custom"));
                }
                if(r.approximate())info.add(t("approximate"));
                if(FluidPreview.lastSeen)info.add(t("last_seen"));
                if(r.partial())info.add(t("partial"));
                if(FluidPreview.guide!=null)info.add(t("trace."+FluidPreview.guide.end().name().toLowerCase(Locale.ROOT)));
            }
            if(FluidPreview.unsupportedHeld)info.add(t("unsupported_held"));
            var hints=new ArrayList<Component>();
            if(!s.compact)hints.addAll(FluidPreview.keyHints(mc));
            if(!s.compact&&s.hints&&s.directions&&!FluidPreview.SAVED.isEmpty()&&FluidPreview.displayHover()==null&&FluidPreview.guide==null)hints.add(t("aim_trace"));
            panel=layout(mc.font,g.guiWidth(),main,info,hints);
        }
        var p=HudPosition.placement(s.hudX,s.hudY,g.guiWidth(),g.guiHeight(),panel.width,panel.height);
        panel.draw(g,mc.font,p.x(),p.y());
    }
}
