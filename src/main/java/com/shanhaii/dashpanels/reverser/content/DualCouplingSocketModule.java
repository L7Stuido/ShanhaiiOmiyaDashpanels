package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.index.ReverserModules;

/** Two open sockets supplied with a parked jumper, with separately adjustable positions. */
public final class DualCouplingSocketModule extends CouplingSocketModule {
    public DualCouplingSocketModule(int x, int y) {
        super(ReverserModules.DUAL_COUPLING_SOCKET.get(), x, y, true);
    }
}
