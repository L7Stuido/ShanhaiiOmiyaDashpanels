package cn.wanggong.railbrakes;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

/** Per-tick world-space broad phase. The exact distance, level and valve tests run afterwards. */
final class PortGrid {
    // Slightly wider than the 0.30 block connection radius, including at a cell boundary.
    private static final double MARGIN = 0.31;
    private final Long2IntOpenHashMap heads;
    private final int[] next;
    private final IntArrayList candidates = new IntArrayList();

    PortGrid(int count) {
        heads = new Long2IntOpenHashMap(count);
        heads.defaultReturnValue(-1);
        next = new int[count];
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    void add(int index, double x, double z) {
        next[index] = heads.put(key((int) Math.floor(x), (int) Math.floor(z)), index);
    }

    /** The result is reused until the next query. Keep the original pair order for sequential BP flow. */
    IntArrayList following(int index, double x, double z) {
        candidates.clear();
        int minX = (int) Math.floor(x - MARGIN);
        int maxX = (int) Math.floor(x + MARGIN);
        int minZ = (int) Math.floor(z - MARGIN);
        int maxZ = (int) Math.floor(z + MARGIN);
        for (int dx = 0; dx <= maxX - minX; dx++) {
            for (int dz = 0; dz <= maxZ - minZ; dz++) {
                int head = heads.get(key(minX + dx, minZ + dz));
                for (int other = head; other > index; other = next[other]) {
                    candidates.add(other);
                }
            }
        }
        if (candidates.size() > 1) java.util.Arrays.sort(candidates.elements(), 0, candidates.size());
        return candidates;
    }
}
