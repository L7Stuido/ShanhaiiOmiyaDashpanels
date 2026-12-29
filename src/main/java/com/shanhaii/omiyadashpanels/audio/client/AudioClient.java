package com.shanhaii.omiyadashpanels.audio.client;

import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.audio.AudioFiles;
import com.shanhaii.omiyadashpanels.audio.AudioPacket;
import com.shanhaii.omiyadashpanels.audio.AudioReferences;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static com.shanhaii.omiyadashpanels.audio.AudioPacket.*;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class AudioClient {
    private static final ThreadPoolExecutor IO = worker("omiya-audio-client");
    private static final long LIFE = TimeUnit.MINUTES.toNanos(5);
    private static final Path CACHE = FMLPaths.GAMEDIR.get().resolve("omiya_vehicle_cache/audio-v1");
    private static AudioClient current;
    private final ClientPacketListener connection;
    private final Map<String, Job> downloads = new LinkedHashMap<>();
    private final Map<String, Job> uploads = new LinkedHashMap<>();
    private final Set<String> scanning = new HashSet<>();
    private final Map<String, Long> checked = new LinkedHashMap<>();
    private Job downloading, uploading;

    private static final class Job {
        final String blueprint, hash;
        final long expires = System.nanoTime() + LIFE;
        long next, started;
        int retries;
        AudioPacket ticket;
        Transfer transfer;

        Job(String blueprint, String hash) {
            this.blueprint = blueprint;
            this.hash = hash;
        }
    }

    private AudioClient(ClientPacketListener connection) { this.connection = connection; }

    private static void connected(Consumer<AudioClient> work) {
        var mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        if (connection == null) return;
        mc.execute(() -> {
            if (mc.getConnection() != connection || !connection.hasChannel(TYPE)) return;
            if (current == null || current.connection != connection) current = new AudioClient(connection);
            work.accept(current);
        });
    }

    private boolean submit(Runnable task) {
        try {
            IO.execute(task);
            return true;
        } catch (RejectedExecutionException busy) {
            return false;
        }
    }

    private void onGameThread(Runnable work) {
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (current == this && mc.getConnection() == connection) work.run();
        });
    }

    public static void request(String hash) {
        if (!AudioFiles.valid(hash)) return;
        connected(state -> {
            if (state.downloads.size() >= AudioFiles.MAX_REFS || state.checked.getOrDefault(hash, 0L) > System.nanoTime()) return;
            state.downloads.computeIfAbsent(hash, id -> new Job("", id));
        });
    }

    public static void offer(String blueprint, Collection<String> hashes) {
        if (!AudioFiles.valid(blueprint) || hashes == null || hashes.size() > AudioFiles.MAX_REFS) return;
        var keys = new LinkedHashSet<>(hashes);
        if (keys.stream().allMatch(AudioFiles::valid)) connected(state -> state.queue(blueprint, keys));
    }

    private void queue(String blueprint, Collection<String> hashes) {
        for (String hash : hashes) {
            if (uploads.size() >= AudioFiles.MAX_REFS) return;
            uploads.computeIfAbsent(blueprint + hash, key -> new Job(blueprint, hash));
        }
    }

    public static void offerBlueprint(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > VehiclePack.MAX_BLUEPRINT) return;
        byte[] copy = bytes.clone();
        connected(state -> state.scan(null, copy));
    }

    /** The consist uploader already owns an immutable, hash-verified byte array. */
    public static void selected(String hash, byte[] bytes) {
        connected(state -> state.scan(hash, bytes));
    }

    private void scan(String known, byte[] bytes) {
        if (known != null && !scanning.add(known)) return;
        if (!submit(() -> {
            try {
                String id = known == null ? AudioFiles.sha(bytes) : known;
                var refs = AudioReferences.scan(bytes);
                if (!refs.isEmpty()) onGameThread(() -> queue(id, refs));
            } catch (IOException | RuntimeException error) {
                LogUtils.getLogger().debug("无法提取走行音引用：{}", error.getMessage());
            } finally {
                if (known != null) onGameThread(() -> scanning.remove(known));
            }
        })) scanning.remove(known);
    }

    public static void upload(String blueprint, Map<String, byte[]> files) {
        if (!AudioFiles.valid(blueprint) || files == null || files.size() > AudioFiles.MAX_REFS) return;
        long size = 0;
        var copy = new LinkedHashMap<String, byte[]>();
        for (var entry : files.entrySet()) {
            byte[] data = entry.getValue();
            if (!AudioFiles.valid(entry.getKey()) || data == null || data.length > AudioFiles.MAX_FILE) return;
            size += data.length;
            if (size > AudioFiles.MAX_PROJECT) return;
            copy.put(entry.getKey(), data.clone());
        }
        connected(state -> state.submit(() -> {
            try {
                for (var entry : copy.entrySet()) AudioFiles.store(CACHE, entry.getKey(), entry.getValue());
                state.onGameThread(() -> state.queue(blueprint, copy.keySet()));
            } catch (IOException ex) {
                LogUtils.getLogger().warn("走行音缓存写入失败：{}", ex.getMessage());
            }
        }));
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var state = current;
        if (state == null || state.connection != Minecraft.getInstance().getConnection()) return;
        long now = System.nanoTime();
        if (state.uploading == null) state.start(state.uploads, now);
        else if (now - state.uploading.started > TIMEOUT) state.finish(state.uploading, true);
        if (state.downloading == null) state.start(state.downloads, now);
        else if (now - state.downloading.started > TIMEOUT) state.finish(state.downloading, true);
    }

    private void start(Map<String, Job> jobs, long now) {
        var it = jobs.values().iterator();
        while (it.hasNext()) {
            var job = it.next();
            if (now >= job.expires) { it.remove(); continue; }
            if (now < job.next) continue;
            job.started = now;
            if (job.blueprint.isEmpty()) downloading = job;
            else uploading = job;
            if (!submit(() -> {
                byte[] bytes;
                try { bytes = AudioFiles.read(CACHE, job.hash); }
                catch (IOException missing) { bytes = null; }
                byte[] local = bytes;
                onGameThread(() -> {
                    if (job.started != now) return;
                    if (job == downloading && local != null) {
                        remember(job.hash);
                        finish(job, false);
                    } else if (job == uploading && local == null) {
                        finish(job, true);
                    } else if (job == uploading || job == downloading) {
                        job.ticket = AudioPacket.start(job.hash, job.blueprint, local == null ? 0 : local.length);
                        if (local != null) job.transfer = new Transfer(job.ticket, local);
                        PacketDistributor.sendToServer(job.ticket);
                    }
                });
            })) finish(job, true);
            return;
        }
    }

    private void remember(String hash) {
        checked.put(hash, System.nanoTime() + TimeUnit.SECONDS.toNanos(10));
        if (checked.size() > AudioFiles.MAX_REFS) checked.remove(checked.keySet().iterator().next());
    }

    private void finish(Job job, boolean retry) {
        boolean upload = !job.blueprint.isEmpty();
        if (upload) uploading = null;
        else downloading = null;
        job.transfer = null;
        job.ticket = null;
        if (retry) {
            job.next = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.min(10000, 500L << Math.min(job.retries++, 5)));
        } else {
            (upload ? uploads : downloads).remove(job.blueprint + job.hash);
        }
    }

    public static void receive(AudioPacket packet) {
        var state = current;
        if (state == null || state.connection != Minecraft.getInstance().getConnection()) return;
        Job job = packet.blueprint().isEmpty() ? state.downloading : state.uploading;
        if (job == null || job.ticket == null || !job.ticket.same(packet)) return;
        job.started = System.nanoTime();
        switch (packet.op()) {
            case RETRY -> state.finish(job, true);
            case DENIED, DONE -> state.finish(job, false);
            case NEXT -> {
                if (job == state.uploading && job.transfer.accepts(packet))
                    job.transfer.send(PacketDistributor::sendToServer);
            }
            case DATA -> {
                if (job != state.downloading) return;
                if (job.transfer == null) {
                    if (packet.offset() != 0) return;
                    job.transfer = new Transfer(job.ticket, new byte[packet.size()]);
                }
                var transfer = job.transfer;
                if (!transfer.accepts(packet)) {
                    state.finish(job, true);
                    return;
                }
                transfer.accept(packet, PacketDistributor::sendToServer);
                if (!transfer.complete()) return;
                job.ticket = null;
                if (!state.submit(() -> {
                    try {
                        AudioFiles.store(CACHE, job.hash, transfer.buffer);
                        state.onGameThread(() -> {
                            if (job.transfer != transfer) return;
                            state.remember(job.hash);
                            state.finish(job, false);
                        });
                    } catch (IOException bad) {
                        state.onGameThread(() -> {
                            if (job.transfer == transfer) state.finish(job, true);
                        });
                    }
                })) state.finish(job, true);
            }
            default -> {}
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        current = null;
        IO.getQueue().clear();
    }
}
