package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.CouplingCableRenderer;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Quaternionf;
import java.util.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class CablePreview {
    static boolean started;static int ticks,shot;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("couplingPreview"))return;
        var mc=Minecraft.getInstance();
        if(!started&&mc.screen!=null&&mc.getOverlay()==null){mc.options.guiScale().set(2);mc.resizeDisplay();mc.setScreen(new Preview());started=true;}
        if(started&&mc.screen instanceof Preview p&&mc.getOverlay()==null&&++ticks>60){
            ticks=0;int index=shot++;
            Screenshot.grab(mc.gameDirectory,"coupling-"+index+".png",mc.getMainRenderTarget(),m->System.out.println("CABLE_PREVIEW "+m.getString()));
            if(shot==3)mc.execute(mc::stop);else p.angle+=25;
        }
    }
    static final class Preview extends Screen {
        double angle=0;
        final List<CableContacts.Path> paths=new ArrayList<>();
        final List<CableContacts.Obstacle> boxes=new ArrayList<>();
        final Vector3d[] sockets={new Vector3d(-.8,.65,0),new Vector3d(.6,.65,0),new Vector3d(-.8,-.25,0),new Vector3d(.6,-.25,0),new Vector3d(-.1,.1,0)};
        final int[] colors={4,1,13,8,8};
        Preview(){super(Component.literal("Cable visual check"));
            for(int i=0;i<sockets.length;i++){
                var p=sockets[i];boxes.add(new CableContacts.Obstacle(new UUID(0,i+1),new Matrix4d().translation(p).scale(3/16.,3/16.,4/16.)));
            }
            for(int c=0;c<2;c++){
                int from=c,to=c==0?3:2;
                Vector3d a=new Vector3d(sockets[from]).add(1.5/16,.5/16,3.125/16),b=new Vector3d(sockets[to]).add(1.5/16,.5/16,3.125/16);
                var path=new CableContacts.Path(new UUID(0,from+1),new UUID(0,to+1));
                CouplingCableRenderer.curve(path,a,b,new Vector3d(0,-1,0),new Vector3d(0,-1,0),new CableMotion());paths.add(path);
            }
            for(int i=0;i<80;i++)CableContacts.solve(paths,boxes);
        }
        @Override public void render(GuiGraphics g,int mx,int my,float partial){
            g.fill(0,0,width,height,0xff30373e);
            g.drawString(font,"1.1.92  /  FLEXIBLE CABLE + LOCAL CONTACTS",20,15,0xffeeeeee);
            g.drawString(font,"YELLOW #fff4ce   ORANGE #fab34c   GREEN #497d17   LIGHT GRAY #c2c2c2",20,30,0xffeeeeee);
            g.flush();var pose=g.pose();pose.pushPose();pose.translate(width*.5,height*.45,150);pose.scale(210,-210,210);
            pose.mulPose(new Quaternionf().rotationY((float)Math.toRadians(angle)));
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
            var buffers=Minecraft.getInstance().renderBuffers().bufferSource();
            for(int i=0;i<sockets.length;i++){
                pose.pushPose();var p=sockets[i];pose.translate(p.x,p.y,p.z);
                ReverserPreloadedModels.COUPLING_SOCKET_BASE.render(pose,RenderType.solid(),0xf000f0);
                ReverserPreloadedModels.COUPLING_SOCKET_PLUGS[colors[i]].render(pose,RenderType.solid(),0xf000f0);
                pose.translate(1.5/16,2.9875/16,.25/16);pose.mulPose(new Quaternionf().rotationX((float)Math.toRadians(-105)));pose.translate(-1.5/16,-2.9875/16,-.25/16);
                ReverserPreloadedModels.COUPLING_SOCKET_LIDS[colors[i]].render(pose,RenderType.solid(),0xf000f0);pose.popPose();
            }
            var consumer=buffers.getBuffer(RenderType.entityCutout(CouplingCableRenderer.CABLE));
            for(var path:paths)CouplingCableRenderer.draw(path,1,pose,consumer,0xf000f0,Vec3.ZERO);
            buffers.endBatch();pose.popPose();
            g.drawString(font,"VIEW "+(int)angle+" deg / pinned exits, no rigid lead segments / actual baked models",20,height-25,0xffeeeeee);
        }
    }
}
