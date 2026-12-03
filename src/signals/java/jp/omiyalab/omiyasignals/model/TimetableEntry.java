package jp.omiyalab.omiyasignals.model;

import java.util.UUID;

public record TimetableEntry(
    UUID id,
    String trainNumber,
    UUID stationId,
    UUID approachId,
    UUID trackId,
    boolean enabled
) {
    public TimetableEntry {
        trainNumber = trainNumber == null ? "" : trainNumber.trim();
    }
}
