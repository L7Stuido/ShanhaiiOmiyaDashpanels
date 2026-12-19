package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.mixin.*;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.compat.computercraft.*;
import moth.boxxed.panels.content.modules.*;
import moth.boxxed.panels.content.modules.control_lever.ControlLeverModule;
import moth.boxxed.panels.content.modules.joystick.JoystickModule;
import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import moth.boxxed.panels.content.modules.knob.KnobModule;
import moth.boxxed.panels.content.modules.momentary_switch.MomentarySwitchModule;
import net.minecraft.world.Container;
import java.util.*;

/** Explicit runtime-state adapters. Never copies inventories, keys, names, config or NBT. */
public final class CouplingControls {
    private CouplingControls() { }
    record Stick(float x, float y, boolean trigger) { }
    public static boolean supported(Module module) { return read(module) != null; }
    public static boolean ready(Module module) {
        if (module instanceof Container container && container.isEmpty()) return false;
        if (module instanceof MultiValveModule valve) return valve.isEngaged() && !valve.isControllerSlidOut();
        if (module instanceof SingleValveModule valve) return valve.isEngaged() && !valve.isControllerSlidOut();
        return true;
    }
    public static Object read(Module module) {
        if (module instanceof Instruments.Control custom) {
            if (custom.lever()) return custom.position();
            return custom.getAnalog() > 0;
        }
        if (module instanceof MNotchControllerModule lever) return lever.getPosition();
        if (module instanceof ThrottleModule lever) return lever.getPosition();
        if (module instanceof ElectricControllerModule lever) return lever.getPosition();
        if (module instanceof KeyedReverserModule lever) return lever.getPosition();
        if (module instanceof MultiValveModule lever) return lever.getPosition();
        if (module instanceof SingleValveModule lever) return lever.getPosition();
        if (module instanceof BlackSwitchModule button) return button.getAnalog() > 0;
        if (module instanceof ReverserControllerModule lever) return lever.getAnalog() > 0;
        if (module instanceof ATSButtonModule button) return button.getAnalog() > 0;
        if (module instanceof SwitchModule) return ((CouplingSwitchAccess) module).coupling$getSwitchState();
        if (module instanceof MomentarySwitchModule) return ((CouplingMomentaryAccess) module).coupling$getPressed();
        if (module instanceof KeySwitchModule) return ((CouplingKeyAccess) module).coupling$getTurned();
        if (module instanceof KnobModule knob) return knob.getAngle();
        if (module instanceof ControlLeverModule lever) return lever.getSignal();
        if (module instanceof PushButtonModule) {
            Integer value = ((CouplingPushAccess) module).coupling$getSelectedButton();
            return value == null ? -1 : value;
        }
        if (module instanceof JoystickModule stick) return new Stick(stick.stickX, stick.stickY, stick.triggered);
        return null;
    }
    public static boolean copy(Module source, Module target) {
        if (!compatible(source, target) || !ready(source) || !ready(target)) return false;
        if (source instanceof MNotchControllerModule a && target instanceof MNotchControllerModule b)
            return apply(target, Math.round((float) a.getPosition() * b.getMaxPosition() / a.getMaxPosition()));
        Object state = read(source);
        if (state == null) return false;
        return apply(target, state);
    }
    /** Copy a coupled direction relative to each vehicle's bound cab. */
    public static boolean copyForNetwork(Module source, Module target) {
        if (!(source instanceof KeyedReverserModule || source instanceof ReverserControllerModule)
                || !(target instanceof KeyedReverserModule || target instanceof ReverserControllerModule))
            return copy(source, target);
        if (!compatible(source, target) || !ready(source) || !ready(target)) return false;
        Object state = read(source);
        if (state == null) return false;
        var sourceCab = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabForModule(source);
        var targetCab = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabForModule(target);
        if (sourceCab == null || targetCab == null || sourceCab.forward == null || targetCab.forward == null)
            return apply(target, state);
        var sourceBody = CouplingPanels.body(source);
        var targetBody = CouplingPanels.body(target);
        if (sourceBody == null || targetBody == null) return apply(target, state);
        var sourceForward = sourceBody.logicalPose().transformNormal(new org.joml.Vector3d(
                sourceCab.forward.getStepX(), sourceCab.forward.getStepY(), sourceCab.forward.getStepZ()));
        var targetForward = targetBody.logicalPose().transformNormal(new org.joml.Vector3d(
                targetCab.forward.getStepX(), targetCab.forward.getStepY(), targetCab.forward.getStepZ()));
        double sourceSign = source instanceof KeyedReverserModule
                ? ((Number) state).doubleValue() : Boolean.TRUE.equals(state) ? 1 : -1;
        if (sourceSign == 0) return apply(target, target instanceof KeyedReverserModule ? 0 : false);
        double dot = targetForward.x * sourceForward.x + targetForward.z * sourceForward.z;
        if (Math.abs(dot) < 1.0e-4) return apply(target, state);
        int direction = dot * sourceSign >= 0 ? 1 : -1;
        Object adjusted = target instanceof KeyedReverserModule ? direction : direction > 0;
        return apply(target, adjusted);
    }
    public static boolean compatible(Module source, Module target) {
        if (source instanceof Instruments.Control a && a.combined() != null
                || target instanceof Instruments.Control b && b.combined() != null) {
            return source instanceof Instruments.Control left && left.combined() != null
                    && target instanceof Instruments.Control right && right.combined() != null
                    && Arrays.equals(left.combined().power, right.combined().power)
                    && Arrays.equals(left.combined().brake, right.combined().brake);
        }
        // Boolean switches/buttons share a state. Numeric controls keep their own
        // units/detent semantics (a brake notch is not a throttle notch).
        if (source instanceof MNotchControllerModule a && target instanceof MNotchControllerModule b)
            return a.isThrottle() == b.isThrottle();
        if (source instanceof SingleValveModule && target instanceof SingleValveModule
                || source instanceof MultiValveModule && target instanceof MultiValveModule
                || source instanceof KeyedReverserModule && target instanceof KeyedReverserModule) return true;
        return source.type == target.type || read(source) instanceof Boolean && read(target) instanceof Boolean;
    }
    /** A shared name may have several agreeing sources, but never last-writer-wins. */
    public static Module agreedSource(List<Module> sources) {
        if (sources.isEmpty()) return null;
        Module first = sources.getFirst();
        for (Module source : sources) {
            if (!ready(source) || !compatible(first, source) || !Objects.equals(read(first), read(source))) return null;
        }
        return first;
    }
    public static boolean command(Module module,Object state) {
        Object current=read(module);
        if(current==null||!ready(module)||state==null||!current.getClass().equals(state.getClass()))return false;
        return apply(module,state);
    }
    private static boolean apply(Module module, Object state) {
        if (module.parentBlockEntity == null || module.parentBlockEntity.getLevel() == null || module.parentBlockEntity.getLevel().isClientSide()) return false;
        if (Objects.equals(read(module), state)) return true;
        boolean accepted = true;
        if (module instanceof Instruments.Control custom) {
            custom.change(0, state instanceof Integer value ? value : Boolean.TRUE.equals(state) ? 1 : 0);
        } else if (module instanceof MNotchControllerModule || module instanceof ThrottleModule
                || module instanceof ElectricControllerModule || module instanceof KeyedReverserModule
                || module instanceof MultiValveModule || module instanceof SingleValveModule) {
            accepted = Boolean.TRUE.equals(invoke(module, "setPosition", state));
        } else if (module instanceof BlackSwitchModule || module instanceof ReverserControllerModule) {
            accepted = Boolean.TRUE.equals(invoke(module, "setState", state));
        } else if (module instanceof ATSButtonModule button) {
            button.setRemotePressed((Boolean) state);
        } else if (module instanceof SwitchModule) {
            ((CouplingSwitchAccess) module).coupling$setSwitchState((Boolean) state);
        } else if (module instanceof MomentarySwitchModule) {
            ((CouplingMomentaryAccess) module).coupling$setPressed((Boolean) state);
        } else if (module instanceof KeySwitchModule) {
            ((CouplingKeyAccess) module).coupling$setTurned((Boolean) state);
            ((CouplingKeyAccess) module).coupling$setTurn((Boolean) state ? 1 : 0);
        } else if (module instanceof KnobModule knob) {
            ((CouplingKnobAccess) module).coupling$setAngle(Math.clamp((Integer) state,
                    knob.angleRange.get().getMinimum(), knob.angleRange.get().getMaximum()));
        } else if (module instanceof ControlLeverModule lever) {
            ((CouplingLeverAccess) module).coupling$setSignal(Math.clamp((Integer) state,
                    lever.outputRange.get().getMinimum(), lever.outputRange.get().getMaximum()));
        } else if (module instanceof PushButtonModule) {
            int value = (Integer) state;
            int count = ((Number) invoke(module, "buttonAmount")).intValue();
            ((CouplingPushAccess) module).coupling$setSelectedButton(value < 0 ? null : Math.min(value, count - 1));
        } else if (module instanceof JoystickModule stick && state instanceof Stick value) {
            stick.stickX = value.x(); stick.stickY = value.y(); stick.triggered = value.trigger();
        } else accepted = false;
        if (accepted) CouplingPanels.sync(module);
        return accepted;
    }
    /** Remove continuous traction and momentary commands; retain brake, direction and latching switches. */
    public static void release(Module module) {
        if (module instanceof ThrottleModule || module instanceof ElectricControllerModule
                || module instanceof MNotchControllerModule notch && notch.isThrottle()) apply(module, 0);
        else if (module instanceof MomentarySwitchModule || module instanceof ATSButtonModule) apply(module, false);
        else if (module instanceof KeySwitchModule key && !key.togglable.get()) apply(module, false);
        else if (module instanceof JoystickModule) apply(module, new Stick(0, 0, false));
        else if (module instanceof Instruments.Control custom) {
            if (custom.combined() != null && custom.position() > 0) apply(module, 0);
            else custom.releasePulse();
        }
        // Generic knobs/levers may represent brakes. Their last position is deliberately retained.
    }
    public static Object invoke(Module module, String method, Object... values) {
        if (!(module instanceof IModuleLuaObject lua)) return null;
        Object[] result = {null};
        lua.getMethods((name, callback) -> { if (name.equals(method)) result[0] = callback.get(new Arguments(values)); });
        return result[0];
    }
    private record Arguments(Object[] values) implements IModuleArguments {
        public int count() { return values.length; }
        public Object get(int i) { return i >= 0 && i < values.length ? values[i] : null; }
        public String getType(int i) { return get(i) instanceof Number ? "number" : get(i) instanceof Boolean ? "boolean" : "nil"; }
        public IModuleArguments drop(int n) { return new Arguments(Arrays.copyOfRange(values, Math.clamp(n, 0, values.length), values.length)); }
    }
}
