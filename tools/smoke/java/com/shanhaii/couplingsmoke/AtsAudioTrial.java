package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.CabAtsAudio;
import cn.wanggong.railbrakes.registry.ModBlocks;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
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
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="coupling_smoke",value=Dist.CLIENT)
public final class AtsAudioTrial {
    private static final List<SoundInstance> chimes=new CopyOnWriteArrayList<>(),alarms=new CopyOnWriteArrayList<>();
    private static final UUID source=UUID.randomUUID();
    private static int ticks,stage;
    private static long start=System.currentTimeMillis();
    private static BlockPos pos;
    @SubscribeEvent public static void played(PlaySoundSourceEvent event){
        if(!Boolean.getBoolean("atsAudioTrial"))return;
        var sound=event.getSound();String id=sound.getLocation().toString();
        if(id.equals("railbrakes:ats_alarm"))alarms.add(sound);
        expect(!id.equals("railbrakes:ats_chime_end"),"ending must use the original channel");
    }
    @SubscribeEvent public static void streaming(PlayStreamingSourceEvent event){
        if(Boolean.getBoolean("atsAudioTrial") && event.getSound().getLocation().toString().equals("railbrakes:ats_chime"))
            chimes.add(event.getSound());
    }
    private static void expect(boolean value,String label){if(!value)throw new AssertionError(label+" chimes="+chimes.size()+" alarms="+alarms.size());}
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        if(!Boolean.getBoolean("atsAudioTrial"))return;
        var mc=Minecraft.getInstance();
        if(System.currentTimeMillis()-start>180000){throw new AssertionError("ATS audio trial timed out at "+stage);}
        if(stage==0 && mc.screen!=null && mc.getOverlay()==null){
            stage=1;mc.options.pauseOnLostFocus=false;
            mc.createWorldOpenFlows().createFreshLevel("ats-audio-"+start,new LevelSettings("ATS",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),
                    new WorldOptions(22,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
        }
        if(stage!=1 || mc.player==null||mc.level==null||mc.getOverlay()!=null||mc.screen!=null)return;
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();ticks++;
        if(ticks==1)pos=mc.player.blockPosition().above(2);
        int mask=switch(ticks){
            case 10,20,75,244,257 -> 3;
            case 35,50,90 -> 1;
            case 110,115,254 -> CabAtsAudio.END_CHIME;
            case 271 -> 0;
            default -> -1;
        };
        if(mask>=0){
            server.execute(()->PacketDistributor.sendToPlayer(server.getPlayerList().getPlayer(id),new CabAtsAudio.Sound(source,pos,mask)));
        }
        var sm=mc.getSoundManager();
        if(ticks==65){expect(chimes.size()==1&&alarms.size()==1&&sm.isActive(chimes.getFirst())&&!sm.isActive(alarms.getFirst()),"cab confirm leaves original chime");}
        if(ticks==103){expect(chimes.size()==1&&alarms.size()==2&&sm.isActive(chimes.getFirst()),"cab red escalation");}
        if(ticks==118)expect(chimes.size()==1&&sm.isActive(chimes.getFirst()),"cab reset rings out on the original channel");
        if(ticks==133)server.execute(()->server.overworld().setBlockAndUpdate(pos,ModBlocks.ATS_S.get().defaultBlockState()));
        if(ticks==145||ticks==173||ticks==208)server.execute(()->server.overworld().setBlockAndUpdate(pos.east(),Blocks.REDSTONE_BLOCK.defaultBlockState()));
        if(ticks==155||ticks==183||ticks==218)server.execute(()->server.overworld().setBlockAndUpdate(pos.east(),Blocks.AIR.defaultBlockState()));
        if(ticks==197)expect(chimes.size()==2&&alarms.size()==3&&!sm.isActive(chimes.getFirst())&&sm.isActive(chimes.getLast())&&!sm.isActive(alarms.getLast()),"block confirm leaves original chime");
        if(ticks==216)expect(chimes.size()==2&&sm.isActive(chimes.getLast()),"block reset rings out on the original channel");
        if(ticks==265)expect(chimes.size()==4&&!sm.isActive(chimes.get(1))&&((TickableSoundInstance)chimes.get(2)).isStopped()&&sm.isActive(chimes.getLast()),"new warning cancels pending ending");
        if(ticks==301){
            expect(chimes.size()==4&&!sm.isActive(chimes.getLast())&&!sm.isActive(alarms.getLast()),"silencing cab has no ending");
            System.out.println("ATS_AUDIO_VERIFIED confirm_continuity cab_and_block_same_stream_through_release retrigger_cancels silent_removal");stage++;mc.stop();
        }
    }
}
