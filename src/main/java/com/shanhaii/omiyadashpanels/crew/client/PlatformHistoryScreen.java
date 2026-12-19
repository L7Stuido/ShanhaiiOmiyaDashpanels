package com.shanhaii.omiyadashpanels.crew.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

final class PlatformHistoryScreen extends Screen {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final CrewScreen parent;
    private final List<Long> active;
    private final List<PlatformHistory.Entry> entries;
    private int page;

    PlatformHistoryScreen(CrewScreen parent, List<Long> active, List<PlatformHistory.Entry> entries) {
        super(Component.literal("站台客流 · 生效与历史"));
        this.parent=parent;
        this.active=active;
        this.entries=entries;
    }

    private void button(int x,int y,int w,String label,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(x,y,w,20).build());
    }

    @Override protected void init() {
        int rows=Math.max(1,(height-94)/34);
        int count=active.size()+entries.size();
        int w=Math.min(480,width-20), x=(width-w)/2;
        for (int i=0;i<rows && page*rows+i<count;i++) {
            int index=page*rows+i;
            int y=52+34*i;
            if (index<active.size()) {
                var pos=BlockPos.of(active.get(index));
                button(x,y,w,"服务器生效   "+pos.toShortString()+"    读取",()->parent.readPlatform(pos));
            } else {
                var entry=entries.get(index-active.size());
                var draft=entry.draft();
                String label=entry.source()+"  "+entry.origin().toShortString()+"  "
                        +draft.marks().stream().filter(m->m.tool().area()).count()+" 条  "
                        +draft.flow().perMinute()+" 人/分  上限 "+draft.flow().capacity();
                button(x,y,w,label,()->parent.restore(entry));
            }
        }
        if (page>0) button(x,height-30,64,"上一页",()->{page--;rebuildWidgets();});
        if ((page+1)*rows<count) button(x+w-64,height-30,64,"下一页",()->{page++;rebuildWidgets();});
        button(width/2-35,height-30,70,"返回",this::onClose);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0xff101d19);
        g.drawCenteredString(font,title,width/2,10,0xff64e6a3);
        g.drawCenteredString(font,"选择草稿可恢复到编辑器，应用后才会生效",width/2,27,0xffc0d7c9);
        int rows=Math.max(1,(height-94)/34);
        if (entries.isEmpty() && active.isEmpty())
            g.drawCenteredString(font,"此格没有已应用站台或本地历史",width/2,62,0xffc0d7c9);
        for (int i=0;i<rows;i++) {
            int index=page*rows+i-active.size();
            if (index>=0 && index<entries.size())
                g.drawCenteredString(font,DATE.format(Instant.ofEpochMilli(entries.get(index).modified())),
                        width/2,74+34*i,0xffa5bab3);
        }
        for (var widget:renderables) widget.render(g,mx,my,partial);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
