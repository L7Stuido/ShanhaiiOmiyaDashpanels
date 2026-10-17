package com.shanhaii.dashpanels.reverser.compat;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;

/** A short-lived packet retained while Sable replaces a physical Plot chunk. */
public record PendingPlotPacket(ClientLevel level,
                                ClientboundBlockEntityDataPacket packet,
                                long receivedAtNanos) {
    public PendingPlotPacket {
        if (level == null || packet == null) {
            throw new IllegalArgumentException("Plot packet replay requires a level and packet");
        }
    }

    public CompoundTag tag() {
        return packet.getTag();
    }
}
