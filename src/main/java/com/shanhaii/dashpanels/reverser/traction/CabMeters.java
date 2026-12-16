package com.shanhaii.dashpanels.reverser.traction;

import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlNetwork;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import net.minecraft.server.level.ServerLevel;

import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import java.util.IdentityHashMap;

/** Display-only sampling. Neither the physics command nor the protection system reads these values. */
public final class CabMeters {
    private int stage;
    private long transitionEnd;
    private boolean confirmHigh, resetHigh;

    /** Rising edges from the two desk buttons follow the same acknowledgement path as wired inputs. */
    public int buttons(java.util.List<moth.boxxed.panels.api.module.Module> handles) {
        boolean confirm = false, reset = false;
        for (var module : handles) if (module instanceof Instruments.Control control) {
            switch (control.instrument().definition.id) {
                case "omiya:jnr101_ack" -> confirm = control.getAnalog() > 0;
                case "omiya:jnr101_reset" -> reset = control.getAnalog() > 0;
            }
        }
        int edges = (confirm && !confirmHigh ? 1 : 0) | (reset && !resetHigh ? 2 : 0);
        confirmHigh = confirm;
        resetHigh = reset;
        return edges;
    }

    private double lamp(TrainControlModule desk, String name, boolean test, boolean active, boolean fault, long tick) {
        if (test) return 1;
        boolean on = switch (name) {
            case "SERIES" -> stage == 1;
            case "PARALLEL" -> stage == 2;
            case "WEAK" -> stage == 3;
            case "SERIES_END" -> stage == 1 && speed >= 48;
            case "PARALLEL_END" -> stage == 2 && speed >= 64;
            case "WEAK_END" -> stage == 3 && speed >= desk.traction().maxKmh() * .96;
            case "TRANSITION" -> stage != 0 && tick < transitionEnd;
            case "DOORS" -> desk.doors != null && desk.doors.closed();
            case "PROTECT" -> desk.protection.cutTraction() || desk.emergency();
            case "FAULT" -> fault || desk.protection.tripped();
            case "ATS_POWER" -> active && desk.atsEnabled();
            case "ATS_WARN" -> active && (desk.protection.soundMask() != 0 || desk.protection.tripped());
            case "ATS_ACK" -> active && (desk.protection.confirmed() || confirmHigh);
            default -> false;
        };
        return on ? 1 : 0;
    }

    private long lastTick = Long.MIN_VALUE;
    private double previous, older, speed;
    private boolean powered;

    double speed() { return speed; }

    void sample(long tick, double kmh) {
        if (lastTick == tick) return;
        double value = Double.isFinite(kmh) ? Math.abs(kmh) : 0;
        if (value < .12) value = 0;
        if (tick != lastTick + 1) {
            older = previous = speed = value;
        } else {
            // Median rejects a one-tick spike (including a dropped sample). Two quiet ticks mean stopped.
            double median = Math.clamp(value, Math.min(older,previous), Math.max(older,previous));
            speed = value == 0 && previous == 0 ? 0 : speed + .4 * (median - speed);
            older = previous;
            previous = value;
        }
        lastTick = tick;
    }

    record Electrical(double lineV, double controlV, double amps) {
        static final Electrical OFF = new Electrical(0,0,0);
    }

    /**
     * Scale delivered effort to the desk's rating. Sable may give a whole car only a few
     * dozen kg. Using its raw F*v as a full-size motor's output would round to zero amps.
     */
    static Electrical estimate(TractionSettings settings, PhysicalTraction.Status status, double kmh,
                               double request, boolean active, boolean compressor) {
        double speedMS = Math.abs(kmh) / 3.6;
        double ratedKW = settings.powerKW();
        double forceLimit = Math.min(settings.forceKN(),ratedKW / Math.max(speedMS,1e-6));
        double notch = Math.clamp(request,0,1);
        // t * m/s² = kN. Use the untapered envelope so effort falls near a notch's speed limit.
        double availableKN = Math.min(status.massT() * settings.maxAcceleration(),forceLimit * notch);
        double load = 0;
        if (active && status.powered() > 0 && availableKN > 0 && Double.isFinite(status.tractionKN()))
            load = notch * Math.clamp(Math.abs(status.tractionKN()) / availableKN,0,1);
        // DC series starting estimate. At low speed the starting resistor dissipates
        // part of the supply power. Above base speed the motor becomes power limited.
        double baseFraction = Math.min(1,settings.forceKN() * speedMS / ratedKW);
        double inputW = 1000 * ratedKW * load * (.5 + .5 * baseFraction) / .9;
        double auxiliaryW = (active ? 5000 : 1200) + (compressor ? 15000 : 0);
        // Solve V = 1500 - 0.075 * (P/V) on the high-voltage branch, with a sag limit.
        double line = 750 + Math.sqrt(Math.max(0,750 * 750 - .075 * (inputW + auxiliaryW)));
        line = Math.max(1100,line);
        double control = (active ? 103 : 100) - (compressor ? 2 : 0) - .012 * (1500 - line);
        return new Electrical(Math.rint(line),Math.round(control * 10) / 10d,Math.rint(inputW / line));
    }

    void publish(ServerLevel level, TrainControlModule controller, PhysicalTraction.Status status,
                 boolean active, boolean compressor, double request) {
        boolean full = controller.traction().full() && status.massT() > 0;
        if (!full && !powered || level.getGameTime() % 4 != 0) return;
        var view = TrainControlNetwork.view(level,controller);
        if (view == null || view.controllable().isEmpty()) return;
        powered = full;
        var reading = full ? estimate(controller.traction(),status,speed,request,active,compressor)
                : Electrical.OFF;
        boolean test = false;
        for (var module : view.controllable()) if (module instanceof Instruments.Control control
                && "omiya:jnr101_test".equals(control.instrument().definition.id)) test = control.getAnalog() > 0;
        int next = 0;
        if (full && active && request > 0 && status.tractionKN() > .00001) {
            next = 1;
            if (request >= .64 && speed >= 51) next = 2;
            if (request >= .90 && speed >= 67.5) next = 3;
        }
        if (next > stage && stage > 0) transitionEnd = level.getGameTime() + 8;
        if (next == 0) transitionEnd = 0;
        stage = next;
        boolean fault = controller.status() == TrainControlModule.CONFLICT
                || active && !status.message().startsWith("运行就绪");
        IdentityHashMap<AbstractPanelBlockEntity,Instruments.Receiver> dirty = null;
        for (var module : view.controllable()) {
            if (!(module instanceof Instruments.Receiver receiver)) continue;
            var state = receiver.instrument();
            if (state.definition == null) continue;
            var channels = state.definition.channels;
            for (int index = 0; index < channels.size(); index++) {
                var channel = channels.get(index);
                double value = controller.traction().steam() && channel.name.startsWith("STEAM_")
                        ? controller.steam.reading(channel.name) : switch (channel.name) {
                    case "LINE_V" -> "VOLTAGE".equals(channel.source) ? reading.lineV : Double.NaN;
                    case "CTRL_V" -> "VOLTAGE".equals(channel.source) ? reading.controlV : Double.NaN;
                    case "TRACTION_A" -> "CURRENT".equals(channel.source) ? reading.amps : Double.NaN;
                    default -> switch (state.definition.id) {
                        case "omiya:jnr101_steps", "omiya:jnr101_status", "omiya:jnr101_ats" ->
                                lamp(controller,channel.name,test,active,fault,level.getGameTime());
                        default -> Double.NaN;
                    };
                };
                if (!Double.isFinite(value) || channel.max <= channel.min) continue;
                var input = DashPanelCableBridge.channelName(receiver.getName(),channel.name);
                if (FloatCableNetwork.connected(level,receiver.getParentPos(),input)) continue;
                double old = state.values[index];
                receiver.setNormalizedValue(channel.name,(value-channel.min)/(channel.max-channel.min));
                if (old == state.values[index]) continue;
                if (dirty == null) dirty = new IdentityHashMap<>();
                dirty.put(receiver.parentBlockEntity,receiver);
            }
        }
        if (dirty != null) dirty.values().forEach(CouplingPanels::sync);
    }
}
