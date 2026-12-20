package jp.omiyalab.omiyasignals.chunk;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent;
import net.neoforged.neoforge.common.world.chunk.TicketController;

public class PhysicalTrainChunkLoader {
    private static final TicketController CONTROLLER = new TicketController(
        ResourceLocation.fromNamespaceAndPath(OmiyaSignals.MOD_ID, "physical_trains")
    );

    private final Map<TicketKey, Set<Long>> active = new HashMap<>();

    public static void register(RegisterTicketControllersEvent event) {
        event.register(CONTROLLER);
    }

    public void update(MinecraftServer server, Iterable<PhysicalTrainView> trains, int radius) {
        Map<TicketKey, Set<Long>> desired = new HashMap<>();
        Map<TicketKey, Set<Long>> centers = new HashMap<>();
        for (PhysicalTrainView train : trains) {
            ServerLevel level = server.getLevel(levelKey(train.dimension()));
            if (level == null) {
                continue;
            }
            if (com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.virtualTicket(level, train.ticketOwner())) continue;
            TicketKey key = new TicketKey(level, train.ticketOwner());
            Set<Long> chunks = desired.computeIfAbsent(key, ignored -> new HashSet<>());
            Set<Long> trainCenters = centers.computeIfAbsent(key, ignored -> new HashSet<>());
            addAround(chunks, trainCenters, train.x(), train.z(), radius);
            addAround(chunks, trainCenters, train.headX(), train.headZ(), radius);
            addAround(chunks, trainCenters, train.tailX(), train.tailZ(), radius);
            for (var car : train.cars()) {
                addAround(chunks, trainCenters, car.x(), car.z(), radius);
                addAround(chunks, trainCenters, car.frontX(), car.frontZ(), radius);
                addAround(chunks, trainCenters, car.backX(), car.backZ(), radius);
            }
        }

        for (Map.Entry<TicketKey, Set<Long>> current : active.entrySet()) {
            Set<Long> keep = desired.getOrDefault(current.getKey(), Set.of());
            for (long chunk : current.getValue()) {
                if (!keep.contains(chunk)) {
                    setTicket(current.getKey(), chunk, false);
                }
            }
        }
        for (Map.Entry<TicketKey, Set<Long>> target : desired.entrySet()) {
            Set<Long> existing = active.getOrDefault(target.getKey(), Set.of());
            for (long chunk : target.getValue()) {
                if (!existing.contains(chunk)) {
                    setTicket(target.getKey(), chunk, true);
                }
            }
        }

        active.clear();
        desired.forEach((key, chunks) -> active.put(key, new HashSet<>(chunks)));
    }

    public void clear() {
        active.forEach((key, chunks) -> chunks.forEach(chunk -> setTicket(key, chunk, false)));
        active.clear();
    }

    private void addAround(Set<Long> chunks, Set<Long> centers, double x, double z, int radius) {
        int centerX = ((int) Math.floor(x)) >> 4;
        int centerZ = ((int) Math.floor(z)) >> 4;
        if (!centers.add(ChunkPos.asLong(centerX, centerZ))) return;
        for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
            for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
                chunks.add(ChunkPos.asLong(chunkX, chunkZ));
            }
        }
    }

    private void setTicket(TicketKey key, long packedChunk, boolean add) {
        ChunkPos chunk = new ChunkPos(packedChunk);
        CONTROLLER.forceChunk(key.level(), key.owner(), chunk.x, chunk.z, add, true);
    }

    private net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> levelKey(String dimension) {
        return net.minecraft.resources.ResourceKey.create(
            net.minecraft.core.registries.Registries.DIMENSION,
            ResourceLocation.parse(dimension)
        );
    }

    private record TicketKey(ServerLevel level, UUID owner) {
    }
}
