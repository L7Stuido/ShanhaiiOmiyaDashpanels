package cn.wanggong.railbrakes;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PortGridTest {
    @Test void adjacentCellsPreserveBruteForcePairOrderAcrossMovingBodies() {
        var random = new Random(101);
        for (int tick = 0; tick < 40; tick++) {
            double[] x = new double[192];
            double[] z = new double[x.length];
            var grid = new PortGrid(x.length);
            for (int i = 0; i < x.length; i++) {
                x[i] = random.nextInt(-4, 5) + random.nextDouble(-0.2, 0.2);
                z[i] = random.nextInt(-4, 5) + random.nextDouble(-0.2, 0.2);
                grid.add(i, x[i], z[i]);
            }
            for (int i = 0; i < x.length; i++) {
                var expected = new ArrayList<Integer>();
                for (int j = i + 1; j < x.length; j++) {
                    if (close(x[i] - x[j], z[i] - z[j])) expected.add(j);
                }
                var actual = new ArrayList<Integer>();
                for (int j : grid.following(i, x[i], z[i])) {
                    if (close(x[i] - x[j], z[i] - z[j])) actual.add(j);
                }
                assertEquals(expected, actual);
            }
        }
    }

    private static boolean close(double dx, double dz) {
        return dx * dx + dz * dz <= 0.09;
    }
}
