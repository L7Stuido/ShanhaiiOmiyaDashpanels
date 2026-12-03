package com.shanhaii.omiyadashpanels.cab.client;

import com.shanhaii.dashpanels.reverser.content.TrainDynamicsPackets;
import java.util.*;

/** Bounded client history shared by the cab widget and total-control graph screen. */
public final class TrainDynamicsClient {
    private static final int MAX_FRAMES = 301;
    private static final long WINDOW_TICKS = 600;
    private static final Map<UUID, History> HISTORIES = new HashMap<>();
    private static final class History {
        UUID train;
        final ArrayDeque<TrainDynamicsPackets.Frame> frames = new ArrayDeque<>();
    }

    private TrainDynamicsClient() { }

    public static void accept(TrainDynamicsPackets.Frame frame) {
        History history = HISTORIES.computeIfAbsent(frame.stream(), ignored -> new History());
        if (!Objects.equals(history.train, frame.train())) {
            history.train = frame.train();
            history.frames.clear();
        }
        TrainDynamicsPackets.Frame last = history.frames.peekLast();
        if (last != null && last.tick() > frame.tick()) history.frames.clear();
        else if (last != null && last.tick() == frame.tick()) history.frames.removeLast();
        history.frames.addLast(frame);
        while (history.frames.size() > MAX_FRAMES) history.frames.removeFirst();
        while (!history.frames.isEmpty() && frame.tick() - history.frames.peekFirst().tick() > WINDOW_TICKS)
            history.frames.removeFirst();
    }

    public static List<TrainDynamicsPackets.Frame> history(UUID stream) {
        History history = HISTORIES.get(stream);
        return history == null ? List.of() : List.copyOf(history.frames);
    }

    public static TrainDynamicsPackets.Frame latest(UUID stream) {
        History history = HISTORIES.get(stream);
        return history == null ? null : history.frames.peekLast();
    }

    public static void clear(UUID stream) { if (stream != null) HISTORIES.remove(stream); }
    public static void clear() { HISTORIES.clear(); }
}
