package cn.wanggong.railbrakes.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Recovers old one-sided blueprint links without consulting the original world. */
final class PneumaticBlueprintMigration {
    private PneumaticBlueprintMigration() { }

    record Ref(int subLevelId, BlockPos localPos) { }
    record Port(Ref endpoint, Direction face) { }
    record SavedEndpoint(Ref ref, UUID sourceUuid, CompoundTag legacyLinks, CompoundTag portableLinks) { }
    record Recovery(Port source, Port target, double distance, boolean linear, boolean hidden) { }

    static List<Recovery> recover(final List<SavedEndpoint> endpoints) {
        final List<Recovery> candidates = new ArrayList<>();
        for (final SavedEndpoint source : endpoints) {
            for (final Direction face : Direction.values()) {
                final String name = face.getSerializedName();
                // Explicit portable data takes precedence, including malformed data.
                if (source.portableLinks().contains(name) || !source.legacyLinks().contains(name, Tag.TAG_COMPOUND)) continue;
                final CompoundTag legacy = source.legacyLinks().getCompound(name);
                if (!legacy.contains("pos", Tag.TAG_LONG) || !legacy.hasUUID("sub_level")
                        || !validDistance(legacy)) continue;
                final UUID targetUuid = legacy.getUUID("sub_level");
                final List<Recovery> matches = new ArrayList<>();
                for (final SavedEndpoint peer : endpoints) {
                    if (source.ref().equals(peer.ref()) || !targetUuid.equals(peer.sourceUuid())) continue;
                    for (final Direction peerFace : Direction.values()) {
                        final CompoundTag reverse = peer.portableLinks().getCompound(peerFace.getSerializedName());
                        if (!reverse.contains("sub_level_id", Tag.TAG_INT) || !reverse.contains("local_pos", Tag.TAG_LONG)
                                || reverse.getInt("sub_level_id") != source.ref().subLevelId()
                                || reverse.getLong("local_pos") != source.ref().localPos().asLong()
                                || !validDistance(reverse)
                                || Double.compare(legacy.getDouble("initial_distance"), reverse.getDouble("initial_distance")) != 0
                                || legacy.getBoolean("linear") != reverse.getBoolean("linear")
                                || legacy.getBoolean("hidden") != reverse.getBoolean("hidden")) continue;
                        matches.add(new Recovery(new Port(source.ref(), face), new Port(peer.ref(), peerFace),
                                legacy.getDouble("initial_distance"), legacy.getBoolean("linear"), legacy.getBoolean("hidden")));
                    }
                }
                // The legacy position is in the old storage plot, not the new world.
                // Only a unique saved reverse reference can establish the missing end.
                if (matches.size() == 1) candidates.add(matches.getFirst());
            }
        }
        final Map<Port, Integer> claims = new HashMap<>();
        for (final Recovery recovery : candidates) claims.merge(recovery.target(), 1, Integer::sum);
        return candidates.stream().filter(recovery -> claims.get(recovery.target()) == 1).toList();
    }

    private static boolean validDistance(final CompoundTag tag) {
        return tag.contains("initial_distance", Tag.TAG_ANY_NUMERIC)
                && Double.isFinite(tag.getDouble("initial_distance")) && tag.getDouble("initial_distance") >= 0;
    }
}
