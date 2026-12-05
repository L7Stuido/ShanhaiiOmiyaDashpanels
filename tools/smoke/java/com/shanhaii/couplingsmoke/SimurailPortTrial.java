package com.shanhaii.couplingsmoke;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("simurail_port_trial") @PrefixGameTestTemplate(false)
public class SimurailPortTrial {
    @GameTest(template="empty",batch="native")
    public static void half(GameTestHelper h) throws Exception {
        RailwayTractionSmoke.half_and_none_preserve_native_stress_physics(h);
    }
    @GameTest(template="empty",batch="takeover")
    public static void full(GameTestHelper h) throws Exception {
        RailwayTractionSmoke.same_body_pressure_cab_and_faults(h);
    }
}
