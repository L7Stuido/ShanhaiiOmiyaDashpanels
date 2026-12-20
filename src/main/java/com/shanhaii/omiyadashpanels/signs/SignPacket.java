package com.shanhaii.omiyadashpanels.signs;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

import static com.shanhaii.omiyadashpanels.signs.SignStrip.*;

/** One consist per message. A null strip updates only movement/light, version zero releases the body. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public record SignPacket(ResourceLocation dimension, List<UUID> bodies, long sequence, long version,
                         Motion motion, boolean lit, SignStrip strip) implements CustomPacketPayload {
    static final Type<SignPacket> TYPE = new Type<>(ReverserAddon.path("vehicle_signs"));
    static Consumer<SignPacket> receive = ignored -> {};
    static final int GROUP_SIZE = 512;
    static final StreamCodec<RegistryFriendlyByteBuf,SignPacket> CODEC = StreamCodec.of(SignPacket::write, SignPacket::read);

    @Override public Type<SignPacket> type() { return TYPE; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("vehicle_signs_1").optional().playToClient(TYPE,CODEC,
                (packet,ctx) -> ctx.enqueueWork(() -> receive.accept(packet)));
    }

    private static void write(RegistryFriendlyByteBuf buf, SignPacket packet) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeVarInt(packet.bodies.size());
        for (UUID body : packet.bodies) buf.writeUUID(body);
        buf.writeLong(packet.sequence);
        buf.writeLong(packet.version);
        buf.writeFloat(packet.motion.from());
        buf.writeVarInt(packet.motion.target());
        buf.writeLong(packet.motion.tick());
        buf.writeVarInt(packet.motion.duration());
        buf.writeBoolean(packet.lit);
        buf.writeBoolean(packet.strip != null);
        if (packet.strip == null) return;
        buf.writeUUID(packet.strip.run());
        buf.writeVarInt(packet.strip.revision());
        writeFace(buf,packet.strip.code());
        buf.writeVarInt(packet.strip.stops().size());
        for (Stop stop : packet.strip.stops()) {
            buf.writeVarInt(stop.step());
            buf.writeUUID(stop.station());
            writeFace(buf,stop.face());
        }
    }

    private static SignPacket read(RegistryFriendlyByteBuf buf) {
        var dimension = buf.readResourceLocation();
        int n = bounded(buf,GROUP_SIZE);
        var bodies = new ArrayList<UUID>(n);
        for (int i=0; i<n; i++) bodies.add(buf.readUUID());
        long sequence = buf.readLong(), version = buf.readLong();
        var motion = new Motion(buf.readFloat(),bounded(buf,MAX_STOPS+FIXED),buf.readLong(),bounded(buf,100000));
        boolean lit = buf.readBoolean();
        SignStrip strip = null;
        if (buf.readBoolean()) {
            var run = buf.readUUID();
            int revision = buf.readVarInt();
            var code = readFace(buf);
            int count = bounded(buf,MAX_STOPS+1);
            var stops = new ArrayList<Stop>(count);
            for (int i=0; i<count; i++) stops.add(new Stop(buf.readVarInt(),buf.readUUID(),readFace(buf)));
            strip = new SignStrip(run,revision,code,List.copyOf(stops));
        }
        return new SignPacket(dimension,List.copyOf(bodies),sequence,version,motion,lit,strip);
    }

    private static int bounded(RegistryFriendlyByteBuf buf, int max) {
        int result = buf.readVarInt();
        if (result < 0 || result > max) throw new IllegalArgumentException("Invalid vehicle sign data");
        return result;
    }

    private static void writeFace(RegistryFriendlyByteBuf buf, Face face) {
        buf.writeUtf(face.local(),MAX_TEXT);
        buf.writeUtf(face.latin(),MAX_TEXT);
        buf.writeByte(face.image());
    }

    private static Face readFace(RegistryFriendlyByteBuf buf) {
        return new Face(buf.readUtf(MAX_TEXT),buf.readUtf(MAX_TEXT),buf.readUnsignedByte());
    }

    record Display(long sequence, long version, Motion motion, boolean lit, SignStrip strip) {}

    /** Per client world. Old hand-offs cannot overwrite newer ones, even after an uncouple. */
    static final class Receiver {
        private final Map<UUID,Display> active = new HashMap<>();
        private final Map<UUID,SignPacket> pending = new HashMap<>();
        private final LinkedHashMap<UUID,Long> released = new LinkedHashMap<>();

        Display get(UUID body) { return active.get(body); }

        void accept(SignPacket packet) {
            for (UUID id : packet.bodies) {
                Display before = active.get(id);
                if (before != null && before.sequence >= packet.sequence) continue;
                if (packet.sequence <= released.getOrDefault(id,0L)) continue;
                if (packet.version == 0) {
                    active.remove(id);
                    var queued = pending.get(id);
                    if (queued != null && queued.sequence <= packet.sequence) pending.remove(id);
                    released.put(id,packet.sequence);
                    if (released.size()>2048) released.pollFirstEntry();
                    continue;
                }
                SignStrip strip = packet.strip;
                if (strip == null && before != null && before.version == packet.version) strip = before.strip;
                if (strip == null) {
                    var waiting = pending.get(id);
                    if (waiting == null || waiting.sequence < packet.sequence) pending.put(id,packet);
                    continue;
                }
                var waiting = pending.get(id);
                released.remove(id);
                if (waiting != null && waiting.sequence > packet.sequence && waiting.version == packet.version) {
                    active.put(id,new Display(waiting.sequence,waiting.version,waiting.motion,waiting.lit,strip));
                } else {
                    active.put(id,new Display(packet.sequence,packet.version,packet.motion,packet.lit,strip));
                }
                if (waiting != null && (waiting.version == packet.version || waiting.sequence <= packet.sequence))
                    pending.remove(id);
            }
        }
    }
}
