package com.shanhaii.omiyadashpanels.crew;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;

import static com.shanhaii.omiyadashpanels.crew.CrowdPlan.*;
import static org.junit.jupiter.api.Assertions.*;

class CrowdDeltaTest {
    private final Cabin cabin = new Cabin(Direction.SOUTH,0,false,List.of(Vec3.ZERO),
            List.of(new ModelSeats.Place(0,Vec3.ZERO,Vec3.ZERO,1.5f)),List.of());
    private final CrowdDelta.Receiver receiver = new CrowdDelta.Receiver();

    private Coach car(int id, int count, Cabin layout) {
        return new Coach(new BlockPos(id,0,0),new UUID(1,id),Direction.SOUTH,false,false,
                count,new BitSet(),null,layout);
    }

    private CrowdPlan frame(long tick, Coach... cars) {
        return new CrowdPlan(tick,List.of(),List.of(cars),List.of());
    }

    private CrowdDelta wire(CrowdDelta packet) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),null);
        try {
            CrowdDelta.CODEC.encode(buf,packet);
            var result = CrowdDelta.CODEC.decode(buf);
            assertFalse(buf.isReadable());
            return result;
        } finally {
            buf.release();
        }
    }

    @Test void sharedLayoutsAndReorderedDeltasPreserveMembership() {
        var sender = new CrowdStream();
        var first = frame(4,car(1,0,cabin),car(2,1,cabin));
        var packet = wire(sender.next(first));
        assertNull(packet.changes().cars().getLast().layout());
        assertEquals(first,receiver.apply(packet));
        assertNull(receiver.apply(packet));
        var second = frame(8,car(2,1,cabin),car(1,1,cabin));
        var changed = wire(sender.next(second));
        assertEquals(1,changed.changes().cars().size());
        assertNull(changed.changes().cars().getFirst().layout());
        assertEquals(second,receiver.apply(changed));
        assertEquals(frame(12),receiver.apply(wire(sender.next(frame(12)))));
        assertNull(sender.next(frame(16)));
        var back = frame(20,car(1,1,cabin));
        assertEquals(back,receiver.apply(wire(sender.next(back))));
    }

    @Test void overBudgetRowsRetryAndCorrectionRepairsMissingState() {
        var sender = new CrowdStream(1);
        var alternate = new Cabin(Direction.NORTH,0,false,List.of(),cabin.places(),List.of());
        var a = car(1,1,cabin);
        var b = car(2,0,alternate);
        assertEquals(frame(4,a),receiver.apply(wire(sender.next(frame(4,a,b)))));
        assertEquals(frame(8,a,b),receiver.apply(wire(sender.next(frame(8,a,b)))));
        // Simulate a receiver that lost one delta. It must never borrow the wrong index.
        sender.next(frame(12,b,a));
        assertEquals(frame(16),receiver.apply(wire(sender.next(frame(16,b,a)))));
        assertEquals(frame(204,a),receiver.apply(wire(sender.next(frame(204,b,a)))));
        assertEquals(frame(208,b,a),receiver.apply(wire(sender.next(frame(208,b,a)))));
    }

    @Test void invalidSharedReferenceCannotAddressAFutureRow() {
        var malformed = new CrowdDelta(-1,new int[0],new int[]{CrowdDelta.SHARED_LAYOUT},
                false,frame(4,car(1,0,null)));
        assertThrows(IllegalArgumentException.class,() -> receiver.apply(wire(malformed)));
    }
}
