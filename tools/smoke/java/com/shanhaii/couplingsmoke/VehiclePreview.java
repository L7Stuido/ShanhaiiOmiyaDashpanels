package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.client.TrainVehicleScreen;
import com.shanhaii.dashpanels.reverser.traction.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.UUID;

/** Renders the actual screen with labelled fixture telemetry, without connecting to a live world. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class VehiclePreview {
    private static int stage,ticks;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        if(!Boolean.getBoolean("vehiclePreview"))return;var mc=Minecraft.getInstance();
        if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
            mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();
            mc.options.guiScale().set(2);mc.resizeDisplay();mc.setScreen(new Preview());stage=1;return;}
        if(!(mc.screen instanceof Preview p)||mc.getOverlay()!=null||++ticks<50)return;ticks=0;
        String[] names={"","traction-vehicle-tab.png","traction-handles.png","traction-business.png","traction-mappings.png","traction-vehicle-compact.png","traction-compact-handles.png","traction-compact-mappings.png","traction-half-mode.png","traction-none-mode.png"};
        String name=names[stage];
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->System.out.println("VEHICLE_PREVIEW "+m.getString()));
        if(stage==1||stage==2)p.delegate.mouseScrolled(100,100,0,-5);
        else if(stage==3||stage==6)p.delegate.mouseScrolled(100,100,0,-100);
        else if(stage==4){p.delegate.mouseScrolled(100,100,0,100);mc.options.guiScale().set(4);mc.resizeDisplay();}
        else if(stage==5)p.delegate.mouseScrolled(100,100,0,-6);
        else if(stage==7){p.delegate.mouseScrolled(100,100,0,100);mc.options.guiScale().set(2);mc.resizeDisplay();p.mode(TractionSettings.Mode.HALF);}
        else if(stage==8)p.mode(TractionSettings.Mode.NONE);
        else {mc.stop();return;}stage++;
    }
    private static final class Preview extends Screen {
        final UUID token=UUID.randomUUID();final TrainVehicleScreen delegate=new TrainVehicleScreen(token,null);
        Preview(){super(Component.literal("车辆参数页 · 测试数据"));}
        void mode(TractionSettings.Mode mode){try{
            var field=TrainVehicleScreen.class.getDeclaredField("mode");field.setAccessible(true);field.set(delegate,mode);
            var update=TrainVehicleScreen.class.getDeclaredMethod("update");update.setAccessible(true);update.invoke(delegate);
        }catch(ReflectiveOperationException ex){throw new RuntimeException(ex);}}
        @Override protected void init(){delegate.init(minecraft,width,height);
            try{var receive=TrainVehicleScreen.class.getDeclaredMethod("accept",TractionPackets.Data.class);receive.setAccessible(true);
                receive.invoke(delegate,new TractionPackets.Data(token,1,true,true,new TractionSettings(true,6400,300,180,160,2.5,.24,2),
                    new com.shanhaii.dashpanels.reverser.content.TrainControlModule.VehicleParameters("T970","试验列车","司机","blue","牵引手柄","自阀","换向器","ATS",0,.5,"列车总控"),
                    new PhysicalTraction.Status(120,0,0,0,0,500,0,0,2,2,"运行就绪 · 雨雪黏着 80% · Plus 叠加","north"),"测试数据 · 音效为原创风格合成",
                    java.util.List.of(new PhysicalTraction.Handle("牵引","牵引手柄","2, 0, 0",true,3,96),new PhysicalTraction.Handle("牵引","电车主制御器","3, 0, 0",false,0,0),new PhysicalTraction.Handle("自阀","自阀","4, 0, 0",true,0,0),new PhysicalTraction.Handle("单阀","单阀","4, 0, 0",false,0,0),new PhysicalTraction.Handle("换向","换向器","5, 0, 0",true,1,0)),
                    "气压就绪 · 机车主机 1 台",java.util.List.of("l_auto_mv · 挡位主机 · [4, 0, 0] · MR 850.0 BP 500.0 BC 0.0 kPa","c_air_ci · 车厢 · [6, 0, 0] · BP 500.0 BC 0.0 kPa")));
            }catch(ReflectiveOperationException ex){throw new RuntimeException(ex);}}
        @Override public void renderBackground(GuiGraphics g,int x,int y,float p){}
        @Override public void render(GuiGraphics g,int x,int y,float p){delegate.render(g,x,y,p);}
    }
}
