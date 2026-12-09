package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.TractionSettings;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelBlocks;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.concurrent.CompletableFuture;

/** Exercise the actual monitor, client editor and server session in a disposable world. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class VehiclePreview {
    private static int stage,ticks;
    private static TrainControlModule desk;
    private static CompletableFuture<Boolean> saved;
    private static final long start=System.nanoTime();
    private static final BlockPos POS=new BlockPos(0,80,0);
    private static AbstractWidget widget(String label,Class<?> kind){
        return Minecraft.getInstance().screen.children().stream().filter(kind::isInstance).map(AbstractWidget.class::cast)
                .filter(w->w.visible&&w.getMessage().getString().equals(label)).findFirst().orElseThrow(()->new AssertionError("missing "+label));
    }
    private static void click(String label){
        var b=widget(label,Button.class);
        if(!Minecraft.getInstance().screen.mouseClicked(b.getX()+b.getWidth()/2.,b.getY()+9,0))throw new AssertionError("click "+label);
    }
    private static EditBox field(String label){return (EditBox)widget(label,EditBox.class);}
    private static void snap(String name){
        var mc=Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),m->System.out.println("EDITOR_CAPTURE "+name));
    }
    private static boolean firstMonitorFrame;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("vehiclePreview"))return;
        var mc=Minecraft.getInstance();
        try{
            if(System.nanoTime()-start>240_000_000_000L)throw new AssertionError("timeout "+stage);
            if(mc.getOverlay()!=null||++ticks<12)return;
            switch(stage){
                case 0 -> {
                    if(mc.screen==null)return;
                    mc.options.pauseOnLostFocus=false;mc.options.languageCode="zh_cn";
                    mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();
                    mc.options.guiScale().set(2);mc.options.renderDistance().set(3);mc.resizeDisplay();
                }
                case 1 -> mc.createWorldOpenFlows().createFreshLevel("vehicle-editor-"+System.currentTimeMillis(),
                        new LevelSettings("Vehicle editor",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),
                        new WorldOptions(22,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
                case 2 -> {
                    if(mc.player==null||mc.getSingleplayerServer()==null)return;
                    var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                    saved=server.submit(()->{
                        var l=server.overworld();var player=server.getPlayerList().getPlayer(id);
                        l.setBlockAndUpdate(POS.below(),Blocks.STONE.defaultBlockState());
                        l.setBlockAndUpdate(POS,PanelBlocks.CONTROL_PANEL.get().defaultBlockState());
                        var panel=(AbstractPanelBlockEntity)l.getBlockEntity(POS);panel.init();CouplingPanels.observe(panel);
                        desk=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"本务总控",0);
                        desk.traction(TractionSettings.DEFAULT.withMode(TractionSettings.Mode.FULL));
                        player.teleportTo(.5,81,.5);
                        TrainControlMonitor.open(player,desk);return true;
                    });
                }
                case 3 -> {if(!saved.isDone())return;saved.join();if(!(mc.screen instanceof TrainControlScreen))return;if(!firstMonitorFrame){firstMonitorFrame=true;ticks=0;return;}snap("monitor");click("车辆配置");}
                case 4 -> {if(!(mc.screen instanceof TrainVehicleScreen)||!widget("保存更改",Button.class).active)return;snap("vehicle-physics");
                    click("HXD1B · IGBT");click("189 系 · 直流电机");click("输入映射");}
                case 5 -> {click("ATS 确认");field("量程上限").setValue("25");}
                case 6 -> {snap("vehicle-inputs");click("列车信息");field("车次").setValue("T155");click("动力与制动");field("额定功率").setValue("7100");click("本车元件");}
                case 7 -> {click("车辆配置");mc.options.guiScale().set(4);mc.resizeDisplay();}
                case 8 -> {if(!field("额定功率").getValue().equals("7100"))throw new AssertionError("draft lost across monitor or resize");snap("vehicle-compact");click("输入映射");}
                case 9 -> {
                    var screen=mc.screen;
                    screen.mouseScrolled(screen.width-40,screen.height/2.,0,-100);
                    if(!field("量程上限").getValue().equals("25"))throw new AssertionError("mapping draft lost");
                    field("量程上限").setValue("-1");click("保存更改");
                    if(screen.getFocused()!=field("量程上限"))throw new AssertionError("invalid range not located");
                    screen.mouseScrolled(screen.width-40,screen.height/2.,0,-100);
                    field("量程上限").setValue("25");click("保存更改");
                }
                case 10 -> {
                    saved=mc.getSingleplayerServer().submit(()->desk.traction().powerKW()==7100
                        &&desk.traction().sound()==1&&desk.vehicleParameters().trainNumber().equals("T155")
                        &&desk.vehicleParameters().inputs().stream().anyMatch(m->m.channel().equals("ats_confirm")&&m.maximum()==25));
                }
                case 11 -> {
                    if(!saved.isDone())return;
                    if(!saved.join())throw new AssertionError("server did not persist edits");
                    click("完成");
                    var server=mc.getSingleplayerServer();var player=mc.player.getUUID();
                    server.execute(()->TrainControlMonitor.open(server.getPlayerList().getPlayer(player),desk));
                }
                case 12 -> {if(!(mc.screen instanceof TrainControlScreen))return;click("车辆配置");}
                case 13 -> {
                    if(!widget("保存更改",Button.class).active)return;
                    if(Double.parseDouble(field("额定功率").getValue())!=7100)throw new AssertionError("new session lost saved value");
                    System.out.println("EDITOR_VERIFIED small_large category_navigation monitor_return resize drafts mapping validation save_server reopen");
                    mc.stop();
                }
            }
            stage++;ticks=0;
        }catch(Throwable failure){System.out.println("EDITOR_FAILED stage="+stage);failure.printStackTrace();mc.stop();}
    }
}
