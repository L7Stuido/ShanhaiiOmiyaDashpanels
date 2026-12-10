package cn.wanggong.railbrakes.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.sounds.JOrbisAudioStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AtsChimeStreamTest {
    private static AtsChimeStream.Clip readClip(String name) throws IOException {
        try (var ogg = new JOrbisAudioStream(AtsChimeStreamTest.class.getResourceAsStream(
                "/assets/railbrakes/sounds/" + name + ".ogg"))) {
            return new AtsChimeStream.Clip(ogg.getFormat(), ogg.readAll().order(ByteOrder.nativeOrder()));
        }
    }

    @Test void releaseKeepsTheRecordedBeatAndTailAcrossEveryPair() throws IOException {
        var loop = readClip("ats_chime");
        int rate = (int) loop.format().getSampleRate();
        for (int pair = 0; pair <= 9; pair++) {
            for (double fraction : new double[]{.04, .30, .43}) {
                var end = readClip("ats_chime_end");
                var reset = new AtomicBoolean();
                var stream = new AtsChimeStream(loop, end, reset::get);
                var output = new ByteArrayOutputStream();
                int request = (int) ((pair * .485 + fraction) * rate) * 2;
                while (output.size() < request) append(output, stream.read(request - output.size()));
                reset.set(true);
                ByteBuffer data;
                while ((data = stream.read(4096)) != null) {
                    append(output, data);
                    assertTrue(output.size() < request + rate * 4, "ending must terminate");
                }
                byte[] actual = output.toByteArray();
                int join = actual.length - end.pcm().limit();
                double strike = join / (2.0 * rate) + .015;
                assertEquals((pair + 1) * .485, strike, .006, "final low for reset at " + fraction);
                for (int i = 0; i < join; i++) {
                    if (actual[i] != loop.pcm().get(i % loop.pcm().limit()))
                        fail("Interrupted original recording before its final beat at byte " + i);
                }
                assertEquals(-1, ByteBuffer.wrap(actual, join + 2048, actual.length - join - 2048)
                        .mismatch(end.pcm().slice(2048, end.pcm().limit() - 2048)));
            }
        }
    }

    private static void append(ByteArrayOutputStream out, ByteBuffer chunk) {
        byte[] bytes = new byte[chunk.remaining()];
        chunk.get(bytes);
        out.writeBytes(bytes);
    }
}
