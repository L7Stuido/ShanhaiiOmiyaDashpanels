package jp.omiyalab.omiyasignals.compat;

import java.util.List;
import java.util.Set;
import java.util.Map;
import jp.omiyalab.omiyasignals.rail.TrainOccupancy.Extent;
import java.util.UUID;

public record PhysicalTrainView(
    String id,
    UUID ticketOwner,
    String name,
    String driverName,
    String trainNumber,
    String color,
    boolean atsActive,
    String dimension,
    double x,
    double y,
    double z,
    double speed,
    String edgeId,
    String headingNodeId,
    String headEdgeId,
    double headX,
    double headY,
    double headZ,
    double tailX,
    double tailY,
    double tailZ,
    List<PhysicalCarView> cars,
    Set<UUID> occupiedGroups,
    Set<String> occupiedEdges,
    Map<String, Extent> occupiedSpans
) {
    public PhysicalTrainView {
        cars = List.copyOf(cars);
        occupiedSpans = Map.copyOf(occupiedSpans);
        occupiedGroups = Set.copyOf(occupiedGroups);
        occupiedEdges = Set.copyOf(occupiedEdges);
        trainNumber = trainNumber == null ? "" : trainNumber;
        color = color == null ? "" : color;
        name = name == null ? "" : name;
        driverName = driverName == null ? "" : driverName;
    }

    public record PhysicalCarView(
        double x,
        double y,
        double z,
        double frontX,
        double frontY,
        double frontZ,
        double backX,
        double backY,
        double backZ
    ) {
        public PhysicalCarView(double x, double y, double z) {
            this(x, y, z, x, y, z, x, y, z);
        }
    }
}
