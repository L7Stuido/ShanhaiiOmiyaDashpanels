package jp.omiyalab.omiyasignals.compat;

import java.util.List;

import net.minecraft.server.MinecraftServer;

public interface PhysicalTrainProvider {
    List<PhysicalTrainView> capture(MinecraftServer server);
}
