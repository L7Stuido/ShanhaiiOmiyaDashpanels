package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Person;
import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Slot;
import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Visual;
import com.shanhaii.omiyadashpanels.crew.client.CrowdRenderer.Motion;
import com.shanhaii.omiyadashpanels.crew.client.LocalCrowd.Track;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LocalCrowdTest {
    private static Visual platform(BlockPos anchor, List<Slot> slots) {
        return new Visual(1, anchor, Vec3.ZERO, Vec3.ZERO, 320, 0, false, 1L, slots, 0);
    }

    @Test void mirroredPlatformsKeepSeparateContinuousPathsAcrossRefresh() {
        var slots = new ArrayList<Slot>();
        for (int x = -5; x < 5; x++) {
            for (int z = -80; z < 80; z++) {
                slots.add(new Slot(new Vec3(x + .5, 0, z + .5), 0, false));
            }
        }
        var first = platform(new BlockPos(101, 64, 250), slots);
        var second = platform(new BlockPos(113, 64, 250), slots);
        var left = new LocalCrowd.Layout(first, null);
        var right = new LocalCrowd.Layout(second, null);
        var previous = new HashMap<Track, Motion>();
        int moving = 0;
        for (int tick = 0; tick < 400; tick += 4) {
            if (tick == 200) {
                first = platform(first.anchor(), slots.reversed());
                left = new LocalCrowd.Layout(first, left);
            }
            var next = new HashMap<Track, Person>();
            left.append(first, tick, 320, next::put);
            assertEquals(320, next.size());
            var skins = new HashSet<Integer>();
            for (Person person : next.values()) skins.add(person.id());
            assertEquals(320, skins.size());
            right.append(second, tick, 320, next::put);
            assertEquals(640, next.size());
            for (var entry : next.entrySet()) {
                Motion last = previous.get(entry.getKey());
                Motion now = Motion.advance(last, entry.getValue());
                if (tick > 0) {
                    assertNotNull(last);
                    assertSame(last.to(), now.from());
                    double step = now.from().offset().distanceTo(now.to().offset());
                    assertTrue(step <= 1.0 / 3 + 1e-6);
                    if (step > 0) moving++;
                }
                previous.put(entry.getKey(), now);
            }
        }
        assertTrue(moving > 640);
    }

    @Test void repeatedAppearanceDoesNotMergeLocalAndServerTracks() {
        var slots = List.of(new Slot(Vec3.ZERO, 1, true), new Slot(Vec3.ZERO, 0, false));
        var car = new Visual(1, BlockPos.ZERO, Vec3.ZERO, Vec3.ZERO, 2, 1, true, 1, slots, 0);
        var people = new HashMap<Track, Person>();
        new LocalCrowd.Layout(car, null).append(car, 0, 2, people::put);
        assertEquals(2, people.size());
        int id = people.values().iterator().next().id();
        for (Person person : people.values()) assertEquals(id, person.id());
        assertFalse(people.containsKey(Track.server(id)));
    }

    @Test void discontinuityResetsStrideButDoorwayRetainsPreviousAnchor() {
        Person origin = new Person(1, BlockPos.ZERO, Vec3.ZERO, 0, 0, false);
        Person step = new Person(1, BlockPos.ZERO, new Vec3(.2, 0, 0), 0, 0, false);
        Motion walking = Motion.advance(Motion.advance(null, origin), step);
        assertEquals(1, walking.phase(), 1e-6);
        Person reset = new Person(1, BlockPos.ZERO, new Vec3(50, 0, 0), 0, 0, false);
        Motion stopped = Motion.advance(walking, reset);
        assertSame(reset, stopped.from());
        assertEquals(0, stopped.phase());
        Person boarding = new Person(1, new BlockPos(100, 0, 0), new Vec3(-50, 0, 0), 0, 0, true);
        assertSame(reset, Motion.advance(stopped, boarding).from());
    }
}
