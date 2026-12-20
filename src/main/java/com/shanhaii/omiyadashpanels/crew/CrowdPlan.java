package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

/** One nearby traffic snapshot. Layouts are sent on entry, after edits and on staggered refresh. */
public record CrowdPlan(long tick, List<Station> stations, List<Coach> cars,
                        List<PlatformPhotography> targets) implements CustomPacketPayload {
    static final Type<CrowdPlan> TYPE = new Type<>(ReverserAddon.path("crowd_v3"));
    static final int MAX_GROUPS = 512;
    public static Consumer<CrowdPlan> receive = frame -> {};

    interface Row<T> {
        BlockPos anchor();
        Object layout();
        int layoutBytes();
        T withLayoutOf(T source);
    }

    record Station(BlockPos anchor, UUID station, int count, long arrivals, int board, int alight,
                   PlatformPlan layout) implements Row<Station> {
        public int layoutBytes() { return 32 + 9 * layout.areas().size(); }
        public Station withLayoutOf(Station source) {
            return new Station(anchor, station, count, arrivals, board, alight, source == null ? null : source.layout);
        }
    }
    record Call(UUID station, UUID action, boolean terminal, float remaining, float seconds,
                long openings) {}
    record Opening(Direction outward, List<Vec3> lanes) {}
    record Cabin(Direction facing, int floor, boolean marked, List<Vec3> aisle,
                 List<ModelSeats.Place> places, List<Opening> doors) {
        static Cabin of(ModelSeats car, Direction travel) {
            var doors = new ArrayList<Opening>();
            for (var opening : car.openings(travel)) {
                var lanes = opening.lanes().stream().map(ModelSeats.Door::point).toList();
                var outward = opening.first().side(travel) > 0 ? travel.getCounterClockWise() : travel.getClockWise();
                doors.add(new Opening(outward, lanes));
            }
            return new Cabin(car.forward, car.plan == null ? 0 : car.plan.floor(), car.walk != null,
                    car.aisle, List.copyOf(car.places), List.copyOf(doors));
        }
    }
    record Coach(BlockPos anchor, UUID body, Direction forward, boolean front, boolean rear, int count, BitSet occupied,
                 Call call, Cabin layout) implements Row<Coach> {
        public int layoutBytes() {
            return 32 + layout.aisle.size()*12 + layout.places.size()*32 + layout.doors.size()*244;
        }
        public Coach withLayoutOf(Coach source) {
            return new Coach(anchor, body, forward, front, rear, count, occupied, call, source == null ? null : source.layout);
        }
    }

    private static void point(RegistryFriendlyByteBuf b, Vec3 v) {
        b.writeFloat((float)v.x);
        b.writeFloat((float)v.y);
        b.writeFloat((float)v.z);
    }

    private static Vec3 point(RegistryFriendlyByteBuf b) {
        return new Vec3(b.readFloat(), b.readFloat(), b.readFloat());
    }

    private static int size(RegistryFriendlyByteBuf b, int max) {
        int n = b.readVarInt();
        if (n < 0 || n > max) throw new IllegalArgumentException("Invalid crowd list size");
        return n;
    }

    private static void writeStation(RegistryFriendlyByteBuf b, PlatformPlan p) {
        b.writeInt(p.floor());
        b.writeVarInt(p.rate());
        b.writeVarInt(p.capacity());
        b.writeVarInt(p.alighting());
        b.writeVarInt(p.speed());
        b.writeVarInt(p.morning());
        b.writeVarInt(p.evening());
        b.writeVarInt(p.photographers());
        b.writeVarInt(p.areas().size());
        for (var a : p.areas()) {
            b.writeEnum(a.kind());
            b.writeShort(a.x());
            b.writeShort(a.z());
            b.writeShort(a.endX());
            b.writeShort(a.endZ());
        }
    }

    private static PlatformPlan readStation(RegistryFriendlyByteBuf b) {
        int floor = b.readInt(), rate = b.readVarInt(), capacity = b.readVarInt(), alight = b.readVarInt();
        int speed = b.readVarInt(), morning = b.readVarInt(), evening = b.readVarInt(), fans = b.readVarInt();
        var areas = new ArrayList<PlatformPlan.Area>();
        for (int n = size(b, PlatformPlan.MAX_AREAS); n > 0; n--) {
            areas.add(new PlatformPlan.Area(b.readEnum(PlatformPlan.Kind.class),
                    b.readShort(), b.readShort(), b.readShort(), b.readShort()));
        }
        return new PlatformPlan(floor, rate, capacity, alight, speed, morning, evening, areas, fans);
    }

    private static void writeCabin(RegistryFriendlyByteBuf b, Cabin c) {
        b.writeBoolean(c.facing != null);
        if (c.facing != null) b.writeEnum(c.facing);
        b.writeInt(c.floor);
        b.writeBoolean(c.marked);
        b.writeVarInt(c.aisle.size());
        for (var p : c.aisle) point(b,p);
        b.writeVarInt(c.places.size());
        for (var p : c.places) {
            b.writeInt(p.seat());
            point(b,p.point());
            point(b,p.entrance());
            b.writeFloat(p.yaw());
        }
        b.writeVarInt(c.doors.size());
        for (var door : c.doors) {
            b.writeEnum(door.outward);
            b.writeVarInt(door.lanes.size());
            for (var lane : door.lanes) point(b,lane);
        }
    }

    private static Cabin readCabin(RegistryFriendlyByteBuf b) {
        var facing = b.readBoolean() ? b.readEnum(Direction.class) : null;
        int floor = b.readInt();
        boolean marked = b.readBoolean();
        var aisle = new ArrayList<Vec3>();
        for (int n = size(b,256); n > 0; n--) aisle.add(point(b));
        var places = new ArrayList<ModelSeats.Place>();
        for (int n = size(b,512); n > 0; n--)
            places.add(new ModelSeats.Place(b.readInt(),point(b),point(b),b.readFloat()));
        var doors = new ArrayList<Opening>();
        for (int n = size(b,64); n > 0; n--) {
            var outward = b.readEnum(Direction.class);
            var lanes = new ArrayList<Vec3>();
            for (int k = size(b,20); k > 0; k--) lanes.add(point(b));
            doors.add(new Opening(outward,lanes));
        }
        return new Cabin(facing,floor,marked,aisle,places,doors);
    }

    static final StreamCodec<RegistryFriendlyByteBuf,CrowdPlan> CODEC = StreamCodec.of((b,frame) -> {
        b.writeLong(frame.tick);
        b.writeVarInt(frame.stations.size());
        for (var s : frame.stations) {
            b.writeBlockPos(s.anchor);
            b.writeUUID(s.station);
            b.writeVarInt(s.count);
            b.writeLong(s.arrivals);
            b.writeByte(s.board);
            b.writeByte(s.alight);
            b.writeBoolean(s.layout != null);
            if (s.layout != null) writeStation(b,s.layout);
        }
        b.writeVarInt(frame.cars.size());
        for (var c : frame.cars) {
            b.writeBlockPos(c.anchor);
            b.writeUUID(c.body);
            b.writeEnum(c.forward);
            b.writeBoolean(c.front);
            b.writeBoolean(c.rear);
            b.writeVarInt(c.count);
            b.writeByteArray(c.occupied.toByteArray());
            b.writeBoolean(c.call != null);
            if (c.call != null) {
                b.writeUUID(c.call.station);
                b.writeUUID(c.call.action);
                b.writeBoolean(c.call.terminal);
                b.writeFloat(c.call.remaining);
                b.writeFloat(c.call.seconds);
                b.writeLong(c.call.openings);
            }
            b.writeBoolean(c.layout != null);
            if (c.layout != null) writeCabin(b,c.layout);
        }
        b.writeVarInt(frame.targets.size());
        for (var t : frame.targets) {
            b.writeVec3(t.center());
            b.writeFloat((float)t.dx());
            b.writeFloat((float)t.dz());
        }
    }, b -> {
        long tick = b.readLong();
        var stations = new ArrayList<Station>();
        for (int n = size(b,MAX_GROUPS); n > 0; n--) {
            stations.add(new Station(b.readBlockPos(),b.readUUID(),size(b,500),b.readLong(),
                    b.readByte(),b.readByte(),b.readBoolean() ? readStation(b) : null));
        }
        var cars = new ArrayList<Coach>();
        for (int n = size(b,MAX_GROUPS); n > 0; n--) {
            BlockPos anchor = b.readBlockPos();
            UUID body = b.readUUID();
            var forward = b.readEnum(Direction.class);
            boolean front = b.readBoolean(), rear = b.readBoolean();
            int count = size(b,512);
            var occupied = BitSet.valueOf(b.readByteArray(64));
            var call = b.readBoolean() ? new Call(b.readUUID(),b.readUUID(),b.readBoolean(),
                    b.readFloat(),b.readFloat(),b.readLong()) : null;
            cars.add(new Coach(anchor,body,forward,front,rear,count,occupied,call,b.readBoolean() ? readCabin(b) : null));
        }
        var targets = new ArrayList<PlatformPhotography>();
        for (int n = size(b,MAX_GROUPS); n > 0; n--)
            targets.add(new PlatformPhotography(b.readVec3(),b.readFloat(),b.readFloat()));
        return new CrowdPlan(tick,stations,cars,targets);
    });

    @Override public Type<CrowdPlan> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        CrowdDelta.register(event);
        event.registrar("platform_1").optional().playToClient(TYPE,CODEC,
                (frame,ctx) -> ctx.enqueueWork(() -> receive.accept(frame)));
    }
}
