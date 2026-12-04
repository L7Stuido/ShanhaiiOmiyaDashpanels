package jp.omiyalab.omiyasignals.client;

import java.util.*;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import net.minecraft.world.phys.Vec3;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.Source;
import jp.omiyalab.omiyasignals.block.*;
import jp.omiyalab.omiyasignals.network.WaysidePackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class SignalEditor extends Screen implements ModuleTransformGizmo.RotationEditor {
    private boolean rotate;
    private boolean rightDrag;
    private float orbitYaw,orbitPitch;
    private double orbitRadius;
    public boolean hasOrbit(){return orbitRadius>0;}
    public float orbitYaw(){return orbitYaw;}
    public float orbitPitch(){return orbitPitch;}
    public double orbitRadius(){return orbitRadius;}
    public Vec3 orbitCenter(float partial){
        // Follow the midpoint of the assembly even when its pole is extended or tilted.
        double middle=((draft.hanging()?-draft.hangingExtension():draft.poleOffset())/32d)+.85;
        var v=new org.joml.Vector3f(0,(float)(middle-WaysideRenderer.PIVOT_Y),0);
        new org.joml.Quaternionf().rotateXYZ((float)Math.toRadians(draft.pitch()),(float)Math.toRadians(-draft.yaw()),
                (float)Math.toRadians(draft.roll())).transform(v);
        var point=Vec3.atLowerCornerOf(be.getBlockPos()).add(translation()).add(pivot()).add(v.x,v.y,v.z);
        var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(be);
        if(body instanceof dev.ryanhcode.sable.sublevel.ClientSubLevel sub){
            var world=new org.joml.Vector3d(point.x,point.y,point.z);
            sub.renderPose(partial).transformPosition(world);
            return new Vec3(world.x,world.y,world.z);
        }
        return point;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(button!=1 || sorr$gizmoOverGui(x,y))return super.mouseClicked(x,y,button);
        rightDrag=true;
        setFocused(null);
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button!=1 || !rightDrag)return super.mouseDragged(x,y,button,dx,dy);
        if(!hasOrbit()){
            var mc=Minecraft.getInstance();
            Vec3 towards=orbitCenter(mc.getTimer().getGameTimeDeltaPartialTick(false)).subtract(mc.gameRenderer.getMainCamera().getPosition());
            orbitRadius=Math.max(.65,towards.length());
            orbitYaw=(float)Math.toDegrees(Math.atan2(-towards.x,towards.z));
            orbitPitch=(float)Math.toDegrees(Math.atan2(-towards.y,Math.hypot(towards.x,towards.z)));
        }
        orbitYaw-=(float)dx*.48f;
        orbitPitch=Math.clamp(orbitPitch+(float)dy*.48f,-85f,85f);
        return true;
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(button==1 && rightDrag){rightDrag=false;return true;}
        return super.mouseReleased(x,y,button);
    }
    private String sampledKey="";
    private int sampledPower=-1, age;
    private net.minecraft.client.gui.components.EditBox number;
    public OmiyaSignalBlockEntity target(){return be;}
    public Vec3 translation(){return new Vec3(draft.x()/16d,draft.y()/16d,draft.z()/16d);}
    public Vec3 pivot(){return new Vec3(.5,WaysideRenderer.PIVOT_Y,.5);}
    public Vec3 rotation(){return new Vec3(draft.pitch(),-draft.yaw(),draft.roll());}
    public Component sorr$gizmoHint(ModuleTransformGizmo.Mode mode){
        return Component.literal(mode==ModuleTransformGizmo.Mode.TRANSLATE?"拖动 X / Y / Z 箭头，每格 1/16 方块":"拖动 X / Y / Z 旋转环，每格 1°");
    }
    public boolean sorr$gizmoOverGui(double x,double y){
        int top=(height-229)/2;
        return (x<=149 && y>=top-2 && y<=top+227) || (x>=width-124 && y>=8 && y<=224);
    }
    public void setTranslation(int axis,double value){
        int n=Math.clamp((int)Math.round(value*16),-24,24);
        draft=draft.transform(axis==0?n:draft.x(),axis==1?n:draft.y(),axis==2?n:draft.z(),draft.pitch(),draft.yaw(),draft.roll());
        rebuildWidgets();
    }
    public void setRotation(int axis,double degrees){
        int n=(int)Math.round(degrees);
        draft=draft.transform(draft.x(),draft.y(),draft.z(),axis==0?n:draft.pitch(),axis==1?-n:draft.yaw(),axis==2?n:draft.roll());
        rebuildWidgets();
    }
    private void handles(){
        if(rotate)ModuleTransformGizmo.selectRotation(this,this);
        else ModuleTransformGizmo.select(this,this);
    }
    public void tick(){
        String key=selected>=0?sources.get(selected).key():draft.source().isEmpty()?be.binding():draft.source();
        if(!sampledKey.equals(key)||age++%10==0){
            if(!sampledKey.equals(key))sampledPower=-1;
            sampledKey=key;
            PacketDistributor.sendToServer(new WaysidePackets.ReadPower(be.getBlockPos(),key,draft.radius()));
        }
    }
    public static void power(WaysidePackets.LampCode result){
        if(Minecraft.getInstance().screen instanceof SignalEditor s && s.be.getBlockPos().equals(result.pos()) && s.sampledKey.equals(result.key()))s.sampledPower=result.power();
    }
    private final OmiyaSignalBlockEntity be;
    private List<Source> sources;
    private static int nextRequest;
    private int request;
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
        SignalEditor editor=mc.screen instanceof SignalEditor e?e:null;
        if(packet.request()!=0 && (editor==null || !packet.pos().equals(editor.be.getBlockPos()) || packet.request()!=editor.request))return;
        if(packet.first()){pending.clear();pendingPos=packet.pos();}
        if(!packet.pos().equals(pendingPos))return;
        pending.addAll(packet.sources());
        if(packet.last()){
            if(packet.request()!=0){
                String key=editor.selected<0?editor.draft.source():editor.sources.get(editor.selected).key();
                editor.sources=List.copyOf(pending);
                editor.selected=-1;
                for(int i=0;i<editor.sources.size();i++){
                    if(editor.sources.get(i).key().equals(key)){editor.selected=i;break;}
                }
                if(!editor.draft.source().equals(editor.original.source()) && !WaysidePackets.selectable(editor.draft.source(),editor.sources)){
                    editor.routes.clear();
                    editor.setSource("");
                }
                editor.request=0;
                editor.rebuildWidgets();
            }else if(mc.level!=null && mc.level.getBlockEntity(packet.pos()) instanceof OmiyaSignalBlockEntity be)
                mc.setScreen(new SignalEditor(be,List.copyOf(pending)));
            pending.clear();pendingPos=null;
        }
    }
    static SignalSettings preview(OmiyaSignalBlockEntity be){
        return Minecraft.getInstance().screen instanceof SignalEditor s && s.be==be?s.draft:be.settings();
    }
    public boolean isPauseScreen(){return false;}
    private Button button(int x,int y,int w,String label,Runnable action){
        return addRenderableWidget(Button.builder(Component.literal(label),b->{action.run();rebuildWidgets();}).bounds(x,y,w,18).build());
    }
    protected void init(){
        if(firstInit){handles();firstInit=false;}
        int right=width-120;
        button(right,12,115,rotate?"工具：旋转环":"工具：三轴移动",()->{rotate=!rotate;handles();});
        button(right,32,115,draft.hanging()?"安装：悬挂":"安装：立杆",()->accessories(!draft.hanging(),draft.number()));
        number=new net.minecraft.client.gui.components.EditBox(font,right,73,115,18,Component.literal("机号"));
        number.setMaxLength(16);number.setValue(draft.number());number.setResponder(v->accessories(draft.hanging(),v));addRenderableWidget(number);
        button(right,115,115,"锈蚀："+List.of("无锈","轻锈","中锈","重锈").get(draft.rust()),()->
                draft=draft.appearance(draft.head(),draft.plate(),draft.hanging(),draft.number(),draft.poleOffset(),(draft.rust()+1)%4));
        if(draft.hanging())stepper(right,146,"下垂 "+draft.hangingExtension()+"/16",
                sign->draft=draft.withHangingExtension(draft.hangingExtension()+sign*(hasShiftDown()?16:1)));
        else stepper(right,146,"杆高 "+draft.poleHeight()+"/16",this::changePole);
        stepper(right,200,"机号高 "+draft.numberOffset()+"/16",
                sign->draft=draft.withNumberOffset(draft.numberOffset()+sign*(hasShiftDown()?16:1)));
        stepper(right,177,"半径 "+draft.radius()+"格",this::changeRadius);
        int y=(height-229)/2+16;int idx=draft.head().charAt(0)-'a';
        button(6,y,138,HEADS.get(idx),()->draft=draft.appearance(String.valueOf((char)('a'+(idx+1)%8)),draft.plate(),draft.hanging(),draft.number(),draft.poleOffset(),draft.rust()));
        int[] values=rotate?new int[]{signed(draft.pitch()),signed(-draft.yaw()),signed(draft.roll())}:new int[]{draft.x(),draft.y(),draft.z()};
        for(int i=0;i<3;i++){
            final int axis=i;
            button(6,y+22+i*20,25,"−",()->move(axis,-1));
            button(32,y+22+i*20,85,"XYZ".charAt(i)+"  "+values[i]+(rotate?"°":" /16"),()->{});
            button(118,y+22+i*20,26,"+",()->move(axis,1));
        }
        boolean builtin=draft.head().equals("f");
        if(draft.plate() && !builtin)stepper(17,y+82,"股道高 "+draft.plateOffset()+"/16",
                sign->draft=draft.withPlateOffset(draft.plateOffset()+sign*(hasShiftDown()?16:1)));
        button(6,y+103,138,builtin?"内置股道号":"附属股道号 "+(draft.plate()?"开":"关"),()->draft=draft.appearance(draft.head(),!draft.plate(),draft.hanging(),draft.number(),draft.poleOffset(),draft.rust())).active=!builtin;
        button(6,y+126,65,"上个来源",()->cycle(-1));button(73,y+126,71,"下个来源",()->cycle(1));
        if(selected>=0 && specific(sources.get(selected).key()))
            button(6,y+148,138,(routes.contains(sources.get(selected).key())?"移出":"加入")+"进路组合 ("+routes.size()+")",this::toggleRoute);
        button(6,y+192,65,"取消",this::onClose);button(73,y+192,71,"保存",()->{
            PacketDistributor.sendToServer(new WaysidePackets.Save(be.getBlockPos(),draft,original));onClose();
        }).active=request==0;
    }
    private boolean firstInit=true;
    private void accessories(boolean hanging,String name){
        draft=draft.appearance(draft.head(),draft.plate(),hanging,name,draft.poleOffset(),draft.rust());
    }
    private void stepper(int x,int y,String label,java.util.function.IntConsumer action){
        button(x,y,18,"−",()->action.accept(-1));
        button(x+19,y,77,label,()->{});
        button(x+97,y,18,"+",()->action.accept(1));
    }
    private void changePole(int sign){
        int offset=draft.poleOffset()+sign*(hasShiftDown()?16:1);
        draft=draft.appearance(draft.head(),draft.plate(),draft.hanging(),draft.number(),offset,draft.rust());
    }
    private void changeRadius(int sign){
        int next=Math.clamp(draft.radius()+sign*(hasShiftDown()?16:1),1,SignalSettings.MAX_RADIUS);
        if(next==draft.radius())return;
        draft=draft.detection(draft.source(),next);
        request=++nextRequest;
        PacketDistributor.sendToServer(new WaysidePackets.Refresh(be.getBlockPos(),next,request));
    }
    private static int signed(int angle){return Math.floorMod(angle+180,360)-180;}
    private void move(int axis,int sign){
        var values=rotate?rotation():translation();
        double old=switch(axis){case 0->values.x;case 1->values.y;default->values.z;};
        if(rotate)setRotation(axis,old+sign*(hasShiftDown()?1:15));
        else setTranslation(axis,old+sign/16d);
    }
    private static boolean specific(String key){return (key.startsWith("r;") || key.startsWith("d;")) && !key.endsWith(";*");}
    private void toggleRoute(){
        String key=sources.get(selected).key(),prefix=key.substring(0,key.lastIndexOf(';')+1);
        routes.removeIf(s->!s.startsWith(prefix));
        if(!routes.remove(key))routes.add(key);
        String group=String.join(",",routes.stream().map(s->s.substring(prefix.length())).toList());
        if(group.length()+prefix.length()>4096){routes.remove(key);return;}
        setSource(routes.isEmpty()?key:prefix+group);
    }
    private void setSource(String key){draft=draft.detection(key,draft.radius());}
    private void cycle(int n){
        selected=Math.floorMod(selected+1+n,sources.size()+1)-1;
        String key=selected<0?"":sources.get(selected).key();
        if(!specific(key) || routes.stream().anyMatch(s->!s.startsWith(key.substring(0,key.lastIndexOf(';')+1))))routes.clear();
        if(routes.isEmpty())setSource(key);
    }
    public void renderBackground(GuiGraphics g,int x,int y,float t){}
    public void render(GuiGraphics g,int x,int y,float t){
        ModuleTransformGizmo.render(g,x,y);
        g.fill(width-124,8,width-1,224,0xda121a22);
        g.drawString(font,"Shift 加减 16 单位",width-118,166,0x9ce9e1,true);
        g.drawString(font,"机号牌",width-118,60,0xffeee9,true);
        g.drawString(font,"候选灯码  "+(sampledPower<0?"…":sampledPower),width-118,99,0x9ce9e1,true);
        int top=(height-229)/2;g.fill(2,top-2,149,top+227,0xda121a22);g.drawString(font,title,7,top+2,0xffeee9,true);
        String label=selected<0?(draft.source().isEmpty()?"原轨道绑定":"保留既有来源"):sources.get(selected).label();
        g.drawWordWrap(font,Component.literal(label),8,top+183,136,0x9ce9e1);
        g.drawCenteredString(font,"右键拖动环视",width/2,height-13,0xffeeeeee);
        super.render(g,x,y,t);
    }
    public static List<jp.omiyalab.omiyasignals.SignalRuntimeAccess.Vec> highlight(){
        if(Minecraft.getInstance().screen instanceof SignalEditor e&&e.selected>=0)return e.sources.get(e.selected).line();
        return List.of();
    }
}
