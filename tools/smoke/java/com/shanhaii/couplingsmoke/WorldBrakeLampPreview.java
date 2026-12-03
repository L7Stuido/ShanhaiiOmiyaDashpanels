package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import com.shanhaii.dashpanels.reverser.content.*;
import dev.rew1nd.sableschematicapi.blueprint.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.presets.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Opt-in real integrated world. Never opens the user's instance or worlds. */
@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class WorldBrakeLampPreview {
    static boolean started,placed;
    static int clientTicks,serverTicks;
    static final List<ServerSubLevel> bodies=new ArrayList<>();
    static final List<AbstractPanelBlockEntity> lamps=new ArrayList<>();
    static final List<BlockPos> airPositions=new ArrayList<>();
    @SubscribeEvent public static void client(ClientTickEvent.Post e){
        if(!Boolean.getBoolean("worldBrakeLampPreview"))return;
        var mc=Minecraft.getInstance();
        if(!started&&mc.screen!=null&&mc.getOverlay()==null){
            started=true;mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(6);mc.options.simulationDistance().set(5);mc.options.guiScale().set(2);mc.options.fov().set(50);mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.createWorldOpenFlows().createFreshLevel("fixture",new LevelSettings("fixture",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),
                new WorldOptions(0,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),mc.screen);
        }
        if(mc.level==null||mc.player==null||!placed||mc.getOverlay()!=null)return;
        clientTicks++;
        // Keep fixed screenshot regions stable even if the preview window receives
        // mouse input while another application is being used during this test.
        if(clientTicks<400){
            mc.mouseHandler.releaseMouse();
            mc.player.moveTo(1,-58.6,-.5,0,10);
            mc.player.yRotO=0;mc.player.xRotO=10;
        }
        if(clientTicks==150||clientTicks==184||clientTicks==190||clientTicks==198)
            if(mc.level.getBlockEntity(lamps.getFirst().getBlockPos()) instanceof AbstractPanelBlockEntity panel){
                var module=panel.getModule("lamp2");var tag=new CompoundTag();module.saveData(tag,mc.level.registryAccess());
                float heat=com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(module,0,tag.getDouble("signal")>0);
                var model=com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels.lampFrame(com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels.ROUND_RED_LIGHTS,heat);
                var quads=model.get().getQuads(null,null,net.minecraft.util.RandomSource.create(42));
                System.out.println("LAMP_FADE_SAMPLE tick="+clientTicks+" signal="+tag.getDouble("signal")+" heat="+heat+" sprite="+quads.getFirst().getSprite().contents().name());
            }
        if(clientTicks==150||clientTicks==210||clientTicks==270||clientTicks==330){
            for(int i=0;i<lamps.size();i++)if(mc.level.getBlockEntity(lamps.get(i).getBlockPos()) instanceof AbstractPanelBlockEntity panel){
                var module=panel.getModule("lamp0");boolean powered=i==0&&clientTicks==150||i==1&&clientTicks==270;
                float heat=com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(module,0,powered);
                if(powered?heat<.95f:heat!=0)throw new AssertionError("Copied lamp heat leaked: panel="+i+" heat="+heat);
                System.out.println("LAMP_COPY_VERIFIED tick="+clientTicks+" panel="+i+" heat="+heat);
            }
        }
        if(clientTicks%30==0)for(var pos:airPositions)if(mc.level.getBlockEntity(pos) instanceof AirBrakeBlockEntity air)
            System.out.println("WORLD_BRAKE_CLIENT t="+clientTicks+" BP="+air.getBpPressure()+" BC="+air.getBcPressure()+" auto="+AirBrakeNetwork.autoCommand(air));
        if(clientTicks==120||clientTicks==122||clientTicks==124||clientTicks==128||clientTicks==130||clientTicks==150||clientTicks==182||clientTicks==184||clientTicks==188||clientTicks==190||clientTicks==198||clientTicks==210||clientTicks==270||clientTicks==330||clientTicks==390||clientTicks>=430&&clientTicks<=580&&clientTicks%30==10)
            Screenshot.grab(mc.gameDirectory,"world-lamps-"+clientTicks+".png",mc.getMainRenderTarget(),m->System.out.println("WORLD_LAMP "+m.getString()));
        if(clientTicks>600)mc.stop();
    }
    @SubscribeEvent public static void server(ServerTickEvent.Post e)throws Exception{
        if(!Boolean.getBoolean("worldBrakeLampPreview"))return;
        var level=e.getServer().overworld();
        if(e.getServer().getPlayerList().getPlayers().isEmpty())return;
        if(!placed){
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,e.getServer());level.setDayTime(6000);
            var player=e.getServer().getPlayerList().getPlayers().getFirst();player.teleportTo(level,1,-58.6,-.5,0,10);player.getAbilities().flying=true;player.onUpdateAbilities();
            var file=Path.of(System.getProperty("dbs.fixtures"),"blueprint31241.nbt");CompoundTag tag;
            try(var raw=new BufferedInputStream(Files.newInputStream(file))){raw.mark(2);boolean gzip=raw.read()==31&&raw.read()==139;raw.reset();try(var in=new DataInputStream(gzip?new java.util.zip.GZIPInputStream(raw):raw)){tag=NbtIo.read(in,NbtAccounter.unlimitedHeap());}}
            var result=SableBlueprintPlacer.place(level,SableBlueprint.load(tag),new Vec3(12,-58,8));
            result.subLevelUuidMap().values().forEach(id->bodies.add((ServerSubLevel)SubLevelContainer.getContainer(level).getSubLevel(id)));
            for(var body:bodies)for(var be:RailBrakesIntegrationSmoke.entities(body)){
                if(be instanceof AirBrakeBlockEntity)airPositions.add(be.getBlockPos());
                if(be instanceof AbstractPanelBlockEntity panel)for(var d:Direction.values()){
                    var pos=panel.getBlockPos().relative(d);if(level.getBlockState(pos).isAir())level.setBlock(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
                }
            }
            String[] ids={"mr_indicator","bd_indicator","round_red_light","round_white_light","bc_indicator","train_control"};
            var pos=new BlockPos(0,-58,2);
            level.setBlock(pos.south(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            level.setBlock(pos,moth.boxxed.panels.index.PanelBlocks.WALL_CONTROL_PANEL.get().defaultBlockState().setValue(moth.boxxed.panels.api.panel.AbstractPanelBlock.FACING,Direction.NORTH),3);
            var panel=(AbstractPanelBlockEntity)level.getBlockEntity(pos);panel.init();lamps.add(panel);
            for(int i=0;i<ids.length;i++){
                var m=CouplingSmoke.module(panel,moth.boxxed.panels.api.registry.ModulesRegistry.MODULE_REGISTRY.get(ResourceLocation.parse("reverser_addon:"+ids[i])),"lamp"+i,2+i%3*4);m.setPos(2+i%3*4,i<3?3:9);
            }
            panel.blockChanged();
            // Ctrl+middle-click's BLOCK_ENTITY_DATA is a full panel NBT copy, including
            // every sorr_module_id. Keep the second panel electrically off throughout.
            var copyPos=pos.east();level.setBlock(copyPos.south(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            level.setBlock(copyPos,panel.getBlockState(),3);
            var copy=(AbstractPanelBlockEntity)level.getBlockEntity(copyPos);
            copy.loadWithComponents(panel.saveWithFullMetadata(level.registryAccess()),level.registryAccess());
            copy.init();copy.blockChanged();lamps.add(copy);
            System.out.println("LAMP_COPY_FIXTURE shared NBT module UUIDs; original and copy toggle independently in two cycles");
            placed=true;return;
        }
        serverTicks++;
        // A fully lit lamp behind an opaque block must remain occluded even when
        // Iris lamps are composited after the scene's deferred lighting pass.
        if(clientTicks>=340&&clientTicks<400)level.setBlock(lamps.getFirst().getBlockPos().north(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        if(clientTicks>=400){
            level.removeBlock(lamps.getFirst().getBlockPos().north(),false);
            // Keep lamps powered while orbiting through oblique views; a stationary
            // front view alone cannot expose coplanar lens/glow interference.
            double angle=Math.toRadians(-65+130*Math.clamp((clientTicks-410)/170.0,0,1));
            var player=e.getServer().getPlayerList().getPlayers().getFirst();
            player.teleportTo(level,.5+3*Math.sin(angle),-58.6,2-3*Math.cos(angle),(float)Math.toDegrees(angle),10);
        }
        if(serverTicks==60||serverTicks==150)for(var body:bodies)for(var be:RailBrakesIntegrationSmoke.entities(body))if(be instanceof AbstractPanelBlockEntity p)
            for(var m:p.getModules().values())if(m instanceof MNotchControllerModule notch&&!notch.isThrottle())CouplingControls.command(m,serverTicks==60?0:8);
        if(serverTicks%30==0)for(var body:bodies)for(var be:RailBrakesIntegrationSmoke.entities(body))if(be instanceof AirBrakeBlockEntity air)
            System.out.println("WORLD_BRAKE_SERVER t="+serverTicks+" BP="+air.getBpPressure()+" BC="+air.getBcPressure()+" auto="+AirBrakeNetwork.autoCommand(air)+" role="+AirBrakeNetwork.roleSignal(air));
        // Keep IOutput fixture values at the server so real panel packets drive the renderers.
        for(var p:lamps)for(var m:p.getModules().values()){
            if(m instanceof moth.boxxed.panels.api.module.io.IOutput out)out.setAnalog((p==lamps.getFirst()&&(clientTicks>=120&&clientTicks<180||clientTicks>=340)||p==lamps.getLast()&&clientTicks>=240&&clientTicks<300)?15:0);
            p.setChanged();if(clientTicks==120||clientTicks==180||clientTicks==240||clientTicks==300||clientTicks%10==0)CouplingPanels.sync(m);
        }
    }
}
