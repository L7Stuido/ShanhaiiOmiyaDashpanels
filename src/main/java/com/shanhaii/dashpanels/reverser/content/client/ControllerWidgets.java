package com.shanhaii.dashpanels.reverser.content.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Shared chrome for the controller's property editor and monitor. Coordinates are GUI pixels. */
final class ControllerWidgets {
    static final int FRAME=0xff16191e, HEADER=0xff20242b, BODY=0xff252a32, LINE=0xff39414c;
    static final int TEXT=0xffedf1f7, MUTED=0xffacb7c5, ACCENT=0xff80b7ff, GREEN=0xff8dd6b4, WARN=0xffffc680;

    static void label(GuiGraphics g, Font font, String text, int x, int y, int width, int color) {
        if (width <= 0) return;
        String shown = font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0,width-font.width("…"))) + "…";
        g.drawString(font, shown, x, y, color, false);
    }

    static void sliders(GuiGraphics g, int x, int y) {
        for (int i=0;i<3;i++) {
            int lineY=y+i*4, knob=x+(i==1?2:7);
            g.fill(x,lineY,x+13,lineY+1,ACCENT);
            g.fill(knob,lineY-1,knob+3,lineY+2,ACCENT);
        }
    }

    static final class Action extends Button {
        boolean selected, primary, navigation, selector;
        Action(Component title, OnPress press) { super(0,0,40,19,title,press,DEFAULT_NARRATION); }

        @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial) {
            int x=getX(), y=getY(), w=getWidth(), h=getHeight();
            boolean hot=active && (isHovered() || isFocused());
            int bg=selected?0xff30445f:primary&&active?(hot?0xff538cd4:0xff386fb5):
                hot?0xff414b59:navigation?HEADER:0xff303740;
            g.fill(x,y,x+w,y+h,bg);
            if(selected && navigation) g.fill(x,y+3,x+2,y+h-3,ACCENT);
            if(!navigation || isFocused()) g.renderOutline(x,y,w,h,isFocused()?ACCENT:selected?0xff526d90:LINE);
            Font font=Minecraft.getInstance().font;
            String text=getMessage().getString();
            int tx=navigation||selector?x+8:x+Math.max(4,(w-font.width(text))/2);
            label(g,font,text,tx,y+(h-font.lineHeight)/2+1,x+w-tx-(selector?15:3),active||selected?TEXT:MUTED);
            if(selector){
                int cx=x+w-10,cy=y+h/2-1;
                g.fill(cx-2,cy,cx+3,cy+1,MUTED);
                g.fill(cx-1,cy+1,cx+2,cy+2,MUTED);g.fill(cx,cy+2,cx+1,cy+3,MUTED);
            }
        }
    }

    static final class Field extends EditBox {
        private final Font face;
        private final String unit;
        boolean writable=true;
        Field(Font font,Component title,String unit) {
            super(font,0,0,80,20,title);
            this.face=font;
            this.unit=unit;
            setBordered(false);
            setTextColor(TEXT);
            setTextColorUneditable(MUTED);
        }
        @Override public void setEditable(boolean value) { super.setEditable(value); writable=value; }
        @Override public int getInnerWidth() {
            return Math.max(1,getWidth()-10-(unit==null||unit.isEmpty()?0:face.width(unit)+8));
        }
        @Override public void onClick(double x,double y){super.onClick(x-5,y);}
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial) {
            int x=getX(), y=getY(), w=getWidth(), h=getHeight();
            g.fill(x,y,x+w,y+h,writable?0xff191d23:0xff232930);
            g.renderOutline(x,y,w,h,isFocused()&&writable?ACCENT:LINE);
            g.enableScissor(x+4,y+1,x+6+getInnerWidth(),y+h-1);
            g.pose().pushPose();
            g.pose().translate(5,(h-face.lineHeight)/2+1,0);
            super.renderWidget(g,mx,my,partial);
            g.pose().popPose();
            g.disableScissor();
            if(!unit.isEmpty()) g.drawString(face,unit,x+w-5-face.width(unit),y+(h-face.lineHeight)/2+1,MUTED,false);
        }
    }
    private ControllerWidgets(){}
}
