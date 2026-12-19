package com.shanhaii.omiyadashpanels.controls.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.omiyadashpanels.controls.api.ControlInputSink;
import com.shanhaii.omiyadashpanels.controls.api.ControlInputSource;
import com.shanhaii.omiyadashpanels.controls.ControlPackets;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import com.shanhaii.omiyadashpanels.cab.client.CabHud;
import com.shanhaii.omiyadashpanels.cab.CabDoorRay;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.bus.api.EventPriority;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Client runtime for keyboard and future physical-controller input. */
public final class ControlClient {
    private static final int MIN_KEY = 32;
    private static final int MAX_KEY = 348;
    private static final int MAX_KEYS = 64;
    private static final int MAX_INPUTS = 64;

    private static final Map<ResourceLocation, ControlInputSource> SOURCES = new LinkedHashMap<>();
    private static final Set<Integer> IGNORE_UNTIL_RELEASED = new HashSet<>();
    private static Set<Integer> lastKeys = Set.of();
    private static List<ControlPackets.TargetInput> lastInputs = List.of();
    private static BlockPos selected;
    private static ClientLevel sessionLevel;
    private static ClientPacketListener sessionConnection;
    private static boolean session;
    private static ControlPackets.Ticket ticket;
    private static long sequence;
    private static boolean seated, suspended;
    private static final CabReloadKeys RELOAD = new CabReloadKeys();
    private static boolean registered;
    private static int ticks;

    private record InputKey(BlockPos pos, String module, String action) {}

    private ControlClient() {}

    public static void register(IEventBus modEventBus) {
        if (registered) return;
        registered = true;
        ControlPackets.clientSessionHandler = ControlClient::setSession;
        ControlPackets.clientFeedback = packet -> {
            if (java.util.Objects.equals(packet.ticket(), ticket)) OperationHud.confirm(packet);
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(ControlClient::onClientTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(ControlClient::onRightClick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,ControlClient::doorClick);
    }

    public static synchronized void registerSource(ResourceLocation id, ControlInputSource source) {
        if (id != null && source != null) SOURCES.put(id, source);
    }

    public static synchronized void removeSource(ResourceLocation id) {
        if (id != null) SOURCES.remove(id);
    }

    public static void setSession(ControlPackets.Session packet) {
        if (!packet.active()) {
            reset();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (packet.ticket().equals(ticket)) return;
        OperationHud.clear();
        ticket = packet.ticket();
        sequence = 0;
        session = true;
        selected = packet.anchor(); seated = packet.seated(); suspended = false;
        sessionLevel = mc.level;
        sessionConnection = mc.getConnection();
        ticks = 0;
        lastKeys = Set.of();
        lastInputs = List.of();
        RELOAD.clear();
        doorHeld=false;
        IGNORE_UNTIL_RELEASED.clear();
        IGNORE_UNTIL_RELEASED.addAll(pollKeys(mc));
    }

    // KeyboardHandler runs before vanilla mappings and NeoForge key events. Keep
    // both edges even if the physical press lasts less than a client tick.
    public static boolean handleCabKey(long window, int key, int action) {
        if (!session || !seated) return false;
        var mc = Minecraft.getInstance();
        if (window != mc.getWindow().getWindow() || !canDrive(mc)) return false;
        if (RELOAD.vanilla(key,action,InputConstants.isKeyDown(window,GLFW.GLFW_KEY_F3))) {
            if (action==GLFW.GLFW_RELEASE) IGNORE_UNTIL_RELEASED.remove(key);
            if (lastKeys.contains(GLFW.GLFW_KEY_A)) {
                var held = new TreeSet<>(lastKeys);
                held.remove(GLFW.GLFW_KEY_A);
                sendFrame(held,lastInputs);
            }
            return false;
        }
        if (!CabHud.bound(key)) return false;
        KeyMapping.set(InputConstants.Type.KEYSYM.getOrCreate(key), false);
        if (action == GLFW.GLFW_RELEASE) IGNORE_UNTIL_RELEASED.remove(key);
        if (suspended || action == GLFW.GLFW_REPEAT || IGNORE_UNTIL_RELEASED.contains(key)) return true;
        var keys = new TreeSet<>(lastKeys);
        if (action == GLFW.GLFW_PRESS) keys.add(key);
        else keys.remove(key);
        if (!keys.equals(lastKeys)) sendFrame(keys, lastInputs);
        return true;
    }

    private static boolean canDrive(Minecraft mc) {
        return mc.level == sessionLevel && mc.getConnection() == sessionConnection
                && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.screen == null && mc.getOverlay() == null && windowFocused(mc) && CabHud.current();
    }

    private static boolean doorHeld;

    public static ControlPackets.Ticket doorTicket(Minecraft mc) {
        return seated && CabDoorRay.driver(ticket) && mc.player!=null && mc.player.isPassenger()
                && mc.player.getMainHandItem().isEmpty() && mc.level==sessionLevel && mc.getConnection()==sessionConnection
                && !mc.player.isSpectator() ? ticket : null;
    }

    public static void doorUsed() { doorHeld=true; }

    private static void doorClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.getHand()!=InteractionHand.MAIN_HAND) return;
        var mc=Minecraft.getInstance();
        if (doorTicket(mc)==null) return;
        if (doorHeld) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK) {
            var block=mc.level.getBlockState(hit.getBlockPos()).getBlock();
            if (block instanceof net.minecraft.world.level.block.DoorBlock
                    || net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("omiyadoors"))
                doorUsed();
        }
    }

    private static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!com.shanhaii.omiyadashpanels.cab.CabConfig.LEGACY_SHIFT_CONTROL.get()) return;
        if (event.getHand() != InteractionHand.MAIN_HAND || !event.getLevel().isClientSide()) return;
        Player player = event.getEntity();
        if (!player.isLocalPlayer() || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) return;
        if (!(SableDashpanelsAccess.findBlockEntity(event.getLevel(), event.getPos()) instanceof AbstractPanelBlockEntity)) return;
        if (Minecraft.getInstance().getConnection() == null) return;
        selected = event.getPos().immutable();
        try {
            PacketDistributor.sendToServer(new ControlPackets.Select(selected));
            // The empty-hand shift-click selects a panel direction on the body; do not
            // also trigger DashPanels' normal module interaction on the same click.
            event.setCanceled(true);
        } catch (RuntimeException disconnected) {
            reset();
        }
    }

    private static void onClientTick(ClientTickEvent.Post ignored) {
        if (!session) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.level != sessionLevel
                || mc.getConnection() != sessionConnection || selected == null
                || !mc.player.isAlive() || mc.player.isSpectator()) {
            sendExit();
            return;
        }
        if (!mc.options.keyUse.isDown() || mc.screen!=null) doorHeld=false;
        ticks++;
        Set<Integer> keys = pollKeys(mc);
        boolean blocked = seated ? !canDrive(mc) : mc.screen != null || !windowFocused(mc);
        if (seated && !blocked) {
            RELOAD.filter(keys);
            keys.removeIf(key -> !CabHud.bound(key));
            for (int key : keys) KeyMapping.set(InputConstants.Type.KEYSYM.getOrCreate(key), false);
        }
        if (blocked || suspended) {
            IGNORE_UNTIL_RELEASED.addAll(keys);
            if (blocked) {
                if (!lastKeys.isEmpty() || !lastInputs.isEmpty() || ticks % 10 == 0) {
                    try { PacketDistributor.sendToServer(new ControlPackets.Frame(new int[0], List.of(), false, ticket, ++sequence)); }
                    catch (RuntimeException disconnected) { reset(); return; }
                    lastKeys = Set.of(); lastInputs = List.of();
                }
                suspended = true; return;
            }
            suspended = false;
        }
        if (!seated && keys.contains(GLFW.GLFW_KEY_ESCAPE)) {
            sendExit();
            return;
        }
        // Keep movement keys held during selection from activating controls, while
        // allowing every other key immediately. Each ignored key rearms on release.
        IGNORE_UNTIL_RELEASED.retainAll(keys);
        keys.removeAll(IGNORE_UNTIL_RELEASED);
        List<ControlPackets.TargetInput> inputs = sampleSources();
        boolean changed = !keys.equals(lastKeys) || !inputs.equals(lastInputs) || ticks % 10 == 0;
        if (changed) sendFrame(keys, inputs);
    }

    private static void sendFrame(Set<Integer> keys, List<ControlPackets.TargetInput> inputs) {
        int[] keyArray = keys.stream().limit(MAX_KEYS).mapToInt(Integer::intValue).toArray();
        try {
            PacketDistributor.sendToServer(new ControlPackets.Frame(keyArray, inputs, false, ticket, ++sequence));
            lastKeys = Set.copyOf(keys);
            lastInputs = inputs;
        } catch (RuntimeException disconnected) {
            reset();
        }
    }

    private static Set<Integer> pollKeys(Minecraft mc) {
        Set<Integer> keys = new TreeSet<>();
        long window = mc.getWindow().getWindow();
        if (window == 0) return keys;
        for (int key = MIN_KEY; key <= MAX_KEY && keys.size() < MAX_KEYS; key++) {
            if (isKeyboardKey(key) && InputConstants.isKeyDown(window, key)) keys.add(key);
        }
        return keys;
    }

    private static boolean isKeyboardKey(int key) {
        return key == 32 || key == 39 || (key >= 44 && key <= 57) || key == 59 || key == 61
                || (key >= 65 && key <= 93) || key == 96 || key == 161 || key == 162
                || (key >= 256 && key <= 269) || (key >= 280 && key <= 284)
                || (key >= 290 && key <= 314) || (key >= 320 && key <= 336)
                || (key >= 340 && key <= 348);
    }

    private static List<ControlPackets.TargetInput> sampleSources() {
        List<ControlInputSource> sources;
        synchronized (ControlClient.class) {
            sources = List.copyOf(SOURCES.values());
        }
        Map<InputKey, Float> combined = new LinkedHashMap<>();
        for (ControlInputSource source : sources) {
            // A source that fails midway contributes nothing; prior values then
            // disappear from the frame so the server releases its controls.
            Map<InputKey, Float> sampled = new LinkedHashMap<>();
            ControlInputSink sink = (pos, module, action, value) -> {
                if (pos == null || module == null || module.length() > 128 || action == null
                        || action.isBlank() || action.length() > 32 || !Float.isFinite(value)) return;
                InputKey key = new InputKey(pos.immutable(), module, action);
                if (!sampled.containsKey(key) && sampled.size() >= MAX_INPUTS) return;
                sampled.merge(key, Math.max(-1f, Math.min(1f, value)), ControlClient::strongerValue);
            };
            try {
                source.sample(sink);
            } catch (RuntimeException | LinkageError unavailableSource) {
                continue;
            }
            sampled.forEach((key, value) -> {
                if (combined.containsKey(key) || combined.size() < MAX_INPUTS) {
                    combined.merge(key, value, ControlClient::strongerValue);
                }
            });
        }
        List<ControlPackets.TargetInput> inputs = new ArrayList<>(combined.size());
        combined.forEach((key, value) -> inputs.add(
                new ControlPackets.TargetInput(key.pos(), key.module(), key.action(), value)));
        return List.copyOf(inputs);
    }

    private static float strongerValue(float first, float second) {
        return Math.abs(second) > Math.abs(first) ? second : first;
    }

    private static boolean windowFocused(Minecraft mc) {
        long window = mc.getWindow().getWindow();
        return window != 0 && GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE;
    }

    private static void sendExit() {
        if (!session) return;
        try {
            ClientPacketListener current = Minecraft.getInstance().getConnection();
            if (current != null && current == sessionConnection) {
                PacketDistributor.sendToServer(new ControlPackets.Frame(new int[0], List.of(), true, ticket, ++sequence));
            }
        } catch (RuntimeException disconnected) {
            // The server also expires sessions after a missing heartbeat.
        } finally {
            reset();
        }
    }

    private static void reset() {
        OperationHud.clear();
        ticket = null;
        session = false; seated = false; suspended = false;
        com.shanhaii.omiyadashpanels.cab.client.CabHud.clear();
        com.shanhaii.omiyadashpanels.cab.client.TrainDynamicsClient.clear();
        selected = null;
        sessionLevel = null;
        sessionConnection = null;
        ticks = 0;
        RELOAD.clear();
        doorHeld=false;
        IGNORE_UNTIL_RELEASED.clear();
        lastKeys = Set.of();
        lastInputs = List.of();
    }
}
