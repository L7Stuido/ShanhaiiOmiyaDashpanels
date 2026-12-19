package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.UUID;
import java.util.function.Consumer;

/** A single self-contained snapshot also lets late observers join a running animation. */
public record CrewFrame(UUID body, BlockPos anchor, BlockPos tail, long tick, int facing, int side, float power, float brake,
                        long point, long rise, long open, long close, long depart, long board, long alight,
                        int passenger, int flags) implements CustomPacketPayload {
    // Keep the original packet size and the low occupancy bits for older observers.
    public int occupied() { return flags & 255; }
    public Uniforms uniforms() { return Uniforms.unpack(flags >>> 8); }

    static int flags(int occupied, Uniforms uniforms) {
        return occupied | uniforms.packed() << 8;
    }

    public static final Type<CrewFrame> TYPE = new Type<>(ReverserAddon.path("crew_motion"));
    public static Consumer<CrewFrame> receive = frame -> {};
    private static final StreamCodec<RegistryFriendlyByteBuf, CrewFrame> CODEC = StreamCodec.of((b,f) -> {
        b.writeUUID(f.body);
        b.writeBlockPos(f.anchor);
        b.writeBlockPos(f.tail);
        b.writeLong(f.tick);
        b.writeByte(f.facing);
        b.writeByte(f.side);
        b.writeFloat(f.power);
        b.writeFloat(f.brake);
        b.writeLong(f.point);
        b.writeLong(f.rise);
        b.writeLong(f.open);
        b.writeLong(f.close);
        b.writeLong(f.depart);
        b.writeLong(f.board);
        b.writeLong(f.alight);
        b.writeInt(f.passenger);
        b.writeInt(f.flags);
    }, b -> new CrewFrame(b.readUUID(),b.readBlockPos(),b.readBlockPos(),b.readLong(),b.readByte(),b.readByte(),
            b.readFloat(),b.readFloat(),b.readLong(),b.readLong(),b.readLong(),b.readLong(),b.readLong(),
            b.readLong(),b.readLong(),b.readInt(),b.readInt()));

    @Override public Type<CrewFrame> type() { return TYPE; }

    /** Additional local geometry only for trains that need it. Legacy TN frames keep the original codec. */
    public record Placed(UUID train, CrewFrame motion, CabinDuty driver, CabinDuty guard, UUID rearBody,
                         int rearFacing) implements CustomPacketPayload {
        public static final Type<Placed> TYPE = new Type<>(ReverserAddon.path("crew_placed"));
        public static Consumer<Placed> receive = packet -> {};
        private static final StreamCodec<RegistryFriendlyByteBuf, Placed> CODEC = StreamCodec.of((buf,p) -> {
            buf.writeUUID(p.train);
            CrewFrame.CODEC.encode(buf,p.motion);
            buf.writeNullable(p.driver,(b,c) -> c.write(b));
            buf.writeNullable(p.guard,(b,c) -> c.write(b));
            buf.writeUUID(p.rearBody);
            buf.writeByte(p.rearFacing);
        }, buf -> new Placed(buf.readUUID(),CrewFrame.CODEC.decode(buf),buf.readNullable(CabinDuty::read),
                buf.readNullable(CabinDuty::read),buf.readUUID(),buf.readByte()));

        @Override public Type<Placed> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PlatformPlan.register(event);
        CabinPlan.register(event);
        CrowdFrame.register(event);
        CrowdPlan.register(event);
        FiremanFrame.register(event);
        event.registrar("crew_placed_1").optional().playToClient(Placed.TYPE, Placed.CODEC,
                (packet,ctx) -> ctx.enqueueWork(() -> Placed.receive.accept(packet)));
        event.registrar("crew_1").optional().playToClient(TYPE, CODEC,
                (frame,ctx) -> ctx.enqueueWork(() -> receive.accept(frame)));
    }
}
