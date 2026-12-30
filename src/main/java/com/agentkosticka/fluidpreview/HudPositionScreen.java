package com.agentkosticka.fluidpreview;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class HudPositionScreen extends Screen {
    private final Screen parent;
    private double x,y,grabX,grabY;
    private boolean moving;
    private Button reset,done;

    HudPositionScreen(Screen parent) {
        super(Component.translatable("fluid-preview.config.reposition_hud"));
        this.parent=parent;
        x=HudPosition.clamp(FluidPreview.CONFIG.hudX);
        y=HudPosition.clamp(FluidPreview.CONFIG.hudY);
    }
    @Override protected void init() {
        moving=false;
        int buttonWidth=Math.min(92,Math.max(30,(width-24)/2));
        reset=addRenderableWidget(Button.builder(Component.translatable("controls.reset"),b->{
            x=y=0;
        }).size(buttonWidth,20).build());
        done=addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->{
            FluidPreview.CONFIG.hudX=x;
            FluidPreview.CONFIG.hudY=y;
            FluidPreview.CONFIG.save(FluidPreview.FILE);
            onClose();
        }).size(buttonWidth,20).build());
        positionControls();
    }
    private ForecastHud.Panel panel() {
        return ForecastHud.sample(font,width);
    }
    private HudPosition.Point point(ForecastHud.Panel panel) {
        return HudPosition.placement(x,y,width,height,panel.width(),panel.height());
    }
    private boolean overlaps(int x,int y,int w,int h, HudPosition.Point at,ForecastHud.Panel panel) {
        return x<at.x()+panel.width()&&x+w>at.x()&&y<at.y()+panel.height()&&y+h>at.y();
    }
    private void positionControls() {
        if(reset==null||done==null)return;
        var panel=panel();var at=point(panel);
        int left=(width-reset.getWidth()-done.getWidth()-8)/2;
        int bottom=Math.max(2,height-26),top=6;
        int groupWidth=reset.getWidth()+done.getWidth()+8;
        boolean topControls=overlaps(left,bottom,groupWidth,20,at,panel)
            && !overlaps(left,top,groupWidth,20,at,panel);
        reset.setX(left);reset.setY(topControls?top:bottom);
        done.setX(left+reset.getWidth()+8);done.setY(reset.getY());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        // Put the example in the same scaled space as the live HUD, without world markers.
        graphics.fill(0,0,width,height,0xff19232a);
        var panel=panel();var at=point(panel);
        panel.draw(graphics,font,at.x(),at.y());
        int hintY=(reset.getY()==6?32:height-39),hintWidth=Math.min(width-12,240);
        var hint=Component.translatable("fluid-preview.config.reposition_hint");
        var lines=font.split(hint,Math.max(20,hintWidth));
        int hintHeight=lines.size()*10;
        if(!overlaps((width-hintWidth)/2,hintY,hintWidth,hintHeight,at,panel)) {
            for(var line:lines) {
                graphics.text(font,line,(width-font.width(line))/2,hintY,0xffb6c8cf,false);
                hintY+=10;
            }
        }
        super.extractRenderState(graphics);
    }
    @Override public void extractBackground(GuiGraphicsExtractor graphics) {
        // The panel editor supplies its own neutral background.
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean doubleClick) {
        if(super.mouseClicked(event,doubleClick))return true;
        if(!event.isLeftMouse())return false;
        var panel=panel();var at=point(panel);
        if(event.x()<at.x()||event.x()>=at.x()+panel.width()||event.y()<at.y()||event.y()>=at.y()+panel.height())return false;
        moving=true;grabX=event.x()-at.x();grabY=event.y()-at.y();
        return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy) {
        if(!moving||!event.isLeftMouse())return super.mouseDragged(event,dx,dy);
        var panel=panel();
        var next=HudPosition.dragged(event.x()-grabX,event.y()-grabY,x,y,width,height,panel.width(),panel.height());
        x=next.x();y=next.y();positionControls();
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if(moving&&event.isLeftMouse()) {moving=false;return true;}
        return super.mouseReleased(event);
    }
    @Override public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
