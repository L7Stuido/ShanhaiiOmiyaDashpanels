package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** One independently occupied interface; a module may contain two interfaces. */
public record CouplingPort(CouplingSocketModule module, int index) {
    public CouplingPort {
        if (index < 0 || index >= module.portCount()) throw new IllegalArgumentException("port index");
    }
    public UUID socketId() { return module.socketId(index); }
    public boolean isCoverOpen() { return module.isCoverOpen(); }
    public CouplingEndpointReference linkedEndpoint() { return module.linkedEndpoint(index); }
    public void setLinkFromNetwork(CouplingEndpointReference ref) { module.setLinkFromNetwork(index, ref); }
    public Vec3 offset() { return module.portOffset(index); }
    public UUID holder() { return module.holder(index); }
    public void setHolder(UUID player) { module.setHolder(index, player); }
    public CouplingEndpointReference reference() { return CouplingEndpointReference.of(this); }
    public Vec3 worldPoint() {
        Vec3 point = CouplingGeometry.localPort(this);
        var body = CouplingPanels.body(module);
        return body == null ? point : body.logicalPose().transformPosition(point);
    }
}
