package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity.PneumaticAudioState;
import cn.wanggong.railbrakes.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Client-only transition and continuous-loop playback for pneumatic equipment. */
public final class AirBrakeClientAudio {
    private static final int COMPRESSOR_LOOP_DELAY_TICKS = 10;
    private static final Map<AirBrakeBlockEntity, NodeAudio> NODE_AUDIO = new IdentityHashMap<>();

    private AirBrakeClientAudio() { }

    public static void tick(final AirBrakeBlockEntity node) {
        if (node.isRemoved()) {
            remove(node);
            return;
        }
        NODE_AUDIO.computeIfAbsent(node, ignored -> new NodeAudio()).update(node);
    }

    public static void remove(final AirBrakeBlockEntity node) {
        final NodeAudio audio = NODE_AUDIO.remove(node);
        if (audio != null) audio.stopAll();
    }

    private static void playOneShot(final AirBrakeBlockEntity node, final SoundEvent sound, final float volume) {
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.BLOCKS,
                volume, 1.0F, SoundInstance.createUnseededRandom(), node.getBlockPos()));
    }

    private static NodeLoopSound playLoop(final AirBrakeBlockEntity node, final SoundEvent sound,
                                           final BooleanSupplier enabled, final float volume, final int delay) {
        final NodeLoopSound loop = new NodeLoopSound(node, sound, enabled, volume);
        Minecraft.getInstance().getSoundManager().playDelayed(loop, delay);
        return loop;
    }

    private static final class NodeAudio {
        private PneumaticAudioState pneumaticState = PneumaticAudioState.NONE;
        private boolean compressorActive;
        private NodeLoopSound pneumaticLoop;
        private NodeLoopSound compressorLoop;

        private void update(final AirBrakeBlockEntity node) {
            updatePneumaticState(node);

            final boolean compressorEnabled = node.isCompressorRunning();
            if (compressorEnabled && !compressorActive) {
                playOneShot(node, ModSounds.COMPRESSOR_START.get(), 0.85F);
                compressorLoop = playLoop(node, ModSounds.COMPRESSOR_LOOP.get(), node::isCompressorRunning,
                        0.70F, COMPRESSOR_LOOP_DELAY_TICKS);
                compressorActive = true;
            } else if (!compressorEnabled && compressorActive) {
                stopLoop(compressorLoop);
                compressorLoop = null;
                playOneShot(node, ModSounds.COMPRESSOR_STOP.get(), 0.80F);
                compressorActive = false;
            }
        }

        private void updatePneumaticState(final AirBrakeBlockEntity node) {
            final PneumaticAudioState next = node.getPneumaticAudioState();
            if (next == pneumaticState) return;

            if (pneumaticState != PneumaticAudioState.NONE) {
                final PneumaticSoundProfile previous = profileFor(pneumaticState);
                // Queue the ending transient before removing the loop. This gives
                // the audio thread a small overlap instead of a one-frame hole.
                playOneShot(node, previous.stop(), previous.stopVolume());
                stopLoop(pneumaticLoop);
                pneumaticLoop = null;
            }

            pneumaticState = next;
            if (next == PneumaticAudioState.NONE) return;

            final PneumaticSoundProfile profile = profileFor(next);
            playOneShot(node, profile.start(), profile.startVolume());
            pneumaticLoop = playLoop(node, profile.loop(), () -> node.getPneumaticAudioState() == next,
                    profile.loopVolume(), profile.loopDelayTicks());
        }

        private void stopAll() {
            stopLoop(pneumaticLoop);
            stopLoop(compressorLoop);
            pneumaticLoop = null;
            compressorLoop = null;
        }
    }

    private static PneumaticSoundProfile profileFor(final PneumaticAudioState state) {
        return switch (state) {
            case MV_SERVICE -> new PneumaticSoundProfile(ModSounds.MV_SERVICE_START.get(), ModSounds.MV_SERVICE_LOOP.get(),
                    ModSounds.MV_SERVICE_STOP.get(), 0.85F, 0.72F, 0.80F, 3);
            case MV_RELEASE -> new PneumaticSoundProfile(ModSounds.MV_RELEASE_START.get(), ModSounds.MV_RELEASE_LOOP.get(),
                    ModSounds.MV_RELEASE_STOP.get(), 0.82F, 0.68F, 0.78F, 3);
            case SINGLE_RELEASE -> new PneumaticSoundProfile(ModSounds.SINGLE_RELEASE_START.get(), ModSounds.SINGLE_RELEASE_LOOP.get(),
                    ModSounds.SINGLE_RELEASE_STOP.get(), 0.78F, 0.64F, 0.74F, 1);
            case EMERGENCY -> new PneumaticSoundProfile(ModSounds.EMERGENCY_START.get(), ModSounds.EMERGENCY_LOOP.get(),
                    ModSounds.EMERGENCY_STOP.get(), 0.95F, 0.84F, 0.90F, 45);
            case NONE -> throw new IllegalArgumentException("NONE has no pneumatic sound profile");
        };
    }

    private record PneumaticSoundProfile(SoundEvent start, SoundEvent loop, SoundEvent stop,
                                         float startVolume, float loopVolume, float stopVolume,
                                         int loopDelayTicks) { }

    private static void stopLoop(final NodeLoopSound loop) {
        if (loop == null) return;
        loop.cancel();
        Minecraft.getInstance().getSoundManager().stop(loop);
    }

    private static final class NodeLoopSound extends AbstractTickableSoundInstance {
        private final AirBrakeBlockEntity node;
        private final BooleanSupplier enabled;

        private NodeLoopSound(final AirBrakeBlockEntity node, final SoundEvent sound,
                              final BooleanSupplier enabled, final float volume) {
            super(sound, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.node = node;
            this.enabled = enabled;
            this.looping = true;
            this.delay = 0;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
            this.volume = volume;
            updatePosition();
        }

        @Override
        public boolean canPlaySound() {
            return !isStopped() && !node.isRemoved() && enabled.getAsBoolean();
        }

        @Override
        public void tick() {
            if (node.isRemoved() || !enabled.getAsBoolean()) {
                stop();
                return;
            }
            updatePosition();
        }

        private void cancel() {
            stop();
        }

        private void updatePosition() {
            final var pos = node.getBlockPos();
            x = pos.getX() + 0.5;
            y = pos.getY() + 0.5;
            z = pos.getZ() + 0.5;
        }
    }
}
