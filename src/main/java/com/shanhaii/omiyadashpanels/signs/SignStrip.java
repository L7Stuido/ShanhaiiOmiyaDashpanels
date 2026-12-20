package com.shanhaii.omiyadashpanels.signs;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Action;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Step;
import com.shanhaii.omiyadashpanels.consist.TimetablePlacement;
import jp.omiyalab.omiyasignals.model.StationZone;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Ordered by step, including repeated visits. The first six zero-based positions belong to the model. */
public record SignStrip(UUID run, int revision, Face code, List<Stop> stops) {
    public static final int FIXED = SignLayout.DEFAULTS.size();
    static final int MAX_STOPS = 1024;
    static final int MAX_TEXT = 128;
    public static final UUID NONE = new UUID(0,0);
    public static final Face BLANK = new Face("", "", 0);
    public static final SignStrip EMPTY = new SignStrip(NONE, 0, BLANK, List.of());

    public record Face(String local, String latin, int image) {
        public Face {
            local = clean(local);
            latin = clean(latin);
        }
        public Face(String local) { this(local,"",0); }
    }
    public record Stop(int step, UUID station, Face face) {}

    private static String clean(String value) {
        if (value == null) return "";
        value = value.strip();
        if (value.length() <= MAX_TEXT) return value;
        return value.substring(0, Character.isHighSurrogate(value.charAt(MAX_TEXT-1)) ? MAX_TEXT-1 : MAX_TEXT);
    }

    private static String first(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.strip();
        return "";
    }

    static Face station(Step step, StationZone zone) {
        var names = zone == null || zone.passenger() == null ? null : zone.passenger().names();
        return new Face(first(names == null ? "" : names.local(), zone == null ? "" : zone.name(), step.station()),
                names == null ? "" : names.latin(),0);
    }

    static SignStrip build(Run run, Function<UUID,StationZone> lookup) {
        var stops = new ArrayList<Stop>();
        var steps = run.route.steps();
        for (int index = 0; index < steps.size() && stops.size() < MAX_STOPS; index++) {
            Step step = steps.get(index);
            boolean loop = step.action() == Action.LOOP;
            if (!loop && !step.passengerReversal() && step.action() != Action.TERMINATE) continue;
            var zone = step.stationId() == null ? null : lookup.apply(step.stationId());
            Face face = loop ? loopDirection(run,step,zone,lookup) : station(step,zone);
            String local = first(TimetablePlacement.destinationOverride(run,index),
                    loop ? TimetablePlacement.loopDirection(run) : "");
            String latin = TimetablePlacement.latinOverride(run,index);
            face = new Face(first(local,face.local),first(latin,local.isEmpty() ? face.latin : ""),0);
            stops.add(new Stop(index,step.stationId() == null ? NONE : step.stationId(),face));
            if (loop || step.action() == Action.TERMINATE) break;
        }
        return new SignStrip(run.id,run.route.revision(),new Face(first(TimetablePlacement.displayCode(run),run.trainNumber)),List.copyOf(stops));
    }

    private static Face loopDirection(Run run, Step loop, StationZone zone, Function<UUID,StationZone> lookup) {
        Step origin = run.route.steps().get(Math.clamp(loop.loopTo(),0,run.route.steps().size()-1));
        if (zone == null && origin.stationId() != null) zone = lookup.apply(origin.stationId());
        UUID track = loop.trackId() != null ? loop.trackId() : origin.trackId();
        if (zone != null && zone.passenger() != null && track != null) {
            for (var platform : zone.passenger().faces()) {
                if (!track.equals(platform.trackId()) || platform.direction() == null) continue;
                var d = platform.direction();
                var label = first(d.local(),d.ja(),d.zh());
                if (!label.isEmpty()) return new Face(label,d.en(),0);
            }
        }
        return new Face(first(run.route.name(),loop.station(),"环行"));
    }

    int target(int step, int fallback) {
        for (int i=0; i<stops.size(); i++) if (stops.get(i).step >= step) return FIXED+i;
        return fallback;
    }

    public Face face(SignLayout layout, int slot) {
        if (layout.role() == SignLayout.Role.RUN_CODE) return code;
        if (slot < FIXED) return new Face(layout.fixed().get(Math.max(0,slot)));
        return slot-FIXED < stops.size() ? stops.get(slot-FIXED).face : BLANK;
    }

    /** A driver's temporary selection follows the same strip until explicitly released. */
    record Manual(Face code, Face destination, int fixed) {
        static final Manual FOLLOW = new Manual(null,null,-1);
        SignStrip apply(SignStrip timetable) {
            if (code == null && destination == null) return timetable;
            var stops = timetable.stops;
            if (destination != null) {
                var custom = new ArrayList<>(stops);
                custom.add(new Stop(Integer.MAX_VALUE,NONE,destination));
                stops = List.copyOf(custom);
            }
            return new SignStrip(timetable.run,timetable.revision,code == null ? timetable.code : code,stops);
        }

        int target(SignStrip timetable, int step, int fallback) {
            if (fixed >= 0) return fixed;
            return destination == null ? timetable.target(step,fallback) : FIXED+timetable.stops.size();
        }
    }

    public record Motion(float from, int target, long tick, int duration) {
        public static Motion still(int slot) { return new Motion(slot,slot,0,0); }

        public float position(long time, float partial) {
            if (duration == 0) return target;
            float progress = Math.clamp(((time-tick)+partial)/duration,0f,1f);
            return from+(target-from)*ease(progress);
        }

        Motion move(int next, long time, int ticksPerFrame, int last) {
            if (target == next && from <= last) return this;
            float start = Math.clamp(position(time,0),0f,(float)last);
            int ticks = Math.round(Math.abs(next-start)*ticksPerFrame);
            return ticks == 0 ? still(next) : new Motion(start,next,time,ticks);
        }
    }

    public static float ease(float progress) {
        float t = Math.clamp(progress,0f,1f);
        return t*t*(3f-2f*t);
    }
}
