package jp.omiyalab.omiyasignals.rail;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.LineLayout;
import jp.omiyalab.omiyasignals.model.RailLine;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LineLayoutTest {
    @Test void reloadManualLayoutAlongsideLegacyLine() {
        var data = new DispatchSavedData();
        var layout = new LineLayout(3, Map.of(UUID.randomUUID(), new LineLayout.Offset(-32, 48)),
                Map.of(UUID.randomUUID(), -70));
        var edited = data.putLine(new RailLine(UUID.randomUUID(), "edited", "#ffffff", List.of("a"), List.of(), layout));
        var legacy = data.putLine(new RailLine(UUID.randomUUID(), "legacy", "#000000", List.of("b"), List.of()));
        var restored = DispatchSavedData.factory().deserializer().apply(data.save(new CompoundTag(), null), null);
        assertEquals(edited, restored.getLine(edited.id()));
        assertEquals(legacy, restored.getLine(legacy.id()));
    }
}
