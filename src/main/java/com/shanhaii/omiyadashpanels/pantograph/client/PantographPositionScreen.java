package com.shanhaii.omiyadashpanels.pantograph.client;

import com.shanhaii.omiyadashpanels.pantograph.*;

import net.minecraft.world.level.block.entity.BlockEntity;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Live, server-authorised position editor. World handles share the Dashpanels gizmo. */
public final class PantographPositionScreen extends AbstractContainerScreen<PantographPositionMenu> implements ModuleTransformGizmo.TranslationEditor {
    private static final int WIDTH=208, HEIGHT=148;
    private final int[] draft=new int[3], sent=new int[3];
    private final boolean[] dirty=new boolean[3], awaiting=new boolean[3];
    private int ticks;
    private boolean initialized;
    public PantographPositionScreen(PantographPositionMenu menu,Inventory inventory,Component title){super(menu,inventory,title);imageWidth=WIDTH;imageHeight=HEIGHT;}
    @Override protected void init(){
        super.init();leftPos=10;topPos=Math.max(8,(height-HEIGHT)/2);
        if(!initialized){
            var be=target();for(int i=0;i<3;i++)draft[i]=sent[i]=be==null?menu.offset(i):(int)Math.round((i==0?PantographOffsets.offset(be).x:i==1?PantographOffsets.offset(be).y:PantographOffsets.offset(be).z)*64);
            initialized=true;
        }
        for(int axis=0;axis<3;axis++){
            int a=axis,y=topPos+28+axis*20;
            addRenderableWidget(Button.builder(Component.literal("-"),b->setTranslation(a,(draft[a]-1)/64.0)).bounds(leftPos+158,y,20,18).build());
            addRenderableWidget(Button.builder(Component.literal("+"),b->setTranslation(a,(draft[a]+1)/64.0)).bounds(leftPos+182,y,20,18).build());
        }
        addRenderableWidget(Button.builder(Component.literal("重置"),b->{for(int i=0;i<3;i++)setTranslation(i,0);flush();}).bounds(leftPos+8,topPos+121,88,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->onClose()).bounds(leftPos+112,topPos+121,88,20).build());
        ModuleTransformGizmo.select(this,this);
    }
    @Override public BlockEntity target(){
        if(minecraft==null||minecraft.level==null)return null;
        var be=SableDashpanelsAccess.findBlockEntity(minecraft.level,menu.blockPos());
        return be instanceof PantographOffsetAccess?be:null;
    }
    @Override public Vec3 translation(){return new Vec3(draft[0]/64.,draft[1]/64.,draft[2]/64.);}
    @Override public void setTranslation(int axis,double value){
        if(!Double.isFinite(value))return;
        int next=(int)Math.round(Math.clamp(value,-3,3)*64);
        if(draft[axis]!=next){draft[axis]=next;dirty[axis]=true;}
    }
    public static Vec3 preview(BlockEntity connector){
        return Minecraft.getInstance().screen instanceof PantographPositionScreen screen && screen.initialized && (screen.target()==connector || screen.target()!=null&&PantographOffsets.partner(screen.target())==connector) ? screen.translation():PantographOffsets.offset(connector);
    }
    private void flush(){
        if(minecraft==null||minecraft.player==null||minecraft.player.containerMenu!=menu)return;
        for(int i=0;i<3;i++)if(dirty[i]){
            PacketDistributor.sendToServer(new PantographPositionPacket(menu.containerId,i,draft[i]));
            sent[i]=draft[i];dirty[i]=false;awaiting[i]=true;
        }
    }
    @Override protected void containerTick(){
        super.containerTick();
        for(int i=0;i<3;i++){
            if(awaiting[i]&&menu.offset(i)==sent[i])awaiting[i]=false;
            if(!dirty[i]&&!awaiting[i])draft[i]=menu.offset(i);
        }
        if(++ticks%2==0)flush();
    }
    @Override public void onClose(){flush();super.onClose();}
    @Override public void removed(){ModuleTransformGizmo.clear();super.removed();}
    @Override public boolean sorr$gizmoOverGui(double x,double y){return x>=leftPos&&x<leftPos+WIDTH&&y>=topPos&&y<topPos+HEIGHT;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){ }
    @Override protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.fill(leftPos,topPos,leftPos+WIDTH,topPos+HEIGHT,0xee202328);
        g.fill(leftPos+6,topPos+20,leftPos+WIDTH-6,topPos+88,0xff30343b);
    }
    @Override protected void renderLabels(GuiGraphics g,int x,int y){
        g.drawString(font,title,8,7,0xffffff,false);
        for(int axis=0;axis<3;axis++)g.drawString(font,String.format(java.util.Locale.ROOT,"%s: %+.4f m","XYZ".substring(axis,axis+1),draft[axis]/64.),12,33+axis*20,0xffe6e6e6,false);
        g.drawString(font,Component.literal("拖动彩色轴 · Shift 精细调整"),8,94,0xffe6e6e6,false);
        g.drawString(font,Component.literal("范围 ±3 格 · 双弓整体移动"),8,107,0xffe6e6e6,false);
    }
    @Override public void render(GuiGraphics g,int x,int y,float partial){ModuleTransformGizmo.render(g,x,y);renderBg(g,partial,x,y);super.render(g,x,y,partial);renderTooltip(g,x,y);}
    @Override public Vec3 pivot(){return new Vec3(.5,.375,.5);}
    @Override public boolean isPauseScreen(){return false;}
}
