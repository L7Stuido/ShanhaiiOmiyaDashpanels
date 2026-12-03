package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.menu.BpConnectorMenu;
import cn.wanggong.railbrakes.menu.BpConnectorPositionPacket;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;
import java.util.IdentityHashMap;
import java.util.Map;

/** Live, server-authorised position editor. World handles share the Dashpanels gizmo. */
public final class BpConnectorScreen extends AbstractContainerScreen<BpConnectorMenu> implements ModuleTransformGizmo.TranslationEditor {
    private static final int WIDTH=208, HEIGHT=274;
    private final int[] draft=new int[3], sent=new int[3];
    private final boolean[] dirty=new boolean[3], awaiting=new boolean[3];
    private boolean editRack, enabled;
    private boolean freeView, looking;
    private final Map<KeyMapping,IKeyConflictContext> movementContexts=new IdentityHashMap<>();
    private Button rackButton, targetButton;
    private Button couplerLinkButton, deleteCouplerPairButton;
    private boolean couplerEnabled, couplerPaired, couplerTogglePending, couplerPairPending;
    private int couplerToggleTick, couplerPairTick;
    private int ticks;
    private Component rackLabel() { return Component.translatable(enabled ? "gui.railbrakes.rack.on" : "gui.railbrakes.rack.off"); }
    private Component couplerLinkLabel() {
        if (!couplerPaired) return Component.translatable("gui.railbrakes.coupler_link.unpaired");
        return Component.translatable(couplerEnabled ? "gui.railbrakes.coupler_link.on" : "gui.railbrakes.coupler_link.off");
    }
    private void refreshCouplerButtons() {
        if (couplerLinkButton != null) {
            couplerLinkButton.setMessage(couplerLinkLabel());
            couplerLinkButton.active = couplerPaired;
        }
        if (deleteCouplerPairButton != null) deleteCouplerPairButton.active = couplerPaired;
    }
    private void chooseTarget() {
        flush();
        editRack=!editRack;
        for(int i=0;i<3;i++) {
            draft[i]=sent[i]=editRack?menu.rack(i+1):menu.offset(i);
            awaiting[i]=false;
        }
        targetButton.setMessage(Component.translatable(editRack?"gui.railbrakes.rack.edit":"gui.railbrakes.rack.port"));
    }
    @Override public Vec3 pivot() {
        var c=target();
        return editRack && c!=null ? c.rackBase().subtract(Vec3.atLowerCornerOf(c.getBlockPos())) : new Vec3(.5,.5,.5);
    }
    private boolean initialized;
    private int length=cn.wanggong.railbrakes.BpHose.DEFAULT_LENGTH,lengthSentTick;
    private boolean lengthDirty,lengthPending;
    private LengthSlider lengthSlider;
    private ChainSlider chainSlider;
    private int sentChain = -1, chainSentTick;

    private final class ChainSlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        private final int min = BpConnectorBlockEntity.MIN_CHAIN, max = BpConnectorBlockEntity.MAX_CHAIN;
        int units;
        ChainSlider(int units) {
            super(leftPos+8, topPos+145, 192, 20, Component.empty(), 0);
            refresh(units);
        }
        void refresh(int actual) {
            units = actual;
            value = (actual - min) / (double)(max - min);
            updateMessage();
        }
        @Override protected void updateMessage() {
            setMessage(Component.translatable("gui.railbrakes.rack.chain_length",
                    String.format(java.util.Locale.ROOT, "%.2f", units / 64.)));
        }
        @Override protected void applyValue() {
            int changed = (int)Math.round(min + value*(max-min));
            if (units == changed) return;
            units = changed;
            sentChain = changed;
            chainSentTick = ticks;
            PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,8,changed));
            updateMessage();
        }
    }
    private final class LengthSlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        LengthSlider(){super(leftPos+8,topPos+122,192,20,Component.empty(),(length-16)/176.);updateMessage();}
        void refresh(){value=(length-16)/176.;updateMessage();}
        @Override protected void updateMessage(){setMessage(Component.translatable("gui.railbrakes.bp_connector.hose_length",String.format(java.util.Locale.ROOT,"%.2f",length/64.)));}
        @Override protected void applyValue(){length=(int)Math.round(16+value*176);lengthDirty=true;updateMessage();}
    }
    public BpConnectorScreen(BpConnectorMenu menu,Inventory inventory,Component title){super(menu,inventory,title);imageWidth=WIDTH;imageHeight=HEIGHT;}
    @Override protected void init(){
        super.init();leftPos=10;topPos=Math.max(8,(height-HEIGHT)/2);
        if(!initialized){
            var be=target();for(int i=0;i<3;i++)draft[i]=sent[i]=be==null?menu.offset(i):i==0?be.offsetX():i==1?be.offsetY():be.offsetZ();
            enabled=be==null?menu.rack(0)!=0:be.rackEnabled();
            length=be==null?menu.hoseLength():be.hoseLengthUnits();initialized=true;
            couplerEnabled=menu.simurailCouplingEnabled();
            couplerPaired=menu.hasSimurailCoupler();
        }
        for(int axis=0;axis<3;axis++){
            int a=axis,y=topPos+28+axis*20;
            addRenderableWidget(Button.builder(Component.literal("-"),b->setTranslation(a,(draft[a]-1)/64.0)).bounds(leftPos+158,y,20,18).build());
            addRenderableWidget(Button.builder(Component.literal("+"),b->setTranslation(a,(draft[a]+1)/64.0)).bounds(leftPos+182,y,20,18).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.railbrakes.bp_connector.reset"),b->{for(int i=0;i<3;i++)setTranslation(i,0);flush();}).bounds(leftPos+8,topPos+169,88,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->onClose()).bounds(leftPos+112,topPos+169,88,20).build());
        rackButton=addRenderableWidget(Button.builder(rackLabel(), b->{
            enabled=!enabled;
            PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,4,enabled?1:0));
            b.setMessage(rackLabel());
        }).bounds(leftPos+8,topPos+195,93,20).build());
        targetButton=addRenderableWidget(Button.builder(Component.translatable(editRack?"gui.railbrakes.rack.edit":"gui.railbrakes.rack.port"),b->chooseTarget())
                .bounds(leftPos+104,topPos+195,96,20).build());
        lengthSlider=addRenderableWidget(new LengthSlider());
        chainSlider=addRenderableWidget(new ChainSlider(target()==null ? menu.chainUnits() : target().chainUnits()));
        addRenderableWidget(Button.builder(viewLabel(),b->{
            setFreeView(!freeView);
            b.setMessage(viewLabel());
        }).tooltip(Tooltip.create(Component.translatable("gui.railbrakes.bp_connector.view_hint")))
                .bounds(leftPos+104,topPos+221,96,20).build());
        couplerLinkButton=addRenderableWidget(Button.builder(couplerLinkLabel(),b->{
            if (!couplerPaired) return;
            couplerEnabled=!couplerEnabled;
            couplerTogglePending=true;
            couplerToggleTick=ticks;
            PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,10,couplerEnabled?1:0));
            refreshCouplerButtons();
        }).tooltip(Tooltip.create(Component.translatable("gui.railbrakes.coupler_link.hint")))
                .bounds(leftPos+8,topPos+221,92,20).build());
        deleteCouplerPairButton=addRenderableWidget(Button.builder(
                Component.translatable("gui.railbrakes.coupler_link.delete"),b->{
                    if (!couplerPaired) return;
                    couplerPaired=false;
                    couplerEnabled=false;
                    couplerPairPending=true;
                    couplerPairTick=ticks;
                    PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,11,0));
                    refreshCouplerButtons();
                }).bounds(leftPos+8,topPos+247,192,20).build());
        refreshCouplerButtons();
        ModuleTransformGizmo.select(this,this);
    }
    private Component viewLabel() {
        return Component.translatable(freeView?"gui.railbrakes.bp_connector.view_on":"gui.railbrakes.bp_connector.view_off");
    }
    private java.util.List<KeyMapping> movementKeys() {
        var keys=minecraft.options;
        return java.util.List.of(keys.keyUp,keys.keyDown,keys.keyLeft,keys.keyRight,keys.keyJump,keys.keyShift);
    }
    private void setFreeView(boolean enabled) {
        if(freeView==enabled)return;
        freeView=enabled;looking=false;
        if(enabled) {
            for(var key:movementKeys()) {
                movementContexts.put(key,key.getKeyConflictContext());
                key.setKeyConflictContext(KeyConflictContext.UNIVERSAL);
            }
        } else restoreMovementContexts();
        PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,9,enabled?1:0));
    }
    private void restoreMovementContexts() {
        if(minecraft!=null&&minecraft.options!=null)for(var key:movementKeys()) {
            KeyMapping.set(key.getKey(),false);
            var context=movementContexts.remove(key);
            if(context!=null)key.setKeyConflictContext(context);
        }
    }
    @Override public boolean keyPressed(int keyCode,int scanCode,int modifiers) {
        if(keyCode==GLFW.GLFW_KEY_F6){setFreeView(!freeView);return true;}
        if(freeView&&keyCode!=GLFW.GLFW_KEY_ESCAPE)return false;
        return super.keyPressed(keyCode,scanCode,modifiers);
    }
    @Override public boolean keyReleased(int keyCode,int scanCode,int modifiers) {
        if(freeView&&keyCode!=GLFW.GLFW_KEY_ESCAPE)return false;
        return super.keyReleased(keyCode,scanCode,modifiers);
    }
    public static boolean freeViewActive() {
        return Minecraft.getInstance().screen instanceof BpConnectorScreen screen&&screen.freeView;
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(freeView&&button==1&&!sorr$gizmoOverGui(x,y)){looking=true;return true;}
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if(freeView&&looking&&button==1&&minecraft!=null&&minecraft.player!=null) {
            double scale=minecraft.getWindow().getScreenWidth()/(double)minecraft.getWindow().getGuiScaledWidth();
            double sensitivity=minecraft.options.sensitivity().get()*.6+.2;
            double turn=sensitivity*sensitivity*sensitivity*8*scale;
            minecraft.player.turn(dx*turn,dy*turn*(minecraft.options.invertYMouse().get()? -1:1));
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if(button==1&&looking){looking=false;return true;}
        return super.mouseReleased(x,y,button);
    }
    @Override public BpConnectorBlockEntity target(){
        if(minecraft==null||minecraft.level==null)return null;
        var be=SableDashpanelsAccess.findBlockEntity(minecraft.level,menu.blockPos());
        return be instanceof BpConnectorBlockEntity c?c:null;
    }
    @Override public Vec3 translation(){return new Vec3(draft[0]/64.,draft[1]/64.,draft[2]/64.);}
    @Override public void setTranslation(int axis,double value){
        if(!Double.isFinite(value))return;
        int next=(int)Math.round(Math.clamp(value,-3,3)*64);
        if(draft[axis]!=next){draft[axis]=next;dirty[axis]=true;}
    }
    public static Vec3 preview(BpConnectorBlockEntity connector){
        return Minecraft.getInstance().screen instanceof BpConnectorScreen screen && screen.initialized && !screen.editRack && screen.target()==connector ? screen.translation():null;
    }
    private void flush(){
        if(minecraft==null||minecraft.player==null||minecraft.player.containerMenu!=menu)return;
        if(lengthDirty){PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,3,length));lengthDirty=false;lengthPending=true;lengthSentTick=ticks;}
        for(int i=0;i<3;i++)if(dirty[i]){
            PacketDistributor.sendToServer(new BpConnectorPositionPacket(menu.containerId,editRack?5+i:i,draft[i]));
            sent[i]=draft[i];dirty[i]=false;awaiting[i]=true;
        }
    }
    @Override protected void containerTick(){
        super.containerTick();
        for(int i=0;i<3;i++){
            int actual=editRack?menu.rack(i+1):menu.offset(i);
            if(awaiting[i]&&actual==sent[i])awaiting[i]=false;
            if(!dirty[i]&&!awaiting[i])draft[i]=actual;
        }
        if(lengthPending&&(menu.hoseLength()==length||ticks-lengthSentTick>10))lengthPending=false;
        if(!lengthDirty&&!lengthPending&&length!=menu.hoseLength()){
            length=menu.hoseLength();if(lengthSlider!=null)lengthSlider.refresh();
        }
        int chain = menu.chainUnits();
        if (chain == sentChain || ticks-chainSentTick>10) sentChain = -1;
        if (sentChain == -1 && chainSlider.units != chain) chainSlider.refresh(chain);
        if (couplerTogglePending && (menu.simurailCouplingEnabled()==couplerEnabled || ticks-couplerToggleTick>10))
            couplerTogglePending=false;
        if (couplerPairPending && (menu.hasSimurailCoupler()==couplerPaired || ticks-couplerPairTick>10))
            couplerPairPending=false;
        if (!couplerTogglePending) couplerEnabled=menu.simurailCouplingEnabled();
        if (!couplerPairPending) couplerPaired=menu.hasSimurailCoupler();
        refreshCouplerButtons();
        if(++ticks%2==0)flush();
    }
    @Override public void onClose(){flush();super.onClose();}
    @Override public void removed(){freeView=false;looking=false;restoreMovementContexts();ModuleTransformGizmo.clear();super.removed();}
    @Override public boolean sorr$gizmoOverGui(double x,double y){return x>=leftPos&&x<leftPos+WIDTH&&y>=topPos&&y<topPos+HEIGHT;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){ }
    @Override protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.fill(leftPos,topPos,leftPos+WIDTH,topPos+HEIGHT,0xee202328);
        g.fill(leftPos+6,topPos+20,leftPos+WIDTH-6,topPos+88,0xff30343b);
    }
    @Override protected void renderLabels(GuiGraphics g,int x,int y){
        g.drawString(font,title,8,7,0xffffff,false);
        for(int axis=0;axis<3;axis++)g.drawString(font,String.format(java.util.Locale.ROOT,"%s: %+.4f m","XYZ".substring(axis,axis+1),draft[axis]/64.),12,33+axis*20,0xffe6e6e6,false);
        g.drawString(font,Component.translatable("gui.railbrakes.bp_connector.drag"),8,94,0xffe6e6e6,false);
        g.drawString(font,Component.translatable("gui.railbrakes.bp_connector.range"),8,107,0xffe6e6e6,false);
    }
    @Override public void render(GuiGraphics g,int x,int y,float partial){ModuleTransformGizmo.render(g,x,y);renderBg(g,partial,x,y);super.render(g,x,y,partial);renderTooltip(g,x,y);}
    @Override public boolean isPauseScreen(){return false;}
}
