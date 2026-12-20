package com.shanhaii.omiyadashpanels.operations.shadow;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShadowRunTest {
    private static final Gson JSON = new Gson();
    private static final ShadowRun.Identity ID = new ShadowRun.Identity(new UUID(9, 2), new UUID(0, 4), 1, 4);

    private static ShadowRun create() {
        var car = new ShadowRun.Car(new ShadowBrakes(new UUID(0, 1), 400, 150, 700,
                false, false, false, false), false, 42, 20);
        var plan = new ShadowRun.Plan(ID, ShadowRun.Series.BP101, true, true, true, true,
                20, -.01, 100, .5, .9, List.of(car),
                List.of(new ShadowBlocks.Section("A", 0, 100), new ShadowBlocks.Section("B", 100, 500)),
                List.of(new ShadowRun.Stop(150, 50, 35, 10), new ShadowRun.Stop(400, 10, 0, 12)));
        return new ShadowRun(plan);
    }

    private static ShadowRun reload(ShadowRun run) {
        var saved = run.checkpoint();
        var reloaded = new ShadowRun(JSON.fromJson(JSON.toJson(saved), ShadowRun.Checkpoint.class));
        assertEquals(saved, reloaded.checkpoint());
        return reloaded;
    }

    @Test
    void replaySurvivesOneHundredResumesAndCommitsOnlyOnce() {
        var uninterrupted = create();
        var replay = create();
        uninterrupted.permit(2);
        replay.permit(2);
        for (int i = 0; i < 100; i++) {
            for (int t = 0; t < 25; t++) {
                uninterrupted.tick();
                replay.tick();
            }
            replay = reload(replay);
            assertEquals(uninterrupted.checkpoint(), replay.checkpoint());
            assertEquals(uninterrupted.occupied(), replay.occupied());
        }
        var end = replay.checkpoint();
        assertEquals(ShadowRun.Phase.RESTORING, end.phase());
        assertEquals(30, end.cars().getFirst().onboard());
        assertFalse(replay.confirm(new ShadowRun.Identity(ID.train(), ID.service(), 2, 4), end.cars()));
        assertFalse(replay.confirm(new ShadowRun.Identity(ID.train(), ID.service(), 1, 3), end.cars()));
        assertTrue(replay.confirm(ID, end.cars()));
        assertFalse(reload(replay).confirm(ID, end.cars()));
    }

    @Test
    void redSignalHoldsAtClearanceAndPermitsCanBeExtended() {
        var run = create();
        run.tick();
        run = reload(run);
        run.permit(1);
        for (int i = 0; i < 1000; i++) run.tick();
        assertEquals(98, run.checkpoint().motion().position());
        assertEquals(ShadowRun.Phase.WAITING, run.checkpoint().phase());
        assertEquals(java.util.Set.of("A"), run.occupied());
        run.permit(2);
        for (int i = 0; i < 600 && run.checkpoint().nextStop() == 0; i++) run.tick();
        assertEquals(ShadowRun.Phase.DWELL, run.checkpoint().phase());
        run = reload(run);
        assertEquals(42, run.checkpoint().cars().getFirst().onboard());
        run.tick();
        assertEquals(42, run.checkpoint().cars().getFirst().onboard());
    }

    @Test
    void authorityWithdrawalFreezesLastKnownSpan() {
        var run = create();
        run.permit(2);
        for (int i = 0; i < 160; i++) run.tick();
        var previous = run.checkpoint().motion();
        run.permit(0);
        run.tick();
        assertEquals(ShadowRun.Phase.HOLD, run.checkpoint().phase());
        assertEquals(previous, run.checkpoint().motion());
        assertEquals(run.occupied(), reload(run).occupied());
    }
}
