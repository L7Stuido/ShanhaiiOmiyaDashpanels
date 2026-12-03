package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.cab.CabTelemetry;
import com.shanhaii.omiyadashpanels.cab.client.CabHudRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.List;

/** Opt-in actual client rendering of compact navigation cards at two GUI scales. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class NavigationHudPreview {
    private static int stage,ticks;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if(!Boolean.getBoolean("navigationHudPreview"))return;
        var mc=Minecraft.getInstance();
        if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
            mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();
            mc.options.guiScale().set(2);mc.resizeDisplay();mc.setScreen(new Preview());stage=1;return;
        }
        if(stage==0||mc.getOverlay()!=null||++ticks<35)return;ticks=0;
        if(stage==1){
            Screenshot.grab(mc.gameDirectory,"navigation-hud-174.png",mc.getMainRenderTarget(),m->System.out.println("NAVIGATION_PREVIEW "+m.getString()));
            mc.options.guiScale().set(4);mc.resizeDisplay();stage=2;
        }else if(stage==2){
            Screenshot.grab(mc.gameDirectory,"navigation-hud-174-scale4.png",mc.getMainRenderTarget(),m->System.out.println("NAVIGATION_PREVIEW "+m.getString()));
            mc.options.guiScale().set(2);mc.resizeDisplay();
            var screen=CabEditorPreview.create(rows().subList(3,6));mc.setScreen(screen);
            verifyEditorBounds(screen);stage=3;
        }else{
            Screenshot.grab(mc.gameDirectory,"navigation-editor-174.png",mc.getMainRenderTarget(),m->System.out.println("NAVIGATION_PREVIEW "+m.getString()));
            System.out.println("NAVIGATION_PREVIEW_COMPLETE");mc.stop();stage=4;
        }
    }
    private static void verifyEditorBounds(CabEditorPreview screen){
        try {
            var cls=com.shanhaii.omiyadashpanels.cab.client.CabHudEditor.class;
            var hit=cls.getDeclaredMethod("hit",double.class,double.class);hit.setAccessible(true);
            var layoutField=cls.getDeclaredField("layout");layoutField.setAccessible(true);
            var layout=(java.util.Map<String,com.shanhaii.omiyadashpanels.cab.CabBindings.Widget>)layoutField.get(screen);
            var w=layout.get("system/parking");var window=Minecraft.getInstance().getWindow();
            double x=w.x()*(window.getGuiScaledWidth()-104*w.scale()),y=w.y()*(window.getGuiScaledHeight()-64*w.scale());
            if(!"system/parking".equals(hit.invoke(screen,x+20*w.scale(),y+30*w.scale()))
                    ||hit.invoke(screen,x+20*w.scale(),y+80*w.scale())!=null)throw new IllegalStateException("compact navigation hitbox mismatch");
            screen.mouseClicked(12,90,0);
            System.out.println("NAVIGATION_EDITOR_BOUNDS_PASSED");
        } catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
    private static CabTelemetry.Row row(String id,String title,String state,boolean ready,Double distance){
        return new CabTelemetry.Row("system/"+id,title,Component.literal(state),distance==null?List.of():List.of(new CabTelemetry.Reading("",distance,"m",-30,100000)),
                new CabTelemetry.Appearance(ResourceLocation.parse("reverser_addon:navigation_"+id),false,0,0,0,true,ready,false,0));
    }
    private static List<CabTelemetry.Row> rows(){return List.of(
            row("parking","停车对标","前方 200 m 无停车标",false,null),
            row("next_station","下一站","无已确定的同车次进路",false,null),
            row("signal","信号","不可用",true,null),
            row("parking","停车对标","P2 · 机车停车",true,-2.5),
            row("next_station","下一站","旺宫中央车站\n计划 12:34:56\n预计 12:35:10",true,1234.5),
            row("signal","信号","信号代码 15",true,null));}
    private static final class Preview extends Screen {
        Preview(){super(Component.literal("导航 HUD · 紧凑长方形"));}
        @Override public void renderBackground(GuiGraphics g,int x,int y,float p){}
        @Override public void render(GuiGraphics g,int x,int y,float p){
            g.fill(0,0,width,height,0xff333c36);
            g.drawString(font,title,12,10,0xffeeeadd,false);
            var rows=rows();
            int left=Math.max(12,(width-332)/2);
            for(int i=0;i<rows.size();i++){
                g.pose().pushPose();g.pose().translate(left+i%3*114,42+i/3*90,0);
                CabHudRenderer.draw(g,rows.get(i),true,i==4);g.pose().popPose();
            }
        }
    }
}
