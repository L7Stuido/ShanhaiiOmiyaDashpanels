package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.blockentity.HbBlockEntity;
import cn.wanggong.railbrakes.registry.ModSounds;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.Map;

/** Client-side start/loop/stop audio for the redstone-controlled HB module. */
public final class HbClientAudio {
    // The packaged ABBstart has its trailing encoder/silence padding removed;
    // begin the preloaded loop two ticks early to absorb client scheduling jitter.
    private static final int ABB_LOOP_LEAD_TICKS = 180;
    private static final Map<HbBlockEntity, HbAudio> AUDIO = new IdentityHashMap<>();

    private HbClientAudio() { }

    public static void tick(final HbBlockEntity node) {
        if (node.isRemoved()) {
            remove(node);
            return;
        }
        AUDIO.computeIfAbsent(node, ignored -> new HbAudio()).update(node);
    }

    public static void remove(final HbBlockEntity node) {
        final HbAudio audio = AUDIO.remove(node);
        if (audio != null) audio.stop();
    }

    private static void playOneShot(final HbBlockEntity node, final SoundEvent sound, final float volume) {
        final Vector3d position = worldPosition(node);
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.BLOCKS,
                volume, 1.0F, SoundInstance.createUnseededRandom(), position.x, position.y, position.z));
    }

    private static Vector3d worldPosition(final HbBlockEntity node) {
        final var blockPos = node.getBlockPos();
        final Vector3d position = new Vector3d(blockPos.getX() + 0.5, blockPos.getY() + 0.5, blockPos.getZ() + 0.5);
        final SubLevel subLevel = Sable.HELPER.getContainingClient(node);
        if (subLevel instanceof ClientSubLevel clientSubLevel) clientSubLevel.renderPose().transformPosition(position);
        return position;
    }

    private static final class HbAudio {
        private boolean active;
        private HbLoopSound loop;

        private void update(final HbBlockEntity node) {
            final boolean nextActive = node.isActive();
            if (nextActive == active) return;

            if (active) {
                // Queue the stop transient before cutting the loop.  The stop
                // asset starts immediately, so this avoids a hole at release.
                playOneShot(node, ModSounds.ABB_STOP.get(), 0.85F);
                stopLoop(loop);
                loop = null;
            }

            active = nextActive;
            if (!active) return;

            playOneShot(node, ModSounds.ABB_START.get(), 0.90F);
            loop = new HbLoopSound(node);
            Minecraft.getInstance().getSoundManager().playDelayed(loop, ABB_LOOP_LEAD_TICKS);
        }

        private void stop() {
            stopLoop(loop);
            loop = null;
            active = false;
        }
    }

    private static void stopLoop(final HbLoopSound loop) {
        if (loop == null) return;
        loop.cancel();
        Minecraft.getInstance().getSoundManager().stop(loop);
    }

    private static final class HbLoopSound extends AbstractTickableSoundInstance {
        private final HbBlockEntity node;

        private HbLoopSound(final HbBlockEntity node) {
            super(ModSounds.ABB_LOOP.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.node = node;
            this.looping = true;
            this.delay = 0;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
            this.volume = 0.78F;
            updatePosition();
        }

        @Override
        public boolean canPlaySound() {
            return !isStopped() && !node.isRemoved() && node.isActive();
        }

        @Override
        public void tick() {
            if (node.isRemoved() || !node.isActive()) {
                stop();
                return;
            }
            updatePosition();
        }

        private void cancel() {
            stop();
        }

        private void updatePosition() {
            final Vector3d position = worldPosition(node);
            x = position.x;
            y = position.y;
            z = position.z;
        }
    }
}
