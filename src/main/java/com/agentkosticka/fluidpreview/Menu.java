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
    private static final class Cloth {
        private static Component t(String key) { return Component.translatable("fluid-preview.config."+key); }
        static ConfigScreenFactory<?> screen() { return parent -> {
            var s=FluidPreview.CONFIG;
            var b=ConfigBuilder.create().setParentScreen(parent).setTitle(Component.literal("Fluid Preview"));
            var e=b.entryBuilder(); var display=b.getOrCreateCategory(t("display")); var controls=b.getOrCreateCategory(t("controls"));
            display.addEntry(e.startBooleanToggle(t("enabled"),s.enabled).setDefaultValue(true).setSaveConsumer(v->s.enabled=v).build());
            display.addEntry(e.startIntSlider(t("opacity"),s.opacity,0,100).setDefaultValue(40)
                    .setTextGetter(v->Component.literal(v+"%")).setSaveConsumer(v->s.opacity=v).build());
            display.addEntry(e.startBooleanToggle(t("washout"),s.washout).setDefaultValue(true).setSaveConsumer(v->s.washout=v).build());
            display.addEntry(e.startBooleanToggle(t("directions"),s.directions).setDefaultValue(true)
                    .setTooltip(t("directions.tip")).setSaveConsumer(v->s.directions=v).build());
            display.addEntry(e.startBooleanToggle(t("boundaries"),s.boundaries).setDefaultValue(true)
                    .setTooltip(t("boundaries.tip")).setSaveConsumer(v->s.boundaries=v).build());
            display.addEntry(e.startBooleanToggle(t("summary"),s.summary).setDefaultValue(true)
                    .setSaveConsumer(v->s.summary=v).build());
            display.addEntry(e.startBooleanToggle(t("renewable"),s.renewable).setDefaultValue(true)
                    .setTooltip(t("renewable.tip")).setSaveConsumer(v->s.renewable=v).build());
            display.addEntry(e.startIntSlider(t("radius"),s.radius,4,16).setDefaultValue(12).setSaveConsumer(v->s.radius=v).build());
            display.addEntry(e.startIntSlider(t("depth"),s.depth,1,12).setDefaultValue(6).setSaveConsumer(v->s.depth=v).build());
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
