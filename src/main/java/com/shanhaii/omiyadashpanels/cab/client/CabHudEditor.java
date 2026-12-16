package com.shanhaii.omiyadashpanels.cab.client;

import com.shanhaii.omiyadashpanels.cab.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.function.UnaryOperator;

/** Edits the full HUD viewport through a scaled canvas, independent of sidebar size. */
public class CabHudEditor extends Screen {
    private final UUID cab = CabHud.data.cab();
    private final Map<String, CabBindings.Widget> personal = new LinkedHashMap<>(CabHud.data.layout());
    private final Map<String, CabBindings.Widget> common = new LinkedHashMap<>(CabHud.data.sharedLayout());
    private Map<String, CabBindings.Widget> layout = personal;
    private final long revision = CabHud.data.layoutRevision();
    private String selected;
    private boolean shared, snap = true, dragging;
    private int propertyMax, listScroll, propertyScroll, left, right, canvasX, canvasY, contentTop, rowTop;
    private double zoom, dragStartX, dragStartY;
    private final Map<String, CabBindings.Widget> dragOrigins = new LinkedHashMap<>();
    private EditBox group, format;
    private final List<AbstractWidget> properties = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private final List<Integer> labelYs = new ArrayList<>();
    private boolean rebuilding;
    private CabPackets.ParkingOptions parkingOptions;

    public CabHudEditor() {
        super(Component.literal("驾驶席 HUD 布局"));
        if (personal.isEmpty()) defaults();
    }
    private void defaults() {
        layout.clear();
        if (DrivingHud.applies(CabHud.data.rows())) return;
        int index = 0;
        for (var row : CabHud.data.rows()) layout.put(row.key(), CabHud.defaultWidget(index++,row.key()));
    }
    private static Component t(String text) { return Component.literal(text); }
    private Button button(String label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(t(label), b -> action.run()).bounds(x,y,w,20).build());
    }
    @Override protected void init() {
        if(CabHud.data==null||!CabHud.data.cab().equals(cab)){onClose();return;}
        rebuilding = true;
        left = Math.min(136, Math.max(86, width / 5)); right = Math.min(166, Math.max(112, width / 4));
        boolean compact=width<left+300;contentTop=compact?58:34;rowTop=contentTop+23;
        int toolbarX=compact?6:left+4,toolbarY=compact?30:6;
        zoom = Math.max(.1, Math.min((width-left-right-20.0)/width, (height-contentTop-44.0)/height));
        canvasX = left + (int)((width-left-right-width*zoom)/2); canvasY = contentTop+11 + (int)((height-contentTop-44-height*zoom)/2);
        button("保存", width-56, 6, 50, () -> { if (CabHud.current() && CabHud.data.cab().equals(cab)) {
            if (!personal.equals(CabHud.data.layout())) PacketDistributor.sendToServer(new CabPackets.Layout(cab, Map.copyOf(personal), false, revision));
            if (CabHud.data.canEditShared() && !common.equals(CabHud.data.sharedLayout()))
                PacketDistributor.sendToServer(new CabPackets.Layout(cab, Map.copyOf(common), true, revision));
        } onClose(); });
        button(shared ? "共享布局" : "个人布局", toolbarX,toolbarY,82, () -> {
            shared = !shared; layout = shared ? common : personal; propertyScroll=0; rebuildWidgets();
        }).active = CabHud.data.canEditShared();
        button(snap ? "吸附 4px" : "自由拖动",toolbarX+86,toolbarY,76,()->{snap=!snap;rebuildWidgets();});
        button("默认排布",toolbarX+166,toolbarY,70,()->{defaults();selected=null;rebuildWidgets();});
        button("清理失效占位",6,contentTop+18,left-12,()->{layout.keySet().removeIf(this::stale);selected=null;dragging=false;propertyScroll=0;rebuildWidgets();})
                .active=layout.keySet().stream().anyMatch(this::stale);
        rowTop+=24;
        properties.clear(); labels.clear(); labelYs.clear();
        if (selected != null) {
            var w = selectedWidget(); int x = width-right+6, y = rowTop+4-propertyScroll, span=right-12;
            if(stale(selected)){
                property(button("删除此失效占位",x,y,span,()->{layout.remove(selected);selected=null;dragging=false;rebuildWidgets();}));y+=26;
                label("保存后生效 · Esc 取消",y);y+=20;
            }
            label("显示 / 大小", y); y+=12;
            property(button(w.hidden()?"加入画布":"隐藏",x,y,span/2-2,()->{change(v->v.visibility(!v.hidden()));rebuildWidgets();}));
            property(button("−",x+span/2,y,22,()->{change(v->v.scaled(v.scale()-.1));rebuildWidgets();}));
            property(button("+",x+span/2+26,y,22,()->{change(v->v.scaled(v.scale()+.1));rebuildWidgets();})); y+=29;
            label("图层 " + w.layer()+" / 小数 "+w.decimals(),y);y+=12;
            property(button("层 −",x,y,span/3-2,()->{change(v->copy(v,v.layer()-1,v.group(),v.anchor(),v.opacity(),v.decimals(),v.format()));rebuildWidgets();}));
            property(button("层 +",x+span/3,y,span/3-2,()->{change(v->copy(v,v.layer()+1,v.group(),v.anchor(),v.opacity(),v.decimals(),v.format()));rebuildWidgets();}));
            property(button("小数",x+span*2/3,y,span/3,()->{change(v->copy(v,v.layer(),v.group(),v.anchor(),v.opacity(),(v.decimals()+1)%4,v.format()));rebuildWidgets();}));y+=29;
            label("锚点 / 透明度 "+Math.round(w.opacity()*100)+"%",y);y+=12;
            String[] anchors={"左上","中上","右上","左中","中心","右中","左下","中下","右下"};
            property(button(anchors[w.anchor()],x,y,span/2-2,()->{change(v->{int px=CabHud.px(v,width,selected),py=CabHud.py(v,height,selected);return CabHud.at(copy(v,v.layer(),v.group(),(v.anchor()+1)%9,v.opacity(),v.decimals(),v.format()),px,py,width,height,selected);});rebuildWidgets();}));
            property(button("淡",x+span/2,y,22,()->{change(v->copy(v,v.layer(),v.group(),v.anchor(),v.opacity()-.1,v.decimals(),v.format()));rebuildWidgets();}));
            property(button("浓",x+span/2+26,y,22,()->{change(v->copy(v,v.layer(),v.group(),v.anchor(),v.opacity()+.1,v.decimals(),v.format()));rebuildWidgets();}));y+=29;
            label("分组（同组一起拖动）",y);y+=12;
            group = new EditBox(font,x,y,span,18,t("分组"));group.setMaxLength(32);group.setValue(w.group());
            group.setResponder(value->{if(!rebuilding)change(v->copy(v,v.layer(),value,v.anchor(),v.opacity(),v.decimals(),v.format()));});property(addRenderableWidget(group));y+=27;
            label("读数格式",y);y+=12;
            format = new EditBox(font,x,y,span,18,t("读数格式"));format.setMaxLength(128);format.setValue(w.format());
            format.setResponder(value->{if(!rebuilding)change(v->copy(v,v.layer(),v.group(),v.anchor(),v.opacity(),v.decimals(),value));});property(addRenderableWidget(format));y+=25;
            label("{channel} {value} {unit}",y);y+=20;
            property(button("移至画面中心",x,y,span,()->{change(v->CabHud.at(v,(width-CabHudRenderer.width(selected)*v.scale())/2,(height-CabHudRenderer.height(selected)*v.scale())/2,width,height,selected).visibility(false));rebuildWidgets();}));y+=24;
            if(selected.equals("system/timetable")&&CabHud.parking!=null&&cab.equals(CabHud.parking.cab())){
                var choices=CabHud.parking.services();
                if(!choices.isEmpty()){label("选择手动班次（即时绑定）",y);y+=12;}
                for(var choice:choices){
                    var select=button(font.plainSubstrByWidth(choice.label(),span-6),x,y,span,()->PacketDistributor.sendToServer(new CabPackets.SelectService(cab,choice.id())));
                    select.setTooltip(net.minecraft.client.gui.components.Tooltip.create(t(choice.label())));property(select);y+=24;
                }
            }
            if(selected.equals("system/parking")){
                label("停车目标（即时生效）",y);y+=12;
                property(button("自动选择最近标志",x,y,span,()->PacketDistributor.sendToServer(new CabPackets.SelectParking(cab,null))));y+=24;
                var targets=CabHud.parking;if(targets!=null&&targets.cab().equals(cab))for(var target:targets.choices()){
                    String name=(target.id().equals(targets.selected())?"✓ ":"")+target.name()+" "+Math.round(target.distance())+"m";
                    property(button(font.plainSubstrByWidth(name,span-6),x,y,span,()->PacketDistributor.sendToServer(new CabPackets.SelectParking(cab,target.id()))));y+=24;
                }
            }
            propertyMax=Math.max(0,y+44+propertyScroll-height);
        }
        for(var p:properties){p.visible=p.getY()>=rowTop && p.getY()+p.getHeight()<=height-26;p.active=p.visible;}
        rebuilding=false;
    }
    private void property(AbstractWidget w){properties.add(w);}
    private void label(String text,int y){labels.add(text);labelYs.add(y);}
    private void change(UnaryOperator<CabBindings.Widget> edit){if(selected!=null)layout.put(selected,edit.apply(selectedWidget()));}
    private static CabBindings.Widget copy(CabBindings.Widget v,int layer,String group,int anchor,double opacity,int decimals,String format){
        return new CabBindings.Widget(v.x(),v.y(),v.scale(),v.hidden(),layer,group,anchor,opacity,decimals,format);
    }
    private CabTelemetry.Row row(String key){return CabHud.data.rows().stream().filter(r->r.key().equals(key)).findFirst().orElse(null);}
    private boolean stale(String key){return row(key)==null&&!key.startsWith("system/");}
    private List<String> keys(){var keys=new LinkedHashSet<String>();CabHud.data.rows().forEach(r->keys.add(r.key()));keys.addAll(layout.keySet());return new ArrayList<>(keys);}
    private CabBindings.Widget selectedWidget(){return widget(selected);}
    private CabBindings.Widget widget(String key){var r=row(key);return CabHud.widget(layout,key,r==null?0:CabHud.data.rows().indexOf(r));}
    protected boolean valid(){return CabHud.current();}
    @Override public void tick(){if(!valid()||!CabHud.data.cab().equals(cab)){onClose();return;}if(!Objects.equals(parkingOptions,CabHud.parking)){parkingOptions=CabHud.parking;if("system/parking".equals(selected)||"system/timetable".equals(selected))rebuildWidgets();}}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        if(!valid())return;
        g.fill(0,0,width,height,0xc0101719);g.fill(left,contentTop,width-right,height-25,0x90232c2d);
        g.drawString(font,title,6,12,0xffe4e4d8,false);
        g.drawString(font,"元件清单",6,contentTop+6,0xffd9d7be,false);
        var keys=keys();int count=Math.max(1,(height-rowTop-25)/25);listScroll=Math.clamp(listScroll,0,Math.max(0,keys.size()-count));
        for(int i=0;i<count && i+listScroll<keys.size();i++){
            String key=keys.get(i+listScroll);var row=row(key);var w=widget(key);int y=rowTop+i*25;
            g.fill(4,y,left-4,y+23,key.equals(selected)?0xff405b50:0xff212f30);
            String name=row==null?(stale(key)?"已移除 · ":"系统项 · ")+key.substring(Math.max(0,key.length()-8)):row.name();
            String status=row==null?(stale(key)?"失效占位 · 可删除":"暂不可用 · 保留布局"):!layout.containsKey(key)?"新增 · 待放置":w.hidden()?"已隐藏":"已放置 · 层 "+w.layer();
            g.drawString(font,font.plainSubstrByWidth(name,left-15),8,y+3,row==null?0xffe5aa75:0xffe8e6d9,false);
            g.drawString(font,font.plainSubstrByWidth(status,left-15),8,y+13,0xffa4b5ad,false);
        }
        g.enableScissor(left,contentTop,width-right,height-25);
        g.pose().pushPose();g.pose().translate(canvasX,canvasY,0);g.pose().scale((float)zoom,(float)zoom,1);
        g.renderOutline(0,0,width,height,0xff7b8b80);
        if(snap)for(int x=0;x<width;x+=16)for(int y=0;y<height;y+=16)g.fill(x,y,x+1,y+1,0x60506055);
        CabHud.draw(g,layout,true,selected);
        for(var key:layout.keySet())if(row(key)==null&&!layout.get(key).hidden()){
            var w=layout.get(key);int x=CabHud.px(w,width,key),y=CabHud.py(w,height,key),cw=(int)(CabHudRenderer.width(key)*w.scale()),ch=(int)(CabHudRenderer.height(key)*w.scale());
            g.fill(x,y,x+cw,y+ch,0x503a2520);g.renderOutline(x,y,cw,ch,0xffb77c63);g.drawString(font,"元件已移除",x+3,y+4,0xffe5aa75,false);
        }
        g.pose().popPose();g.disableScissor();
        g.drawString(font,"属性",width-right+6,contentTop+6,0xffd9d7be,false);
        for(int i=0;i<labels.size();i++)if(labelYs.get(i)>=rowTop&&labelYs.get(i)<height-32)g.drawString(font,font.plainSubstrByWidth(labels.get(i),right-12),width-right+6,labelYs.get(i),0xffb9c6bc,false);
        if(selected==null)g.drawString(font,"选择一个元件",width-right+6,rowTop+7,0xffa4b5ad,false);
        g.drawString(font,font.plainSubstrByWidth("拖动定位 · 滚轮缩放 · 右键隐藏 · 侧栏可滚动 · Esc 取消",width-12),6,height-17,0xffb9c6bc,false);
        super.render(g,mx,my,partial);
    }
    private String hit(double x,double y){
        var keys=keys();keys.sort(Comparator.comparingInt(k->widget(k).layer()));Collections.reverse(keys);
        for(String key:keys){var w=widget(key);if(!w.hidden()&&x>=CabHud.px(w,width,key)&&x<CabHud.px(w,width,key)+CabHudRenderer.width(key)*w.scale()
            &&y>=CabHud.py(w,height,key)&&y<CabHud.py(w,height,key)+CabHudRenderer.height(key)*w.scale())return key;}return null;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(super.mouseClicked(x,y,button))return true;
        if(x<left && y>=rowTop&&y<height-25){int i=listScroll+(int)(y-rowTop)/25;var keys=keys();if(i<keys.size()){
            selected=keys.get(i);if(button==1)change(v->v.visibility(!v.hidden()));propertyScroll=0;rebuildWidgets();return true;}return false;}
        if(x<left||x>=width-right||y<contentTop||y>=height-25)return false;
        double cx=(x-canvasX)/zoom,cy=(y-canvasY)/zoom;selected=hit(cx,cy);propertyScroll=0;
        if(selected==null){rebuildWidgets();return false;}
        if(button==1){change(v->v.visibility(true));rebuildWidgets();return true;}
        dragging=true;dragStartX=cx;dragStartY=cy;dragOrigins.clear();var w=selectedWidget();
        for(String k:keys())if(k.equals(selected)||!w.group().isBlank()&&widget(k).group().equals(w.group()))dragOrigins.put(k,widget(k));
        rebuildWidgets();return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(!dragging||button!=0)return super.mouseDragged(x,y,button,dx,dy);
        double deltaX=(x-canvasX)/zoom-dragStartX,deltaY=(y-canvasY)/zoom-dragStartY;
        if(snap){var start=dragOrigins.get(selected);deltaX=Math.round((CabHud.px(start,width,selected)+deltaX)/4)*4-CabHud.px(start,width,selected);deltaY=Math.round((CabHud.py(start,height,selected)+deltaY)/4)*4-CabHud.py(start,height,selected);}
        for(var entry:dragOrigins.entrySet()){var w=entry.getValue();layout.put(entry.getKey(),CabHud.at(w,CabHud.px(w,width,entry.getKey())+deltaX,CabHud.py(w,height,entry.getKey())+deltaY,width,height,entry.getKey()));}return true;
    }
    @Override public boolean mouseReleased(double x,double y,int button){dragging=false;return super.mouseReleased(x,y,button);}
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(x<left){listScroll=Math.max(0,listScroll-(int)vertical*2);return true;}
        if(x>=width-right){propertyScroll=Math.clamp(propertyScroll-(int)vertical*20,0,propertyMax);rebuildWidgets();return true;}
        selected=hit((x-canvasX)/zoom,(y-canvasY)/zoom);if(selected==null)return false;
        change(v->{int px=CabHud.px(v,width,selected),py=CabHud.py(v,height,selected);return CabHud.at(v.scaled(v.scale()+vertical*.1),px,py,width,height,selected);});rebuildWidgets();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}
