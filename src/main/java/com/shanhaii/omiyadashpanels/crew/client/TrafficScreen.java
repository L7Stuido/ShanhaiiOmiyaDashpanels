package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.TrafficSchedule;
import com.shanhaii.omiyadashpanels.crew.PlatformEditor;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class TrafficScreen extends Screen {
    private static final int TEXT=0xffe7f4ee, GREEN=0xff64e6a3, MUTED=0xffaac3b7;
    private static long sequence;
    private final CrewScreen parent;
    private final BlockPos anchor;
    private final List<RunnableHit> buttons=new ArrayList<>();
    private record RunnableHit(int x,int y,int w,Runnable click) {}
    private TrafficSchedule.State state;
    private List<Integer> totals,platform,board,alight;
    private enum Column { STATION, PLATFORM, BOARD, ALIGHT }
    private Column column=Column.PLATFORM;
    private int hour,ticks;
    private long request,second;
    private boolean saving;
    private String message="正在读取运营时钟";

    TrafficScreen(CrewScreen parent,BlockPos anchor) {
        super(Component.literal("分时客流"));
        this.parent=parent;
        this.anchor=anchor;
    }

    @Override protected void init() {
        if (state==null) send(null);
    }

    private void send(TrafficSchedule.Edit edit) {
        var connection=minecraft.getConnection();
        if (connection==null || !connection.hasChannel(PlatformEditor.Request.TYPE)) {
            message="服务器未启用分时客流";
            return;
        }
        saving=edit!=null;
        ticks=0;
        request=++sequence;
        PacketDistributor.sendToServer(parent.hours(request,TrafficSchedule.Request.of(anchor,request,edit).edit()));
    }

    @Override public void tick() {
        if (++ticks>=20 && request==0 && state!=null) send(null);
        if (request!=0 && ticks>=120) {
            request=0;
            saving=false;
            message="请求超时，请重新打开";
        }
    }

    void receivePlatform(PlatformEditor.Reply packet) {
        if (request==0 || packet.id()!=request) return;
        var reply=packet.result();
        if (reply.hours()==null) {
            saving=false;
            request=0;
            message=reply.error();
            return;
        }
        accept(reply.hours());
    }

    private void accept(TrafficSchedule.State next) {
        boolean updating=saving;
        saving=false;
        request=0;
        second=next.second();
        if (next.board()==null || next.alight()==null) {
            message="服务端需更新至 DP vehicle.24";
            return;
        }
        if (state==null || next.saved() || !dirty()) {
            if (state==null) hour=TrafficSchedule.hour(second);
            state=next;
            totals=new ArrayList<>(next.totals());
            platform=new ArrayList<>(next.platform());
            board=new ArrayList<>(next.board());
            alight=new ArrayList<>(next.alight());
        }
        if (updating || message.equals("正在读取运营时钟")) message=next.message();
    }

    private boolean dirty() {
        return state!=null && (!totals.equals(state.totals()) || !platform.equals(state.platform())
                || !board.equals(state.board()) || !alight.equals(state.alight()));
    }

    private int weight(int h) {
        return platform.get(h)<0 ? state.defaults().get(h) : platform.get(h);
    }

    private int total(int h) {
        return totals.get(h)<0 ? state.others().get(h)+weight(h) : totals.get(h);
    }

    private List<Integer> values() {
        return switch (column) {
            case STATION -> totals;
            case PLATFORM -> platform;
            case BOARD -> board;
            case ALIGHT -> alight;
        };
    }

    private int value(int h) {
        return switch (column) {
            case STATION -> total(h);
            case PLATFORM -> weight(h);
            case BOARD -> board.get(h)<0 ? 100 : board.get(h);
            case ALIGHT -> alight.get(h)<0 ? state.defaultAlight() : alight.get(h);
        };
    }

    private void adjust(int delta) {
        int limit=column==Column.STATION ? 1200 : column==Column.PLATFORM ? 120 : 100;
        int change=delta*(hasShiftDown()?10:1);
        values().set(hour,Math.clamp(value(hour)+change,0,limit));
        message="";
    }

    private void button(GuiGraphics g,int x,int y,int w,String text,boolean active,Runnable click) {
        g.fill(x,y,x+w,y+18,active?0xff215640:0xff263b34);
        g.drawCenteredString(font,text,x+w/2,y+5,active?GREEN:TEXT);
        buttons.add(new RunnableHit(x,y,w,click));
    }

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partialTick) {
        buttons.clear();
        g.fill(0,0,width,height,0xff101d19);
        int cell=Math.min(25,(width-24)/24);
        int w=cell*24, x=(width-w)/2, right=x+w;
        int y=Math.max(4,(height-290)/2);
        button(g,right-48,y,48,"返回",false,this::onClose);
        if (state==null) {
            g.drawCenteredString(font,message,width/2,height/2,MUTED);
            return;
        }
        int now=TrafficSchedule.hour(second);
        String clock=String.format(Locale.ROOT,"%02d:%02d:%02d",now,second/60%60,second%60);
        g.drawString(font,font.plainSubstrByWidth(state.name()+"  /  分时客流",w-188),x,y+5,TEXT);
        g.drawString(font,"OmiyaSignals   "+clock,right-177,y+5,GREEN);
        y+=24;
        int tab=Math.min(80,(w-54)/4);
        button(g,x,y,tab-2,"全站总量",column==Column.STATION,()->column=Column.STATION);
        button(g,x+tab,y,tab-2,"本站台",column==Column.PLATFORM,()->column=Column.PLATFORM);
        button(g,x+tab*2,y,tab-2,"上车 %",column==Column.BOARD,()->column=Column.BOARD);
        button(g,x+tab*3,y,tab-2,"下车 %",column==Column.ALIGHT,()->column=Column.ALIGHT);
        button(g,right-53,y,53,"当前小时",false,()->hour=now);
        boolean percent=column==Column.BOARD || column==Column.ALIGHT;
        int top=y+25,bottom=height-Math.max(6,(height-290)/2)-111;
        int peak=percent ? 100 : 1;
        for (int h=0;h<24;h++) peak=Math.max(peak,value(h));
        for (int h=0;h<24;h++) {
            int at=x+h*cell;
            int value=value(h);
            boolean legacy=column==Column.BOARD && board.get(h)<0;
            int bar=legacy ? 0 : (bottom-top-5)*value/peak;
            g.fill(at,top,at+cell-1,bottom,h==hour?0xff325d4b:0xff192e26);
            g.fill(at+2,bottom-bar,at+cell-3,bottom,h==hour?GREEN:0xff408d70);
            if (legacy) g.drawCenteredString(font,"–",at+cell/2,bottom-12,MUTED);
            if (h==now) g.fill(at,top,at+cell-1,top+2,0xffffcf75);
            if (cell>=15 || h%2==0) g.drawCenteredString(font,Integer.toString(h),at+cell/2,bottom+3,h==hour?GREEN:TEXT);
        }
        int v=value(hour);
        var values=values();
        y=bottom+17;
        String text=String.format(Locale.ROOT,"%02d:00–%02d:00   %d",hour,(hour+1)%24,v);
        if (percent) text=String.format(Locale.ROOT,"%02d 时   %s",hour,
                column==Column.BOARD && values.get(hour)<0 ? "原规则" : v+"%");
        g.drawString(font,text,x,y+5,TEXT);
        button(g,right-163,y,26,"−",false,()->adjust(-1));
        button(g,right-134,y,26,"+",false,()->adjust(1));
        button(g,right-105,y,53,"继承",values.get(hour)<0,()->values.set(hour,-1));
        button(g,right-49,y,49,"全天",false,()->java.util.Collections.fill(values,values.get(hour)));
        int sum=weight(hour)+state.others().get(hour);
        double allocated=TrafficSchedule.share(totals.get(hour),weight(hour),sum);
        g.drawString(font,String.format(Locale.ROOT,"全站 %d 人/分    本站台 %.1f 人/分    Shift × 10",total(hour),allocated),x,y+25,GREEN);
        String hint=totals.get(hour)<0 ? (platform.get(hour)<0
                ? "全站合计各站台人数，本站台沿用原时段设置" : "全站合计各站台人数，本站台按所选数值生成") :
                sum==0 ? "所有站台权重均为 0，暂停生成" : "全站总量按各站台权重分配，使用现实分钟";
        if (column==Column.BOARD) hint="本站台上车意愿 · 继承原规则 · 100% 含摄影者";
        if (column==Column.ALIGHT) hint="本站台下车意愿 · 继承 "+state.defaultAlight()+"% · 终点清客";
        g.drawString(font,font.plainSubstrByWidth(hint,percent?w-78:w),x,y+42,MUTED);
        if (percent) {
            button(g,right-76,y+39,32,"0%",values.get(hour)==0,()->values.set(hour,0));
            button(g,right-42,y+39,42,"100%",values.get(hour)==100,()->values.set(hour,100));
        }
        y+=61;
        button(g,right-84,y,84,saving?"正在保存":"保存分时客流",true,()->
                send(new TrafficSchedule.Edit(state.station(),state.totals(),state.platform(),totals,platform,
                        state.board(),state.alight(),board,alight)));
        g.drawString(font,dirty() && message.isEmpty()?"有未保存的修改":message,x,y+5,TEXT);
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button!=0 || saving) return false;
        for (var hit:buttons) {
            if (mx>=hit.x && mx<hit.x+hit.w && my>=hit.y && my<hit.y+18) {
                hit.click.run();
                return true;
            }
        }
        int cell=Math.min(25,(width-24)/24), left=(width-cell*24)/2;
        if (state!=null && mx>=left && mx<left+24*cell && my>=Math.max(4,(height-290)/2)+49
                && my<height-Math.max(6,(height-290)/2)-95) hour=((int)mx-left)/cell;
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        if (saving) return;
        if (!dirty()) minecraft.setScreen(parent);
        else minecraft.setScreen(new ConfirmScreen(discard->minecraft.setScreen(discard?parent:this),
                Component.literal("放弃分时客流修改？"),Component.literal("返回前可保存到当前车站")));
    }
}
