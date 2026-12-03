package jp.omiyalab.omiyasignals.compat.simurail;

import java.util.HashSet;
import java.util.Set;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Locates a physical train from its ATS-S responder position.  This keeps the
 * responder as the source of identity, position, direction and signal
 * sampling, even while SimuRail is rebuilding a bogey group.
 */
final class SimurailResponderTrackLookup {
    private static final double BLOCKS_PER_SECOND = 20.0;
    private static final double MAX_TRACK_DISTANCE_SQUARED = 32.0 * 32.0;

    private SimurailResponderTrackLookup() {
    }

    record Sample(
        TrackGraph graph,
        TrackEdge edge,
        double position,
        String edgeId,
        String headingNodeId,
        double speed,
        Set<java.util.UUID> groups
    ) {
        Sample {
            groups = Set.copyOf(groups);
        }
    }

    static Vec3 worldPosition(SubLevel body, BlockPos localPos) {
        if (localPos == null) {
            return Vec3.ZERO;
        }
        Vec3 local = Vec3.atCenterOf(localPos);
        if (body == null) {
            return local;
        }
        Level level = body.getLevel();
        if (level != null) {
            try {
                return Sable.HELPER.projectOutOfSubLevel(level, local);
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        try {
            return body.logicalPose().transformPosition(local);
        } catch (RuntimeException | LinkageError ignored) {
            return local;
        }
    }

    static Vec3 velocity(SubLevel body, BlockPos localPos) {
        if (body == null || body.getLevel() == null || localPos == null) {
            return Vec3.ZERO;
        }
        try {
            // Sable returns the velocity at the local responder point and
            // includes the body's angular contribution.  Its physics units
            // are blocks/second; consumers convert to blocks/tick below.
            return Sable.HELPER.getVelocity(body.getLevel(), body, Vec3.atCenterOf(localPos));
        } catch (RuntimeException | LinkageError ignored) {
            return Vec3.ZERO;
        }
    }

    static double speedMagnitude(SubLevel body, BlockPos localPos) {
        return velocity(body, localPos).length() / BLOCKS_PER_SECOND;
    }

    static Sample locate(SubLevel body, BlockPos localPos) {
        if (body == null || body.isRemoved() || body.getLevel() == null || localPos == null) {
            return null;
        }
        Level level = body.getLevel();
        String dimension = level.dimension().location().toString();
        Vec3 target = worldPosition(body, localPos);
        Vec3 velocity = velocity(body, localPos);
        Candidate best = null;
        Set<String> visitedEdges = new HashSet<>();

        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var location : graph.getNodes()) {
                if (location.getDimension() == null
                    || !dimension.equals(location.getDimension().location().toString())) {
                    continue;
                }
                TrackNode node = graph.locateNode(location);
                if (node == null) {
                    continue;
                }
                for (TrackEdge edge : graph.getConnectionsFrom(node).values()) {
                    if (edge == null || edge.isInterDimensional() || edge.getLength() <= 0) {
                        continue;
                    }
                    String edgeId = RailIds.edge(edge);
                    if (!visitedEdges.add(edgeId)) {
                        continue;
                    }
                    int samples = Math.max(8, Math.min(128, (int) Math.ceil(edge.getLength() / 4.0)));
                    Vec3 previous = null;
                    for (int index = 0; index <= samples; index++) {
                        double t = index / (double) samples;
                        Vec3 point;
                        try {
                            point = edge.getPosition(graph, t);
                        } catch (RuntimeException ignored) {
                            continue;
                        }
                        if (point == null) {
                            continue;
                        }
                        double fraction = t;
                        Vec3 closest = point;
                        if (previous != null) {
                            Vec3 segment = point.subtract(previous);
                            double u = Math.clamp(target.subtract(previous).dot(segment) / Math.max(1e-16, segment.lengthSqr()), 0, 1);
                            closest = previous.add(segment.scale(u));
                            fraction = (index - 1 + u) / samples;
                        }
                        previous = point;
                        double distance = closest.distanceToSqr(target);
                        if (best == null || distance < best.distanceSquared) {
                            best = new Candidate(graph, edge, edgeId, fraction, distance);
                        }
                    }
                }
            }
        }

        if (best == null || best.distanceSquared > MAX_TRACK_DISTANCE_SQUARED) {
            return null;
        }

        double along = best.t * best.edge.getLength();
        Vec3 tangent;
        try {
            // TrackEdge#getDirectionAt takes a distance along the edge,
            // whereas getPosition takes a normalized parameter.
            tangent = best.edge.getDirectionAt(along);
        } catch (RuntimeException ignored) {
            tangent = best.edge.getDirection(true);
        }
        if (tangent == null || tangent.lengthSqr() < 1.0e-10) {
            tangent = best.edge.getDirection(true);
        }
        if (tangent == null || tangent.lengthSqr() < 1.0e-10) {
            return null;
        }
        tangent = tangent.normalize();
        double speed = velocity.dot(tangent) / BLOCKS_PER_SECOND;
        double direction = speed;
        if (Math.abs(speed) < 1e-4 && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            for (var panel : com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(serverLevel)) {
                if (Sable.HELPER.getContaining(panel) != body) continue;
                for (var module : panel.getModules().values()) {
                    if (!(module instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule cab)
                            || cab.status()!=com.shanhaii.dashpanels.reverser.content.TrainControlModule.TRANSMITTING) continue;
                    var axis=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.worldForward(cab);
                    var direct=com.shanhaii.omiyadashpanels.operations.AutomaticDriving.directCommand(cab);
                    Integer sign=direct==null?com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.reverserSign(cab,
                            com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.localModules(cab)):Integer.valueOf(direct.direction());
                    if(axis!=null && sign!=null && sign!=0)direction=axis.dot(tangent.x,tangent.y,tangent.z)*sign;
                }
            }
        }
        String heading = direction < -1.0e-4
            ? RailIds.node(best.edge.node1)
            : RailIds.node(best.edge.node2);

        Set<java.util.UUID> groups = new HashSet<>();
        addGroup(groups, best.edge.getEdgeData().getGroupAtPosition(best.graph, along));
        addGroup(groups, best.edge.getEdgeData().getGroupAtPosition(best.graph, Math.max(0, along - 0.25)));
        addGroup(groups, best.edge.getEdgeData().getGroupAtPosition(best.graph,
            Math.min(best.edge.getLength(), along + 0.25)));
        return new Sample(best.graph, best.edge, along, best.edgeId, heading, speed, groups);
    }

    private static void addGroup(Set<java.util.UUID> groups, java.util.UUID group) {
        if (group != null && Create.RAILWAYS.signalEdgeGroups.containsKey(group)) {
            groups.add(group);
        }
    }

    private record Candidate(TrackGraph graph, TrackEdge edge, String edgeId, double t, double distanceSquared) {
    }
}
