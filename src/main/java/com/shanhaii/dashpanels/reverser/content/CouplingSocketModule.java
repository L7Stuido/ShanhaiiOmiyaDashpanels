package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.traction.CarPerformance;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.tooltip.IHoverTooltip;
import moth.boxxed.panels.api.module.tooltip.TooltipContext;
import net.minecraft.network.chat.Component;
import java.util.List;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** Dashpanels coupling socket with an upward-hinged cover. */
public class CouplingSocketModule extends TransformableModule implements IModuleLuaObject, IHoverTooltip {
    private static final float OPEN_ANGLE = -105.0F;
    private static final float PIVOT_X = 1.5F / 16.0F;
    private static final float PIVOT_Y = 2.9875F / 16.0F;
    private static final float PIVOT_Z = 0.25F / 16.0F;

    private final boolean dual;
    private final double[] cableSlack = {CableCurve.AUTOMATIC, CableCurve.AUTOMATIC};
    public double cableSlack(int port) { return cableSlack[port]; }
    public void setCableSlack(int port,double value) {
        value=CableCurve.sanitize(value);
        if(cableSlack[port]==value)return;
        cableSlack[port]=value;markChanged();
    }
    private final com.shanhaii.omiyadashpanels.operations.VehicleEndConfig[] endConfigs={new com.shanhaii.omiyadashpanels.operations.VehicleEndConfig("end_a"),new com.shanhaii.omiyadashpanels.operations.VehicleEndConfig("end_b")};
    public com.shanhaii.omiyadashpanels.operations.VehicleEndConfig endConfig(int port){return endConfigs[port];}
    public void openAutomatically(){if(!coverOpen){coverOpen=true;markChanged();}}
    public void closeUnusedCover() {
        if (coverOpen && ports().stream().allMatch(p -> p.linkedEndpoint()==null && p.holder()==null)) {
            coverOpen=false;
            markChanged();
        }
    }
    private boolean jumperInitialized;
    private final moth.boxxed.panels.api.module.config.ModuleConfigValue.Vec3Value firstOffset =
            new moth.boxxed.panels.api.module.config.ModuleConfigValue.Vec3Value("socket_a_offset", net.minecraft.world.phys.Vec3.ZERO);
    private final moth.boxxed.panels.api.module.config.ModuleConfigValue.Vec3Value secondOffset =
            new moth.boxxed.panels.api.module.config.ModuleConfigValue.Vec3Value("socket_b_offset", new net.minecraft.world.phys.Vec3(4.0 / 16, 0, 0));
    private java.util.UUID secondId = java.util.UUID.randomUUID();
    private CouplingEndpointReference secondLink;
    private final java.util.UUID[] holders = new java.util.UUID[2];
    private final SocketColorValue coverColor = new SocketColorValue();
    private boolean coverOpen;
    private long lastUseTick = Long.MIN_VALUE;
    private java.util.UUID lastUser;
    private java.util.UUID socketId = java.util.UUID.randomUUID();
    private float renderAngle;
    private float lastRenderAngle;
    private CouplingEndpointReference linkedEndpoint;

    public CouplingSocketModule(int x, int y) {
        this(ReverserModules.COUPLING_SOCKET.get(), x, y, false);
    }

    protected CouplingSocketModule(moth.boxxed.panels.api.module.ModuleType<?> type, int x, int y, boolean dual) {
        super(type, x, y, dual ? 7 : 3, 4);
        this.dual = dual;
        coverOpen = dual;
        renderAngle = lastRenderAngle = dual ? OPEN_ANGLE : 0;
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        builder.add(coverColor);
        endConfigs[0].add(builder);if(dual)endConfigs[1].add(builder);
        if (dual) { builder.add(firstOffset); builder.add(secondOffset); }
        super.createConfig(builder);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (!level.isClientSide()) {
            if (!player.mayBuild() || player.isSpectator() || !player.isAlive()
                    || !com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.isWithinInteractionRange(player, getParentPos()))
                return InteractionResult.FAIL;
            CouplingPort port = pickPort(player);
            if (port == null) return InteractionResult.FAIL;
            if (lastUseTick==level.getGameTime() && player.getUUID().equals(lastUser))
                return InteractionResult.SUCCESS;
            lastUser=player.getUUID();
            lastUseTick=level.getGameTime();
            if (CouplingPlugItem.hasHeldPlug(player)) return CouplingPlugItem.insert(port, player)
                    ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
            if (port.linkedEndpoint() != null) return CouplingPlugItem.take(port, player)
                    ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            // Both interfaces share one cover. Check the other port and the authoritative
            // reservations as well as the clicked face, even during a partial chunk reload.
            if (coverOpen && inUse((net.minecraft.server.level.ServerLevel)level)) {
                player.displayClientMessage(Component.literal("重联线已连接或插头被拿起，请先解除连接"), true);
                return InteractionResult.SUCCESS;
            }
            if (dual) jumperInitialized=true;
            coverOpen = !coverOpen;
            markChanged();
            level.playSound(null, getParentPos(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS,
                    0.25F, coverOpen ? 1.15F : 0.85F);
        }
        return InteractionResult.SUCCESS;
    }

    private boolean inUse(net.minecraft.server.level.ServerLevel level) {
        var links=CouplingNetworkSavedData.links(level);
        for(var port:ports()) {
            if(port.holder()!=null || port.linkedEndpoint()!=null) return true;
            var endpoint=port.reference();
            if(CouplingPlugItem.isReserved(level,endpoint) || links.stream().anyMatch(link->link.contains(endpoint)))
                return true;
        }
        return false;
    }

    @Override
    public ItemInteractionResult onItemUse(ModuleHitResult hitResult, ItemStack stack, Level level, Player player) {
        if (stack.is(com.shanhaii.dashpanels.reverser.index.ReverserItems.COUPLING_PLUG.get())) {
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            CouplingPort port = pickPort(player);
            return port != null && CouplingPlugItem.insert(port, player) ? ItemInteractionResult.SUCCESS : ItemInteractionResult.FAIL;
        }
        if (!stack.is(com.shanhaii.dashpanels.reverser.index.ReverserItems.COUPLING_CABLE.get())) {
            return super.onItemUse(hitResult, stack, level, player);
        }
        if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
        CouplingPort port = pickPort(player);
        return port == null ? ItemInteractionResult.FAIL : CouplingCableItem.selectOrConnect(port, level, player);
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        if (dual && !jumperInitialized && CouplingPanels.root(this) instanceof net.minecraft.server.level.ServerLevel server) {
            CouplingPanels.observe(parentBlockEntity);
            jumperInitialized = true;
            if (coverOpen && linkedEndpoint == null && secondLink == null && holders[0] == null && holders[1] == null)
                CouplingNetworkSavedData.connect(server, port(0).reference(), port(1).reference());
            markChanged();
        }
        lastRenderAngle = renderAngle;
        renderAngle = Mth.lerp(0.35F, renderAngle, coverOpen ? OPEN_ANGLE : 0.0F);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        if (tender != null) tag.put("steam_tender",tender.save());
        if (carProfile != null) tag.put("sorr_car", carProfile.copy());
        for(int i=0;i<portCount();i++)tag.putDouble("cable_slack_"+i,cableSlack[i]);
        tag.putBoolean("jumper_initialized", jumperInitialized);
        if (dual) {
            tag.putUUID("socket_b_id", secondId);
            if (secondLink != null) { CompoundTag b = new CompoundTag(); secondLink.save(b, registries); tag.put("coupling_link_b", b); }
        }
        for (int i = 0; i < portCount(); i++) if (holders[i] != null) tag.putUUID("plug_holder_" + i, holders[i]);
        tag.putUUID("socket_id", socketId);
        tag.putBoolean("cover_open", coverOpen);
        tag.putFloat("render_angle", renderAngle);
        tag.putFloat("last_render_angle", lastRenderAngle);
        if (linkedEndpoint != null) {
            CompoundTag link = new CompoundTag();
            linkedEndpoint.save(link, registries);
            tag.put("coupling_link", link);
        }
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        tender = null;
        if (tag.contains("steam_tender",10)) {
            tender = new com.shanhaii.dashpanels.reverser.traction.SteamPlant.Stores();
            tender.load(tag.getCompound("steam_tender"));
        }
        carProfile = tag.contains("sorr_car", 10) ? tag.getCompound("sorr_car").copy() : null;
        performance = null;
        if (carProfile != null) {
            var profile = new CarPerformance(carProfile.getDouble("mass_t"), carProfile.getDouble("power_kw"),
                    carProfile.getDouble("force_kn"), carProfile.getDouble("brake_kn"), carProfile.getDouble("emergency"));
            if (profile.valid()) performance = profile;
        }
        for(int i=0;i<portCount();i++)cableSlack[i]=tag.contains("cable_slack_"+i)?CableCurve.sanitize(tag.getDouble("cable_slack_"+i)):CableCurve.AUTOMATIC;
        if (tag.hasUUID("socket_id")) socketId = tag.getUUID("socket_id");
        jumperInitialized = tag.getBoolean("jumper_initialized");
        if (tag.hasUUID("socket_b_id")) secondId = tag.getUUID("socket_b_id");
        secondLink = tag.contains("coupling_link_b") ? CouplingEndpointReference.load(tag.getCompound("coupling_link_b")) : null;
        for (int i = 0; i < portCount(); i++) holders[i] = tag.hasUUID("plug_holder_" + i) ? tag.getUUID("plug_holder_" + i) : null;
        coverOpen = tag.contains("cover_open") ? tag.getBoolean("cover_open") : dual;
        if (tag.contains("coupling_link") || secondLink!=null || holders[0]!=null || holders[1]!=null)
            coverOpen=true;
        renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle") : coverOpen ? OPEN_ANGLE : 0.0F;
        lastRenderAngle = tag.contains("last_render_angle") ? tag.getFloat("last_render_angle") : renderAngle;
        linkedEndpoint = tag.contains("coupling_link")
                ? CouplingEndpointReference.load(tag.getCompound("coupling_link")) : null;
        return super.loadData(tag, registries);
    }

    @net.neoforged.api.distmarker.OnlyIn(net.neoforged.api.distmarker.Dist.CLIENT)
    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        for (int i = 0; i < portCount(); i++) {
            poseStack.pushPose();
            var portOffset = portOffset(i);
            poseStack.translate(portOffset.x, portOffset.y, portOffset.z);
            poseStack.rotateAround(Axis.YP.rotationDegrees(180), 1.5F / 16, 0, 0);
            poseStack.mulPose(Axis.XN.rotationDegrees(90));
            ReverserPreloadedModels.COUPLING_SOCKET_BASE.render(poseStack, RenderType.solid(), packedLight);
            // Attached to the fixed interface, independent of the animated lid.
            // Keep it attached while the linked vehicle is temporarily unloaded.
            if (coverOpen && (linkedEndpoint(i) != null || holders[i] != null)) {
                ReverserPreloadedModels.COUPLING_SOCKET_PLUGS[coverColor.get()].render(poseStack, RenderType.solid(), packedLight);
            }
            poseStack.pushPose();
            poseStack.rotateAround(Axis.XP.rotationDegrees(Mth.lerp(partialTick, lastRenderAngle, renderAngle)),
                    PIVOT_X, PIVOT_Y, PIVOT_Z);
            ReverserPreloadedModels.COUPLING_SOCKET_LIDS[coverColor.get()].render(poseStack, RenderType.solid(), packedLight);
            poseStack.popPose();
        poseStack.popPose();
        }
    }

    @net.neoforged.api.distmarker.OnlyIn(net.neoforged.api.distmarker.Dist.CLIENT)
    @Override
    public void renderOutline(PoseStack stack, MultiBufferSource buffers, float partial, int color) {
        stack.pushPose();
        stack.rotateAround(Axis.YP.rotationDegrees(180), (float) getSize().x / 32, 0, (float) getSize().y / 32);
        ModuleTransformUtil.apply(this, stack);
        super.renderOutline(stack, buffers, partial, color);
        stack.popPose();
    }

    @Override
    public VoxelShape getVoxelShape() {
        return dual ? net.minecraft.world.phys.shapes.Shapes.or(portShape(0), portShape(1)) : portShape(0);
    }

    VoxelShape portShape(int index) {
        var off = portOffset(index);
        boolean plugged = coverOpen && (linkedEndpoint(index) != null || holders[index] != null);
        return Block.box(0, 0, 0, 3, plugged ? 4 : 1.5, 4).move(off.x, off.y, off.z);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, dual ? 7 : 3, 4);
    }

    public java.util.UUID socketId() { return socketId; }

    public boolean isCoverOpen() { return coverOpen; }

    public float coverRenderAngle(float partial) { return Mth.lerp(partial, lastRenderAngle, renderAngle); }
    public CouplingEndpointReference linkedEndpoint() { return linkedEndpoint; }

    public void setLinkFromNetwork(CouplingEndpointReference endpoint) {
        if (java.util.Objects.equals(linkedEndpoint, endpoint)) return;
        linkedEndpoint = endpoint;
        markChanged();
    }

    public int portCount() { return dual ? 2 : 1; }
    public com.shanhaii.dashpanels.reverser.traction.SteamPlant.Stores tender;
    private CompoundTag carProfile;
    private CarPerformance performance;
    public CarPerformance performance() { return performance; }

    public CouplingPort port(int index) { return new CouplingPort(this, index); }
    public java.util.List<CouplingPort> ports() { return dual ? java.util.List.of(port(0), port(1)) : java.util.List.of(port(0)); }
    public java.util.UUID socketId(int index) { return index == 0 ? socketId : secondId; }
    public int color() { return coverColor.get(); }
    public CouplingEndpointReference linkedEndpoint(int index) { return index == 0 ? linkedEndpoint : secondLink; }
    public java.util.UUID holder(int index) { return holders[index]; }
    public void setHolder(int index, java.util.UUID player) {
        if (java.util.Objects.equals(holders[index], player)) return;
        holders[index] = player; markChanged();
    }
    public void setLinkFromNetwork(int index, CouplingEndpointReference ref) {
        if (index == 0) { setLinkFromNetwork(ref); return; }
        if (java.util.Objects.equals(secondLink, ref)) return;
        secondLink = ref; markChanged();
    }
    public net.minecraft.world.phys.Vec3 portOffset(int index) {
        if (!dual) return net.minecraft.world.phys.Vec3.ZERO;
        var v = (index == 0 ? firstOffset : secondOffset).get();
        if (!Double.isFinite(v.x) || !Double.isFinite(v.y) || !Double.isFinite(v.z)) return net.minecraft.world.phys.Vec3.ZERO;
        return new net.minecraft.world.phys.Vec3(Math.clamp(v.x, -2, 2), Math.clamp(v.y, -2, 2), Math.clamp(v.z, -2, 2));
    }
    /** Do not trust a client-selected interface: ray-test the player's current server pose. */
    public CouplingPort pickPort(Player player) { return CouplingGeometry.pickPort(this, player); }

    private void markChanged() { CouplingPanels.sync(this); }

    @Override
    public void addLines(TooltipContext context, List<Component> lines) {
        lines.add(Component.translatable("tooltip.reverser_addon.socket." + (coverOpen ? "open" : "closed")));
        if (dual) lines.add(CouplingModuleStatus.describe(this));
        for(var port:ports())if(endConfigs[port.index()].enabled.get())lines.add(Component.literal("VehicleEndId "+port.socketId()));
        lines.add(Component.translatable("tooltip.reverser_addon.socket." + (ports().stream().anyMatch(p -> p.linkedEndpoint() != null) ? "linked" : "free")));
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("isOpen", args -> coverOpen);
        consumer.accept("isConnected", args -> ports().stream().anyMatch(p -> p.linkedEndpoint() != null));
        if (dual) {
            consumer.accept("isPortAConnected", args -> linkedEndpoint != null);
            consumer.accept("isPortBConnected", args -> secondLink != null);
        }
    }
}
