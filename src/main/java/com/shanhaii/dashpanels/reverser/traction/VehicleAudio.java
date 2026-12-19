package com.shanhaii.dashpanels.reverser.traction;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.omiyadashpanels.api.VehicleAudioAccess;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;

/** Transient cab commands. Never persist held keys into vehicle blueprints. */
public final class VehicleAudio {
    private boolean horn, bell, hasHorn, hasBell;
    private long pulseThrough;

    public int defaultKey(String action) {
        if (hasHorn && action.equals("horn")) return 72;
        if (hasBell && action.equals("bell")) return 66;
        return -1;
    }

    public void reset() {
        horn = bell = false;
        pulseThrough = 0;
    }

    public void input(ServerPlayer player, TrainControlModule desk, boolean held, boolean ring) {
        if (!ControlSessions.authorizesPanel(player, desk) || !desk.isTransmitter()) {
            reset();
            return;
        }
        if (held && !horn) pulseThrough = player.serverLevel().getGameTime() + 1;
        horn = held;
        if (ring) bell = !bell;
    }

    public void configure(List<PhysicsBogeyBlockEntity> bogeys, boolean steam) {
        hasHorn = hasBell = false;
        for (var bogey : bogeys) {
            var type = bogey.getOptions().type;
            if (type == null || type.extra() == null) continue;
            var tag = type.extra();
            if (!tag.getBoolean("omiya_audio")) continue;
            hasHorn |= !steam && !tag.getString("omiya_horn").isEmpty() && !tag.getString("omiya_horn").equals("off");
            hasBell |= tag.getInt("omiya_bell") > 0;
        }
    }

    public static void publish(ServerSubLevel body, List<PhysicsBogeyBlockEntity> bogeys, TrainControlModule desk,
                               boolean local, boolean enabled, boolean whistle, double load) {
        if (bogeys.isEmpty()) return;
        boolean external = false, replace = false;
        for (var bogey : bogeys) {
            var type = bogey.getOptions().type;
            if (type == null || type.extra() == null) continue;
            var extra = type.extra();
            if (!extra.getBoolean("omiya_audio")) continue;
            external = true;
            String horn = extra.getString("omiya_horn");
            replace |= !horn.isEmpty() && !horn.equals("off");
        }
        var controls = desk.audio;
        boolean running = enabled && (desk.automatic() || desk.isTransmitter() && !desk.driverReleased);
        boolean steam = local && desk.traction().steam();
        boolean key = local && running && (controls.horn || controls.pulseThrough >= body.getLevel().getGameTime());
        double slip = steam ? desk.steam.reading("STEAM_SLIP_MPS") : 0;
        // This backend only has pneumatic brake force. No electric braking is inferred from BC.
        double effort = running ? load : 0;
        VehicleAudioAccess.publish(body, bogeys.getFirst().getBlockPos(), effort, 0, slip,
                key || whistle, local && running && controls.bell, running, .22 + .78 * effort, replace, external);
    }
}
