package com.shanhaii.omiyadashpanels.crew;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlatformStrollTest {
    @Test void waitingAndLegacyPhotographersHaveDifferentWireFlags() {
        var waiting = new CrowdFrame.Person(1,null,null,0,0,false,true);
        assertEquals(32,waiting.flags());
        for (int flags : new int[]{0,1,3,4,8,16,28,32}) {
            var p=CrowdFrame.Person.decode(1,null,null,0,0,flags);
            assertEquals(flags==3 || flags==4 || flags==28 || flags==32,p.settled());
            assertEquals(flags==4 || flags==28,p.action()==CrowdFrame.Person.FILM);
            if (flags!=4) assertEquals(flags,p.flags());
        }
    }
}
