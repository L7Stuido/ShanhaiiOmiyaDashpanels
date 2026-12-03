package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import java.util.UUID;

/** Socket identity survives renaming, panel moves and Sable assembly. Location is a lookup hint. */
public record CouplingEndpointReference(String dimension, BlockPos pos, String module,
                                        UUID subLevelId, UUID socketId) {
    public static CouplingEndpointReference of(CouplingSocketModule socket) {
        return of(socket.port(0));
    }
    public static CouplingEndpointReference of(CouplingPort port) {
        var socket = port.module();
        var body = CouplingPanels.body(socket);
        return new CouplingEndpointReference(CouplingPanels.root(socket).dimension().location().toString(),
                socket.getParentPos().immutable(), socket.getName(), body == null ? null : body.getUniqueId(),
                port.socketId());
    }
    public boolean sameSocket(CouplingEndpointReference other) {
        return other != null && socketId.equals(other.socketId) && dimension.equals(other.dimension);
    }
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("dimension", dimension);
        tag.putLong("pos", pos.asLong());
        tag.putString("module", module);
        tag.putUUID("socket_id", socketId);
        if (subLevelId != null) tag.putUUID("sub_level", subLevelId);
    }
    public static CouplingEndpointReference load(CompoundTag tag) {
        if (!tag.contains("dimension") || !tag.contains("pos") || !tag.hasUUID("socket_id")) return null;
        return new CouplingEndpointReference(tag.getString("dimension"), BlockPos.of(tag.getLong("pos")),
                tag.getString("module"), tag.hasUUID("sub_level") ? tag.getUUID("sub_level") : null,
                tag.getUUID("socket_id"));
    }
}
