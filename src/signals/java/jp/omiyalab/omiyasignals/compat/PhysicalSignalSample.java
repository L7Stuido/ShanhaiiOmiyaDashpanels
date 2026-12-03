package jp.omiyalab.omiyasignals.compat;

public record PhysicalSignalSample(String trainId, String dimension, String edgeId, String headingNodeId, double speed, double fraction) {
    public PhysicalSignalSample(String trainId, String dimension, String edgeId, String headingNodeId, double speed) {
        this(trainId, dimension, edgeId, headingNodeId, speed, Double.NaN);
    }
}
