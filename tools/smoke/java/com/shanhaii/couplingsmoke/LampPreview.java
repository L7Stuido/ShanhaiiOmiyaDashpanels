package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.cab.*;
import com.shanhaii.omiyadashpanels.cab.client.CabHudRenderer;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps;
import moth.boxxed.panels.api.registry.ModulesRegistry;
import moth.boxxed.panels.api.module.io.IOutput;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;

/** Actual HUD meshes and module render methods; all signals below are labelled fixture data. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class LampPreview {
    private static int ticks;
    private static boolean started;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        if(!Boolean.getBoolean("lampPreview"))return;
        var mc=Minecraft.getInstance();
        if(!started&&mc.screen!=null&&mc.getOverlay()==null){
            mc.options.guiScale().set(2);mc.options.pauseOnLostFocus=false;mc.resizeDisplay();
            IncandescentLamps.clear();mc.setScreen(new Preview());started=true;return;
        }
        if(!(mc.screen instanceof Preview p)||mc.getOverlay()!=null)return;
        ticks++;if(ticks==40)p.power(true);if(ticks==90)p.power(false);
        String name=switch(ticks){case 32->"01-off";case 42->"02-warming-100ms";case 46->"03-warming-300ms";case 62->"04-on";
            case 92->"05-cooling-100ms";case 98->"06-cooling-400ms";case 116->"07-off-afterglow";default->null;};
        if(name!=null){
            Screenshot.grab(mc.gameDirectory,"lamps-"+name+".png",mc.getMainRenderTarget(),m->System.out.println("LAMP_PREVIEW "+m.getString()));
            System.out.println("LAMP_ENVELOPE "+name+" brightness="+IncandescentLamps.sample("hud:lamp-preview-0",0,p.on));
        }
        if(ticks>=124)mc.stop();
    }
    private static final class Preview extends Screen {
        final String[] ids={"mr_indicator","bd_indicator","bp_indicator","dc_indicator","eb_indicator","fd_indicator",
                "hb_indicator","ac_indicator","bc_indicator","round_red_light","round_white_light","red_rotor_light",
                "train_control","train_control","train_control","mr_indicator","eb_indicator","bc_indicator"};
        final String[] worldIds={"mr_indicator","bd_indicator","round_red_light","round_white_light","red_rotor_light","train_control"};
        final List<moth.boxxed.panels.api.module.Module> modules=new ArrayList<>();
        boolean on;
        Preview(){super(Component.literal("Incandescent lamp fixture"));
            for(var id:worldIds)modules.add(ModulesRegistry.MODULE_REGISTRY.get(ResourceLocation.parse("reverser_addon:"+id)).create(0,0));
        }
        void power(boolean value){on=value;for(var m:modules){
            if(m instanceof IOutput out)out.setAnalog(on?15:0);
            if(m instanceof TrainControlModule)try{var f=TrainControlModule.class.getDeclaredField("status");f.setAccessible(true);f.setInt(m,on?2:0);}catch(ReflectiveOperationException ex){throw new RuntimeException(ex);}
        }}
        @Override public void renderBackground(GuiGraphics g,int x,int y,float tick){}
        @Override public void render(GuiGraphics g,int x,int y,float tick){
            g.fill(0,0,width,height,0xFF1D262A);
            g.drawString(font,"1.1.76 / BULB CENTRE + AFTERGLOW / ACTUAL HUD & MODULE RENDERERS / FIXTURE SIGNAL "+(on?"15":"0"),12,8,0xFFE4D6BC);
            for(int i=0;i<ids.length;i++){
                int status=i==12?2:i==13?1:i==14?3:0;
                var appearance=new CabTelemetry.Appearance(ResourceLocation.parse("reverser_addon:"+ids[i]),i>=15,0,on?15:0,0,true,true,on,on?status:0);
                var row=new CabTelemetry.Row("lamp-preview-"+i,ids[i].replace("_indicator","").toUpperCase()+(i>=15?" / BLACK":""),Component.literal(on?"POWER ON":"POWER OFF"),List.of(),appearance);
                g.pose().pushPose();g.pose().translate(12+i%6*115,26+i/6*112,0);CabHudRenderer.draw(g,row,false,false);g.pose().popPose();
            }
            g.drawString(font,"WORLD MODULE DRAW CALLS / left: ambient light 4 / right: ambient light 12",12,365,0xFFAABFC1);
            for(int i=0;i<modules.size();i++){
                g.enableScissor(12+i*115,380,122+i*115,474);
                var p=g.pose();g.flush();p.pushPose();p.translate(64+i*115,425,100);
                float scale=i<2?650:i==4||i==5?280:450;
                p.scale(scale,-scale,scale);p.mulPose(com.mojang.math.Axis.XP.rotationDegrees(i==4?65:90));
                p.translate(-(i<2?.5:i<4?1.25:i==4?2:3)/16,0,-(i<2?1:i<4?.75:2)/16);
                modules.get(i).render(null,p,tick,g.bufferSource(),LightTexture.pack(i<3?4:12,0),0);g.flush();p.popPose();
                g.disableScissor();
                g.drawString(font,worldIds[i].replace("_indicator","").toUpperCase(),12+i*115,477,0xFFC7B59B);
            }
        }
    }
}
