package jp.omiyalab.omiyasignals.model;

public record DispatchLogEntry(
    long tick,
    long timeMs,
    String actor,
    String action,
    String target,
    String detail
) {
    public DispatchLogEntry {
        actor = actor == null || actor.isBlank() ? "system" : actor;
        action = action == null ? "" : action;
        target = target == null ? "" : target;
        detail = detail == null ? "" : detail;
    }
}
