package com.shanhaii.omiyadashpanels.telemetry;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.content.DualPressureMeterModule;
import com.shanhaii.omiyadashpanels.telemetry.api.*;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.io.*;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.content.modules.SevenSegmentModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import java.util.*;

/** Resolves existing Drive channel names and delivers full precision instrument readings. */
public final class FloatInstrumentBridge {
    private static final Map<Level, Set<AbstractPanelBlockEntity>> DIRTY = new WeakHashMap<>();
    private record Endpoint(Module module, String extension) {}
    private FloatInstrumentBridge() {}

    public static List<String> channels(Module module) {
        if (module instanceof IOutput || module instanceof IFloatOutput) return List.of("");
        Set<String> channels = new LinkedHashSet<>();
        if (module instanceof IMultiOutput multi) multi.setValues((channel, setter) -> channels.add(channel));
        else if (module instanceof IMultiFloatOutput multi) multi.setFloatValues((channel, setter) -> channels.add(channel));
        return List.copyOf(channels);
    }

    private static Endpoint endpoint(Level level, BlockPos pos, String channel) {
        if (level == null || pos == null || channel == null) return null;
        if (!(SableDashpanelsAccess.findBlockEntity(level, pos) instanceof AbstractPanelBlockEntity panel)) return null;
        Endpoint best = null;
        for (Module module : panel.getModules().values()) {
            String name = module.getName();
            String extension = channel.equals(name) ? "" : channel.startsWith(name + " - ")
                    ? channel.substring(name.length() + 3) : null;
            if (extension != null && (best == null || name.length() > best.module.getName().length())) {
                best = new Endpoint(module, extension);
            }
        }
        return best;
    }

    public static double getFloatSourceValue(Level level, BlockPos pos, String channel) {
        Endpoint endpoint = endpoint(level, pos, channel);
        if (endpoint == null || level.isClientSide()) return Double.NaN;
        Module module = endpoint.module;
        if (endpoint.extension.isEmpty() && module instanceof IFloatInput input)
            return com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.publishedFloat(module, channel, input.getAnalogFloat());
        double[] result = {Double.NaN};
        if (module instanceof IMultiFloatInput input) {
            input.getFloatValues((name, reader) -> {
                if (name.equals(endpoint.extension)) result[0] = reader.getAnalogFloat();
            });
        }
        // Integer-only control modules retain their legacy representation in Drive.
        return com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.publishedFloat(module, channel, result[0]);
    }

    public static boolean acceptsFloatSinkValue(Level level, BlockPos pos, String channel,
                                               double value, String unit, double maximum, String sourceChannel) {
        Endpoint endpoint = endpoint(level, pos, channel);
        return endpoint != null && !level.isClientSide() && accepted(endpoint.module, endpoint.extension,
                new FloatReadingStore.Reading(value, unit, maximum, sourceChannel));
    }

    public static boolean applyFloatSinkValue(Level level, BlockPos pos, String channel,
                                             double value, String unit, double maximum) {
        return applyFloatSinkValue(level, pos, channel, value, unit, maximum, "");
    }

    public static boolean applyFloatSinkValue(Level level, BlockPos pos, String channel,
                                             double value, String unit, double maximum, String sourceChannel) {
        Endpoint endpoint = endpoint(level, pos, channel);
        return endpoint != null && !level.isClientSide() && applyModule(endpoint.module, endpoint.extension,
                new FloatReadingStore.Reading(value, unit, maximum, sourceChannel));
    }

    private static InstrumentChannelConfig mapping(Module module, String channel) {
        return module instanceof InstrumentMappings mappings ? mappings.mappings$channels().get(channel) : null;
    }

    private static boolean accepted(Module module, String channel, FloatReadingStore.Reading reading) {
        return resolvedReading(module, channel, reading) != null;
    }

    public record DisplayReading(double value, String unit, double minimum, double maximum) {}

    /** Resolve the same physical units/range for both needles and the cab readout. */
    public static DisplayReading resolvedReading(Module module, String channel, FloatReadingStore.Reading reading) {
        InstrumentChannelConfig mapping = mapping(module, channel);
        if (mapping == null || reading == null || !mapping.validRange() || !reading.valid()
                || !channels(module).contains(channel)) return null;
        // Existing pressure gauges were saved with the generic 0..15 defaults. A real
        // pressure source supplies its own units and range; no NBT/config migration is needed.
        if (mapping.legacy()) {
            if (!(module instanceof DualPressureMeterModule)) return null;
            double value = InstrumentMath.convert(reading.value(), reading.unit(), "kPa");
            double maximum = InstrumentMath.convert(reading.maximum(), reading.unit(), "kPa");
            return Double.isFinite(value) && Double.isFinite(maximum) && maximum > 0
                    ? new DisplayReading(value, "kPa", 0, maximum) : null;
        }
        if (!reading.sourceChannel().isEmpty() && !mapping.sourceChannel().isEmpty()
                && !mapping.sourceChannel().equals(reading.sourceChannel())) return null;
        double converted = InstrumentMath.convert(reading.value(), reading.unit(), mapping.type().unit());
        return Double.isFinite(converted)
                ? new DisplayReading(converted, mapping.type().unit(), mapping.minimum(), mapping.maximum()) : null;
    }

    public static boolean applyModule(Module module, String channel, FloatReadingStore.Reading reading) {
        if (module.parentBlockEntity == null || module.parentBlockEntity.getLevel() == null
                || module.parentBlockEntity.getLevel().isClientSide() || !accepted(module, channel, reading)) return false;
        if (!(module instanceof FloatReadingStore store)) return false;
        ReadingFreshness.touch(module,channel);
        boolean changed = !reading.equals(store.readings$values().put(channel, reading));
        display(module, channel, reading);
        if (changed) dirty(module.parentBlockEntity);
        return true;
    }

    public static void clearFloatSinkValue(Level level, BlockPos pos, String channel) {
        Endpoint endpoint = endpoint(level, pos, channel);
        if (endpoint == null || level.isClientSide() || !(endpoint.module instanceof FloatReadingStore store)) return;
        if (store.readings$values().remove(endpoint.extension) != null) {
            setDisplay(endpoint.module, endpoint.extension, 0, 0);
            dirty(endpoint.module.parentBlockEntity);
        }
    }

    private static void display(Module module, String channel, FloatReadingStore.Reading reading) {
        DisplayReading resolved = resolvedReading(module, channel, reading);
        if (resolved == null) return;
        double normalized = InstrumentMath.normalize(resolved.value(), resolved.minimum(), resolved.maximum());
        setDisplay(module, channel, normalized, resolved.value());
    }

    private static void setDisplay(Module module, String channel, double normalized, double converted) {
        if (!Double.isFinite(normalized)) return;
        if (module instanceof NormalizedInstrument instrument) {
            instrument.setNormalizedValue(channel, normalized);
        } else if (module instanceof SevenSegmentModule segment) {
            // The original two-character renderer cannot fit arbitrary decimal strings.
            segment.display = String.valueOf(Math.clamp(Math.round(normalized * 99), 0, 99));
        } else if (module instanceof IOutput output && channel.isEmpty()) {
            output.setAnalog(normalized > 0 ? Math.max(1, (int) Math.round(normalized * 15)) : 0);
        } else if (module instanceof IMultiOutput output) {
            output.setValues((name, setter) -> {
                if (name.equals(channel)) setter.setAnalog((int) Math.round(normalized * 15));
            });
        } else if (module instanceof IFloatOutput output && channel.isEmpty()) {
            InstrumentChannelConfig mapping = mapping(module, channel);
            output.setAnalogFloat(converted, mapping.type().unit(), mapping.maximum());
        } else if (module instanceof IMultiFloatOutput output) {
            InstrumentChannelConfig mapping = mapping(module, channel);
            output.setFloatValues((name, setter) -> {
                if (name.equals(channel)) setter.setAnalogFloat(converted, mapping.type().unit(), mapping.maximum());
            });
        }
    }

    /** Restore raw readings before the panel's module tick and interpolation. */
    public static void restore(AbstractPanelBlockEntity panel) {
        for (Module module : panel.getModules().values()) {
            if (module instanceof FloatReadingStore store) {
                store.readings$values().forEach((channel, reading) -> display(module, channel, reading));
            }
        }
    }

    private static void dirty(AbstractPanelBlockEntity panel) {
        panel.setChanged();
        DIRTY.computeIfAbsent(panel.getLevel(), ignored -> Collections.newSetFromMap(new IdentityHashMap<>())).add(panel);
    }

    public static void flush(ServerLevel level) {
        if (level.getGameTime() % 2 != 0) return;
        Set<AbstractPanelBlockEntity> dirty = DIRTY.remove(level);
        if (dirty == null) return;
        for (AbstractPanelBlockEntity panel : dirty) {
            if (panel.isRemoved()) continue;
            panel.blockChanged();
            var packet = panel.getUpdatePacket();
            if (packet == null) continue;
            if (SableCompanion.INSTANCE.getContaining(level, panel.getBlockPos()) instanceof ServerSubLevel body) {
                for (UUID id : body.getTrackingPlayers()) {
                    if (level.getPlayerByUUID(id) instanceof ServerPlayer player) player.connection.send(packet);
                }
            } else {
                for (ServerPlayer player : level.players()) {
                    if (player.blockPosition().distSqr(panel.getBlockPos()) <= 32 * 32) player.connection.send(packet);
                }
            }
        }
    }
}
