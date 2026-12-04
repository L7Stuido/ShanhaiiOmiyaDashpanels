package com.shanhaii.omiyadashpanels.cab;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.operations.*;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

public final class DeskDisplaySync {
    public record Update(ResourceLocation dimension, BlockPos panel, int x, int y, UUID module,
                         DeskDisplay display) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(ReverserAddon.path("desk_display"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.of((b, u) -> {
            b.writeResourceLocation(u.dimension); b.writeBlockPos(u.panel); b.writeVarInt(u.x); b.writeVarInt(u.y);
            b.writeUUID(u.module); DeskDisplay.CODEC.encode(b, u.display);
        }, b -> new Update(b.readResourceLocation(), b.readBlockPos(), b.readVarInt(), b.readVarInt(), b.readUUID(), DeskDisplay.CODEC.decode(b)));
        public Type<Update> type() { return TYPE; }
    }

    private record Service(CabNavigation.StopDisplay stop, DeskDisplay.Notice notice) {}
    /** Both HUD widgets use the code observed by the lead ATS, including its stationary heading. */
    public static SignalRuntimeAccess.TrainSignal signal(ServerLevel level, TrainControlModule desk) {
        if (desk.atsEnabled() && desk.internalAts() && desk.status() == TrainControlModule.TRANSMITTING)
            return desk.observedSignal;
        var sample = AutomaticDriving.atsSample(level, desk);
        return sample == null ? null : SignalRuntimeAccess.provider().signalForTrain(sample);
    }
    private static Service sample(ServerLevel level, TrainControlModule desk) {
        var signal = signal(level, desk);
        return new Service(CabNavigation.nextStop(level, desk), desk.protection.notice(signal, desk.atsEnabled(),
                desk.internalAts(), desk.emergency()));
    }

    public static void tick(ServerLevel level, Map<TrainControlModule, TrainControlNetwork.View> views) {
        long tick = level.getGameTime();
        if (tick % 5 != 0 || views.isEmpty() || level.players().isEmpty()) return;
        var services = new IdentityHashMap<TrainControlModule, Service>();
        String clock = CabNavigation.time(Math.floorMod((long) RailwayOperations.get(level.getServer()).seconds(),86400));
        for (var entry : views.entrySet()) {
            var desk = entry.getKey();
            var point = CouplingPanels.worldPoint(desk);
            var viewers = level.players().stream().filter(p -> p.distanceToSqr(point) <= 128 * 128).toList();
            // A seat may be bound to a distant panel on a very long vehicle.
            if (viewers.isEmpty() && com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(desk) == null) continue;
            var lead = entry.getValue().transmitter();
            var source = desk.status() == TrainControlModule.RECEIVING && lead != null ? lead : desk;
            var service = services.computeIfAbsent(source, c -> sample(level, c));
            var stop = service.stop;
            String role = switch (desk.status()) {
                case TrainControlModule.TRANSMITTING -> "本务"; case TrainControlModule.RECEIVING -> "重联";
                case TrainControlModule.CONFLICT -> "冲突"; case TrainControlModule.ISOLATED -> "隔离"; default -> "待命";
            };
            var next = desk.display.update(role + (source.automatic() ? " 自动" : " 手动"), clock,
                    stop.station(), stop.track(), stop.distance(), service.notice, tick);
            if (next.equals(desk.display) && tick % 20 != 0) continue;
            desk.display = next;
            var packet = new Update(level.dimension().location(), desk.getParentPos(), desk.getPos().x, desk.getPos().y,
                    ((ModuleIdentity)(Object)desk).moduleId(), next);
            for (var viewer : viewers) PacketDistributor.sendToPlayer(viewer, packet);
        }
    }
}
