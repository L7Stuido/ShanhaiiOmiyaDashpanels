package jp.omiyalab.omiyasignals.model;

import java.util.UUID;

public record StationApproach(UUID id, String name, String direction, String edgeId) {
}
