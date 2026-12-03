package cn.wanggong.railbrakes.compat;

import dev.rew1nd.sableschematicapi.api.blueprint.BlueprintBlockRef;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Headless adapter tests use the installed Photomancy BlockRef class, not a replacement API. */
class PhotomancyMapperTest {
    private static final UUID OLD = UUID.fromString("63c701fe-114b-421e-855c-b94b4c05d408");
    private static final UUID NEW = UUID.fromString("ab9d7232-f8ca-4ac4-86a1-c7d660005f06");
    private static final BlockPos LOCAL = new BlockPos(0, 0, 2);
    private static final BlockPos PLACED = new BlockPos(20490000, 126, 20600000);
    private static final BlueprintBlockRef REF = new BlueprintBlockRef(0, LOCAL);

    @Test void placementUsesNewBodyAndOnlyRecordedPlacedBlocks() throws Exception {
        var context = new PlaceContext(true); var tag = portableTag();
        invoke("remapForPlacement", context, tag);
        var link = tag.getCompound("pneumatic_links").getCompound("west");
        assertEquals(NEW, link.getUUID("sub_level")); assertEquals(PLACED.asLong(), link.getLong("pos"));
        assertEquals(9.0, link.getDouble("initial_distance")); assertTrue(link.getBoolean("linear"));
        assertFalse(tag.contains("railbrakes:blueprint_links"));
        assertEquals(500.0, tag.getDouble("bp")); assertEquals(42.0, tag.getDouble("bc"));
        assertEquals(1, context.session.tasks.size());
    }

    @Test void missingPlacedTargetDoesNotLeaveAnOldWorldLink() throws Exception {
        var tag = portableTag(); tag.put("pneumatic_links", nativeLinks());
        invoke("remapForPlacement", new PlaceContext(false), tag);
        assertFalse(tag.contains("pneumatic_links")); assertFalse(tag.contains("railbrakes:blueprint_links"));
        assertEquals(500.0, tag.getDouble("bp"));
    }

    @Test void saveMakesInternalLinkPortableAndExcludesExternalLink() throws Exception {
        var tag = new CompoundTag(); tag.putDouble("bc", 42.0); var links = nativeLinks();
        var external = links.getCompound("west").copy(); external.putUUID("sub_level", NEW); links.put("east", external);
        tag.put("pneumatic_links", links); var unchanged = tag.copy();
        var result = (CompoundTag) invoke("remapForSave", new SaveContext(), tag);
        assertEquals(unchanged, tag); assertEquals(42.0, result.getDouble("bc")); assertFalse(result.contains("pneumatic_links"));
        var portable = result.getCompound("railbrakes:blueprint_links");
        assertEquals(1, portable.size()); assertEquals(LOCAL.asLong(), portable.getCompound("west").getLong("local_pos"));
        assertEquals(0, portable.getCompound("west").getInt("sub_level_id"));
    }

    private static Object invoke(String name, Object context, CompoundTag tag) throws Exception {
        Method method = SablePhotomancyBlueprintCompat.class.getDeclaredMethod(name, Object.class, CompoundTag.class);
        method.setAccessible(true); return method.invoke(null, context, tag);
    }

    @Test void hiddenStyleSurvivesBlueprintSaveAndPlacement() throws Exception {
        var tag=new CompoundTag();tag.put("pneumatic_links",nativeLinks());
        tag.getCompound("pneumatic_links").getCompound("west").putBoolean("hidden",true);
        tag=(CompoundTag)invoke("remapForSave",new SaveContext(),tag);
        assertTrue(tag.getCompound("railbrakes:blueprint_links").getCompound("west").getBoolean("hidden"));
        invoke("remapForPlacement",new PlaceContext(true),tag);
        assertTrue(tag.getCompound("pneumatic_links").getCompound("west").getBoolean("hidden"));
    }

    private static CompoundTag portableTag() {
        var target = new CompoundTag(); target.putInt("sub_level_id", 0); target.putLong("local_pos", LOCAL.asLong());
        target.putDouble("initial_distance", 9.0); target.putBoolean("linear", true);
        var links = new CompoundTag(); links.put("west", target);
        var tag = new CompoundTag(); tag.put("railbrakes:blueprint_links", links); tag.putDouble("bp", 500); tag.putDouble("bc", 42); return tag;
    }

    private static CompoundTag nativeLinks() {
        var target = new CompoundTag(); target.putLong("pos", 5629779993962778750L); target.putUUID("sub_level", OLD);
        target.putDouble("initial_distance", 9.0); target.putBoolean("linear", true);
        var links = new CompoundTag(); links.put("west", target); return links;
    }

    public static final class SaveContext {
        public Optional<BlueprintBlockRef> blockRef(BlockPos pos) { return Optional.of(REF); }
        public Optional<SubRef> subLevelRef(UUID uuid) { return OLD.equals(uuid) ? Optional.of(new SubRef(0)) : Optional.empty(); }
    }
    public record SubRef(int subLevelId) { }
    public record Body(UUID getUniqueId) { }
    public static final class PlaceContext {
        final Session session;
        PlaceContext(boolean present) { session = new Session(present); }
        public Session session() { return session; }
        public int blueprintSubLevelId() { return 0; }
        public BlockPos localPos() { return new BlockPos(10, 0, 0); }
        public UUID sourceSubLevelUuid() { return OLD; }
    }
    public static final class Session {
        final Map<BlueprintBlockRef, BlockPos> blocks;
        final List<Runnable> tasks = new ArrayList<>();
        Session(boolean present) { blocks = present ? Map.of(REF, PLACED) : Map.of(); }
        public BlockPos mapPlacedBlock(BlueprintBlockRef ref) { return blocks.get(ref); }
        public Body placedSubLevel(int id) { return id == 0 ? new Body(NEW) : null; }
        public void deferAfterBlockEntities(Runnable task) { tasks.add(task); }
    }
}
