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
public record CrowdFrame(long tick, List<Person> people, List<Visual> visuals) implements CustomPacketPayload {
    public static final Type<CrowdFrame> TYPE = new Type<>(ReverserAddon.path("crowd_v2"));
    // 32,768 slots × 17 bytes plus 4,096 summaries and 4,096 detailed actors fit below 1 MiB.
    static final int SLOT_BUDGET = 32768;
    public static Consumer<CrowdFrame> receive = frame -> {};
    public CrowdFrame(long tick, List<Person> people) { this(tick, people, List.of()); }

    /** Stable per-anchor identifier for legacy clients. Server-side visibility state uses the full key. */
    public static int groupId(BlockPos anchor, boolean riding) {
        long value = anchor.asLong() ^ (riding ? 0x9e3779b97f4a7c15L : 0L);
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        value ^= value >>> 31;
        return (int)(value ^ (value >>> 32));
    }

    /** Aggregate ordinary passengers. The client generates their visible models. */
    public record Slot(Vec3 point, float yaw, boolean seated) {}
    public record Visual(int id, BlockPos anchor, Vec3 min, Vec3 max, int count, int seated,
                         boolean riding, long seed, List<Slot> slots, int doorMask) {
        public Visual(int id,BlockPos anchor,Vec3 min,Vec3 max,int count,int seated,
                      boolean riding,long seed) {
            this(id,anchor,min,max,count,seated,riding,seed,List.of(),0);
        }
        Visual withoutSlots() { return new Visual(id,anchor,min,max,count,seated,riding,seed,List.of(),doorMask); }
    }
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
        b.writeVarInt(f.visuals.size());
        for (var v : f.visuals) {
            b.writeInt(v.id);
            b.writeBlockPos(v.anchor);
            b.writeFloat((float)v.min.x);
            b.writeFloat((float)v.min.y);
            b.writeFloat((float)v.min.z);
            b.writeFloat((float)v.max.x);
            b.writeFloat((float)v.max.y);
            b.writeFloat((float)v.max.z);
            b.writeVarInt(v.count);
            b.writeVarInt(v.seated);
            b.writeBoolean(v.riding);
            b.writeLong(v.seed);
            b.writeVarInt(v.doorMask);
            b.writeVarInt(v.slots.size());
            for (var slot:v.slots) {
                b.writeFloat((float)slot.point.x);
                b.writeFloat((float)slot.point.y);
                b.writeFloat((float)slot.point.z);
                b.writeFloat(slot.yaw);
                b.writeBoolean(slot.seated);
            }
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
        int visualCount = b.readVarInt();
        if (visualCount<0 || visualCount>4096) throw new IllegalArgumentException();
        var visuals = new ArrayList<Visual>(visualCount);
        int remainingSlots = SLOT_BUDGET;
        for (int i=0; i<visualCount; i++) {
            int id=b.readInt();
            BlockPos anchor=b.readBlockPos();
            var min=new Vec3(b.readFloat(),b.readFloat(),b.readFloat());
            var max=new Vec3(b.readFloat(),b.readFloat(),b.readFloat());
            int amount=b.readVarInt();
            int seated=b.readVarInt();
            boolean riding=b.readBoolean();
            long seed=b.readLong();
            int doorMask=b.readVarInt();
            int slotsCount=b.readVarInt();
            if (slotsCount<0 || slotsCount>remainingSlots) throw new IllegalArgumentException();
            remainingSlots -= slotsCount;
            var slots=new ArrayList<Slot>(slotsCount);
            for (int slot=0;slot<slotsCount;slot++)
                slots.add(new Slot(new Vec3(b.readFloat(),b.readFloat(),b.readFloat()),b.readFloat(),b.readBoolean()));
            if (amount<0 || amount>4096 || seated<0 || seated>amount) throw new IllegalArgumentException();
            visuals.add(new Visual(id,anchor,min,max,amount,seated,riding,seed,slots,doorMask));
        }
        return new CrowdFrame(tick,people,visuals);
    });

    @Override public Type<CrowdFrame> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("platform_1").optional().playToClient(TYPE,CODEC,
                (frame,ctx) -> ctx.enqueueWork(() -> receive.accept(frame)));
    }
}
