package com.shanhaii.omiyadashpanels.instrument;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.instrument.Instrument.Template;
import com.shanhaii.omiyadashpanels.instrument.client.InstrumentClient;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.io.*;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerLevel;
import com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.function.BiConsumer;

/** Keep the native controls' key slots, interlocks, input bindings and remote commands. */
public final class Instruments {
    static Module create(Template t, int x, int y) {
        return switch (t) {
            case POWER, BRAKE -> new Notch(t, x, y);
            case REVERSER -> new ReverserController(t, x, y);
            case KEY -> new KeyedReverser(t, x, y);
            case TRAIN_VALVE -> new MultiValve(t, x, y);
            case ENGINE_VALVE -> new SingleValve(t, x, y);
            case BUTTON, SWITCH, LEVER -> new Control(t, x, y);
            case DECORATION -> new Body(t, x, y);
            default -> new Receiver(t, x, y);
        };
    }

    public static final class Receiver extends Body implements IMultiOutput, NormalizedInstrument,
            com.shanhaii.omiyadashpanels.api.InstrumentReceiver {
        private long[] directUntil;

        Receiver(Template t, int x, int y) { super(t, x, y); }

        @Override public boolean receiveInstrumentReading(
                com.shanhaii.omiyadashpanels.api.InstrumentDataSource.InstrumentReading reading) {
            var channel = data.definition.channels.getFirst();
            double value = reading.value();
            if ("m/s".equalsIgnoreCase(reading.unit()) && channel.type.unit().equals("km/h")) value *= 3.6;
            setNormalizedValue(channel.name, reading.available() ? (value - channel.min) / (channel.max - channel.min) : 0);
            return true;
        }
        @Override public void setValues(BiConsumer<String, AnalogRunnable> output) {
            var channels = data.definition.channels;
            for (int i = 0; i < channels.size(); i++) {
                int slot = i;
                output.accept(channels.get(i).name, signal -> setWired(slot,signal));
            }
        }

        private void setWired(int slot, int signal) {
            var channel = data.definition.channels.get(slot);
            // Drive refreshes every input on a panel with a zero default, including
            // unconnected needles on gauges whose PANEL lighting alone is wired.
            if (signal == 0 && directUntil != null && directUntil[slot] != 0
                    && parentBlockEntity != null && parentBlockEntity.getLevel() instanceof ServerLevel level
                    && level.getGameTime() <= directUntil[slot]) {
                var input = DashPanelCableBridge.channelName(getName(),channel.name);
                if (!FloatCableNetwork.connected(level,getParentPos(),input))
                    return;
            }
            data.values[slot] = NormalizedInstrument.clamp(signal / 15d * channel.gain + channel.bias,0,1);
        }
        @Override public void setNormalizedValue(String name, double normalized) {
            var channels = data.definition.channels;
            for (int i = 0; i < channels.size(); i++) {
                var channel = channels.get(i);
                if (channel.name.equals(name)) {
                    if (parentBlockEntity != null && parentBlockEntity.getLevel() instanceof ServerLevel level
                            && (channel.name.startsWith("STEAM_") || switch (channel.source) {
                                case "VOLTAGE", "CURRENT", "SPEED", "HOUR", "MINUTE" -> true;
                                case "SERIES", "PARALLEL", "WEAK", "SERIES_END", "TRANSITION", "PARALLEL_END",
                                        "WEAK_END", "DOORS", "PROTECT", "FAULT", "ATS_POWER", "ATS_WARN", "ATS_ACK" ->
                                        data.definition.template == Template.LAMP;
                                default -> false;
                            })) {
                        if (directUntil == null) directUntil = new long[data.values.length];
                        directUntil[i] = level.getGameTime() + 5;
                    }
                    data.values[i] = NormalizedInstrument.clamp(normalized * channel.gain + channel.bias, 0, 1);
                    return;
                }
            }
        }
    }

    public static final class Control extends Body implements IInput, IMultiInput, moth.boxxed.panels.api.module.IExternalUpdatable {
        Control(Template t, int x, int y) { super(t, x, y); }
        public boolean lever() { return data.definition.template == Template.LEVER; }
        public CombinedHandle combined() { return data.definition.combined; }
        public int position() {
            return combined() == null ? (int)Math.round(data.values[0] * (data.steps.length - 1)) : data.notch();
        }
        @Override public int getAnalog() { return signal(0); }
        private int signal(int i) {
            if (combined() != null) return combined().signal(position(), i);
            return lever() ? data.steps[(int)Math.round(data.values[i] * (data.steps.length - 1))]
                    : data.values[i] > 0 ? 15 : 0;
        }
        @Override public void getValues(BiConsumer<String, AnalogResult> consumer) {
            for (int i = 0; i < data.definition.channels.size(); i++) {
                int channel = i;
                consumer.accept(data.definition.channels.get(i).name, () -> signal(channel));
            }
        }
        @Override public InteractionResult onUse(ModuleHitResult hit, Level level, Player player) {
            if (combined() != null) {
                if (level.isClientSide && player.isLocalPlayer()) {
                    var drag = com.shanhaii.dashpanels.reverser.index.ReverserHoldInteractions.COMBINED;
                    if (!drag.isActive()) drag.startHold(level, player, this);
                }
                return InteractionResult.SUCCESS;
            }
            if (level.isClientSide) return InteractionResult.SUCCESS;
            if (player instanceof net.minecraft.server.level.ServerPlayer server
                    && com.shanhaii.dashpanels.reverser.traction.SteamDrive.input(this,server,player.isShiftKeyDown()?-1:1,true,true))
                return InteractionResult.SUCCESS;
            int channel = 0;
            if (hit != null) {
                double x = hit.location().x * 16, y = hit.location().z * 16;
                for (var box : data.definition.boxes)
                    if (box.action >= 0 && x >= box.left && x <= box.right && y >= box.top && y <= box.bottom) {
                        channel = box.action;
                        break;
                    }
            }
            int step = (int)Math.round(data.values[channel] * (data.steps.length - 1));
            if (lever()) change(channel, Math.floorMod(step + (player.isShiftKeyDown() ? -1 : 1), data.steps.length));
            else change(channel, data.definition.template == Template.BUTTON || data.values[channel] == 0 ? 1 : 0);
            return InteractionResult.SUCCESS;
        }
        public void steamPosition(double value) {
            if (data.values[0] == value) return;
            data.values[0]=value;
            data.pulse=0;
            if (parentBlockEntity!=null) publish();
        }
        @Override public void update(net.minecraft.server.level.ServerPlayer player, CompoundTag tag,
                                     HolderLookup.Provider registries) {
            if (combined() == null || !tag.contains("combined_notch", 3) || parentBlockEntity == null
                    || !com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.isWithinInteractionRange(player, getParentPos())
                    || !com.shanhaii.omiyadashpanels.controls.ControlSessions.canOperate(player, this)
                    || TrainControlNetwork.locked(this)) return;
            int next = tag.getInt("combined_notch");
            if (combined().clamp(next) == next) change(0, next);
        }
        public void change(int channel, int step) {
            var d = data.definition;
            if (combined() != null) {
                if (position() == combined().clamp(step)) return;
                data.setNotch(step);
            } else {
                data.values[channel] = Math.clamp(step / (lever() ? (double)data.steps.length - 1 : 1), 0, 1);
            }
            if (d.spring || d.template == Template.BUTTON) data.pulse = d.pulseTicks;
            if (parentBlockEntity == null) return;
            var level = parentBlockEntity.getLevel();
            int mode=WiperMotion.selected(data);
            if (mode>=0 && level!=null && !level.isClientSide) {
                data.wiper=data.wiper.select(mode,level.getGameTime());
                com.shanhaii.omiyadashpanels.api.VehicleWiperAccess.observe(this);
            }
            if (level != null && !d.sound.isBlank())
                BuiltInRegistries.SOUND_EVENT.getOptional(ResourceLocation.parse(d.sound)).ifPresent(sound ->
                        level.playSound(null, getParentPos(), sound, SoundSource.BLOCKS, .5f, 1));
            publish();
        }
        private void publish() {
            parentBlockEntity.setChanged();
            var network = parentBlockEntity.getOrCreate();
            if (network != null) parentBlockEntity.networkUpdate(network);
            parentBlockEntity.blockChanged();
        }
        public void releasePulse() {
            if (data.pulse == 0) return;
            data.pulse = 0;
            java.util.Arrays.fill(data.values, 0);
            if (parentBlockEntity != null) publish();
        }
        @Override public void tick(Level level, BlockPos pos, BlockState state) {
            int mode=WiperMotion.selected(data);
            if (mode>=0) {
                if (level.isClientSide) {
                    com.shanhaii.omiyadashpanels.api.VehicleWiperAccess.observe(this);
                    return;
                }
                long now=level.getGameTime();
                if (mode!=data.wiper.mode() || data.wiper.anchor()>now) {
                    if (data.wiper.anchor()>now) data.wiper=WiperMotion.PARKED;
                    data.wiper=data.wiper.select(mode,now);
                    publish();
                }
                if (data.wiper.finished(now)) {
                    data.values[0]=0;
                    data.wiper=WiperMotion.PARKED;
                    publish();
                }
                com.shanhaii.omiyadashpanels.api.VehicleWiperAccess.observe(this);
                return;
            }
            if (level.isClientSide || data.pulse == 0) return;
            if (data.pulse == 1) releasePulse();
            else data.pulse--;
        }
    }

    private static class Body extends TransformableModule implements Fitted {
        final InstrumentState data = new InstrumentState();
        Body(Template t, int x, int y) { super(Workshop.type(t), x, y); }
        @Override public InstrumentState instrument() { return data; }
        @Override public PolyVoxel getShape() { return footprint(); }
        @Override public VoxelShape getVoxelShape() { return hitbox(); }
        @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
            data.load(tag);
            return super.loadData(tag, registries);
        }
        @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
            data.save(tag);
            return super.saveData(tag, registries);
        }
        @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                     MultiBufferSource buffers, int light, int overlay) {
            InstrumentClient.render(this, data, stack, partial, buffers, light, overlay);
        }
    }

    private static final class Notch extends MNotchControllerModule implements Fitted {
        final InstrumentState data = new InstrumentState();
        Notch(Template t, int x, int y) {
            super(Workshop.type(t), t == Template.BRAKE ? Kind.BRAKE : Kind.THROTTLE, x, y);
        }
        @Override protected int[] signals() {
            return isThrottle() && data != null ? data.steps : super.signals();
        }
        @Override public InstrumentState instrument() { return data; }
        @Override public PolyVoxel getShape() { return footprint(); }
        @Override public VoxelShape getVoxelShape() { return hitbox(); }
        @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
            data.load(tag);
            return super.loadData(tag, registries);
        }
        @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
            data.save(tag);
            return super.saveData(tag, registries);
        }
        @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                     MultiBufferSource buffers, int light, int overlay) {
            InstrumentClient.render(this, data, stack, partial, buffers, light, overlay);
        }
    }

    private static final class KeyedReverser extends KeyedReverserModule implements Fitted {
        final InstrumentState data = new InstrumentState();
        KeyedReverser(Template t, int x, int y) {
            super(x, y);
            type = Workshop.type(t);
        }
        @Override public InstrumentState instrument() { return data; }
        @Override public PolyVoxel getShape() { return footprint(); }
        @Override public VoxelShape getVoxelShape() { return hitbox(); }
        @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
            data.load(tag);
            return super.loadData(tag, registries);
        }
        @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
            data.save(tag);
            return super.saveData(tag, registries);
        }
        @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                     MultiBufferSource buffers, int light, int overlay) {
            InstrumentClient.render(this, data, stack, partial, buffers, light, overlay);
        }
    }

    private static final class ReverserController extends ReverserControllerModule implements Fitted {
        final InstrumentState data = new InstrumentState();
        ReverserController(Template t, int x, int y) {
            super(x, y);
            type = Workshop.type(t);
        }
        @Override public InstrumentState instrument() { return data; }
        @Override public PolyVoxel getShape() { return footprint(); }
        @Override public VoxelShape getVoxelShape() { return hitbox(); }
        @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
            data.load(tag);
            return super.loadData(tag, registries);
        }
        @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
            data.save(tag);
            return super.saveData(tag, registries);
        }
        @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                     MultiBufferSource buffers, int light, int overlay) {
            InstrumentClient.render(this, data, stack, partial, buffers, light, overlay);
        }
    }

    private static final class MultiValve extends MultiValveModule implements Fitted {
        final InstrumentState data = new InstrumentState();
        MultiValve(Template t, int x, int y) {
            super(x, y);
            type = Workshop.type(t);
        }
        @Override public InstrumentState instrument() { return data; }
        @Override public PolyVoxel getShape() { return footprint(); }
        @Override public VoxelShape getVoxelShape() { return hitbox(); }
        @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
            data.load(tag);
            return super.loadData(tag, registries);
        }
        @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
            data.save(tag);
            return super.saveData(tag, registries);
        }
        @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                     MultiBufferSource buffers, int light, int overlay) {
            InstrumentClient.render(this, data, stack, partial, buffers, light, overlay);
        }
    }

    private static final class SingleValve extends SingleValveModule implements Fitted {
        final InstrumentState data = new InstrumentState();
        SingleValve(Template t, int x, int y) {
            super(x, y);
            type = Workshop.type(t);
        }
        @Override public InstrumentState instrument() { return data; }
        @Override public PolyVoxel getShape() { return footprint(); }
        @Override public VoxelShape getVoxelShape() { return hitbox(); }
        @Override public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
            data.load(tag);
            return super.loadData(tag, registries);
        }
        @Override public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
            data.save(tag);
            return super.saveData(tag, registries);
        }
        @Override public void render(AbstractPanelBlockEntity panel, PoseStack stack, float partial,
                                     MultiBufferSource buffers, int light, int overlay) {
            InstrumentClient.render(this, data, stack, partial, buffers, light, overlay);
        }
    }
}
