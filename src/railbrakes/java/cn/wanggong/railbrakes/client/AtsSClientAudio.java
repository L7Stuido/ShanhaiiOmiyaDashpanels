package cn.wanggong.railbrakes.client;

import java.util.*;
import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.registry.ModSounds;
import com.shanhaii.dashpanels.reverser.content.CabAtsAudio;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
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
            case IDLE->0;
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
        if(voice==null){
            if(mask==0)return;
            voice=new Voice(level);voices.put(id,voice);
        }
        voice.anchor=anchor;voice.tick=level.getGameTime();
        voice.chime=voice.set(voice.chime,(mask&1)!=0,ModSounds.ATS_CHIME.get());
        voice.alarm=voice.set(voice.alarm,(mask&2)!=0,ModSounds.ATS_ALARM.get());
        if(mask==0)voices.remove(id);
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
        Loop chime,alarm;
        Voice(ClientLevel level){this.level=level;}
        Loop set(Loop loop,boolean on,SoundEvent event){
            if(!on){if(loop!=null)loop.release=true;return null;}
            // Sable can substitute a moving delegate, so SoundManager.isActive(original)
            // does not identify this loop. Its own tick also detects a sound-engine reload.
            if(loop!=null && !loop.isStopped() && level.getGameTime()-loop.lastSoundTick<30)return loop;
            if(loop!=null)loop.release=true;
            var sound=new Loop(this,event);Minecraft.getInstance().getSoundManager().play(sound);return sound;
        }
        void stop(){if(chime!=null)chime.release=true;if(alarm!=null)alarm.release=true;}
    }
    private static final class Loop extends AbstractTickableSoundInstance {
        final Voice voice;
        boolean release;
        long lastSoundTick;
        Loop(Voice voice,SoundEvent event){
            super(event,SoundSource.BLOCKS,SoundInstance.createUnseededRandom());
            this.voice=voice;lastSoundTick=voice.level.getGameTime();looping=true;delay=0;volume=.8f;position();
        }
        void position(){x=voice.anchor.getX()+.5;y=voice.anchor.getY()+.5;z=voice.anchor.getZ()+.5;}
        @Override public void tick(){
            if(Minecraft.getInstance().level!=voice.level){stop();return;}
            lastSoundTick=voice.level.getGameTime();
            if(release){volume*=.22f;if(volume<.035f)stop();}
            // Keep the source in plot space: Sable wraps moving tickable sounds on playback.
            position();
        }
    }
}
