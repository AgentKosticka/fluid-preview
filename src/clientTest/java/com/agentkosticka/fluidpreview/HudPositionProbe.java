package com.agentkosticka.fluidpreview;

import java.util.Objects;
import me.shedaniel.clothconfig2.gui.AbstractConfigScreen;
import me.shedaniel.clothconfig2.api.AbstractConfigEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;

/** Real menu, editor and mouse operations in the disposable native test client. */
final class HudPositionProbe {
    private int stage,wait,oldGuiScale,oldLayoutWidth;
    private Screen originalParent;
    private AbstractConfigScreen config;
    private AbstractConfigEntry<?> opacity;
    private Object savedOpacity;
    private double oldX,oldY,committedX,committedY;

    private void next(){stage++;wait=0;}
    private static MouseButtonEvent event(double x,double y){return new MouseButtonEvent(x,y,new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT,0));}
    private static void press(Screen screen,AbstractWidget button){
        var e=event(button.getX()+button.getWidth()/2d,button.getY()+button.getHeight()/2d);
        if(!screen.mouseClicked(e,false))throw new AssertionError("Native button did not receive click: "+button.getMessage());
        screen.mouseReleased(e);
    }
    private AbstractWidget opener(){
        var e=config.getCategorizedEntries().values().stream().flatMap(java.util.Collection::stream)
            .filter(x->x.getFieldName().equals(Component.translatable("fluid-preview.config.reposition_hud"))).findFirst().orElseThrow();
        return (AbstractWidget)e.children().getFirst();
    }
    private static Button button(Screen screen,String key) {
        return screen.children().stream().filter(n->n instanceof Button).map(n->(Button)n)
            .filter(n->n.getMessage().equals(Component.translatable(key))).findFirst().orElseThrow();
    }
    private void drag(HudPositionScreen screen,double fromX,double fromY,double toX,double toY){
        var panel=ForecastHud.sample(Minecraft.getInstance().font,screen.width);
        var at=HudPosition.placement(fromX,fromY,screen.width,screen.height,panel.width(),panel.height());
        var start=event(at.x()+panel.width()/2d,at.y()+panel.height()/2d);
        if(!screen.mouseClicked(start,false))throw new AssertionError("Could not grab HUD");
        var end=event(toX,toY);
        if(!screen.mouseDragged(end,toX-start.x(),toY-start.y()))throw new AssertionError("HUD drag not consumed");
        screen.mouseReleased(end);
    }
    boolean tick(Minecraft mc){
        if(++wait>90)throw new AssertionError("HUD reposition workflow stopped at "+stage+" with "+mc.gui.screen());
        var settings=FluidPreview.CONFIG;
        switch(stage){
            case 0->{
                oldX=settings.hudX;oldY=settings.hudY;oldGuiScale=mc.options.guiScale().get();originalParent=mc.gui.screen();
                settings.hudX=settings.hudY=0;
                config=(AbstractConfigScreen)new Menu().getModConfigScreenFactory().create(mc.gui.screen());
                opacity=config.getCategorizedEntries().values().stream().flatMap(java.util.Collection::stream)
                   .filter(x->x.getFieldName().equals(Component.translatable("fluid-preview.config.opacity"))).findFirst().orElseThrow();
                mc.gui.setScreen(config);next();
            }
            case 1->{
                if(wait<12 || mc.gui.screen()!=config)return false;
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"06-hud-menu.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                var slider=(AbstractWidget)opacity.children().stream().filter(n->n instanceof net.minecraft.client.gui.components.AbstractSliderButton).findFirst().orElseThrow();
                var edit=event(slider.getX()+slider.getWidth()*.77,slider.getY()+slider.getHeight()/2d);
                config.mouseClicked(edit,false);config.mouseReleased(edit);
                savedOpacity=opacity.getValue();
                if(Objects.equals(savedOpacity,settings.opacity))throw new AssertionError("Could not establish an unsaved Cloth edit");
                press(config,opener());next();
            }
            case 2->{
                if(wait<5||!(mc.gui.screen() instanceof HudPositionScreen screen))return false;
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"07-hud-editor.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                drag(screen,0,0,screen.width+50,screen.height+50);
                if(settings.hudX!=0||settings.hudY!=0)throw new AssertionError("Dragging committed before Done");
                screen.keyPressed(new KeyEvent(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE,0,0,false));
                if(mc.gui.screen()!=config)throw new AssertionError("Esc did not return to same Cloth screen");next();
            }
            case 3->{
                if(wait<10||mc.gui.screen()!=config)return false;
                if(settings.hudX!=0||settings.hudY!=0)throw new AssertionError("Esc committed a temporary drag");
                press(config,opener());next();
            }
            case 4->{
                if(wait<5||!(mc.gui.screen() instanceof HudPositionScreen screen))return false;
                drag(screen,0,0,screen.width*0.9,screen.height*0.7);
                press(screen,button(screen,"gui.done"));
                committedX=settings.hudX;committedY=settings.hudY;
                if(committedX<=0||committedY<=0||mc.gui.screen()!=config)throw new AssertionError("Done did not save new placement");
                var loaded=Settings.load(FluidPreview.FILE);
                if(Math.abs(loaded.hudX-committedX)>1e-10||Math.abs(loaded.hudY-committedY)>1e-10)throw new AssertionError("New position not in persisted config");
                if(!Objects.equals(savedOpacity,opacity.getValue()))throw new AssertionError("Config entry unexpectedly changed");next();
            }
            case 5->{
                if(wait<10||mc.gui.screen()!=config)return false;
                press(config,opener());
                oldLayoutWidth=mc.getWindow().getGuiScaledWidth();
                mc.options.guiScale().set(mc.getWindow().getGuiScale()==1?2:1);
                mc.resizeGui();next();
            }
            case 6->{
                if(wait<5||!(mc.gui.screen() instanceof HudPositionScreen screen))return false;
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,"08-hud-resized.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                if(screen.width==oldLayoutWidth)throw new AssertionError("Native GUI scale change did not resize the editor");
                var panel=ForecastHud.sample(mc.font,screen.width);
                var at=HudPosition.placement(committedX,committedY,screen.width,screen.height,panel.width(),panel.height());
                if(at.x()<0||at.y()<0||at.x()+panel.width()>screen.width||at.y()+panel.height()>screen.height)
                    throw new AssertionError("Saved HUD not inside resized bounds");
                press(screen,button(screen,"controls.reset"));
                press(screen,button(screen,"gui.done"));
                if(settings.hudX!=0||settings.hudY!=0)throw new AssertionError("Reset failed");
                settings.hudX=oldX;settings.hudY=oldY;settings.save(FluidPreview.FILE);
                mc.options.guiScale().set(oldGuiScale); mc.resizeGui();
                mc.gui.setScreen(originalParent);
                System.out.println("FLUID HUD: actual Cloth button, retained unsaved edit, native drag, Esc cancel, Done persist, GUI scale resize, Reset passed");return true;
            }
        }
        return false;
    }
}
