package cn.wanggong.railbrakes.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.DynamicTest;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static cn.wanggong.railbrakes.compat.PneumaticBlueprintMigration.*;
import static org.junit.jupiter.api.Assertions.*;

class PneumaticBlueprintMigrationTest {
    private static final UUID ORIGINAL = UUID.fromString("63c701fe-114b-421e-855c-b94b4c05d408");
    private static final Ref HOST = new Ref(0, new BlockPos(10, 0, 0));
    private static final Ref CONNECTOR = new Ref(0, new BlockPos(0, 0, 2));
    private static final double LENGTH = 8.8476001998776;

    @Test void recoversTheMissingEndFromItsSavedReverseReference() {
        var result = recover(List.of(host(), connector(CONNECTOR, ORIGINAL)));
        assertEquals(List.of(new Recovery(new Port(HOST, Direction.WEST), new Port(CONNECTOR, Direction.EAST), LENGTH, true, false)), result);
    }

    @Test void preservesHiddenHosesAndRejectsMixedVisibility() {
        var host=host();var peer=connector(CONNECTOR,ORIGINAL);
        host.legacyLinks().getCompound("west").putBoolean("hidden",true);
        assertTrue(recover(List.of(host,peer)).isEmpty());
        peer.portableLinks().getCompound("east").putBoolean("hidden",true);
        assertTrue(recover(List.of(host,peer)).getFirst().hidden());
    }

    @Test void doesNotMutateTheSavedBlueprint() {
        var host = host(); var peer = connector(CONNECTOR, ORIGINAL);
        var old = host.legacyLinks().copy(); var portable = peer.portableLinks().copy();
        recover(List.of(host, peer));
        assertEquals(old, host.legacyLinks()); assertEquals(portable, peer.portableLinks());
    }

    @Test void rejectsExternalBodyAndMissingPeer() {
        assertTrue(recover(List.of(host())).isEmpty());
        assertTrue(recover(List.of(host(), connector(CONNECTOR, UUID.randomUUID()))).isEmpty());
    }

    @Test void rejectsTwoPossiblePeersInsteadOfDependingOnIterationOrder() {
        var a = connector(CONNECTOR, ORIGINAL); var b = connector(new Ref(0, new BlockPos(24, 0, 0)), ORIGINAL);
        assertTrue(recover(List.of(host(), a, b)).isEmpty());
        assertTrue(recover(List.of(b, a, host())).isEmpty());
    }

    @Test void rejectsTwoLegacyPortsClaimingTheSamePeer() {
        var host = host(); host.legacyLinks().put("east", host.legacyLinks().getCompound("west").copy());
        assertTrue(recover(List.of(host, connector(CONNECTOR, ORIGINAL))).isEmpty());
    }

    @Test void preservesAnExplicitPortablePort() {
        var host = host(); host.portableLinks().put("west", new CompoundTag());
        assertTrue(recover(List.of(host, connector(CONNECTOR, ORIGINAL))).isEmpty());
    }

    @Test void cannotInventAConnectionWhenBothEndsOnlyHaveOldCoordinates() {
        var peer = connector(CONNECTOR, ORIGINAL);
        peer.portableLinks().remove("east"); peer.legacyLinks().put("east", legacy(ORIGINAL));
        assertTrue(recover(List.of(host(), peer)).isEmpty());
    }

    @Test void matchesSourceBodyAcrossSublevels() {
        var peer = connector(new Ref(7, new BlockPos(2, 3, 4)), ORIGINAL);
        assertEquals(new Port(peer.ref(), Direction.EAST), recover(List.of(host(), peer)).getFirst().target());
    }

    @Test void rejectsMismatchedLengthAndStyle() {
        var peer = connector(CONNECTOR, ORIGINAL); peer.portableLinks().getCompound("east").putDouble("initial_distance", LENGTH + 1);
        assertTrue(recover(List.of(host(), peer)).isEmpty());
        peer = connector(CONNECTOR, ORIGINAL); peer.portableLinks().getCompound("east").putBoolean("linear", false);
        assertTrue(recover(List.of(host(), peer)).isEmpty());
    }

    @Test void rejectsMalformedLegacyTags() {
        for (String field : List.of("pos", "sub_level", "initial_distance")) {
            var host = host(); host.legacyLinks().getCompound("west").remove(field);
            assertTrue(recover(List.of(host, connector(CONNECTOR, ORIGINAL))).isEmpty(), field);
        }
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1}) {
            var host = host(); host.legacyLinks().getCompound("west").putDouble("initial_distance", value);
            assertTrue(recover(List.of(host, connector(CONNECTOR, ORIGINAL))).isEmpty());
        }
    }

    @TestFactory Stream<DynamicTest> actualPhotomancyBlueprints() {
        String fixtures = System.getProperty("railbrakes.blueprintFixtures");
        if (fixtures == null) return Stream.empty();
        return Stream.of("blueprint1.nbt", "hdx1b1101.nbt", "blueprint3.nbt").map(name -> DynamicTest.dynamicTest(name, () -> {
            CompoundTag root = read(Path.of(fixtures, name));
            CompoundTag original = root.copy();
            List<SavedEndpoint> endpoints = new ArrayList<>();
            for (var value : root.getList("sub_levels", 10)) {
                CompoundTag sub = (CompoundTag) value;
                for (var block : sub.getList("block_entities", 10)) {
                    CompoundTag tag = (CompoundTag) block;
                    if (!tag.getString("id").startsWith("railbrakes:")) continue;
                    endpoints.add(new SavedEndpoint(new Ref(sub.getInt("id"), new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"))),
                            sub.getUUID("source_uuid"), tag.getCompound("pneumatic_links"), tag.getCompound("railbrakes:blueprint_links")));
                }
            }
            var result = recover(endpoints);
            if (name.equals("blueprint3.nbt")) assertTrue(result.isEmpty());
            else assertEquals(List.of(new Recovery(new Port(HOST, Direction.WEST), new Port(CONNECTOR, Direction.EAST), LENGTH, true, false)), result);
            assertEquals(original, root, "Pressure fields, controls and source NBT must remain unchanged");
        }));
    }

    private static CompoundTag read(Path path) throws Exception {
        try (var input = new BufferedInputStream(Files.newInputStream(path))) {
            input.mark(2); boolean gzip = input.read() == 0x1f && input.read() == 0x8b; input.reset();
            try (var data = new DataInputStream(gzip ? new GZIPInputStream(input) : input)) {
                return NbtIo.read(data, NbtAccounter.unlimitedHeap());
            }
        }
    }

    private static SavedEndpoint host() {
        var links = new CompoundTag(); links.put("west", legacy(ORIGINAL));
        return new SavedEndpoint(HOST, ORIGINAL, links, new CompoundTag());
    }

    private static CompoundTag legacy(UUID target) {
        var tag = new CompoundTag(); tag.putLong("pos", 5629779993962778750L); tag.putUUID("sub_level", target);
        tag.putDouble("initial_distance", LENGTH); tag.putBoolean("linear", true); return tag;
    }

    private static SavedEndpoint connector(Ref ref, UUID uuid) {
        var reverse = new CompoundTag(); reverse.putInt("sub_level_id", HOST.subLevelId()); reverse.putLong("local_pos", HOST.localPos().asLong());
        reverse.putDouble("initial_distance", LENGTH); reverse.putBoolean("linear", true);
        var portable = new CompoundTag(); portable.put("east", reverse);
        return new SavedEndpoint(ref, uuid, new CompoundTag(), portable);
    }
}
