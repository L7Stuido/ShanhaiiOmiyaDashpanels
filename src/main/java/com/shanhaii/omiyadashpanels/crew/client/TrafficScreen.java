package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.TrafficSchedule;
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
    private List<Integer> totals,platform;
    private int hour,ticks;
    private long request,second;
    private boolean station,saving;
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
        if (connection==null || !connection.hasChannel(TrafficSchedule.Request.TYPE)) {
            message="服务器未启用分时客流";
            return;
        }
        saving=edit!=null;
        ticks=0;
        request=++sequence;
        PacketDistributor.sendToServer(TrafficSchedule.Request.of(anchor,request,edit));
    }

    @Override public void tick() {
        if (++ticks>=20 && request==0 && state!=null) send(null);
        if (request!=0 && ticks>=120) {
            request=0;
            saving=false;
            message="请求超时，请重新打开";
        }
    }

    void receive(TrafficSchedule.Reply packet) {
        if (packet.id()!=request) return;
        request=0;
        boolean updating=saving;
        saving=false;
        if (!packet.data().startsWith("{")) {
            message=packet.data();
            return;
        }
        var next=packet.state();
        second=next.second();
        if (state==null || next.saved() || !dirty()) {
            if (state==null) hour=TrafficSchedule.hour(second);
            state=next;
            totals=new ArrayList<>(next.totals());
            platform=new ArrayList<>(next.platform());
        }
        if (updating || message.equals("正在读取运营时钟")) message=next.message();
    }

    private boolean dirty() {
        return state!=null && (!totals.equals(state.totals()) || !platform.equals(state.platform()));
    }

    private int weight(int h) {
        return platform.get(h)<0 ? state.defaults().get(h) : platform.get(h);
    }

    private int total(int h) {
        return totals.get(h)<0 ? state.others().get(h)+weight(h) : totals.get(h);
    }

    private void adjust(int delta) {
        int value=station ? total(hour) : weight(hour);
        int change=delta*(hasShiftDown()?10:1);
        (station?totals:platform).set(hour,Math.clamp(value+change,0,station?1200:120));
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
        button(g,x,y,72,"全站总量",station,()->station=true);
        button(g,x+75,y,72,"本站台",!station,()->station=false);
        button(g,right-86,y,86,"定位当前小时",false,()->hour=now);
        int top=y+25,bottom=height-Math.max(6,(height-290)/2)-111;
        int peak=1;
        for (int h=0;h<24;h++) peak=Math.max(peak,station?total(h):weight(h));
        for (int h=0;h<24;h++) {
            int at=x+h*cell;
            int value=station?total(h):weight(h);
            int bar=(bottom-top-5)*value/peak;
            g.fill(at,top,at+cell-1,bottom,h==hour?0xff325d4b:0xff192e26);
            g.fill(at+2,bottom-bar,at+cell-3,bottom,h==hour?GREEN:0xff408d70);
            if (h==now) g.fill(at,top,at+cell-1,top+2,0xffffcf75);
            if (cell>=15 || h%2==0) g.drawCenteredString(font,Integer.toString(h),at+cell/2,bottom+3,h==hour?GREEN:TEXT);
        }
        int v=station?total(hour):weight(hour);
        var values=station?totals:platform;
        y=bottom+17;
        String text=String.format(Locale.ROOT,"%02d:00–%02d:00   %d",hour,(hour+1)%24,v);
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
        g.drawString(font,hint,x,y+42,MUTED);
        y+=61;
        button(g,right-84,y,84,saving?"正在保存":"保存分时客流",true,()->
                send(new TrafficSchedule.Edit(state.station(),state.totals(),state.platform(),totals,platform)));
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
