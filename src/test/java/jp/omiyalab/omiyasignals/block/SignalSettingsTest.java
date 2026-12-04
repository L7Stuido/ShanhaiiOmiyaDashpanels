package jp.omiyalab.omiyasignals.block;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SignalSettingsTest {
    @Test void stockHangerAndCustomDropSurviveSaveAndOtherWrenchOperations(){
        var settings=SignalSettings.DEFAULT;
        var legacy=settings.save();
        legacy.remove("HangingExtension");
        assertEquals(0,SignalSettings.read(legacy).hangingExtension());
        for(char head='a';head<='h';head++){
            var extended=settings.withHangingExtension(48).appearance(""+head,true,true,"X2",14,3)
                    .transform(1,2,3,15,30,45).withPlateOffset(7).withNumberOffset(-5).detection("binding",80);
            assertEquals(48,extended.hangingExtension());
            assertEquals(extended,SignalSettings.read(extended.save()));
            assertEquals(48,extended.appearance(""+head,true,false,"X2",14,3).hangingExtension());
            assertEquals(14,extended.poleOffset());
            assertEquals(0,extended.withHangingExtension(-1).hangingExtension());
            assertEquals(128,extended.withHangingExtension(129).hangingExtension());
        }
    }
}
