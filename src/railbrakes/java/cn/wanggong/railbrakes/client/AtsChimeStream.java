package cn.wanggong.railbrakes.client;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.FiniteAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;

/** Plays the loop and its last strike on one PCM timeline, including across a game pause. */
final class AtsChimeStream implements AudioStream {
    private static final ResourceLocation END = ResourceLocation.fromNamespaceAndPath("railbrakes", "sounds/ats_chime_end.ogg");
    // The recording has nine low/high pairs. The ninth high leads back to the initial low.
    private static final int PAIRS = 9;
    private static final double END_PICKUP_SECONDS = .015;
    private final AudioFormat format;
    private final ByteBuffer loop, tail;
    private final BooleanSupplier finish;
    private final int[] joins;
    private int cursor, endingCursor = -1;

    static CompletableFuture<AudioStream> open(SoundBufferLibrary library, ResourceLocation path, BooleanSupplier finish) {
        return decode(library, path).thenCombine(decode(library, END),
                (body, ending) -> new AtsChimeStream(body, ending, finish));
    }

    record Clip(AudioFormat format, ByteBuffer pcm) {}

    private static CompletableFuture<Clip> decode(SoundBufferLibrary library, ResourceLocation path) {
        return library.getStream(path, false).thenApply(stream -> {
            try (stream) {
                return new Clip(stream.getFormat(), ((FiniteAudioStream) stream).readAll().order(ByteOrder.nativeOrder()));
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    AtsChimeStream(Clip body, Clip ending, BooleanSupplier finish) {
        this.finish = finish;
        format = body.format;
        loop = body.pcm;
        tail = ending.pcm;
        if (!format.matches(ending.format) || format.getSampleSizeInBits() != 16
                || loop.remaining() < format.getFrameSize() || tail.remaining() < format.getFrameSize())
            throw new IllegalArgumentException("ATS chime and ending require matching nonempty 16-bit PCM");
        int frames = loop.remaining() / format.getFrameSize();
        joins = new int[PAIRS];
        int pickup = (int) Math.round(END_PICKUP_SECONDS * format.getSampleRate());
        for (int i = 0; i < joins.length; i++) {
            int low = (int) Math.round((i + 1.0) * frames / PAIRS);
            joins[i] = Math.max(0, low - pickup) * format.getFrameSize();
        }
    }

    @Override public AudioFormat getFormat() { return format; }

    @Override public ByteBuffer read(int requestedBytes) {
        int frame = format.getFrameSize();
        int bytes = requestedBytes / frame * frame;
        if (bytes == 0 || endingCursor == tail.limit()) return null;
        if (endingCursor < 0) {
            int boundary = loop.limit();
            if (finish.getAsBoolean()) {
                for (int join : joins) {
                    if (join >= cursor) { boundary = join; break; }
                }
            }
            if (cursor < boundary) {
                // Minecraft queues four buffers. Keep the live loop responsive to reset.
                int count = Math.min(Math.min(bytes, 2048 * frame), boundary - cursor);
                ByteBuffer out = loop.slice(cursor, count);
                cursor += count;
                if (cursor == loop.limit()) cursor = 0;
                return out;
            }
            startEnding();
        }
        int count = Math.min(bytes, tail.limit() - endingCursor);
        ByteBuffer out = tail.slice(endingCursor, count);
        endingCursor += count;
        return out;
    }

    private void startEnding() {
        // Blend the preceding ring during the 8 ms before the final attack.
        int frame = format.getFrameSize();
        int blend = Math.min(Math.round(format.getSampleRate() * .008f),
                Math.min((loop.limit() - cursor) / frame, tail.limit() / frame));
        for (int i = 0; i < blend; i++) {
            float wet = (i + 1f) / blend;
            for (int channel = 0; channel < frame; channel += 2) {
                int pos = i * frame + channel;
                tail.putShort(pos, (short) Math.round(loop.getShort(cursor + pos) * (1 - wet) + tail.getShort(pos) * wet));
            }
        }
        endingCursor = 0;
    }

    @Override public void close() { }
}
