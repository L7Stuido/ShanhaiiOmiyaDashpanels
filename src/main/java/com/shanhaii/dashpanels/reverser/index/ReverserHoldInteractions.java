package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.content.KeyedReverserHoldInteraction;
import com.shanhaii.dashpanels.reverser.content.MultiValveHoldInteraction;
import com.shanhaii.dashpanels.reverser.content.SingleValveHoldInteraction;
import com.shanhaii.dashpanels.reverser.content.ThrottleHoldInteraction;
import com.shanhaii.dashpanels.reverser.content.ElectricControllerHoldInteraction;
import com.shanhaii.dashpanels.reverser.content.MNotchHoldInteraction;

import com.shanhaii.omiyadashpanels.instrument.CombinedHold;

import static moth.boxxed.panels.api.module.interaction.ModuleHoldInteractionManager.register;

public final class ReverserHoldInteractions {
    public static final KeyedReverserHoldInteraction KEYED_REVERSER =
            register(new KeyedReverserHoldInteraction());

    public static final MultiValveHoldInteraction MULTIVALVE =
            register(new MultiValveHoldInteraction());

    public static final SingleValveHoldInteraction SINGLEVALVE =
            register(new SingleValveHoldInteraction());

    public static final ThrottleHoldInteraction THROTTLE =
            register(new ThrottleHoldInteraction());

    public static final ElectricControllerHoldInteraction ELECTRIC_CONTROLLER =
            register(new ElectricControllerHoldInteraction());

    public static final MNotchHoldInteraction M_NOTCH =
            register(new MNotchHoldInteraction());

    public static final CombinedHold COMBINED = register(new CombinedHold());

    private ReverserHoldInteractions() {
    }
}
