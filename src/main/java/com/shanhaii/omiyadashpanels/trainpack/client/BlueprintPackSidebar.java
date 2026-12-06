package com.shanhaii.omiyadashpanels.trainpack.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import java.nio.file.*;
import java.util.*;

/** An overlay drawer keeps the original LDLib screen, selection and placement controls alive. */
@EventBusSubscriber(modid=ReverserAddon.MOD_ID,value=Dist.CLIENT)
public final class BlueprintPackSidebar {
    private static Screen owner;private static boolean opened;private static int width,height,x,y;
    private static Object nativeRoot;private static float nativeShift=Float.NaN;private static int statusScroll;
    private static final List<Button> buttons=new ArrayList<>();private static Button tab;
    public static boolean supports(Screen s){return s!=null&&s.getClass().getName().equals("com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen")
            &&s.getTitle().getContents() instanceof TranslatableContents t&&t.getKey().equals("item.sable_schematic_api.blueprint_tool");}
    private static void init(Screen screen){
        owner=screen;width=Math.min(232,screen.width-16);height=Math.min(322,screen.height-16);x=8;y=Math.max(8,(screen.height-height)/2);buttons.clear();
        nativeRoot=null;nativeShift=Float.NaN;statusScroll=0;
        try{Object ui=screen.getClass().getMethod("getModularUI").invoke(screen);nativeRoot=ui.getClass().getMethod("getElementById",String.class).invoke(ui,"sable_blueprint_tool_root");}catch(ReflectiveOperationException ignored){ }
        tab=button("车包",x,Math.max(8,(screen.height-240)/2),64,()->opened=!opened);
        buttons.add(button("关闭",x+width-48,y+8,40,()->opened=false));
        buttons.add(button("导出选中蓝图为 ZIP",x+10,y+66,width-20,()->VehiclePackClient.exportSelected(selectedPath())));
        buttons.add(button("打开导出文件夹",x+10,y+90,width-20,()->{
            try{Path folder=VehiclePackClient.game().resolve("Vehicle-Packs");Files.createDirectories(folder);net.minecraft.Util.getPlatform().openFile(folder.toFile());}
            catch(Exception e){VehiclePackClient.status=e.getMessage();}
        }));
        buttons.add(button("选择车包 ZIP…",x+10,y+139,width-20,BlueprintPackSidebar::choose));
        buttons.add(button("导入此车包",x+10,y+163,width-20,()->{if(VehiclePackClient.needsPassword())VehiclePackClient.promptPassword();else VehiclePackClient.startImport();}));
    }
    private static Button button(String title,int bx,int by,int w,Runnable action){return Button.builder(Component.literal(title),b->action.run()).bounds(bx,by,w,20).build();}
    @SubscribeEvent public static void initialized(ScreenEvent.Init.Post event){if(supports(event.getScreen()))init(event.getScreen());}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){VehiclePackClient.tick();}
    @SubscribeEvent public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event){VehiclePackClient.disconnected();}
    @SubscribeEvent public static void beforeDraw(ScreenEvent.Render.Pre event){
        if(!supports(event.getScreen()))return;if(owner!=event.getScreen())init(event.getScreen());
        if(nativeRoot==null)return;
        try{
            float nativeWidth=((Number)nativeRoot.getClass().getMethod("getSizeWidth").invoke(nativeRoot)).floatValue();
            float shift=opened&&nativeWidth>0&&width+nativeWidth+24<=owner.width?Math.max(0,x+width+8-(owner.width-nativeWidth)/2):0;
            if(shift==nativeShift)return;
            java.util.function.Consumer<Object> transform=t->{try{t.getClass().getMethod("translate",float.class,float.class).invoke(t,shift,0f);}catch(ReflectiveOperationException e){throw new IllegalStateException(e);}};
            nativeRoot.getClass().getMethod("transform",java.util.function.Consumer.class).invoke(nativeRoot,transform);nativeShift=shift;
        }catch(ReflectiveOperationException ignored){ }
    }
    @SubscribeEvent public static void draw(ScreenEvent.Render.Post event){
        if(!supports(event.getScreen()))return;if(owner!=event.getScreen())init(event.getScreen());
        GuiGraphics g=event.getGuiGraphics();g.pose().pushPose();g.pose().translate(0,0,900);
        if(!opened)tab.render(g,event.getMouseX(),event.getMouseY(),event.getPartialTick());
        else{
            var font=Minecraft.getInstance().font;g.fill(x,y,x+width,y+height,0xfa202831);g.fill(x,y,x+3,y+height,0xff6bbfb1);
            g.drawString(font,"Omiya 车包",x+10,y+13,0xfff0f3f5,false);
            Path selected=selectedPath();String name=selected==null?"未选中蓝图":selected.getFileName().toString();
            g.drawString(font,"导出",x+10,y+38,0xff9edccc,false);
            g.drawString(font,font.plainSubstrByWidth(name,width-20),x+10,y+51,0xffd4dce5,false);
            g.drawString(font,"导入 · 可直接拖入 ZIP",x+10,y+122,0xff9edccc,false);
            buttons.get(4).setMessage(Component.literal(VehiclePackClient.needsPassword()?"输入车包密码":"导入此车包"));
            for(int i=0;i<buttons.size();i++){Button b=buttons.get(i);b.active=i==0||(!VehiclePackClient.busy&&(i!=4||VehiclePackClient.incoming!=null||VehiclePackClient.needsPassword()));b.render(g,event.getMouseX(),event.getMouseY(),event.getPartialTick());}
            int textY=y+193;g.enableScissor(x+8,textY,x+width-8,y+height-8);textY-=statusScroll;
            for(var line:font.split(Component.literal(VehiclePackClient.status),width-20)){g.drawString(font,line,x+10,textY,0xffd4dce5,false);textY+=11;}
            g.disableScissor();
        }g.pose().popPose();
    }
    @SubscribeEvent public static void click(ScreenEvent.MouseButtonPressed.Pre event){
        if(owner!=event.getScreen()||!supports(owner))return;double mx=event.getMouseX(),my=event.getMouseY();
        if(!opened){if(tab.mouseClicked(mx,my,event.getButton()))event.setCanceled(true);return;}
        if(inside(mx,my)){for(Button b:buttons)if(b.mouseClicked(mx,my,event.getButton()))break;event.setCanceled(true);}
    }
    @SubscribeEvent public static void release(ScreenEvent.MouseButtonReleased.Pre e){if(owner==e.getScreen()&&opened&&inside(e.getMouseX(),e.getMouseY()))e.setCanceled(true);}
    @SubscribeEvent public static void scroll(ScreenEvent.MouseScrolled.Pre e){if(owner==e.getScreen()&&opened&&inside(e.getMouseX(),e.getMouseY())){
        int max=Math.max(0,Minecraft.getInstance().font.split(Component.literal(VehiclePackClient.status),width-20).size()*11-(height-201));
        statusScroll=Math.max(0,Math.min(max,statusScroll-(int)(e.getScrollDeltaY()*22)));e.setCanceled(true);
    }}
    @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre e){if(owner==e.getScreen()&&opened&&e.getKeyCode()==256){opened=false;e.setCanceled(true);}}
    private static boolean inside(double mx,double my){return mx>=x&&mx<x+width&&my>=y&&my<y+height;}
    public static boolean files(Screen screen,List<Path> files){
        if(!supports(screen))return false;if(owner!=screen)init(screen);opened=true;
        if(files.size()!=1||!files.getFirst().toString().toLowerCase(Locale.ROOT).endsWith(".zip")){VehiclePackClient.status="请一次拖入一个车包 ZIP。";return true;}
        VehiclePackClient.inspect(files.getFirst());return true;
    }
    private static void choose(){
        if(VehiclePackClient.busy)return;
        try(MemoryStack stack=MemoryStack.stackPush()){
            var filters=stack.mallocPointer(1);filters.put(stack.UTF8("*.zip")).flip();
            String selected=TinyFileDialogs.tinyfd_openFileDialog("选择 Omiya 车包",VehiclePackClient.game().resolve("Vehicle-Packs").toString(),filters,"Omiya vehicle ZIP",false);
            if(selected!=null)VehiclePackClient.inspect(Path.of(selected));
        }
    }
    public static Path selectedPath(){
        try{Class<?> c=Class.forName("dev.rew1nd.sableschematicapi.tool.client.session.BlueprintToolClientSession");Object entry=c.getMethod("selectedBlueprint").invoke(null);return entry==null?null:(Path)entry.getClass().getMethod("path").invoke(entry);}
        catch(ReflectiveOperationException e){return null;}
    }
    public static void selectImported(Path path)throws Exception {
        Class<?> session=Class.forName("dev.rew1nd.sableschematicapi.tool.client.session.BlueprintToolClientSession");
        Class<?> entry=Class.forName("dev.rew1nd.sableschematicapi.tool.client.storage.BlueprintToolLocalFiles$Entry");
        String name=path.getFileName().toString().replaceFirst("\\.nbt$","");
        session.getMethod("selectBlueprint",entry).invoke(null,entry.getConstructor(String.class,Path.class).newInstance(name,path));
        // The native list refreshes only when this revision changes.
        var revision=session.getDeclaredField("localBlueprintRevision");revision.setAccessible(true);revision.setInt(null,revision.getInt(null)+1);
    }
}
