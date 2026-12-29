package com.shanhaii.dashpanels.reverser.traction;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.omiyadashpanels.api.VehicleAudioAccess;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.nbt.CompoundTag;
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

    /** Release only the driver's horn and bell. Engine power belongs to the trainline. */
    public void reset() {
        horn = bell = false;
        pulseThrough = 0;
    }

    public void input(ServerPlayer player, TrainControlModule desk, boolean held, boolean ring) {
        if (desk.driverReleased || !desk.isTransmitter() || !ControlSessions.authorizesPanel(player, desk)) {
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
            if (!configured(tag)) continue;
            hasHorn |= !steam && !tag.getString("omiya_horn").isEmpty() && !tag.getString("omiya_horn").equals("off");
            hasBell |= tag.getInt("omiya_bell") > 0;
        }
    }

    static boolean configured(CompoundTag extra) {
        return extra.getBoolean("omiya_audio") || !extra.getString("omiya_audio_profile").isBlank();
    }

    static void publish(ServerSubLevel body, List<PhysicsBogeyBlockEntity> bogeys, TrainControlModule desk,
                        boolean local, boolean powered, boolean whistle, double load, double airBrake) {
        if (bogeys.isEmpty()) return;
        boolean external = false, replace = false;
        for (var bogey : bogeys) {
            var type = bogey.getOptions().type;
            if (type == null || type.extra() == null) continue;
            var extra = type.extra();
            if (!configured(extra)) continue;
            external = true;
            String horn = extra.getString("omiya_horn");
            replace |= !horn.isEmpty() && !horn.equals("off");
        }
        var controls = desk.audio;
        // An unmanned locomotive can idle with SG on. Only cab inputs require a live driver.
        boolean cabInput = local && powered && !desk.driverReleased;
        boolean steam = local && desk.traction().steam();
        boolean key = cabInput && (controls.horn || controls.pulseThrough > 0 && controls.pulseThrough >= body.getLevel().getGameTime());
        double slip = steam ? desk.steam.reading("STEAM_SLIP_MPS") : 0;
        VehicleAudioAccess.publish(body, bogeys.getFirst().getBlockPos(), load, 0, slip,
                key || whistle, cabInput && controls.bell, powered, rpm(powered, load), replace, external, airBrake);
    }

    static double rpm(boolean powered, double load) {
        return powered ? .22 + .78 * Math.clamp(load, 0, 1) : 0;
    }

    /** A coach without a desk still has live brake cylinders while both end selectors are off. */
    static void publishPassive(ServerSubLevel body) {
        if (body.isRemoved() || body.getPlot() == null) return;
        var units = PhysicalTraction.brakeUnits(body);
        PhysicsBogeyBlockEntity anchor = null;
        int count = 0;
        double air = 0;
        boolean external = false;
        for (var actor : body.getPlot().getBlockEntityActors()) {
            if (!(actor instanceof PhysicsBogeyBlockEntity bogey) || bogey.isRemoved() || !bogey.getOptions().enabled) continue;
            if (anchor == null) anchor = bogey;
            var type = bogey.getOptions().type;
            external |= type != null && type.extra() != null && configured(type.extra());
            air += PhysicalTraction.brakeAt(units, bogey.getBlockPos(), 0, false).bc() / 400;
            count++;
        }
        if (anchor != null) VehicleAudioAccess.publish(body, anchor.getBlockPos(), 0, 0, 0,
                false, false, false, 0, false, external, air / count);
    }
}
