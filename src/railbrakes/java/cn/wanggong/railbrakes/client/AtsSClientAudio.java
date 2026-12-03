package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.registry.ModSounds;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.joml.Vector3d;
import java.util.IdentityHashMap;
import java.util.Map;

/** Client-side gap-free-ish transition playback for ATS-S. */
public final class AtsSClientAudio {
    private static final Map<AtsSBlockEntity, Audio> AUDIO = new IdentityHashMap<>();
    private AtsSClientAudio() { }
    public static void tick(final AtsSBlockEntity node) { if (node.isRemoved()) { remove(node); return; } AUDIO.computeIfAbsent(node, n -> new Audio()).update(node); }
    public static void remove(final AtsSBlockEntity node) { final Audio audio = AUDIO.remove(node); if (audio != null) audio.stop(); }
    private static Vector3d pos(final AtsSBlockEntity node) {
        final Vector3d p = new Vector3d(node.getBlockPos().getX() + .5, node.getBlockPos().getY() + .5, node.getBlockPos().getZ() + .5);
        if (Sable.HELPER.getContainingClient(node) instanceof ClientSubLevel sub) sub.renderPose().transformPosition(p);
        return p;
    }
    private static void one(final AtsSBlockEntity node, final SoundEvent sound, final float volume) {
        final Vector3d p = pos(node); Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.BLOCKS, volume, 1, SoundInstance.createUnseededRandom(), p.x, p.y, p.z));
    }
    private static final class Audio {
        private AtsSBlockEntity.State state = AtsSBlockEntity.State.IDLE;
        private Loop loop;
        void update(final AtsSBlockEntity node) {
            final AtsSBlockEntity.State next = node.state(); if (next == state) return;
            final boolean keepInitialLoop = loop != null
                    && (next == AtsSBlockEntity.State.WINDOW || next == AtsSBlockEntity.State.TIMEOUT)
                    && (state == AtsSBlockEntity.State.INITIAL || state == AtsSBlockEntity.State.WINDOW || state == AtsSBlockEntity.State.TIMEOUT);
            if (!keepInitialLoop && loop != null) { loop.cancel(); Minecraft.getInstance().getSoundManager().stop(loop); loop = null; }
            if (next == AtsSBlockEntity.State.INITIAL && state == AtsSBlockEntity.State.IDLE) { one(node, ModSounds.ATSWARN_START.get(), .95f); loop = play(node, ModSounds.ATSWARN_LOOP.get(), 30, false); }
            else if (next == AtsSBlockEntity.State.CHANGE) { one(node, ModSounds.ATSWARN_CHANGE.get(), .95f); loop = play(node, ModSounds.ATSWARN_LOOP2.get(), 18, true); }
            else if (next == AtsSBlockEntity.State.IDLE && state == AtsSBlockEntity.State.CHANGE) one(node, ModSounds.ATSWARN_STOP.get(), .9f);
            state = next;
        }
        Loop play(final AtsSBlockEntity node, final SoundEvent sound, final int delay, final boolean second) { final Loop l = new Loop(node, sound, second); Minecraft.getInstance().getSoundManager().playDelayed(l, delay); return l; }
        void stop() { if (loop != null) { loop.cancel(); Minecraft.getInstance().getSoundManager().stop(loop); loop = null; } }
    }
    private static final class Loop extends AbstractTickableSoundInstance {
        private final AtsSBlockEntity node;
        private final boolean second;
        Loop(final AtsSBlockEntity node, final SoundEvent sound, final boolean second) { super(sound, SoundSource.BLOCKS, SoundInstance.createUnseededRandom()); this.node = node; this.second = second; looping = true; attenuation = Attenuation.LINEAR; volume = .8f; updatePos(); }
        @Override public boolean canPlaySound() { return !isStopped() && !node.isRemoved() && (second ? node.state() == AtsSBlockEntity.State.CHANGE : node.state() == AtsSBlockEntity.State.INITIAL || node.state() == AtsSBlockEntity.State.WINDOW || node.state() == AtsSBlockEntity.State.TIMEOUT); }
        @Override public void tick() { if (!canPlaySound()) stop(); else updatePos(); }
        void cancel() { stop(); }
        private void updatePos() { final Vector3d p = pos(node); x = p.x; y = p.y; z = p.z; }
    }
}
