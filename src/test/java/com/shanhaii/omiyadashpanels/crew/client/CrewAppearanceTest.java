package com.shanhaii.omiyadashpanels.crew.client;

import org.junit.jupiter.api.Test;
import java.util.EnumSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class CrewAppearanceTest {
    @Test void indexIsRestrictedToKnownHashesAndSkipsBodyParts() {
        String hash = "a".repeat(64);
        var list = PassengerWardrobe.candidates("""
                {"skins":[{"texture":"%s"},{"texture":"%s"},{"texture":"https://other.test/"},
                {"texture":"%s","name":"model_ARM_RIGHT_0"},{"texture":null}]}
                """.formatted(hash,hash,"b".repeat(64)));
        assertEquals(Set.of(hash),list);
    }

    @Test void validateBeforeDecoding() throws Exception {
        try (var in = getClass().getResourceAsStream("/assets/reverser_addon/textures/crew/commuter_0.png")) {
            assertNotNull(in);
            byte[] original = in.readAllBytes();
            assertEquals(4096,PassengerWardrobe.decode(original,false).length);
            original[19] = 63;
            assertNull(PassengerWardrobe.decode(original,true));
            assertNull(PassengerWardrobe.decode(new byte[70000],true));
        }
    }

    @Test void duplicateFacesAndClothesIgnoreUnusedPixels() {
        int[] first = new int[64*64];
        int[] second = new int[64*64];
        second[0]=0xff556677;
        assertEquals(PassengerWardrobe.appearance(first),PassengerWardrobe.appearance(second));
        second[20*64+20]=0xff554477;
        assertNotEquals(PassengerWardrobe.appearance(first),PassengerWardrobe.appearance(second));
    }

    @Test void settledActivitiesAndDutyPriority() {
        var options = EnumSet.noneOf(PassengerIdle.Activity.class);
        var a = new PassengerIdle();
        for (int id=-128;id<128;id++) {
            a.sample(id,true,150,1);
            options.add(a.activity);
            a.sample(id,false,230,1);
            assertEquals(PassengerIdle.activity(id), a.activity);
            for (boolean driver : new boolean[]{true,false}) {
                assertEquals(CrewIdle.STILL,CrewIdle.sample(id,driver,20,1));
                assertEquals(CrewIdle.sample(id,driver,50,0),CrewIdle.sample(id,driver,50,0));
            }
        }
        assertEquals(4,options.size());
        a.photograph(10,70,1,true);
        assertEquals(PassengerIdle.Activity.LANDSCAPE,a.activity);
        for (int i=0;i<100;i++) {
            a.photograph(i,70,1,false);
            options.add(a.activity);
        }
        assertEquals(EnumSet.allOf(PassengerIdle.Activity.class),options);
    }
}
