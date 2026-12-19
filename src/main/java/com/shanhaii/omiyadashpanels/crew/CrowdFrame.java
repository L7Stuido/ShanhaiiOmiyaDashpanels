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
    public record Person(int id, BlockPos anchor, Vec3 offset, float yaw, float sit, boolean riding, boolean settled, int action) {
        public static final int NORMAL = 0, STAFF = 1, WARN = 2, FILM = 3;

        public Person(int id, BlockPos anchor, Vec3 offset, float yaw, float sit, boolean riding, boolean settled) {
            this(id,anchor,offset,yaw,sit,riding,settled,NORMAL);
        }
        public Person(int id, BlockPos anchor, Vec3 offset, float yaw, float sit, boolean riding) {
            this(id,anchor,offset,yaw,sit,riding,riding && sit==1);
        }

        // Keep legacy photo bit 2. Bit 5 is an ordinary waiting passenger, ignored by older clients.
        int flags() {
            int state = riding ? (settled ? 3 : 1) : 0;
            if (!riding && settled) state = action==FILM ? 4 : 32;
            return state | action<<3;
        }

        static Person decode(int id, BlockPos anchor, Vec3 offset, float yaw, float sit, int flags) {
            boolean riding = (flags & 1) != 0;
            // A fully seated rider in an old snapshot is also at rest.
            boolean settled = riding ? (flags & 2) != 0 || sit==1 : (flags & 36) != 0;
            int action = (flags>>>3)&3;
            if (!riding && (flags & 4)!=0 && action==NORMAL) action=FILM;
            return new Person(id,anchor,offset,yaw,sit,riding,settled,action);
        }
    }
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
            b.writeByte(p.flags());
        }
    }, b -> {
        long tick = b.readLong();
        int count = b.readVarInt();
        if (count<0 || count>4096) throw new IllegalArgumentException();
        var people = new ArrayList<Person>(count);
        for (int i=0; i<count; i++) {
            people.add(Person.decode(b.readInt(),b.readBlockPos(),new Vec3(b.readFloat(),b.readFloat(),b.readFloat()),
                    b.readFloat(),b.readUnsignedByte()/100f,b.readUnsignedByte()));
        }
        return new CrowdFrame(tick,people);
    });

    @Override public Type<CrowdFrame> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("platform_1").optional().playToClient(TYPE,CODEC,
                (frame,ctx) -> ctx.enqueueWork(() -> receive.accept(frame)));
    }
}
