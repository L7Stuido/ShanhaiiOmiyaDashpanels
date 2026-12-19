package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrowdFrame;
import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Person;
import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Slot;
import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Visual;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Generate visual passengers at snapshot cadence and reuse the normal playback interpolator. */
final class LocalCrowd {
    private record Key(BlockPos anchor, boolean riding) {}
    private static final Map<Key, Layout> layouts = new HashMap<>();

    private LocalCrowd() {}

    static void clear() {
        layouts.clear();
    }

    static CrowdFrame expand(CrowdFrame frame) {
        var people = new ArrayList<>(frame.people());
        for (var group : frame.visuals()) {
            var key = new Key(group.anchor(), group.riding());
            var layout = layouts.get(key);
            if (!group.slots().isEmpty() && (layout == null || !layout.slots.equals(group.slots()))) {
                layout = new Layout(group);
                layouts.put(key, layout);
            }
            if (layout != null) layout.append(group, frame.tick(), PassengerConfig.count(group.count()), people);
        }
        layouts.values().removeIf(layout -> layout.lastTick != frame.tick());
        return new CrowdFrame(frame.tick(), List.copyOf(people));
    }

    static final class Layout {
        private final List<Slot> slots;
        private final List<Slot> seats = new ArrayList<>();
        private final List<Slot> standing = new ArrayList<>();
        private final Map<BlockPos, Vec3> floor = new HashMap<>();
        private final List<Walker> walkers = new ArrayList<>();
        private final long seed;
        private long lastTick;

        Layout(Visual group) {
            slots = group.slots();
            // The network layout version changes when a seat becomes unavailable.
            // Keep local identities tied to the place, independently of that version.
            seed = group.anchor().asLong() ^ (group.riding() ? 0x9e3779b97f4a7c15L : 0L);
            for (Slot slot : slots) {
                if (slot.seated()) seats.add(slot);
                else standing.add(slot);
                if (!group.riding()) floor.put(BlockPos.containing(slot.point()), slot.point());
            }
            // Ranking by place keeps the other riders seated when a real player takes one seat.
            seats.sort(Comparator.comparingInt(this::identity));
            standing.sort(Comparator.comparingInt(this::identity));
        }

        private int identity(Slot slot) {
            Vec3 p = slot.point();
            long hash = seed ^ Double.doubleToLongBits(p.x);
            hash = 31 * hash + Double.doubleToLongBits(p.y);
            hash = 31 * hash + Double.doubleToLongBits(p.z);
            hash = (hash ^ (hash >>> 30)) * 0xbf58476d1ce4e5b9L;
            hash = (hash ^ (hash >>> 27)) * 0x94d049bb133111ebL;
            return Long.hashCode(hash ^ (hash >>> 31));
        }

        void append(Visual group, long tick, int count, List<Person> people) {
            lastTick = tick;
            if (group.riding()) {
                int sitting = Math.clamp(Math.round(group.seated() * (count / (float) Math.max(1, group.count()))), 0, count);
                sitting = Math.min(seats.size(), Math.max(sitting, count - standing.size()));
                addRiders(group.anchor(), seats, sitting, people);
                addRiders(group.anchor(), standing, Math.min(standing.size(), count - sitting), people);
                return;
            }
            count = Math.min(count, standing.size());
            while (walkers.size() > count) walkers.removeLast();
            while (walkers.size() < count) {
                Slot slot = standing.get(walkers.size());
                walkers.add(new Walker(identity(slot), slot.point(), tick));
            }
            for (Walker walker : walkers) people.add(walker.sample(group.anchor(), floor, tick));
        }

        private void addRiders(BlockPos anchor, List<Slot> places, int count, List<Person> people) {
            for (int i = 0; i < count; i++) {
                Slot place = places.get(i);
                people.add(new Person(identity(place), anchor, place.point(), place.yaw(),
                        place.seated() ? 1 : 0, true, true));
            }
        }
    }

    private static final class Walker {
        private final int id;
        private final Random random;
        private Vec3 from, target;
        private long start;
        private int duration, steps;
        private float yaw;

        Walker(int id, Vec3 point, long tick) {
            this.id = id;
            random = new Random(id);
            from = target = point;
            yaw = random.nextFloat() * (float) (2 * Math.PI);
            start = tick + random.nextInt(100);
        }

        Person sample(BlockPos anchor, Map<BlockPos, Vec3> floor, long tick) {
            if (tick >= start + duration) {
                from = target;
                if (steps == 0 && duration > 0) {
                    duration = 0;
                    start = tick + 60 + random.nextInt(180);
                } else {
                    if (steps == 0) steps = 2 + random.nextInt(6);
                    chooseStep(floor, tick);
                }
            }
            double blend = duration == 0 ? 1 : Math.clamp((tick - start) / (double) duration, 0, 1);
            Vec3 point = duration == 0 ? target : from.lerp(target, blend);
            return new Person(id, anchor, point, yaw, 0, false, duration == 0);
        }

        private void chooseStep(Map<BlockPos, Vec3> floor, long tick) {
            // Cardinal neighbours only: never cut an unpainted corner on an angled platform.
            BlockPos cell = BlockPos.containing(from);
            int first = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                BlockPos next = switch ((first + i) % 4) {
                    case 0 -> cell.north();
                    case 1 -> cell.south();
                    case 2 -> cell.east();
                    default -> cell.west();
                };
                Vec3 point = floor.get(next);
                if (point == null || Math.abs(point.y - from.y) > .6) continue;
                target = point;
                yaw = (float) Math.atan2(target.x - from.x, target.z - from.z);
                start = tick;
                duration = 12 + 4 * random.nextInt(3);
                steps--;
                return;
            }
            steps = duration = 0;
            start = tick + 100;
        }
    }
}
