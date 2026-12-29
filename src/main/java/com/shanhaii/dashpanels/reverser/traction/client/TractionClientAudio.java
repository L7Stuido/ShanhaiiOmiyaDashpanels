package com.shanhaii.dashpanels.reverser.traction.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.index.ReverserSounds;
import com.shanhaii.dashpanels.reverser.traction.TractionPackets;
import com.shanhaii.dashpanels.reverser.traction.TractionAudioModel;
import com.shanhaii.dashpanels.reverser.traction.TractionAudioEnvelope;
import com.shanhaii.omiyadashpanels.api.VehicleAudioAccess;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import java.util.*;

@EventBusSubscriber(modid=ReverserAddon.MOD_ID,bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class TractionClientAudio {
    private static final Map<UUID,Voice> VOICES=new HashMap<>();
    private static final class Voice {
        TractionPackets.Sound state;ClientSubLevel body;long stamp,lastTick=Long.MIN_VALUE;
        final TractionAudioEnvelope envelope=new TractionAudioEnvelope();
        TractionAudioModel.Frame frame;final List<Motor> motors=new ArrayList<>();
        void end(){motors.forEach(Motor::end);}
        TractionAudioModel.Frame frame(){long tick=body.getLevel().getGameTime();
            if (frame == null || lastTick != tick) {
                lastTick = tick;
                boolean running = state.profile() != 4 || VehicleAudioAccess.engineRunning(body.getLevel(), state.anchor());
                frame = envelope.step(state.profile(), state.speed(), state.load(), state.brake(), state.request(),
                        (System.nanoTime() - stamp) * 1e-9, .05, running);
            }
            return frame;
        }
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent e){e.enqueueWork(()->TractionPackets.clientSound=TractionClientAudio::receive);}
    private static void receive(TractionPackets.Sound p){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||p.profile()<0||p.profile()>5)return;
        var v=VOICES.get(p.body());
        if(v!=null&&(v.state.profile()!=p.profile()||v.motors.stream().anyMatch(m->m.isStopped()||m.level!=mc.level))){v.end();VOICES.remove(p.body());v=null;}
        // Profile 5 is the server's explicit silent/zero-effort state.  It
        // must retire a voice that was created by the previous nonzero packet,
        // otherwise its loops remain audible until the three-second timeout.
        if(p.profile()==5 || VehicleAudioAccess.external(mc.level, p.anchor())){if(v!=null){v.end();VOICES.remove(p.body());}return;}
        var container=SubLevelContainer.getContainer(mc.level);
        var body=container==null?null:container.getSubLevel(p.body());
        if(!(body instanceof ClientSubLevel clientBody)||body.isRemoved()
                ||dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(mc.level,p.anchor())!=body){
            if(v!=null){v.end();VOICES.remove(p.body());}return;
        }
        if(v!=null&&v.body!=body){v.end();VOICES.remove(p.body());v=null;}
        if(v==null){v=new Voice();v.state=p;v.body=clientBody;v.stamp=System.nanoTime();VOICES.put(p.body(),v);
            for(int layer:new int[]{0,1,2,3}){if(layer==2&&p.profile()!=2&&p.profile()!=3)continue;
                var motor=new Motor(v,layer);v.motors.add(motor);mc.getSoundManager().play(motor);}}
        v.state=p;v.stamp=System.nanoTime();
    }
    private static final class Motor extends AbstractTickableSoundInstance {
        final Voice voice;final int layer;final Object level;
        Motor(Voice voice,int layer){super((layer==3?ReverserSounds.TRACTION_WIND:ReverserSounds.TRACTION[voice.state.profile()][layer]).get(),SoundSource.BLOCKS,RandomSource.create());
            this.voice=voice;this.layer=layer;level=Minecraft.getInstance().level;looping=true;delay=0;relative=false;volume=.001F;tick();}
        void end(){stop();}
        @Override public boolean canStartSilent(){return true;}
        @Override public void tick(){
            var mc=Minecraft.getInstance();var p=voice.state;
            if(mc.level!=level||mc.player==null||voice.body.isRemoved()||System.nanoTime()-voice.stamp>3_000_000_000L){voice.end();VOICES.remove(p.body(),voice);return;}
            // Keep the source in plot space. Sable wraps it in MovingSoundInstanceDelegate
            // and transforms it with the moving body on every sound tick, including Doppler.
            x=p.anchor().getX()+.5;y=p.anchor().getY()+.5;z=p.anchor().getZ()+.5;
            var target=voice.frame().layer(layer);pitch=(float)target.pitch();volume=(float)target.gain();
        }
    }
}
