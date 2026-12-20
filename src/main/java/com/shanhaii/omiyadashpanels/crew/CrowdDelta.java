package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static com.shanhaii.omiyadashpanels.crew.CrowdPlan.*;

/** Ordered membership plus changed v3 rows. Every heartbeat still advances the local simulation. */
public record CrowdDelta(long baseTick, int[] stations, int[] cars, boolean keepTargets,
                         CrowdPlan changes) implements CustomPacketPayload {
    static final Type<CrowdDelta> TYPE = new Type<>(ReverserAddon.path("crowd_v4"));
    public static Consumer<CrowdDelta> receive = delta -> {};

    // Two low bits select the reference. The remaining bits index the list of the same kind.
    static final int INLINE = 0;
    static final int UNCHANGED = 1;
    static final int PREVIOUS_LAYOUT = 2;
    static final int SHARED_LAYOUT = 3;

    static final StreamCodec<RegistryFriendlyByteBuf,CrowdDelta> CODEC = StreamCodec.of((buf, packet) -> {
        buf.writeLong(packet.baseTick);
        buf.writeVarIntArray(packet.stations);
        buf.writeVarIntArray(packet.cars);
        buf.writeBoolean(packet.keepTargets);
        CrowdPlan.CODEC.encode(buf, packet.changes);
    }, buf -> new CrowdDelta(buf.readLong(), buf.readVarIntArray(MAX_GROUPS), buf.readVarIntArray(MAX_GROUPS),
            buf.readBoolean(), CrowdPlan.CODEC.decode(buf)));

    @Override public Type<CrowdDelta> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("platform_1").optional().playToClient(TYPE, CODEC,
                (packet, ctx) -> ctx.enqueueWork(() -> receive.accept(packet)));
    }

    /** Null entries preserve wire indices if a client entered without the preceding layout. */
    public static final class Receiver {
        private long tick = Long.MIN_VALUE;
        private List<Station> stations = List.of();
        private List<Coach> cars = List.of();
        private List<PlatformPhotography> targets = List.of();

        public CrowdPlan apply(CrowdDelta packet) {
            CrowdPlan changes = packet.changes;
            if (changes.tick() <= tick) return null;
            boolean continuous = packet.baseTick == tick;
            stations = restore(packet.stations, changes.stations(), continuous ? stations : List.of());
            cars = restore(packet.cars, changes.cars(), continuous ? cars : List.of());
            if (!packet.keepTargets || !continuous) targets = changes.targets();
            tick = changes.tick();
            return new CrowdPlan(tick, available(stations), available(cars), targets);
        }

        private static <T extends Row<T>> List<T> restore(int[] refs, List<T> changed, List<T> prior) {
            var result = new ArrayList<T>(refs.length);
            int next = 0;
            for (int ref : refs) {
                int mode = ref & 3;
                int index = ref >>> 2;
                if (index >= MAX_GROUPS || mode == SHARED_LAYOUT && index >= result.size())
                    throw new IllegalArgumentException("Invalid crowd reference");
                T previous = index < prior.size() ? prior.get(index) : null;
                if (mode == UNCHANGED) {
                    result.add(previous);
                    continue;
                }
                if (next >= changed.size()) throw new IllegalArgumentException("Missing crowd row");
                T row = changed.get(next++);
                if (mode == INLINE) {
                    if (row.layout() == null) throw new IllegalArgumentException("Missing crowd layout");
                    result.add(row);
                } else {
                    T source = mode == SHARED_LAYOUT ? result.get(index) : previous;
                    result.add(source == null ? null : row.withLayoutOf(source));
                }
            }
            if (next != changed.size()) throw new IllegalArgumentException("Unused crowd rows");
            return result;
        }

        private static <T> List<T> available(List<T> list) {
            return list.contains(null) ? list.stream().filter(Objects::nonNull).toList() : list;
        }
    }
}
