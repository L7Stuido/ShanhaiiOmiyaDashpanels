package jp.omiyalab.omiyasignals.client;

import com.mojang.blaze3d.vertex.*;
import com.simibubi.create.content.equipment.goggles.GogglesItem;
import com.shanhaii.omiyadashpanels.cab.client.CabHud;
import jp.omiyalab.omiyasignals.config.GogglesConfig;
import jp.omiyalab.omiyasignals.network.GogglesPackets;
import jp.omiyalab.omiyasignals.rail.GogglesScene.Kind;
import jp.omiyalab.omiyasignals.rail.GogglesScene.Mark;
import net.minecraft.client.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.gui.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import java.util.*;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import net.minecraft.util.FormattedCharSequence;

public final class GogglesOverlay {
    private static final KeyMapping XRAY = new KeyMapping("key.omiyasignals.goggles_xray",GLFW.GLFW_KEY_F9,"key.categories.omiyasignals");
    private static ClientLevel level;
    private static int generation, radius, wait;
    private static boolean xray;
    private static List<Mark> scene=List.of(), pending;
    public static void register(IEventBus bus, ModContainer container){
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        bus.addListener((RegisterKeyMappingsEvent e)->e.register(XRAY));
        NeoForge.EVENT_BUS.addListener(GogglesOverlay::tick);
        NeoForge.EVENT_BUS.addListener(GogglesOverlay::draw);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{clear();xray=false;});
        GogglesPackets.receive=GogglesOverlay::receive;
    }
    private static boolean visible(Minecraft mc){
        return mc.player!=null && mc.level!=null && GogglesItem.isWearingGoggles(mc.player)
                && (GogglesConfig.IN_CAB.get() || !CabHud.current());
    }
    private static void clear(){level=null;pending=null;scene=List.of();generation++;wait=0;radius=0;}
    private static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        boolean visible=visible(mc);
        while(XRAY.consumeClick())if(visible && mc.screen==null){
            xray=!xray;
            mc.player.displayClientMessage(Component.translatable(xray?"omiyasignals.goggles.xray_on":"omiyasignals.goggles.xray_off"),true);
        }
        if(level!=null && (!visible || level!=mc.level || radius!=GogglesConfig.RADIUS.get())){
            clear();
            if(!visible && mc.getConnection()!=null && mc.getConnection().hasChannel(GogglesPackets.Request.TYPE))
                PacketDistributor.sendToServer(new GogglesPackets.Request(generation,0));
        }
        if(!visible || mc.getConnection()==null || !mc.getConnection().hasChannel(GogglesPackets.Request.TYPE))return;
        if(level==null){level=mc.level;radius=GogglesConfig.RADIUS.get();}
        if(wait--<=0){
            PacketDistributor.sendToServer(new GogglesPackets.Request(generation,radius));
            wait=9;
        }
    }
    private static void receive(GogglesPackets.Page page){
        if(page.generation()!=generation || level==null || level!=Minecraft.getInstance().level
                || !page.dimension().equals(level.dimension().location()))return;
        if(page.first())pending=new ArrayList<>();
        if(pending==null)return;
        pending.addAll(page.marks());
        if(page.last()){scene=List.copyOf(pending);pending=null;}
    }

    private static final class Layers extends RenderType {
        private Layers(){super("goggles",DefaultVertexFormat.POSITION_COLOR,VertexFormat.Mode.QUADS,256,false,false,()->{},()->{});}
        static RenderType overlay(String name,boolean through){
            return create(name,DefaultVertexFormat.POSITION_COLOR,VertexFormat.Mode.QUADS,4096,
                    CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setCullState(NO_CULL)
                            .setDepthTestState(through?NO_DEPTH_TEST:LEQUAL_DEPTH_TEST)
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false));
        }
        static final RenderType NORMAL=overlay("omiya_goggles",false), THROUGH=overlay("omiya_goggles_xray",true);
    }
    private record Label(Vec3 tip,Vec3 at,String text,int color){}
    private record Projected(Matrix4f pixels,double tipX,double tipY,List<FormattedCharSequence> lines,int color){}
    private static void draw(RenderLevelStageEvent event){
        var stage=xray?RenderLevelStageEvent.Stage.AFTER_LEVEL:RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        if(event.getStage()!=stage || scene.isEmpty())return;
        var mc=Minecraft.getInstance();
        if(mc.options.hideGui || level!=mc.level || !visible(mc))return;
        var origin=event.getCamera().getPosition();
        var look=new Vec3(event.getCamera().getLookVector());
        var stack=event.getPoseStack();
        var buffers=mc.renderBuffers().bufferSource();
        var layer=xray?Layers.THROUGH:Layers.NORMAL;
        var mesh=buffers.getBuffer(layer);
        var options=GogglesConfig.LABELS.get();
        var labels=new LinkedHashMap<String,Label>();
        stack.pushPose();
        if(xray){
            stack.mulPose(event.getModelViewMatrix());
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
        }

        for(var mark:scene){
            var path=mark.points();
            if(path.isEmpty())continue;
            var anchor=path.getFirst();
            if(path.size()>1){
                double height=switch(mark.kind()){case ROUTE->.33;case TURNOUT->.44;case BOUNDARY->.26;case BERTH->.13;default->.20;};
                double width=switch(mark.kind()){case TURNOUT->.24;case ROUTE->.105;case BERTH->.40;default->.20;};
                double best=Double.POSITIVE_INFINITY;
                for(int i=1;i<path.size();i++){
                    var a=path.get(i-1).subtract(origin).add(0,height,0);var b=path.get(i).subtract(origin).add(0,height,0);
                    ribbon(stack,mesh,a,b,width,mark.color(),mark.kind()==Kind.BERTH?105:215);
                    var delta=b.subtract(a);double len=delta.length();if(len<1e-6)continue;
                    var dir=delta.scale(1/len);
                    if(mark.kind()==Kind.OCCUPIED){
                        for(double s=0;s<len;s+=1.3)
                            ribbon(stack,mesh,a.add(dir.scale(s)),a.add(dir.scale(Math.min(len,s+.62))),width*.85,0xff3838,255);
                    }
                    if(mark.kind()==Kind.ROUTE || mark.kind()==Kind.TURNOUT){
                        for(double s=Math.min(len*.65,4);s<=len;s+=8)arrow(stack,mesh,a.add(dir.scale(s)),dir,width,mark.color(),Math.min(1.1,len*.45));
                    }
                    var focus=nearestAim(a,b,Vec3.ZERO,look).add(origin);
                    double dist=angleScore(focus,origin,look);
                    if(dist<best){best=dist;anchor=focus;}
                }
            }else if(mark.kind()!=Kind.BERTH_NAME){
                var p=anchor.subtract(origin).add(0,.4,0);
                ribbon(stack,mesh,p.add(-.4,0,0),p.add(.4,0,0),.3,mark.color(),255);
                ribbon(stack,mesh,p.add(0,0,-.4),p.add(0,0,.4),.3,mark.color(),255);
            }
            if(mark.label().isEmpty())continue;
            boolean name=mark.kind()==Kind.BERTH_NAME;
            boolean aimed=angleScore(anchor,origin,look)<.0018;
            if(!name && options!=GogglesConfig.Labels.ALL && !(aimed && options==GogglesConfig.Labels.FOCUSED))continue;
            double lift=switch(mark.kind()){case BERTH_NAME->0;case ROUTE->1.9;case JUNCTION,TURNOUT->1.4;default->.8;};
            var tip=anchor;
            if(mark.kind()==Kind.SIGNAL){
                var pos=net.minecraft.core.BlockPos.containing(anchor.x,anchor.y-1,anchor.z);
                if(level.getBlockEntity(pos) instanceof jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity be){
                    var cfg=SignalEditor.preview(be);
                    var head=new org.joml.Vector3f(0,(float)(1-WaysideRenderer.PIVOT_Y+
                            (cfg.hanging()?-cfg.hangingExtension():cfg.poleOffset())/16d),0);
                    new org.joml.Quaternionf().rotateXYZ((float)Math.toRadians(cfg.pitch()),(float)Math.toRadians(-cfg.yaw()),
                            (float)Math.toRadians(cfg.roll())).transform(head);
                    tip=Vec3.atLowerCornerOf(pos).add(.5+cfg.x()/16d,WaysideRenderer.PIVOT_Y+cfg.y()/16d,.5+cfg.z()/16d)
                            .add(head.x,head.y,head.z);
                }
            }
            var label=new Label(tip,tip.add(0,lift,0),mark.label(),mark.color());
            // Identical looking names can belong to separate platforms.
            String key=name || mark.kind()==Kind.SIGNAL || mark.kind()==Kind.JUNCTION?mark.label()+anchor:mark.label();
            var prev=labels.get(key);
            if(prev==null || angleScore(label.at,origin,look)<angleScore(prev.at,origin,look))labels.put(key,label);
        }
        buffers.endBatch(layer);
        drawLabels(event,mc,labels.values(),buffers,layer);
        stack.popPose();
        if(xray)com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
    }
    private static Vector4f project(Matrix4f clip,Vec3 p){
        return clip.transform(new Vector4f((float)p.x,(float)p.y,(float)p.z,1));
    }
    private static void drawLabels(RenderLevelStageEvent event,Minecraft mc,Collection<Label> labels,
                                   MultiBufferSource.BufferSource buffers,RenderType layer){
        if(labels.isEmpty())return;
        var origin=event.getCamera().getPosition();
        var clip=new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        var inverse=new Matrix4f(clip).invert();
        int width=mc.getWindow().getGuiScaledWidth(),height=mc.getWindow().getGuiScaledHeight();
        var right=inverse.transform(new Vector4f(2f/width,0,0,0));
        var down=inverse.transform(new Vector4f(0,-2f/height,0,0));
        var projected=new ArrayList<Projected>();
        var anchors=new ArrayList<GogglesLabelLayout.Anchor>();
        for(var label:labels){
            var source=label.tip.subtract(origin);
            var tip=project(clip,source);
            var at=project(clip,label.at.subtract(origin));
            if(at.w<=0 || tip.w<=0 || Math.abs(tip.z)>tip.w || Math.abs(tip.x)>tip.w || Math.abs(tip.y)>tip.w)continue;
            double tipX=(1+tip.x/tip.w)*.5*width,tipY=(1-tip.y/tip.w)*.5*height;
            double x=(1+at.x/at.w)*.5*width,y=(1-at.y/at.w)*.5*height;
            var lines=mc.font.split(Component.literal(label.text),Math.max(1,width/2-6));
            int textWidth=lines.stream().mapToInt(mc.font::width).max().orElse(0);
            anchors.add(new GogglesLabelLayout.Anchor(projected.size(),x,y,textWidth+4,lines.size()*mc.font.lineHeight+3));
            // Map GUI pixels back onto the plane through this particular facility.
            // This preserves perspective and the world's depth test for both the letters and their leader.
            var plane=new Matrix4f().setColumn(0,new Vector4f(right).mul(tip.w))
                    .setColumn(1,new Vector4f(down).mul(tip.w)).setTranslation((float)source.x,(float)source.y,(float)source.z)
                    .translate((float)-tipX,(float)-tipY,0);
            var pixels=new Matrix4f(event.getPoseStack().last().pose()).mul(plane);
            projected.add(new Projected(pixels,tipX,tipY,lines,label.color));
        }
        var placed=GogglesLabelLayout.arrange(anchors,width,height);
        var mesh=buffers.getBuffer(layer);
        for(var placement:placed){
            if(!placement.leader())continue;
            var p=projected.get(placement.id());
            var b=placement.box();
            boolean left=b.left()+b.width()/2<p.tipX;
            double elbow=left?b.right():b.left(),end=left?b.left():b.right(),y=b.bottom();
            double dx=elbow-p.tipX,dy=y-p.tipY,len=Math.hypot(dx,dy);
            if(len<1)continue;
            double ux=dx/len,uy=dy/len;
            for(int pass=0;pass<2;pass++){
                int color=pass==0?0xc0192029:0xff000000|p.color;
                double stroke=pass==0?2.2:1;
                stroke(p,mesh,p.tipX,p.tipY,elbow,y,stroke,color);
                stroke(p,mesh,elbow,y,end,y,stroke,color);
                for(int side:new int[]{-1,1})
                    stroke(p,mesh,p.tipX,p.tipY,p.tipX+5*ux+side*2.4*uy,p.tipY+5*uy-side*2.4*ux,stroke,color);
            }
        }
        buffers.endBatch(layer);
        for(var placement:placed){
            var p=projected.get(placement.id());
            var b=placement.box();
            float y=(float)b.top()+1;
            for(var line:p.lines){
                mc.font.drawInBatch(line,(float)b.left()+2,y,0xff000000|p.color,true,p.pixels,buffers,
                        xray?Font.DisplayMode.SEE_THROUGH:Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
                y+=mc.font.lineHeight;
            }
        }
        if(!placed.isEmpty())buffers.endBatch();
    }
    private static void stroke(Projected p,VertexConsumer mesh,double x,double y,double toX,double toY,double width,int color){
        double dx=toX-x,dy=toY-y,len=Math.hypot(dx,dy);
        if(len<.01)return;
        float nx=(float)(-.5*width*dy/len),ny=(float)(.5*width*dx/len);
        mesh.addVertex(p.pixels,(float)x+nx,(float)y+ny,0).setColor(color);
        mesh.addVertex(p.pixels,(float)toX+nx,(float)toY+ny,0).setColor(color);
        mesh.addVertex(p.pixels,(float)toX-nx,(float)toY-ny,0).setColor(color);
        mesh.addVertex(p.pixels,(float)x-nx,(float)y-ny,0).setColor(color);
    }
    private static double angleScore(Vec3 p,Vec3 eye,Vec3 look){
        var d=p.subtract(eye);
        double forward=d.dot(look);
        return forward<=0?Double.POSITIVE_INFINITY:Math.max(0,d.lengthSqr()-forward*forward)/Math.max(1,forward*forward);
    }
    private static Vec3 nearestAim(Vec3 a,Vec3 b,Vec3 eye,Vec3 look){
        var d=b.subtract(a);var p=a.subtract(eye);
        var across=d.subtract(look.scale(d.dot(look)));
        double t=across.lengthSqr()<1e-8?.5:Math.clamp(-p.dot(across)/across.lengthSqr(),0,1);
        return a.lerp(b,t);
    }
    private static void arrow(PoseStack s,VertexConsumer out,Vec3 tip,Vec3 dir,double width,int color,double length){
        var base=tip.subtract(dir.scale(length));var wing=new Vec3(-dir.z,0,dir.x).scale(length*.6);
        ribbon(s,out,base.add(wing),tip,width,color,255);
        ribbon(s,out,base.subtract(wing),tip,width,color,255);
    }
    private static void ribbon(PoseStack s,VertexConsumer out,Vec3 a,Vec3 b,double width,int color,int alpha){
        var d=b.subtract(a);var side=new Vec3(-d.z,0,d.x).normalize().scale(width);
        var matrix=s.last().pose();
        for(var p:List.of(a.add(side),b.add(side),b.subtract(side),a.subtract(side)))
            out.addVertex(matrix,(float)p.x,(float)p.y,(float)p.z).setColor((alpha<<24)|color);
    }
}
