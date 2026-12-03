package jp.omiyalab.omiyasignals.client;

import java.util.*;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.Source;
import jp.omiyalab.omiyasignals.block.*;
import jp.omiyalab.omiyasignals.network.WaysidePackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class SignalEditor extends Screen implements com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.YawEditor {
    private boolean rotate;
    private String sampledKey="";
    private int sampledPower=-1, age;
    private net.minecraft.client.gui.components.EditBox number;
    public OmiyaSignalBlockEntity target(){return be;}
    public net.minecraft.world.phys.Vec3 translation(){return new net.minecraft.world.phys.Vec3(draft.x()/16d,draft.y()/16d,draft.z()/16d);}
    public net.minecraft.world.phys.Vec3 pivot(){return new net.minecraft.world.phys.Vec3(.5,.85,.5);}
    public double yaw(){return -draft.yaw();}
    public boolean sorr$gizmoOverGui(double x,double y){return x<=150 || x>=width-124;}
    public void setTranslation(int axis,double value){
        int n=Math.clamp((int)Math.round(value*16),-24,24);
        update(draft.head(),axis==0?n-draft.x():0,axis==1?n-draft.y():0,axis==2?n-draft.z():0,0,false);
        rebuildWidgets();
    }
    public void setYaw(double value){update(draft.head(),0,0,0,(int)Math.round(-value)-draft.yaw(),false);rebuildWidgets();}
    private void handles(){
        if(rotate)com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.selectYaw(this,this);
        else com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.select(this,this);
    }
    public void tick(){
        String key=selected>=0?sources.get(selected).key():be.effectiveSource();
        if(!sampledKey.equals(key)||age++%10==0){
            if(!sampledKey.equals(key))sampledPower=-1;
            sampledKey=key;
            PacketDistributor.sendToServer(new WaysidePackets.ReadPower(be.getBlockPos(),key));
        }
    }
    public static void power(WaysidePackets.LampCode result){
        if(Minecraft.getInstance().screen instanceof SignalEditor s && s.be.getBlockPos().equals(result.pos()) && s.sampledKey.equals(result.key()))s.sampledPower=result.power();
    }
    private final OmiyaSignalBlockEntity be;
    private final List<Source> sources;
    private final SignalSettings original;
    private SignalSettings draft;
    private int selected=-1;
    private static net.minecraft.core.BlockPos pendingPos;
    private static final List<Source> pending = new ArrayList<>();
    private final LinkedHashSet<String> routes = new LinkedHashSet<>();
    private static final List<String> HEADS=List.of("A 三灯主信号","B 四灯主信号","C 五灯主信号","D 远方","E 灯列中继","F 进路预告","G 灯列调车","H 色灯调车");
    private SignalEditor(OmiyaSignalBlockEntity be,List<Source> list){
        super(Component.literal("信号机扳手"));this.be=be;sources=list;original=draft=be.settings();
        String source = original.source();
        int split = source.lastIndexOf(';');
        if (source.contains(",") && split>0) {
            for(String id:source.substring(split+1).split(",")) routes.add(source.substring(0,split+1)+id);
        }
        for(int i=0;i<list.size();i++)if(list.get(i).key().equals(source) || routes.contains(list.get(i).key()))selected=i;
    }
    public static void open(WaysidePackets.Choices packet){
        var mc=Minecraft.getInstance();
        if(packet.first()){pending.clear();pendingPos=packet.pos();}
        if(!packet.pos().equals(pendingPos))return;
        pending.addAll(packet.sources());
        if(packet.last()){
            if(mc.level!=null && mc.level.getBlockEntity(packet.pos()) instanceof OmiyaSignalBlockEntity be)
                mc.setScreen(new SignalEditor(be,List.copyOf(pending)));
            pending.clear();pendingPos=null;
        }
    }
    static SignalSettings preview(OmiyaSignalBlockEntity be){
        return Minecraft.getInstance().screen instanceof SignalEditor s && s.be==be?s.draft:be.settings();
    }
    public boolean isPauseScreen(){return false;}
    private void button(int x,int y,int w,String label,Runnable action){
        addRenderableWidget(Button.builder(Component.literal(label),b->{action.run();rebuildWidgets();}).bounds(x,y,w,18).build());
    }
    protected void init(){
        if(firstInit){handles();firstInit=false;}
        int right=width-120;
        button(right,12,115,rotate?"工具：旋转环":"工具：三轴移动",()->{rotate=!rotate;handles();});
        button(right,32,115,draft.hanging()?"安装：悬挂":"安装：立杆",()->accessories(!draft.hanging(),draft.number()));
        number=new net.minecraft.client.gui.components.EditBox(font,right,73,115,18,Component.literal("机号"));
        number.setMaxLength(16);number.setValue(draft.number());number.setResponder(v->accessories(draft.hanging(),v));addRenderableWidget(number);
        int y=(height-229)/2+16;int idx=draft.head().charAt(0)-'a';
        button(6,y,138,HEADS.get(idx),()->update(String.valueOf((char)('a'+(idx+1)%8)),0,0,0,0,false));
        for(int i=0;i<4;i++){
            final int a=i;int value=switch(i){case 0->draft.x();case 1->draft.y();case 2->draft.z();default->draft.yaw();};
            button(6,y+22+i*20,25,"−",()->move(a,-1));button(32,y+22+i*20,85,List.of("东西 ","高度 ","南北 ","朝向 ").get(i)+value,()->{});
            button(118,y+22+i*20,26,"+",()->move(a,1));
        }
        button(6,y+103,138,"附属股道号 "+(draft.plate()?"开":"关"),()->update(draft.head(),0,0,0,0,true));
        button(6,y+126,65,"上个来源",()->cycle(-1));button(73,y+126,71,"下个来源",()->cycle(1));
        if(selected>=0 && specific(sources.get(selected).key()))
            button(6,y+148,138,(routes.contains(sources.get(selected).key())?"移出":"加入")+"进路组合 ("+routes.size()+")",this::toggleRoute);
        button(6,y+192,65,"取消",this::onClose);button(73,y+192,71,"保存",()->{
            PacketDistributor.sendToServer(new WaysidePackets.Save(be.getBlockPos(),draft,original));onClose();
        });
    }
    private boolean firstInit=true;
    private void accessories(boolean hanging,String name){
        draft=new SignalSettings(draft.head(),draft.x(),draft.y(),draft.z(),draft.yaw(),draft.plate(),draft.source(),hanging,name);
    }
    private void move(int axis,int n){update(draft.head(),axis==0?n:0,axis==1?n:0,axis==2?n:0,axis==3?n*(hasShiftDown()?1:15):0,false);}
    private static boolean specific(String key){return (key.startsWith("r;") || key.startsWith("d;")) && !key.endsWith(";*");}
    private void toggleRoute(){
        String key=sources.get(selected).key(),prefix=key.substring(0,key.lastIndexOf(';')+1);
        routes.removeIf(s->!s.startsWith(prefix));
        if(!routes.remove(key))routes.add(key);
        String group=String.join(",",routes.stream().map(s->s.substring(prefix.length())).toList());
        if(group.length()+prefix.length()>4096){routes.remove(key);return;}
        setSource(routes.isEmpty()?key:prefix+group);
    }
    private void setSource(String key){draft=new SignalSettings(draft.head(),draft.x(),draft.y(),draft.z(),draft.yaw(),draft.plate(),key,draft.hanging(),draft.number());}
    private void cycle(int n){
        selected=Math.floorMod(selected+1+n,sources.size()+1)-1;
        String key=selected<0?"":sources.get(selected).key();
        if(!specific(key) || routes.stream().anyMatch(s->!s.startsWith(key.substring(0,key.lastIndexOf(';')+1))))routes.clear();
        if(routes.isEmpty())setSource(key);
    }
    private void update(String head,int x,int y,int z,int yaw,boolean toggle){
        draft=new SignalSettings(head,Math.clamp(draft.x()+x,-24,24),Math.clamp(draft.y()+y,-24,24),Math.clamp(draft.z()+z,-24,24),draft.yaw()+yaw,draft.plate()!=toggle,draft.source(),draft.hanging(),draft.number());
    }
    public void renderBackground(GuiGraphics g,int x,int y,float t){}
    public void render(GuiGraphics g,int x,int y,float t){
        g.fill(width-124,8,width-1,118,0xda121a22);
        g.drawString(font,"机号牌",width-118,60,0xffeee9,true);
        g.drawString(font,"候选灯码  "+(sampledPower<0?"…":sampledPower),width-118,99,0x9ce9e1,true);
        int top=(height-229)/2;g.fill(2,top-2,149,top+227,0xda121a22);g.drawString(font,title,7,top+2,0xffeee9,true);
        String label=selected<0?(draft.source().isEmpty()?"原轨道绑定":"保留既有来源"):sources.get(selected).label();
        g.drawWordWrap(font,Component.literal(label),8,top+183,136,0x9ce9e1);
        super.render(g,x,y,t);
    }
    public static List<jp.omiyalab.omiyasignals.SignalRuntimeAccess.Vec> highlight(){
        if(Minecraft.getInstance().screen instanceof SignalEditor e&&e.selected>=0)return e.sources.get(e.selected).line();
        return List.of();
    }
}
