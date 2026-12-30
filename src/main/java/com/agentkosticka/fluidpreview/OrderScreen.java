package com.agentkosticka.fluidpreview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class OrderScreen extends Screen {
    private final List<WaterSpread.Pos> draft;
    private int page,rows;

    OrderScreen(List<WaterSpread.Pos> positions){
        super(Component.translatable("key.fluid-preview.order"));
        draft=new ArrayList<>(positions);
    }

    private Button button(Component text,int x,int y,int w,Runnable action){
        return addRenderableWidget(Button.builder(text,b->action.run()).bounds(x,y,w,20).build());
    }

    private void move(int i,int to){
        Collections.swap(draft,i,to);
        page=to/rows;
        rebuildWidgets();
    }

    @Override protected void init(){
        rows=Math.max(1,(height-64)/22);
        int last=(draft.size()-1)/rows;
        page=Math.min(last,page);
        int right=width/2+Math.min(150,width/2-8);
        for(int row=0;row<rows&&page*rows+row<draft.size();row++){
            int i=page*rows+row,y=30+22*row;
            button(Component.literal("↑"),right-104,y,20,()->move(i,i-1)).active=i>0;
            button(Component.literal("↓"),right-82,y,20,()->move(i,i+1)).active=i+1<draft.size();
            button(Component.translatable("fluid-preview.order.delete"),right-58,y,56,()->{
                draft.remove(i);
                rebuildWidgets();
            });
        }
        int x=width/2,y=height-28;
        if(last>0){
            button(Component.literal("<"),x-128,y,20,()->{page--;rebuildWidgets();}).active=page>0;
            button(Component.literal(">"),x+108,y,20,()->{page++;rebuildWidgets();}).active=page<last;
        }
        button(Component.translatable("gui.cancel"),x-100,y,96,this::onClose);
        button(Component.translatable("gui.done"),x+4,y,96,()->{
            FluidPreview.applyDraft(draft);
            onClose();
        });
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        g.text(font,title,(width-font.width(title))/2,11,0xffffffff,true);
        if(draft.isEmpty()){
            var empty=Component.translatable("fluid-preview.notice.empty");
            g.text(font,empty,(width-font.width(empty))/2,36,0xffcccccc,true);
        }
        int half=Math.min(150,width/2-8);
        for(int row=0;row<rows&&page*rows+row<draft.size();row++){
            int i=page*rows+row;
            var p=draft.get(i);
            String id=FluidPreview.liquidId(p);
            String name=Component.translatableWithFallback("block."+id.replace(':','.'),id).getString();
            String coords="  "+p.x()+", "+p.y()+", "+p.z();
            String label=(i+1)+". "+name;
            g.text(font,font.plainSubstrByWidth(label,Math.max(1,2*half-108-font.width(coords)))+coords,
                    width/2-half,36+22*row,0xffffffff,true);
        }
    }
}
