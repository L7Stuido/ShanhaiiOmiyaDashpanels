package cn.wanggong.railbrakes.client;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.registry.ModSounds;
import com.shanhaii.dashpanels.reverser.content.CabAtsAudio;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="railbrakes",value=Dist.CLIENT)
public final class AtsSClientAudio {
    private static final Map<Object,Voice> voices=new HashMap<>();
    public static void tick(AtsSBlockEntity node){
        if(node.isRemoved()){remove(node);return;}
        int mask=switch(node.state()){
            case IDLE->CabAtsAudio.END_CHIME;
            case CHANGE,ACK_TIMEOUT->1;
            default->3;
        };
        update(node,node.getBlockPos(),mask);
    }
    public static void cab(CabAtsAudio.Sound packet){update(packet.source(),packet.anchor(),packet.mask());}
    public static void remove(AtsSBlockEntity node){update(node,node.getBlockPos(),0);}
    private static void update(Object id, BlockPos anchor,int mask){
        var level=Minecraft.getInstance().level;
        if(level==null)return;
        var voice=voices.get(id);
        if(voice!=null && voice.level!=level){voice.stop();voices.remove(id);voice=null;}
        if(mask==0){
            if(voice!=null){voice.stop();voices.remove(id);}
            return;
        }
        if(mask==CabAtsAudio.END_CHIME && (voice==null || voice.chime==null))return;
        if(voice==null){
            voice=new Voice(level);voices.put(id,voice);
        }
        voice.anchor=anchor;voice.tick=level.getGameTime();
        if(mask==CabAtsAudio.END_CHIME){
            voice.ending=voice.chime;
            voice.chime=null;
            voice.ending.finishOnBeat=true;
            voice.alarm=voice.set(voice.alarm,false,ModSounds.ATS_ALARM.get());
            return;
        }
        voice.cancelEnding();
        voice.chime=voice.set(voice.chime,(mask&1)!=0,ModSounds.ATS_CHIME.get());
        voice.alarm=voice.set(voice.alarm,(mask&2)!=0,ModSounds.ATS_ALARM.get());
    }
    @SubscribeEvent public static void clientTick(ClientTickEvent.Post event){
        var level=Minecraft.getInstance().level;
        voices.entrySet().removeIf(entry->{
            var v=entry.getValue();
            if(v.level==level && level.getGameTime()-v.tick<=60)return false;
            v.stop();return true;
        });
    }
    private static final class Voice {
        final ClientLevel level;
        BlockPos anchor;
        long tick;
        Track chime,alarm,ending;
        Voice(ClientLevel level){this.level=level;}
        Track set(Track loop,boolean on,SoundEvent event){
            if(!on){if(loop!=null)loop.release=true;return null;}
            // Sable can substitute a moving delegate, so SoundManager.isActive(original)
            // does not identify this loop. Its own tick also detects a sound-engine reload.
            if(loop!=null && !loop.isStopped() && level.getGameTime()-loop.lastSoundTick<30)return loop;
            if(loop!=null)loop.release=true;
            var sound=new Track(this,event);
            Minecraft.getInstance().getSoundManager().play(sound);
            return sound;
        }
        void cancelEnding(){
            if(ending!=null){ending.cancel();ending=null;}
        }
        void stop(){cancelEnding();if(chime!=null)chime.release=true;if(alarm!=null)alarm.release=true;}
    }
    private static final class Track extends AbstractTickableSoundInstance {
        final Voice voice;
        boolean release;
        volatile boolean finishOnBeat;
        volatile boolean vanillaStream;
        long lastSoundTick;
        Track(Voice voice,SoundEvent event){
            super(event,SoundSource.BLOCKS,SoundInstance.createUnseededRandom());
            this.voice=voice;lastSoundTick=voice.level.getGameTime();looping=true;delay=0;volume=.8f;position();
        }
        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library,Sound sound,boolean repeat){
            if(getLocation().equals(ModSounds.ATS_CHIME.get().getLocation()))
                return AtsChimeStream.open(library,sound.getPath(),()->finishOnBeat).exceptionallyCompose(error->{
                    // Resource packs may replace the chime with a different channel count or rate.
                    vanillaStream=true;
                    return super.getStream(library,sound,repeat);
                });
            return super.getStream(library,sound,repeat);
        }
        void cancel(){stop();}
        void position(){x=voice.anchor.getX()+.5;y=voice.anchor.getY()+.5;z=voice.anchor.getZ()+.5;}
        @Override public void tick(){
            if(Minecraft.getInstance().level!=voice.level){stop();return;}
            lastSoundTick=voice.level.getGameTime();
            if(finishOnBeat && (vanillaStream || !getSound().shouldStream()))release=true;
            if(release){volume*=.22f;if(volume<.035f)stop();}
            // Keep the source in plot space: Sable wraps moving tickable sounds on playback.
            position();
        }
    }
}
