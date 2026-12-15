package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import static com.shanhaii.omiyadashpanels.crew.Uniforms.Style.*;
import static org.junit.jupiter.api.Assertions.*;

class UniformsTest {
    private final Gson json = new Gson();

    @Test void independentRoleChoicesRoundTrip() {
        assertEquals(Uniforms.DEFAULT, Uniforms.unpack(0));
        assertEquals(0x0102, new Uniforms(GERMANY, CHINA).packed());
        for (var driver : Uniforms.Style.values()) {
            for (var conductor : Uniforms.Style.values()) {
                var pair = new Uniforms(driver, conductor);
                assertEquals(pair, Uniforms.unpack(pair.packed()));
            }
        }
    }

    @Test void changingUniformsPreservesLegacyRoute() {
        var route = json.fromJson("""
                {"floor":4,"aisle":[{"x":1,"z":2}],"doors":[{"x":8,"z":9}],
                 "seats":[],"stands":[{"x":3,"z":4}]}
                """, CabinPlan.class);
        assertNull(route.uniforms());
        var pair = new Uniforms(CHINA, JAPAN);
        var changed = CabinPlan.withUniforms(route, pair);
        var saved = json.fromJson(json.toJson(changed), CabinPlan.class);
        assertFalse(saved.defaultRoute());
        assertEquals(pair, saved.uniforms());
        assertEquals(route, CabinPlan.withUniforms(saved, null));
    }

    @Test void uniformsOnlyKeepTheDefaultRoute() {
        var plan = CabinPlan.withUniforms(null, new Uniforms(GERMANY, CHINA));
        var saved = json.fromJson(json.toJson(plan), CabinPlan.class);
        assertTrue(saved.defaultRoute());
        assertEquals(plan, saved);
        assertEquals(Uniforms.DEFAULT, CabinPlan.withUniforms(saved, Uniforms.DEFAULT).uniforms());
    }
}
