package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.trainpack.*;
import com.shanhaii.omiyadashpanels.trainpack.client.*;
import net.minecraft.client.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.nio.file.*;
import java.util.*;
import dev.rew1nd.sableschematicapi.blueprint.*;
import net.minecraft.world.phys.Vec3;

/** Opt-in isolated real-resource import, packet, database and native UI fixture. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class VehiclePackPreview {
    static int stage,ticks;static long started=System.nanoTime();static Path zip;
    static String suppliedPassword;static Path firstImport;
    static VehiclePack.Contents source;static boolean capturing;static java.util.concurrent.CompletableFuture<Boolean> verified;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("vehiclePackPreview"))return;var mc=Minecraft.getInstance();
        try{
            if(System.nanoTime()-started>420_000_000_000L)throw new AssertionError("timeout stage="+stage+" status="+VehiclePackClient.status);
            if(capturing)return;
            if(stage==0&&mc.screen!=null&&mc.getOverlay()==null){
                stage=-1;mc.options.languageCode="zh_cn";mc.getLanguageManager().setSelected("zh_cn");mc.reloadResourcePacks();mc.options.pauseOnLostFocus=false;mc.options.guiScale().set(2);mc.options.renderDistance().set(4);mc.resizeDisplay();
                mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
            }else if(stage==-1&&mc.getOverlay()==null){
                Path game=Path.of("C:/Minecraft/.minecraft/versions/1.21.1SS43");
                source=VehiclePack.collect(game.resolve("Sable-Schematics/sorr-hxd1b-1113-done.nbt"),game,game.resolve("saves/新的世界 (2)"));
                zip=mc.gameDirectory.toPath().resolve("fixture-train.zip");Files.write(zip,VehiclePack.encode(source));
                stage=1;mc.createWorldOpenFlows().createFreshLevel("trainpack-"+System.currentTimeMillis(),new LevelSettings("Vehicle pack fixture",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(123,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
            }else if(stage==1&&mc.level!=null&&mc.player!=null&&mc.getSingleplayerServer()!=null){
                if(++ticks<60)return;
                Class.forName("dev.rew1nd.sableschematicapi.tool.client.BlueprintToolClientEvents").getMethod("openUi").invoke(null);
                check(BlueprintPackSidebar.supports(mc.screen),"native Sable screen recognized");
                mc.screen.onFilesDrop(List.of(zip));stage=2;ticks=0;
            }else if(stage==2&&!VehiclePackClient.busy&&++ticks>20){
                check(VehiclePackClient.incoming!=null,"drag-drop mixin inspected real ZIP: "+VehiclePackClient.status);
                capture("vehicle-pack-inspected.png");click(32,(mc.screen.height-Math.min(322,mc.screen.height-16))/2+173);stage=3;ticks=0;
            }else if(stage==3&&!VehiclePackClient.busy&&++ticks>20){
                check(VehiclePackClient.lastImported!=null,"server upload and client import completed: "+VehiclePackClient.status);
                check(VehiclePackClient.lastImported.equals(BlueprintPackSidebar.selectedPath()),"native library selects imported blueprint");
                Class<?> session=Class.forName("dev.rew1nd.sableschematicapi.tool.client.session.BlueprintToolClientSession");
                Object mode=session.getMethod("currentMode").invoke(null);
                nativeClick(276,(mc.screen.height-240)/2+44);
                check(!mode.equals(session.getMethod("currentMode").invoke(null)),"shifted native tabs receive mouse input");
                nativeClick(276,(mc.screen.height-240)/2+18);
                check(mode.equals(session.getMethod("currentMode").invoke(null)),"native blueprint tab returns after shift");
                var imported=VehiclePack.readBlueprint(Files.readAllBytes(VehiclePackClient.lastImported));var refs=VehiclePack.references(imported);
                check(refs.skins().size()==1,"skin descriptor remapped");
                String id=refs.skins().iterator().next();
                verified=mc.getSingleplayerServer().submit(()->{
                    try {
                    Class<?> type=Class.forName("moe.plushie.armourers_workshop.core.data.DataManager");Object manager=type.getMethod("getInstance").invoke(null);
                    try(var data=(java.io.InputStream)type.getMethod("loadSkinData",String.class).invoke(manager,id.substring(3))){
                        check(Arrays.equals(data.readAllBytes(),source.assets().stream().filter(a->a.kind()==VehiclePack.Kind.SKIN).findFirst().orElseThrow().files().get("skin.armour")),"target AW database returns exact model bytes");
                    }
                    var level=mc.getSingleplayerServer().overworld();var blueprint=SableBlueprint.load(imported);
                    var origin=new Vec3(0,90,0);var placed=SableBlueprintPlacer.place(level,blueprint,origin);
                    check(placed.placedSubLevels()==blueprint.subLevels().size(),"native Sable placer restores all bodies");
                    var copy=SableBlueprintExporter.exportSelected(level,origin,new ArrayList<>(placed.subLevelUuidMap().values())).save();
                    var after=VehiclePack.references(copy);
                    check(after.bogeys().equals(refs.bogeys())&&after.doors().keySet().equals(refs.doors().keySet())&&after.skins().equals(refs.skins()),"placed vehicle retains bogey door and remapped skin references");
                    return true;
                    }catch(Exception e){throw new RuntimeException(e);}
                });
                capture("vehicle-pack-imported.png");stage=4;ticks=0;
            }else if(stage==4&&verified.isDone()&&++ticks>20){
                check(verified.join(),"target AW database returns exact model bytes");
                var server=mc.getSingleplayerServer();
                check(server.publishServer(GameType.CREATIVE,false,0),"opened isolated LAN world for server export");
                click(32,(mc.screen.height-Math.min(322,mc.screen.height-16))/2+76);stage=5;ticks=0;
            }else if(stage==5&&!VehiclePackClient.busy&&++ticks>20){
                check(VehiclePackClient.lastExport!=null,"native export button repacks imported blueprint: "+VehiclePackClient.status);
                zip=VehiclePackClient.lastExport;
                var id=LockedVehiclePack.id(Files.readAllBytes(zip));
                check(id!=null,"ordinary server export encrypted");
                var server=mc.getSingleplayerServer();
                check(!server.getCommands().getDispatcher().getRoot().getChild("awop").canUse(server.getPlayerList().getPlayers().getFirst().createCommandSourceStack()),"OP player cannot grant export exemption");
                check(server.getCommands().getDispatcher().getRoot().getChild("awpack").canUse(server.createCommandSourceStack()),"server console can administer passwords");
                mc.screen.onFilesDrop(List.of(zip));stage=6;ticks=0;
            }else if(stage==6&&!VehiclePackClient.busy&&++ticks>10){
                check(VehiclePackClient.needsPassword()&&VehiclePackClient.incoming==null,"locked ZIP prompts before import");
                enterPassword("wrong-test-password");stage=7;ticks=0;
            }else if(stage==7&&!VehiclePackClient.busy&&++ticks>10){
                check(VehiclePackClient.needsPassword()&&VehiclePackClient.incoming==null,"wrong password rejected");
                VehiclePackClient.promptPassword();
                var id=LockedVehiclePack.id(Files.readAllBytes(zip));var props=new Properties();
                try(var reader=Files.newBufferedReader(mc.gameDirectory.toPath().resolve("config/omiya-vehicle-packs/passwords/"+id+".properties"))){props.load(reader);}
                suppliedPassword=props.getProperty("password");enterPassword(suppliedPassword);stage=8;ticks=0;
            }else if(stage==8&&!VehiclePackClient.busy&&++ticks>10){
                check(!VehiclePackClient.needsPassword()&&VehiclePackClient.incoming.assets().size()==5,"correct password restores all five assets");
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                verified=server.submit(()->{
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"awop "+id);
                    return true;
                });stage=9;ticks=0;
            }else if(stage==9&&verified.isDone()){
                check(verified.join(),"console granted passwordless export");
                click(32,(mc.screen.height-Math.min(322,mc.screen.height-16))/2+76);stage=10;ticks=0;
            }else if(stage==10&&!VehiclePackClient.busy&&++ticks>10){
                var plain=VehiclePackClient.lastExport;
                check(!plain.equals(zip)&&VehiclePack.decode(Files.readAllBytes(plain)).assets().size()==5,"awop export produced portable plain ZIP");
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                verified=server.submit(()->{server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"awpack revoke "+id);return true;});
                stage=11;ticks=0;
            }else if(stage==11&&verified.isDone()){
                check(verified.join(),"console revoked export exemption");
                click(32,(mc.screen.height-Math.min(322,mc.screen.height-16))/2+76);stage=12;ticks=0;
            }else if(stage==12&&!VehiclePackClient.busy&&++ticks>10){
                var again=LockedVehiclePack.id(Files.readAllBytes(VehiclePackClient.lastExport));
                check(again!=null&&!again.equals(LockedVehiclePack.id(Files.readAllBytes(zip))),"next export encrypted with new ID after revoke");
                firstImport=VehiclePackClient.lastImported;
                stage=13;ticks=0;
                mc.level.disconnect();mc.disconnect();mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
            }else if(stage==13&&mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen&&mc.getOverlay()==null){
                check(VehiclePackClient.incoming==null&&!VehiclePackClient.needsPassword(),"disconnect discarded unlocked content");
                stage=14;
                mc.createWorldOpenFlows().createFreshLevel("pack-destination-"+System.currentTimeMillis(),new LevelSettings("Pack destination",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(456,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
            }else if(stage==14&&mc.level!=null&&mc.player!=null&&++ticks>40){
                Class.forName("dev.rew1nd.sableschematicapi.tool.client.BlueprintToolClientEvents").getMethod("openUi").invoke(null);
                mc.screen.onFilesDrop(List.of(zip));stage=15;ticks=0;
            }else if(stage==15&&!VehiclePackClient.busy&&++ticks>10){
                check(VehiclePackClient.needsPassword()&&VehiclePackClient.incoming==null,"fresh destination requires original password");
                enterPassword(suppliedPassword);suppliedPassword=null;stage=16;ticks=0;
            }else if(stage==16&&!VehiclePackClient.busy&&++ticks>10){
                check(VehiclePackClient.incoming!=null,"destination decrypted protected package");
                click(32,(mc.screen.height-Math.min(322,mc.screen.height-16))/2+173);stage=17;ticks=0;
            }else if(stage==17&&!VehiclePackClient.busy&&++ticks>10){
                check(!firstImport.equals(VehiclePackClient.lastImported)&&VehiclePackClient.lastImported.equals(BlueprintPackSidebar.selectedPath()),"fresh world installed and selected imported blueprint");
                var restored=VehiclePack.collect(VehiclePackClient.lastImported,mc.gameDirectory.toPath(),mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
                var src=source.assets().stream().filter(a->a.kind()==VehiclePack.Kind.SKIN).findFirst().orElseThrow();
                var dest=restored.assets().stream().filter(a->a.kind()==VehiclePack.Kind.SKIN).findFirst().orElseThrow();
                check(restored.assets().size()==5&&Arrays.equals(src.files().get("skin.armour"),dest.files().get("skin.armour")),"target world restored original skin and all five assets");
                mc.options.guiScale().set(4);mc.resizeDisplay();stage=18;ticks=0;
            }else if(stage==18&&++ticks>20){
                capture("vehicle-pack-compact.png");
                System.out.println("VEHICLE_PACK_PREVIEW_VERIFIED real_hxd server_chunks aw_database password_prompt wrong_password unlock awop revoke cross_save");
                stage=19;ticks=0;
            }else if(stage==19&&++ticks>10){
                mc.stop();
            }
        }catch(Throwable e){System.out.println("VEHICLE_PACK_PREVIEW_FAILED stage="+stage);e.printStackTrace();stage=99;mc.stop();}
    }
    static void enterPassword(String value){
        var screen=Minecraft.getInstance().screen;
        check(screen.getTitle().getString().equals("输入车包密码"),"password screen is active");
        for(char c:value.toCharArray())screen.charTyped(c,0);
        screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER,0,0);
    }
    static void nativeClick(int x,int y){
        var mc=Minecraft.getInstance();var g=new net.minecraft.client.gui.GuiGraphics(mc,mc.renderBuffers().bufferSource());
        mc.screen.render(g,x,y,0);g.flush();mc.screen.mouseMoved(x,y);mc.screen.mouseClicked(x,y,0);mc.screen.mouseReleased(x,y,0);
    }
    static void click(double x,double y){var e=new ScreenEvent.MouseButtonPressed.Pre(Minecraft.getInstance().screen,x,y,0);BlueprintPackSidebar.click(e);check(e.isCanceled(),"sidebar consumes button input");}
    static void capture(String name){capturing=true;var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),m->mc.execute(()->capturing=false));}
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("VEHICLE_PACK_CHECK "+name);}
}
