package com.shanhaii.dashpanels.reverser.mixin;

import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.compat.PanelPacketValidation;
import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.network.packet.ConfigureModulePacket;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.slf4j.Logger;

/** Resolves and validates module configuration packets for Sable physical panels. */
@Mixin(ConfigureModulePacket.class)
public abstract class MixinConfigureModulePacket {
    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotConfiguration(ServerPayloadContext context, CallbackInfo ci) {
        ConfigureModulePacket packet = (ConfigureModulePacket) (Object) this;
        Level level = context.player().level();
        BlockEntity plotEntity = SableDashpanelsAccess.findServerSubLevelBlockEntity(level, packet.pos());
        BlockEntity blockEntity = plotEntity != null
                ? plotEntity : SableDashpanelsAccess.findBlockEntity(level, packet.pos());
        if (!(blockEntity instanceof AbstractPanelBlockEntity panel)) {
            return;
        }

        // DashPanels already handles ordinary-world panels (including its
        // global position editor). Only intercept packets for panels that
        // actually live inside a Sable physical sublevel.
        if (plotEntity == null
                && !SableDashpanelsAccess.isInServerSubLevel(level, packet.pos())
                && !SableDashpanelsAccess.isInServerSubLevel(panel)) {
            return;
        }

        if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
            ci.cancel();
            return;
        }

        if (!PanelPacketValidation.isSafeModuleName(packet.moduleName())
                || !PanelPacketValidation.isSafeConfigMap(packet.configValues())) {
            ci.cancel();
            return;
        }

        Module module = panel.getModule(packet.moduleName());
        if (module == null) {
            ci.cancel();
            return;
        }

        boolean electronicDisplay = module instanceof ElectronicDisplayModule;
        // The dedicated editor omits unchanged layout fields. This prevents a
        // stale client copy of width/height from turning a visual-only change
        // into a rejected resize, while an actual resize remains subject to
        // the same authoritative bounds and collision validation as modules.
        boolean electronicResizeRequested = electronicDisplay
                && (packet.configValues().containsKey("width") || packet.configValues().containsKey("height"));

        if (!electronicDisplay
                && (packet.moduleX() < 0 || packet.moduleY() < 0
                || packet.moduleX() > 256 || packet.moduleY() > 256)) {
            ci.cancel();
            return;
        }

        if (module instanceof ElectronicDisplayModule) {
            CompoundTag imageUrlsTag = packet.configValues().get("image_urls");
            String imageUrlsValue = imageUrlsTag == null ? "" : imageUrlsTag.getString("value");
            int imageUrlCount = 0;
            if (!imageUrlsValue.isBlank()) {
                imageUrlCount = (int) java.util.Arrays.stream(imageUrlsValue.split("(?:\\R|,)"))
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .count();
            }
            LOGGER.info("Electronic display config packet: module={}, keys={}, imageUrlsPresent={}, imageUrlsLength={}, imageUrlCount={}",
                    packet.moduleName(), packet.configValues().size(), imageUrlsTag != null,
                    imageUrlsValue.length(), imageUrlCount);
        }

        module.setParentBE(panel);
        int oldX = module.getPos().x;
        int oldY = module.getPos().y;
        // The dedicated electronic-display screen edits visual/config values,
        // not the module's grid coordinates. Keep the authoritative server
        // position for this packet type; a stale client-side x/y must not make
        // every later configuration packet fail the panel bounds check.
        if (!electronicDisplay) {
            module.setPos(packet.moduleX(), packet.moduleY());
        }
        // Electronic displays retain their authoritative module grid position;
        // a stale client-side x/y must never participate in this check.
        if (!electronicDisplay
                && (!PanelPacketValidation.fitsContentArea(panel, module) || panel.collidesWithOther(module))) {
            module.setPos(oldX, oldY);
            ci.cancel();
            return;
        }

        CompoundTag nameTag = packet.configValues().get("name");
        if (nameTag != null) {
            String newName = nameTag.getString("value");
            if (!PanelPacketValidation.isSafeModuleName(newName)
                    || (!newName.equals(packet.moduleName())
                    && panel.getModules().normalContainsKey(newName))) {
                module.setPos(oldX, oldY);
                ci.cancel();
                return;
            }
        }

        RegistryAccess registryAccess = level.registryAccess();
        java.util.Map<String, CompoundTag> previousValues = new java.util.HashMap<>();
        for (ModuleConfigValue<?, ?> value : module.getConfig().getValues()) {
            CompoundTag previous = new CompoundTag();
            value.save(previous, registryAccess);
            previousValues.put(value.getId(), previous);
        }
        String oldName = module.getName();
        String requestedName = null;

        // Loading a value broadcasts its listener immediately. Electronic-display
        // listeners can call networkUpdate(), which in turn calls blockChanged().
        // Open the transaction before the first value is loaded so none of those
        // intermediate snapshots enter Sable's stale section-update queue.
        ElectronicDisplayConfigSnapshot beforeDisplayConfig = electronicDisplay
                ? snapshot((ElectronicDisplayModule) module) : null;
        if (electronicDisplay) {
            SableDashpanelsAccess.beginConfigurationSync(context.player());
            SableDashpanelsAccess.trackConfigurationEntity(panel);
        }
        try {
            for (ModuleConfigValue<?, ?> value : module.getConfig().getValues()) {
                CompoundTag valueTag = packet.configValues().get(value.getId());
                if (valueTag == null) {
                    continue;
                }

                value.loadAndBroadcastChange(valueTag, registryAccess);
                // Keep the map entry stable while all values are being decoded.
                // A listener can still throw after changing an earlier value;
                // defer the remove/re-add operation until the whole packet has
                // passed validation so rollback can restore one coherent module.
                if ("name".equals(value.getId())) {
                    requestedName = (String) value.get();
                }
            }

            if (requestedName != null && !oldName.equals(requestedName)) {
                panel.renameModule(oldName, requestedName);
                if (panel.getModules().normalGet(requestedName) != module) {
                    throw new IllegalStateException("Module rename was not accepted");
                }
            }

            // Some config values load directly from NBT and therefore bypass
            // ModuleConfigValue#set validators. Re-check the final shape after
            // every value has been applied before publishing it.
            if ((!electronicDisplay || electronicResizeRequested)
                    && (!PanelPacketValidation.fitsContentArea(panel, module)
                    || panel.collidesWithOther(module))) {
                throw new IllegalArgumentException("Configured module does not fit panel");
            }

            if (electronicDisplay) {
                LOGGER.info("Electronic display config applied: module={}, beId={}, pos={}, modulePos={}, before={}, after={}",
                        module.getName(), System.identityHashCode(panel), panel.getBlockPos(), module.getPos(),
                        beforeDisplayConfig, snapshot((ElectronicDisplayModule) module));
            }

            panel.setChanged();
            // The final call is intercepted by the transaction and publishes one
            // authoritative BlockEntity packet from the physical Plot.
            panel.blockChanged();
        } catch (RuntimeException failure) {
            restoreConfiguration(panel, module, previousValues, registryAccess, oldName, oldX, oldY);
            LOGGER.warn("Rejected module configuration: module={}, pos={}, electronicDisplay={}",
                    packet.moduleName(), packet.pos(), electronicDisplay, failure);
            if (electronicDisplay) {
                SableDashpanelsAccess.abortConfigurationSync();
            }
            ci.cancel();
            return;
        }

        if (electronicDisplay) {
            // Flush only after every config value and listener has settled.
            try {
                SableDashpanelsAccess.endConfigurationSync();
            } catch (RuntimeException syncFailure) {
                // The state is removed by endConfigurationSync even when a
                // direct packet cannot be built or sent. The server-side
                // configuration remains authoritative and will be picked up
                // by the next chunk update.
                LOGGER.warn("Electronic display sync flush failed: module={}, pos={}",
                        packet.moduleName(), packet.pos(), syncFailure);
            }
        }
        ci.cancel();
    }

    private static final class ElectronicDisplayConfigSnapshot {
        private final double width;
        private final double height;
        private final Vec3 offset;
        private final Vec3 rotation;
        private final int imageUrlsLength;
        private final String imageUrlsHash;
        private final String slideDirection;
        private final String playbackOrder;
        private final boolean risingEdgeScroll;
        private final boolean emissiveRender;

        private ElectronicDisplayConfigSnapshot(double width, double height, Vec3 offset, Vec3 rotation,
                                                 int imageUrlsLength, String imageUrlsHash,
                                                 String slideDirection, String playbackOrder,
                                                 boolean risingEdgeScroll, boolean emissiveRender) {
            this.width = width;
            this.height = height;
            this.offset = offset;
            this.rotation = rotation;
            this.imageUrlsLength = imageUrlsLength;
            this.imageUrlsHash = imageUrlsHash;
            this.slideDirection = slideDirection;
            this.playbackOrder = playbackOrder;
            this.risingEdgeScroll = risingEdgeScroll;
            this.emissiveRender = emissiveRender;
        }

        @Override
        public String toString() {
            return "{size=" + width + "x" + height
                    + ", offset=" + offset + ", rotation=" + rotation
                    + ", imageUrlsLength=" + imageUrlsLength
                    + ", imageUrlsHash=" + imageUrlsHash
                    + ", slideDirection=" + slideDirection
                    + ", playbackOrder=" + playbackOrder
                    + ", risingEdgeScroll=" + risingEdgeScroll
                    + ", emissiveRender=" + emissiveRender + "}";
        }
    }

    private static ElectronicDisplayConfigSnapshot snapshot(ElectronicDisplayModule display) {
        String urls = display.imageUrlsConfig().get();
        return new ElectronicDisplayConfigSnapshot(
                display.widthConfig().get(),
                display.heightConfig().get(),
                display.offsetConfig().get(),
                display.rotationConfig().get(),
                urls.length(),
                Integer.toUnsignedString(urls.hashCode(), 16),
                display.slideDirectionConfig().get().getSerializedName(),
                display.playbackOrderConfig().get().getSerializedName(),
                display.risingEdgeScrollConfig().get(),
                display.emissiveRenderConfig().get()
        );
    }

    private static void restoreConfiguration(AbstractPanelBlockEntity panel,
                                             Module module,
                                             java.util.Map<String, CompoundTag> previousValues,
                                             RegistryAccess registryAccess,
                                             String oldName,
                                             int oldX,
                                             int oldY) {
        for (ModuleConfigValue<?, ?> value : module.getConfig().getValues()) {
            CompoundTag previous = previousValues.get(value.getId());
            if (previous == null) {
                continue;
            }
            try {
                value.load(previous, registryAccess);
            } catch (RuntimeException ignoredRestore) {
                LOGGER.warn("Could not restore config value during rollback: module={}, value={}",
                        oldName, value.getId(), ignoredRestore);
            }
        }
        module.setPos(oldX, oldY);

        // A rename may already have removed the old map key before a later
        // listener failed. Rebuild just this entry without invoking another
        // network update; the surrounding transaction is being discarded.
        try {
            boolean mappedAtOldName = panel.getModules().normalGet(oldName) == module;
            if (!mappedAtOldName || !oldName.equals(module.getName())) {
                panel.getModules().entrySet().removeIf(entry -> entry.getValue() == module);
                if (!oldName.equals(module.getName())) {
                    module.setName(oldName);
                }
                panel.getModules().put(oldName, module);
                panel.reconstructItems();
            }
        } catch (RuntimeException ignoredRenameRestore) {
            LOGGER.warn("Could not restore module name during rollback: module={}", oldName,
                    ignoredRenameRestore);
        }
    }
}
