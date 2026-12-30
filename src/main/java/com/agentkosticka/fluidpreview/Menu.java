package com.agentkosticka.fluidpreview;

import com.mojang.blaze3d.platform.InputConstants;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Menu implements ModMenuApi {
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return FabricLoader.getInstance().isModLoaded("cloth-config") ? Cloth.screen():ModMenuApi.super.getModConfigScreenFactory();
    }
    /** A navigation button rather than a value, so Cloth's Save/Cancel state is untouched. */
    private static final class HudPositionEntry extends me.shedaniel.clothconfig2.api.AbstractConfigListEntry<Void> {
        private final net.minecraft.client.gui.components.Button button;
        HudPositionEntry(Component name) {
            super(name,false);
            button=net.minecraft.client.gui.components.Button.builder(name,b->{
                Minecraft.getInstance().gui.setScreen(new HudPositionScreen(getConfigScreen()));
            }).size(150,20).build();
        }
        @Override public Void getValue(){return null;}
        @Override public java.util.Optional<Void> getDefaultValue(){return java.util.Optional.empty();}
        @Override public void save(){}
        @Override public boolean isEdited(){return false;}
        @Override public java.util.List<? extends net.minecraft.client.gui.components.events.GuiEventListener> children(){return java.util.List.of(button);}
        @Override public java.util.List<? extends net.minecraft.client.gui.narration.NarratableEntry> narratables(){return java.util.List.of(button);}
        @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics,int index,int y,int x,int width,int height,boolean hovered) {
            super.extractRenderState(graphics,index,y,x,width,height,hovered);
            button.setX(x);button.setY(y+1);button.setWidth(Math.min(width,Math.max(150,Minecraft.getInstance().font.width(getFieldName())+18)));
            button.extractRenderState(graphics);
        }
    }
    private static final class Cloth {
        private static Component t(String key) { return Component.translatable("fluid-preview.config."+key); }
        static ConfigScreenFactory<?> screen() { return parent -> {
            var s=FluidPreview.CONFIG;
            var b=ConfigBuilder.create().setParentScreen(parent).setTitle(Component.literal("Fluid Preview"));
            var e=b.entryBuilder(); var display=b.getOrCreateCategory(t("display")); var controls=b.getOrCreateCategory(t("controls"));
            display.addEntry(new HudPositionEntry(t("reposition_hud")));
            display.addEntry(e.startBooleanToggle(t("enabled"),s.enabled).setDefaultValue(true).setSaveConsumer(v->s.enabled=v).build());
            display.addEntry(e.startIntSlider(t("opacity"),s.opacity,0,100).setDefaultValue(40)
                    .setTextGetter(v->Component.literal(v+"%")).setSaveConsumer(v->s.opacity=v).build());
            display.addEntry(e.startBooleanToggle(t("washout"),s.washout).setDefaultValue(true).setTooltip(t("washout.tip")).setSaveConsumer(v->s.washout=v).build());
            display.addEntry(e.startBooleanToggle(t("directions"),s.directions).setDefaultValue(true)
                    .setTooltip(t("directions.tip")).setSaveConsumer(v->s.directions=v).build());
            display.addEntry(e.startBooleanToggle(t("boundaries"),s.boundaries).setDefaultValue(true)
                    .setTooltip(t("boundaries.tip")).setSaveConsumer(v->s.boundaries=v).build());
            display.addEntry(e.startBooleanToggle(t("summary"),s.summary).setDefaultValue(true)
                    .setSaveConsumer(v->s.summary=v).build());
            display.addEntry(e.startBooleanToggle(t("compact"),s.compact).setDefaultValue(false).setSaveConsumer(v->s.compact=v).build());
            display.addEntry(e.startBooleanToggle(t("sequential"),s.sequential).setDefaultValue(true)
                    .setTooltip(t("sequential.tip")).setSaveConsumer(v->s.sequential=v).build());
            display.addEntry(e.startBooleanToggle(t("renewable"),s.renewable).setDefaultValue(true)
                    .setTooltip(t("renewable.tip")).setSaveConsumer(v->s.renewable=v).build());
            display.addEntry(e.startBooleanToggle(t("renewable_lava"),s.renewableLava).setDefaultValue(false)
                    .setTooltip(t("renewable_lava.tip")).setSaveConsumer(v->s.renewableLava=v).build());
            display.addEntry(e.startIntSlider(t("radius"),s.radius,4,Settings.MAX_RADIUS).setDefaultValue(Settings.DEFAULT_RADIUS).setSaveConsumer(v->s.radius=v).build());
            display.addEntry(e.startIntSlider(t("depth"),s.depth,1,Settings.MAX_DEPTH).setDefaultValue(Settings.DEFAULT_DEPTH).setTooltip(t("depth.tip")).setSaveConsumer(v->s.depth=v).build());
            controls.addEntry(e.startTextDescription(t("controls.tip")).build());
            controls.addEntry(e.startBooleanToggle(t("hints"),s.hints).setDefaultValue(true).setSaveConsumer(v->s.hints=v).build());
            for (var key:FluidPreview.keys()) {
                controls.addEntry(e.startKeyCodeField(Component.translatable(key.getName()),InputConstants.getKey(key.saveString()))
                    .setDefaultValue(key.getDefaultKey()).setAllowModifiers(false).setKeySaveConsumer(key::setKey).build());
            }
            return b.setSavingRunnable(()->{
                s.save(FluidPreview.FILE); KeyMapping.resetMapping(); Minecraft.getInstance().options.save(); FluidPreview.invalidate();
            }).build();
        }; }
    }
}
