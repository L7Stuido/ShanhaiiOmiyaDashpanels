package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.registry.ModSounds;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.Map;

/** Client-only three-stage emergency exhaust audio whose source follows the free hose head. */
public final class BpConnectorClientAudio {
    private static final int LOOP_DELAY_TICKS = 6;
    private static final int LEAK_PARTICLE_INTERVAL_TICKS = 2;
    private static final int LEAK_PARTICLES_PER_BURST = 1;
    private static final Map<BpConnectorBlockEntity, ValveAudio> VALVE_AUDIO = new IdentityHashMap<>();

    private BpConnectorClientAudio() { }

    public static void tick(final BpConnectorBlockEntity connector) {
        if (connector.isRemoved()) {
            remove(connector);
            return;
        }
        VALVE_AUDIO.computeIfAbsent(connector, ignored -> new ValveAudio()).update(connector);
        spawnLeakParticles(connector);
    }

    public static void remove(final BpConnectorBlockEntity connector) {
        final ValveAudio audio = VALVE_AUDIO.remove(connector);
        if (audio != null) audio.stop();
    }

    private static void playOneShot(final BpConnectorBlockEntity connector, final SoundEvent sound, final float volume) {
        final Vector3d position = worldPosition(connector);
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.BLOCKS,
                volume, 1.0F, SoundInstance.createUnseededRandom(), position.x, position.y, position.z));
    }

    /** Converts a local Sable block position to the client-visible world position. */
    private static Vector3d worldPosition(final BpConnectorBlockEntity connector) {
        var p=cn.wanggong.railbrakes.BpHose.visible(connector)?cn.wanggong.railbrakes.BpHose.head(connector,1):cn.wanggong.railbrakes.BpHose.anchor(connector,1);
        return new Vector3d(p.x,p.y,p.z);
    }

    /** Emits visual exhaust in the root client world so it follows a moving Sable vehicle. */
    private static void spawnLeakParticles(final BpConnectorBlockEntity connector) {
        if (!connector.isValveLeakActive()) return;
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        if (minecraft.level.getGameTime() % LEAK_PARTICLE_INTERVAL_TICKS != 0) return;

        final Vector3d origin = worldPosition(connector);
        final var valveDirection = cn.wanggong.railbrakes.BpHose.outward(connector,1);
        final double nozzleX = origin.x;
        final double nozzleY = origin.y;
        final double nozzleZ = origin.z;
        for (int i = 0; i < LEAK_PARTICLES_PER_BURST; i++) {
            final double spreadX = (minecraft.level.random.nextDouble() - 0.5) * 0.07;
            final double spreadZ = (minecraft.level.random.nextDouble() - 0.5) * 0.07;
            final double outward = 0.015 + minecraft.level.random.nextDouble() * 0.02;
            final Particle particle = minecraft.particleEngine.createParticle(ParticleTypes.CLOUD,
                    nozzleX + spreadX, nozzleY, nozzleZ + spreadZ, 0, 0, 0);
            if (particle == null) continue;
            // Cloud particles normally linger around their origin. Override that motion
            // to form a distinct, downward exhaust plume from the cock.
            particle.setParticleSpeed(
                    valveDirection.x * outward + spreadX * 0.15,
                    -0.28 - minecraft.level.random.nextDouble() * 0.08,
                    valveDirection.z * outward + spreadZ * 0.15);
            particle.scale(0.42F);
            particle.setLifetime(8 + minecraft.level.random.nextInt(5));
        }
    }

    private static final class ValveAudio {
        private boolean leaking;
        private ValveLoopSound loop;

        private void update(final BpConnectorBlockEntity connector) {
            final boolean next = connector.isValveLeakActive();
            if (next == leaking) return;
            if (leaking) {
                stopLoop(loop);
                loop = null;
                playOneShot(connector, ModSounds.EMERGENCY_STOP.get(), 0.90F);
            }
            leaking = next;
            if (!leaking) return;

            playOneShot(connector, ModSounds.EMERGENCY_START.get(), 0.95F);
            loop = new ValveLoopSound(connector);
            Minecraft.getInstance().getSoundManager().playDelayed(loop, LOOP_DELAY_TICKS);
        }

        private void stop() {
            stopLoop(loop);
            loop = null;
            leaking = false;
        }
    }

    private static void stopLoop(final ValveLoopSound loop) {
        if (loop == null) return;
        loop.cancel();
        Minecraft.getInstance().getSoundManager().stop(loop);
    }

    private static final class ValveLoopSound extends AbstractTickableSoundInstance {
        private final BpConnectorBlockEntity connector;

        private ValveLoopSound(final BpConnectorBlockEntity connector) {
            super(ModSounds.EMERGENCY_LOOP.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.connector = connector;
            this.looping = true;
            this.delay = 0;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
            this.volume = 0.84F;
            updatePosition();
        }

        @Override
        public boolean canPlaySound() {
            return !isStopped() && !connector.isRemoved() && connector.isValveLeakActive();
        }

        @Override
        public void tick() {
            if (connector.isRemoved() || !connector.isValveLeakActive()) {
                stop();
                return;
            }
            updatePosition();
        }

        private void cancel() {
            stop();
        }

        private void updatePosition() {
            final Vector3d position = worldPosition(connector);
            x = position.x;
            y = position.y;
            z = position.z;
        }
    }
}
