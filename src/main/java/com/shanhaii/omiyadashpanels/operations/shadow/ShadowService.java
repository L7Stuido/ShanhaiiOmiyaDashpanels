package com.shanhaii.omiyadashpanels.operations.shadow;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Local-only operator commands for a detached, world-scoped replay. */
public final class ShadowService {
    private static final Gson JSON = new Gson();
    private record Arrival(ShadowRun.Identity identity, List<ShadowRun.Car> cars) {}

    private static final class Ledger extends SavedData {
        ShadowRun run;
        boolean suspended;

        static Ledger get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new Factory<>(Ledger::new, Ledger::load), "omiya_local_shadow");
        }

        static Ledger load(CompoundTag tag, HolderLookup.Provider registries) {
            Ledger state = new Ledger();
            var data = JSON.fromJson(new String(tag.getByteArray("checkpoint"), StandardCharsets.UTF_8),
                    ShadowRun.Checkpoint.class);
            state.run = new ShadowRun(data);
            // Authorizations are invalidated on restart. Preserve the last occupied span.
            state.suspended = state.run.active();
            state.run.permit(0);
            return state;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putByteArray("checkpoint", JSON.toJson(run.checkpoint()).getBytes(StandardCharsets.UTF_8));
            return tag;
        }
    }

    public void register(RegisterCommandsEvent event) {
        ShadowComparison.clear();
        event.getDispatcher().register(literal("omiyashadow")
                .requires(source -> source.hasPermission(2))
                .then(literal("compare").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(ShadowComparison.report()), false);
                    return 1;
                }))
                .then(literal("start").then(argument("name", StringArgumentType.word()).executes(ctx ->
                        read(ctx.getSource(), StringArgumentType.getString(ctx, "name"), false))))
                .then(literal("permit").then(argument("sections", IntegerArgumentType.integer(0)).executes(ctx ->
                        permit(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "sections")))))
                .then(literal("confirm").then(argument("name", StringArgumentType.word()).executes(ctx ->
                        read(ctx.getSource(), StringArgumentType.getString(ctx, "name"), true))))
                .then(literal("status").executes(ctx -> status(ctx.getSource()))));
    }

    private static int fail(CommandSourceStack source, String error) {
        source.sendFailure(Component.literal("Shadow rejected: " + error));
        return 0;
    }

    private static String scenario(String name) throws IOException {
        String filename = name + ".json";
        Path path = Path.of("config", "omiya-shadow", filename);
        if (Files.exists(path)) return Files.readString(path);
        try (var stream = ShadowService.class.getResourceAsStream("/omiya-shadow/" + filename)) {
            if (stream == null) throw new IOException("Unknown shadow scenario: " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static int read(CommandSourceStack source, String name, boolean confirm) {
        if (!name.matches("[a-zA-Z0-9_-]{1,48}")) return fail(source, "invalid scenario name");
        Ledger ledger = Ledger.get(source.getServer());
        try {
            String content = scenario(name);
            if (confirm) {
                Arrival actual = JSON.fromJson(content, Arrival.class);
                if (ledger.run == null || !ledger.run.confirm(actual.identity, actual.cars))
                    return fail(source, "mismatched or duplicate arrival");
            } else {
                var plan = JSON.fromJson(content, ShadowRun.Plan.class);
                if (ledger.run != null) {
                    var previous = ledger.run.checkpoint();
                    if (previous.phase() != ShadowRun.Phase.COMPLETE && previous.phase() != ShadowRun.Phase.HOLD)
                        return fail(source, "run still active");
                    if (plan.identity().handoffSeq() <= previous.plan().identity().handoffSeq())
                        return fail(source, "stale sequence");
                }
                ledger.run = new ShadowRun(plan);
                ledger.suspended = true;
            }
        } catch (IOException | RuntimeException error) {
            return fail(source, error.getMessage());
        }
        ledger.setDirty();
        return status(source);
    }

    private static int permit(CommandSourceStack source, int sections) {
        Ledger ledger = Ledger.get(source.getServer());
        if (ledger.run == null || !ledger.run.active()) return fail(source, "no active run");
        try {
            ledger.run.permit(sections);
        } catch (IllegalArgumentException invalid) {
            return fail(source, invalid.getMessage());
        }
        ledger.suspended = false;
        ledger.setDirty();
        return status(source);
    }

    public void tick(ServerTickEvent.Post event) {
        Ledger ledger = Ledger.get(event.getServer());
        if (ledger.run == null || ledger.suspended || !ledger.run.active()) return;
        ledger.run.tick();
        ledger.setDirty();
    }

    private static int status(CommandSourceStack source) {
        Ledger ledger = Ledger.get(source.getServer());
        if (ledger.run == null) return fail(source, "no scenario loaded");
        var s = ledger.run.checkpoint();
        int passengers = s.cars().stream().mapToInt(ShadowRun.Car::onboard).sum();
        String result = String.format(Locale.ROOT,
                "Shadow %s paused=%s seq=%d x=%.3f v=%.3f stop=%d passengers=%d occupied=%s ticks=%d",
                s.phase(), ledger.suspended, s.plan().identity().handoffSeq(), s.motion().position(),
                s.motion().speed(), s.nextStop(), passengers, ledger.run.occupied(), s.elapsedTicks());
        source.sendSuccess(() -> Component.literal(result), false);
        return 1;
    }
}
