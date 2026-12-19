package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class PlatformPhotographyTest {
    @Test void oneInTenAndTrackEntryDwellDeparture() {
        assertEquals(1000,IntStream.range(-5000,5000).filter(id -> PlatformPhotography.enthusiast(id,10)).count());
        for (int side : new int[]{-1,1}) {
            var feet = new Vec3(side*5,0,0);
            assertTrue(Float.isNaN(aim(feet,-60)));
            assertTrue(Math.abs(aim(feet,-30))>Math.PI/2);
            assertEquals(-side*Math.PI/2,aim(feet,0),.001);
            assertTrue(Math.abs(aim(feet,30))<Math.PI/2);
            assertTrue(Float.isNaN(aim(feet,60)));
        }
        assertTrue(Float.isNaN(aim(new Vec3(5,8,0),0)));
        assertTrue(Float.isNaN(aim(new Vec3(18,0,0),0)));
    }

    private static float aim(Vec3 feet,double z) {
        return PlatformPhotography.aim(feet,List.of(new PlatformPhotography(new Vec3(0,0,z),0,1)));
    }

    @Test void configurableProbabilityAndOldJson() {
        var gson = new com.google.gson.Gson();
        var plan = gson.fromJson("""
              {"floor":0,"rate":10,"speed":12,"capacity":20,"areas":[]}
              """,PlatformPlan.class);
        assertEquals(10,plan.photographers());
        for (int percent : new int[]{0,1,10,37,100}) {
            assertEquals(percent*100,IntStream.range(-5000,5000)
                    .filter(id -> PlatformPhotography.enthusiast(id,percent)).count());
            var next = new PlatformPlan(0,12,60,20,13,5,1,List.of(),percent);
            assertEquals(percent,gson.fromJson(gson.toJson(next),PlatformPlan.class).photographers());
        }
        assertThrows(IllegalArgumentException.class,()->new PlatformPlan(0,1,10,10,10,1,1,List.of(),101));
    }

    @Test void platformPhotographyStaysOnGroundAfterSync() {
        var person = new CrowdFrame.Person(10,null,Vec3.ZERO,0,0,false,true);
        var copy = CrowdFrame.Person.decode(10,null,Vec3.ZERO,0,0,person.flags());
        assertEquals(person,copy);
        assertFalse(copy.riding());
    }
}
