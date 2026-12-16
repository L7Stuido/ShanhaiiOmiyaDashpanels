package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.blockentity.WhistleBlockEntity;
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
import java.util.Collections;
import java.util.Set;
import java.util.function.Consumer;

/** Client-side whistle and redstone horn playback. */
public final class WhistleClientAudio {
    private static final Map<WhistleBlockEntity, Audio> AUDIO = new IdentityHashMap<>();
    private WhistleClientAudio() { }
    public static void tick(final WhistleBlockEntity node) { if (node.isRemoved() || com.shanhaii.omiyadashpanels.api.VehicleAudioAccess.replacesHorn(node)) { remove(node); return; } AUDIO.computeIfAbsent(node, n -> new Audio()).update(node); }
    public static void remove(final WhistleBlockEntity node) { final Audio audio = AUDIO.remove(node); if (audio != null) audio.stop(); }
    private static Vector3d pos(final WhistleBlockEntity node) { final Vector3d p = new Vector3d(node.getBlockPos().getX()+.5,node.getBlockPos().getY()+.5,node.getBlockPos().getZ()+.5); if (Sable.HELPER.getContainingClient(node) instanceof ClientSubLevel sub) sub.renderPose().transformPosition(p); return p; }
    private static void one(final WhistleBlockEntity node, final SoundEvent sound, final float pitch) {
        final Vector3d p = pos(node);
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.BLOCKS, .9f, pitch,
                SoundInstance.createUnseededRandom(), p.x, p.y, p.z));
    }
    private static int scaledTicks(final int ticks, final float pitch) {
        if (ticks <= 0) return 0;
        return Math.max(1, Math.round(ticks / Math.max(0.25f, pitch)));
    }
    private static final class Audio {
        private boolean active; private boolean initialized; private int pulseCount; private Loop loop;
        private float sessionPitch = 1f;
        private final Set<Loop> loops = Collections.newSetFromMap(new IdentityHashMap<>());
        void update(final WhistleBlockEntity node) {
            final boolean next = node.isActive();
            if (node.isLong() || node.isHorn()) {
                if (next && !active) {
                    sessionPitch = node.pitch();
                    final Profile profile = profile(node);
                    if (node.isHorn()) startHorn(node, profile);
                    else {
                        one(node, profile.start(), sessionPitch);
                        loop = new Loop(node, profile.loop(), .8f, sessionPitch, false, 0, 0, 0, null, null);
                        loops.add(loop);
                        Minecraft.getInstance().getSoundManager().playDelayed(loop, scaledTicks(profile.startDelayTicks(), sessionPitch));
                    }
                } else if (!next && active) {
                    one(node, profile(node).stop(), sessionPitch);
                    stopAllLoops();
                }
                active = next;
            } else {
                if (!initialized) { pulseCount = node.pulseCount(); initialized = true; }
                else if (node.pulseCount() != pulseCount) {
                    one(node, ModSounds.SHORTWHISLE.get(), node.pitch());
                    pulseCount = node.pulseCount();
                }
                active = node.isActive();
            }
        }
        private void startHorn(final WhistleBlockEntity node, final Profile profile) {
            final int warmupTicks = scaledTicks(10, sessionPitch);
            final Loop warmStart = new Loop(node, profile.start(), 0f, sessionPitch, true, 0, 0, warmupTicks, this::forget, null);
            final Loop warmLoop = new Loop(node, profile.loop(), 0f, sessionPitch, true, 0, 0, warmupTicks, this::forget, null);
            loops.add(warmStart);
            loops.add(warmLoop);
            Minecraft.getInstance().getSoundManager().play(warmStart);
            Minecraft.getInstance().getSoundManager().play(warmLoop);

            one(node, profile.start(), sessionPitch);
            loop = new Loop(node, profile.loop(), .8f, sessionPitch, false, scaledTicks(profile.cycleTicks(), sessionPitch),
                    scaledTicks(profile.overlapTicks(), sessionPitch), 0, this::forget, () -> queueNext(node, profile));
            loops.add(loop);
            Minecraft.getInstance().getSoundManager().playDelayed(loop, scaledTicks(profile.startDelayTicks(), sessionPitch));
        }

        private void queueNext(final WhistleBlockEntity node, final Profile profile) {
            if (!active || node.isRemoved() || !node.isActive()) return;
            final Loop next = new Loop(node, profile.loop(), .8f, sessionPitch, false,
                    scaledTicks(profile.cycleTicks(), sessionPitch),
                    scaledTicks(profile.overlapTicks(), sessionPitch), 0, this::forget, () -> queueNext(node, profile));
            loops.add(next);
            Minecraft.getInstance().getSoundManager().queueTickingSound(next);
        }

        private void forget(final Loop finished) {
            loops.remove(finished);
            if (loop == finished) loop = null;
        }

        private void stopAllLoops() {
            for (final Loop current : Set.copyOf(loops)) stopLoop(current);
            loops.clear();
            loop = null;
        }

        void stop() { stopAllLoops(); }
    }
    private static Profile profile(final WhistleBlockEntity node) {
        if (node.isSteamHorn()) return new Profile(ModSounds.STEAMHORN_START.get(), ModSounds.STEAMHORN_LOOP.get(), ModSounds.STEAMHORN_STOP.get(), 64, 25, 2);
        if (node.isHorn()) return new Profile(ModSounds.HORN_START.get(), ModSounds.HORN_LOOP.get(), ModSounds.HORN_STOP.get(), 31, 69, 2);
        return new Profile(ModSounds.LONGWHISLE_START.get(), ModSounds.LONGWHISLE_LOOP.get(), ModSounds.LONGWHISLE_STOP.get(), 30, 0, 0);
    }
    private record Profile(SoundEvent start, SoundEvent loop, SoundEvent stop, int startDelayTicks,
                           int cycleTicks, int overlapTicks) { }
    private static void stopLoop(final Loop loop) {
        if (loop == null) return;
        loop.cancel();
        Minecraft.getInstance().getSoundManager().stop(loop);
    }
    private static final class Loop extends AbstractTickableSoundInstance {
        private final WhistleBlockEntity node;
        private final boolean warmup;
        private final int cycleTicks;
        private final int overlapTicks;
        private final int warmupTicks;
        private final Consumer<Loop> finished;
        private final Runnable restart;
        private final float baseVolume;
        private int ageTicks;
        private boolean restartQueued;
        Loop(final WhistleBlockEntity node, final SoundEvent sound, final float volume, final float pitch,
             final boolean warmup, final int cycleTicks, final int overlapTicks, final int warmupTicks,
             final Consumer<Loop> finished, final Runnable restart) {
            super(sound, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.node=node; this.warmup=warmup; this.cycleTicks=cycleTicks; this.overlapTicks=overlapTicks;
            this.warmupTicks=warmupTicks; this.finished=finished; this.restart=restart; this.baseVolume=volume;
            looping=!warmup && cycleTicks == 0; attenuation=Attenuation.LINEAR; this.volume=volume; this.pitch=pitch; updatePos();
        }
        @Override public boolean canPlaySound() { return !isStopped() && !node.isRemoved() && node.isActive(); }
        @Override public boolean canStartSilent() { return warmup; }
        @Override public void tick() {
            if (!canPlaySound()) { stop(); return; }
            updatePos();
            if (warmup) {
                if (++ageTicks >= warmupTicks) { stop(); if (finished != null) finished.accept(this); }
                return;
            }
            if (cycleTicks == 0) return;
            ageTicks++;
            if (!restartQueued && ageTicks >= cycleTicks - overlapTicks) {
                restartQueued = true;
                if (restart != null) restart.run();
            }
            if (restartQueued) {
                final int fadeTicks = Math.max(1, overlapTicks);
                this.volume = baseVolume * Math.max(0f, Math.min(1f,
                        (cycleTicks - ageTicks) / (float) fadeTicks));
            }
            if (ageTicks >= cycleTicks) { stop(); if (finished != null) finished.accept(this); }
        }
        void cancel() { stop(); }
        private void updatePos() { final Vector3d p=pos(node); x=p.x;y=p.y;z=p.z; }
    }
}
