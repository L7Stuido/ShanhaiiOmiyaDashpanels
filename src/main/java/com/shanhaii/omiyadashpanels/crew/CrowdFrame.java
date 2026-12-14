package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Nearby visual passengers. Ground coordinates use block + fraction to retain precision far from spawn. */
public record CrowdFrame(long tick, List<Person> people) implements CustomPacketPayload {
    public static final Type<CrowdFrame> TYPE = new Type<>(ReverserAddon.path("crowd"));
    public static Consumer<CrowdFrame> receive = frame -> {};
    public record Person(int id, BlockPos anchor, Vec3 offset, float yaw, float sit, boolean riding) {}
    private static final StreamCodec<RegistryFriendlyByteBuf,CrowdFrame> CODEC = StreamCodec.of((b,f) -> {
        b.writeLong(f.tick);
        b.writeVarInt(f.people.size());
        for (var p : f.people) {
            b.writeInt(p.id);
            b.writeBlockPos(p.anchor);
            b.writeFloat((float)p.offset.x);
            b.writeFloat((float)p.offset.y);
            b.writeFloat((float)p.offset.z);
            b.writeFloat(p.yaw);
            b.writeByte(Math.round(p.sit*100));
            b.writeBoolean(p.riding);
        }
    }, b -> {
        long tick = b.readLong();
        int count = b.readVarInt();
        if (count<0 || count>4096) throw new IllegalArgumentException();
        var people = new ArrayList<Person>(count);
        for (int i=0; i<count; i++) {
            people.add(new Person(b.readInt(),b.readBlockPos(),new Vec3(b.readFloat(),b.readFloat(),b.readFloat()),
                    b.readFloat(),b.readUnsignedByte()/100f,b.readBoolean()));
        }
        return new CrowdFrame(tick,people);
    });

    @Override public Type<CrowdFrame> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("platform_1").optional().playToClient(TYPE,CODEC,
                (frame,ctx) -> ctx.enqueueWork(() -> receive.accept(frame)));
    }
}
