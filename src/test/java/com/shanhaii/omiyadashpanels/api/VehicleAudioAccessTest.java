package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.omiyadashpanels.api.VehicleAudioAccess.AirState;
import com.shanhaii.omiyadashpanels.api.VehicleAudioAccess.State;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VehicleAudioAccessTest {
    @Test void lateJoinReceivesIdleEngineAndAppliedBrakeWithoutDriverKeysOrPreviousFrame() {
        var idle = new State(BlockPos.ZERO, UUID.randomUUID(), 8300, 0, 0, 0, 4, .22f);
        var frame = new AirState(idle, 1);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        try {
            AirState.CODEC.encode(buf, frame);
            var received = AirState.CODEC.decode(buf);
            assertArrayEquals(new float[]{0,0,0,0,0,1,.22f,1}, received.values());
            assertSame(idle, frame.payload(false));
        } finally {
            buf.release();
        }
    }

    private final State base = new State(new BlockPos(42, 7, -6), UUID.randomUUID(), 123L,
            .3f, 0, -1.5f, 7, .7f);

    @Test void airUsesNegotiatedFrameAndLegacyPayloadIsUnchanged() {
        var frame = new AirState(base, .625f);
        assertSame(base, frame.payload(false));
        assertSame(frame, frame.payload(true));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        try {
            State.CODEC.encode(buf, base);
            assertEquals(49, buf.readableBytes());
            assertEquals(base, State.CODEC.decode(buf));
            AirState.CODEC.encode(buf, frame);
            assertEquals(53, buf.readableBytes());
            var read = AirState.CODEC.decode(buf);
            assertEquals(frame, read);
            assertArrayEquals(new float[]{.3f, 0, -1.5f, 1, 1, 1, .7f, .625f}, read.values());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test void releaseAndInvalidSamplesDoNotLeaveBrakingOrInventRegeneration() {
        for (float value : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
            var frame = new AirState(base, value);
            assertSame(base, frame.payload(true));
            assertEquals(0, frame.values()[7]);
            assertEquals(0, frame.values()[1]);
        }
        assertEquals(1, new AirState(base, 2).values()[7]);
    }
}
