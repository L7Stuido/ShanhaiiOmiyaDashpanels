package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

import static com.shanhaii.omiyadashpanels.consist.ConsistNetwork.*;
import static com.shanhaii.omiyadashpanels.consist.ConsistTransfers.*;
import static org.junit.jupiter.api.Assertions.*;

class ConsistWireTest {
    private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T packet, int limit) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        try {
            codec.encode(buffer, packet);
            // Leave room for the channel identifier as well as the payload.
            assertTrue(buffer.readableBytes() + 64 <= limit);
            T decoded = codec.decode(buffer);
            assertEquals(0, buffer.readableBytes());
            return decoded;
        } finally {
            buffer.release();
        }
    }

    @Test void maximumLegalPacketsFitEachDirection() {
        var id = UUID.randomUUID();
        var refs = new ArrayList<Ref>();
        refs.add(new Ref("", "0".repeat(64), INLINE));
        for (int i = 0; i < MAX_FILES; i++)
            refs.add(new Ref("%03d".formatted(i) + "a".repeat(125), "1".repeat(64), MAX_FILE));
        var manifest = new Manifest("place", refs);
        var begin = roundTrip(Begin.CODEC, new Begin(id, manifest.action(), manifest.refs(), new byte[INLINE], false), 32767);
        assertEquals(manifest, new Manifest(begin.action(), begin.refs()));
        assertArrayEquals(new byte[INLINE], begin.inline());
        assertFalse(begin.resume());
        assertEquals(id, begin.id());
        byte[] content = new byte[CHUNK];
        new java.util.Random(3).nextBytes(content);
        var part = roundTrip(Part.CODEC, new Part(id, MAX_FILES, 511, content), 32767);
        assertArrayEquals(content, part.bytes());
        assertEquals(511, part.sequence());
        assertEquals(MAX_FILES, part.slot());
        Pull pull = new Pull(id, MAX_FILES, 504, 0x83);
        assertEquals(pull, roundTrip(Pull.CODEC, pull, 1048576));
        for (UUID tag : new UUID[]{id, null}) {
            byte[] json = new byte[MAX_REPLY];
            var reply = roundTrip(Reply.CODEC, new Reply(tag, json), 1048576);
            assertEquals(tag, reply.id());
            assertArrayEquals(json, reply.json());
        }
    }

    @Test void guiReflectionAndServiceProgressSignatures() throws ReflectiveOperationException {
        var gui = Class.forName("com.shanhaii.omiyadashpanels.consist.client.ConsistClient");
        var submit = gui.getMethod("submit", String.class, String.class, Map.class);
        var result = gui.getMethod("result");
        var putSide = gui.getMethod("putSide", String.class, boolean.class, byte[].class);
        var getSide = gui.getMethod("getSide", String.class, boolean.class);
        assertTrue(Modifier.isStatic(putSide.getModifiers()));
        assertTrue(Modifier.isStatic(getSide.getModifiers()));
        assertEquals(void.class, putSide.getReturnType());
        assertEquals(byte[].class, getSide.getReturnType());
        var reply = ConsistNetwork.class.getMethod("reply", ServerPlayer.class, JsonObject.class);
        assertTrue(Modifier.isStatic(submit.getModifiers()));
        assertTrue(Modifier.isStatic(result.getModifiers()));
        assertTrue(Modifier.isStatic(reply.getModifiers()));
        assertEquals(void.class, submit.getReturnType());
        assertEquals(String.class, result.getReturnType());
        assertEquals(void.class, reply.getReturnType());
    }
}
