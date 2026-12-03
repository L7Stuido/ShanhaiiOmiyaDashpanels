package jp.omiyalab.omiyasignals;

import java.util.Map;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.TrackEdge;

import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.server.MinecraftServer;

public final class DispatchManager {
    private static volatile DispatchSavedData activeData;
    private static volatile MinecraftServer activeServer;

    private DispatchManager() {
    }

    public static void attach(MinecraftServer server, DispatchSavedData data) {
        activeServer = server;
        activeData = data;
    }

    public static void detach() {
        activeData = null;
        activeServer = null;
    }

    public static DispatchSavedData data() {
        return activeData;
    }

    public static MinecraftServer server() {
        return activeServer;
    }

    public static boolean isSectionClosed(UUID id) {
        return isSectionClosed(id, null);
    }

    public static boolean isSectionClosed(UUID id, UUID queryRoot) {
        DispatchSavedData data = activeData;
        return data != null && (data.isSectionClosed(id) || data.isEmergencyGroup(id) || data.isRouteSectionBlocked(id, queryRoot));
    }

    public static boolean isTransitionAllowed(TrackEdge incoming, TrackEdge outgoing) {
        DispatchSavedData data = activeData;
        if (data == null || incoming.node2 != outgoing.node1) {
            return true;
        }
        String selected = data.getSwitchRoute(RailIds.node(incoming.node2));
        if (selected == null) {
            return true;
        }
        return selected.equals(RailIds.route(RailIds.edge(incoming), RailIds.edge(outgoing)));
    }

    public static void rerouteCreateTrains() {
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train.navigation.destination == null) {
                continue;
            }
            DiscoveredPath replacement = train.navigation.findPathTo(train.navigation.destination, Double.MAX_VALUE);
            if (replacement == null) {
                train.navigation.cancelNavigation();
            } else {
                train.navigation.startNavigation(replacement);
            }
        }
    }

    public static Map<String, String> switches() {
        DispatchSavedData data = activeData;
        return data == null ? Map.of() : data.switchRoutes();
    }
}
