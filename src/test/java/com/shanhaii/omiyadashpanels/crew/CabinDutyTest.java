package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CabinDutyTest {
    private final Gson json = new Gson();
    private final CabinDuty cab = new CabinDuty("south",new CabinDuty.Mark(12,16,167),
            new CabinDuty.Mark(0,7,166),new CabinDuty.Mark(21,7,171),new CabinDuty.Mark(-21,7,171));

    @Test void passengerOnlyAndEquippedLayoutsCanShareTheTrain() {
        var route = json.fromJson("""
                {"floor":7,"aisle":[{"x":0,"z":136}],"doors":[{"x":25,"z":136}],
                 "seats":[{"x":9,"z":118}],"stands":[]}
                """,CabinPlan.class);
        assertNull(route.cab());
        var equipped = new CabinPlan(0,List.of(),List.of(),List.of(),List.of(),null,null,cab);
        assertTrue(equipped.defaultRoute());
        var restored = route.inherit(json.fromJson(json.toJson(equipped),CabinPlan.class));
        assertEquals(cab, restored.cab());
        assertEquals(7, restored.floor());
        assertEquals(route.seats(), restored.seats());
        assertEquals(cab, CabinPlan.withUniforms(restored,Uniforms.DEFAULT).cab());
        assertEquals(equipped, json.fromJson(json.toJson(equipped),CabinPlan.class));
    }

    @Test void marksUseParentTopAndRearCabLooksOutTheOppositeWindow() {
        assertEquals(Direction.SOUTH,cab.facing());
        assertEquals(new Vec3(1.25,2,10.9375),cab.seat().local());
        assertEquals(cab.rightWindow(),cab.rearWindow(1));
        assertEquals(cab.leftWindow(),cab.rearWindow(-1));
    }

    @Test void invalidCabsCannotMoveAnActorOutsideTheLayout() {
        assertThrows(IllegalArgumentException.class, () -> new CabinDuty.Mark(1025,0,0));
        assertThrows(IllegalArgumentException.class, () -> new CabinDuty.Mark(0,-129,0));
        assertThrows(IllegalArgumentException.class, () ->
                new CabinDuty("up",cab.seat(),cab.duty(),cab.leftWindow(),cab.rightWindow()));
        assertThrows(IllegalArgumentException.class, () ->
                new CabinDuty("south",cab.seat(),cab.duty(),cab.leftWindow(),null));
    }
}
