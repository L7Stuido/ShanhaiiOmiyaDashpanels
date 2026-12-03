package jp.omiyalab.omiyasignals.block;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Finds the Create rail edge/section nearest to a clicked rail block. */
public final class RailBindingResolver {
    private RailBindingResolver() {}

    public static String nearest(ServerLevel level, BlockPos pos) {
        Vec3 target = Vec3.atCenterOf(pos);
        double best = 3.5 * 3.5;
        String result = null;
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var location : graph.getNodes()) {
                if (location.getDimension() == null || !location.getDimension().equals(level.dimension())) continue;
                var node = graph.locateNode(location);
                if (node == null) continue;
                for (var entry : graph.getConnectionsFrom(node).entrySet()) {
                    TrackEdge edge = entry.getValue();
                    if (edge == null || edge.isInterDimensional() || edge.getLength() <= 0) continue;
                    for (int i = 0; i <= 16; i++) {
                        double d = edge.getLength() * i / 16.0;
                        Vec3 point = edge.getPosition(graph, d / edge.getLength());
                        double distance = point.distanceToSqr(target);
                        if (distance < best) {
                            var group = edge.getEdgeData().getGroupAtPosition(graph, d);
                            if (group != null) {
                                best = distance;
                                result = group.toString();
                            }
                        }
                    }
                }
            }
        }
        return result;
    }
}
