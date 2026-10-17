package com.shanhaii.omiyadashpanels.api;

import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Registry for instrument inputs. Register sources during common mod initialization. */
public final class InstrumentDataSources {
    private static final Map<ResourceLocation, InstrumentDataSource> SOURCES = new LinkedHashMap<>();
    private static boolean builtInsRegistered;

    private InstrumentDataSources() {
    }

    public static synchronized void register(InstrumentDataSource source) {
        InstrumentDataSource previous = SOURCES.putIfAbsent(source.id(), source);
        if (previous != null && previous != source) {
            throw new IllegalArgumentException("Instrument data source already registered: " + source.id());
        }
    }

    public static Optional<InstrumentDataSource> get(ResourceLocation id) {
        return Optional.ofNullable(SOURCES.get(id));
    }

    public static Collection<InstrumentDataSource> all() {
        return ListCopy.copyOf(SOURCES.values());
    }

    public static synchronized void registerBuiltInSources() {
        if (builtInsRegistered) {
            return;
        }
        builtInsRegistered = true;
        register(new RedstoneInstrumentDataSource());
        register(new SimulatedInstrumentDataSource());
    }

    private static final class ListCopy {
        private static <T> Collection<T> copyOf(Collection<T> source) {
            return java.util.List.copyOf(source);
        }
    }
}
