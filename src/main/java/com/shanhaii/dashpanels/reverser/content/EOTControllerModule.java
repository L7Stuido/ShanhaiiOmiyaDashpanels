package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.omiyadashpanels.telemetry.FloatReadingStore;
import com.shanhaii.omiyadashpanels.telemetry.InstrumentMath;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import com.shanhaii.omiyadashpanels.telemetry.api.IMultiFloatInput;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.io.IMultiInput;
import moth.boxxed.panels.api.module.io.IMultiOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/**
 * Cab EOT controller: lead/tail BP, match lamp, latching dump-valve command.
 * Comparison stays on the panel; it never writes the brake network.
 */
public final class EOTControllerModule extends ShellColoredModule
        implements IMultiOutput, IMultiInput, IMultiFloatInput, IModuleLuaObject, NormalizedInstrument {
    public static final String LEAD_BP = "lead_bp";
    public static final String EOT_BP = "eot_bp";
    public static final String EOT_OK = "eot_ok";
    public static final String EOT_VENT = "eot_vent";

    private static final float MAX_SWEEP = 270.0F;
    private static final float DIAL_CENTER_X = 1.0F / 16.0F;
    private static final float DIAL_CENTER_Y = 1.0F / 16.0F;
    private static final float DIAL_DEPTH = 0.25F / 16.0F;
    private static final float DIAL_PLACEMENT_OFFSET = 2.0F / 16.0F;
    private static final float DIAL_SURFACE_OFFSET = 0.05F / 16.0F;
    private static final float DIAL_HEIGHT_CORRECTION = -0.25F / 16.0F;
    private static final float GLOW_OFFSET = 0.01F / 16.0F;
    private static final float FIRST_NEEDLE_OFFSET = 0.005F / 16.0F;
    private static final float SECOND_NEEDLE_OFFSET = 0.01F / 16.0F;
    private static final float TEXT_OFFSET = 0.02F / 16.0F;
    private static final float GLOW_SCALE = 0.995F;
    private static final float SWITCH_ANGLE = 90.0F;
    private static final float SWITCH_PIVOT_Z = 1.0F / 16.0F;
    private static final int LAMP_GREEN = 0x22CC44;
    private static final int LAMP_YELLOW = 0xE8C400;
    private static final int LAMP_RED = 0xCC2222;
    private static final double DEFAULT_MATCH_KPA = 40;

    private final ModuleConfigValue.DoubleValue matchKpa =
            new ModuleConfigValue.DoubleValue("eot_match_kpa", DEFAULT_MATCH_KPA, 1, 500);

    private double leadSignal;
    private double eotSignal;
    private double okSignal;
    private boolean ventLatched;
    private float lastRenderLead;
    private float renderLead;
    private float lastRenderEot;
    private float renderEot;
    private float lastRenderAngle;
    private float renderAngle;

    public EOTControllerModule(int x, int y) {
        super(ReverserModules.EOT.get(), x, y);
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        super.createConfig(builder);
        builder.add(matchKpa);
    }

    @Override
    public void setValues(BiConsumer<String, AnalogRunnable> consumer) {
        consumer.accept(LEAD_BP, signal -> this.leadSignal = Mth.clamp(signal, 0, 15));
        consumer.accept(EOT_BP, signal -> this.eotSignal = Mth.clamp(signal, 0, 15));
        consumer.accept(EOT_OK, signal -> this.okSignal = Mth.clamp(signal, 0, 15));
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!Double.isFinite(normalized)) return;
        double signal = NormalizedInstrument.clamp(normalized, 0, 1) * 15D;
        if (LEAD_BP.equals(channel)) this.leadSignal = signal;
        else if (EOT_BP.equals(channel)) this.eotSignal = signal;
        else if (EOT_OK.equals(channel)) this.okSignal = signal;
    }

    @Override
    public void getValues(BiConsumer<String, AnalogResult> consumer) {
        consumer.accept(EOT_VENT, this::ventAnalog);
    }

    @Override
    public void getFloatValues(BiConsumer<String, FloatResult> consumer) {
        consumer.accept(EOT_VENT, this::ventCommand);
    }

    @Override
    public InteractionResult onUse(ModuleHitResult hitResult, Level level, Player player) {
        if (hitResult.location().x() < 2.0 / 16.0) return InteractionResult.PASS;
        if (!level.isClientSide()) {
            this.ventLatched = !this.ventLatched;
            this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
            this.parentBlockEntity.setChanged();
            level.playSound(null, this.getParentPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS,
                    0.18F, this.ventLatched ? 0.7F : 0.55F);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        this.lastRenderLead = this.renderLead;
        this.lastRenderEot = this.renderEot;
        this.lastRenderAngle = this.renderAngle;
        this.renderLead = Mth.lerp(0.35F, this.renderLead, (float) this.leadSignal);
        this.renderEot = Mth.lerp(0.35F, this.renderEot, (float) this.eotSignal);
        this.renderAngle = Mth.lerp(0.35F, this.renderAngle, this.ventLatched ? SWITCH_ANGLE : 0.0F);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("lead_signal", this.leadSignal);
        tag.putDouble("eot_signal", this.eotSignal);
        tag.putDouble("ok_signal", this.okSignal);
        tag.putBoolean("vent_latched", this.ventLatched);
        tag.putFloat("render_lead", this.renderLead);
        tag.putFloat("last_render_lead", this.lastRenderLead);
        tag.putFloat("render_eot", this.renderEot);
        tag.putFloat("last_render_eot", this.lastRenderEot);
        tag.putFloat("render_angle", this.renderAngle);
        tag.putFloat("last_render_angle", this.lastRenderAngle);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.leadSignal = loadSignal(tag, "lead_signal");
        this.eotSignal = loadSignal(tag, "eot_signal");
        this.okSignal = loadSignal(tag, "ok_signal");
        this.ventLatched = tag.getBoolean("vent_latched");
        this.renderLead = tag.contains("render_lead") ? tag.getFloat("render_lead") : (float) this.leadSignal;
        this.lastRenderLead = tag.contains("last_render_lead") ? tag.getFloat("last_render_lead") : this.renderLead;
        this.renderEot = tag.contains("render_eot") ? tag.getFloat("render_eot") : (float) this.eotSignal;
        this.lastRenderEot = tag.contains("last_render_eot") ? tag.getFloat("last_render_eot") : this.renderEot;
        this.renderAngle = tag.contains("render_angle") ? tag.getFloat("render_angle")
                : (this.ventLatched ? SWITCH_ANGLE : 0.0F);
        this.lastRenderAngle = tag.contains("last_render_angle") ? tag.getFloat("last_render_angle") : this.renderAngle;
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        RenderType emissive = RenderType.eyes(InventoryMenu.BLOCK_ATLAS);
        poseStack.pushPose();
        poseStack.translate(0.0F, DIAL_DEPTH + DIAL_SURFACE_OFFSET + DIAL_HEIGHT_CORRECTION, DIAL_PLACEMENT_OFFSET);
        poseStack.mulPose(Axis.XN.rotationDegrees(90.0F));
        poseStack.rotateAround(Axis.ZP.rotationDegrees(180.0F), DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        shellModel(ReverserPreloadedModels.PRESSURE_BC_BP_BASE).render(poseStack, RenderType.cutout(), packedLight);

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, GLOW_OFFSET);
        poseStack.translate(DIAL_CENTER_X, DIAL_CENTER_Y, 0.0F);
        poseStack.scale(GLOW_SCALE, GLOW_SCALE, 1.0F);
        poseStack.translate(-DIAL_CENTER_X, -DIAL_CENTER_Y, 0.0F);
        ReverserPreloadedModels.PRESSURE_BC_BP_GLOW.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT);
        ReverserPreloadedModels.PRESSURE_BC_BP_GLOW.render(poseStack, emissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, TEXT_OFFSET);
        shellModel(ReverserPreloadedModels.PRESSURE_BC_BP_TEXT).render(poseStack, RenderType.cutout(), packedLight);
        poseStack.popPose();

        renderNeedle(poseStack, emissive, lerp(partialTick, this.lastRenderLead, this.renderLead),
                FIRST_NEEDLE_OFFSET, packedLight, true);
        renderNeedle(poseStack, emissive, lerp(partialTick, this.lastRenderEot, this.renderEot),
                SECOND_NEEDLE_OFFSET, packedLight, false);
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.translate(2.25F / 16.0F, 0.0F, 0.25F / 16.0F);
        int lamp = lampColor();
        ReverserPreloadedModels.ROUND_WHITE_LIGHTS.render(poseStack, RenderType.cutout(), LightTexture.FULL_BRIGHT, lamp);
        ReverserPreloadedModels.ROUND_WHITE_LIGHTS.render(poseStack, RenderType.eyes(InventoryMenu.BLOCK_ATLAS),
                LightTexture.FULL_BRIGHT, lamp);
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.translate(2.0F / 16.0F, 0.0F, 0.0F);
        ReverserPreloadedModels.BLACKSWITCH_BASE.render(poseStack, RenderType.solid(), packedLight);
        poseStack.rotateAround(Axis.XP.rotationDegrees(lerp(partialTick, this.lastRenderAngle, this.renderAngle)),
                0.0F, 0.0F, SWITCH_PIVOT_Z);
        ReverserPreloadedModels.BLACKSWITCH_SWITCH.render(poseStack, RenderType.solid(), packedLight);
        poseStack.popPose();
    }

    private void renderNeedle(PoseStack poseStack, RenderType emissive, float signal, float depthOffset,
                              int packedLight, boolean firstNeedle) {
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, depthOffset);
        poseStack.rotateAround(Axis.ZN.rotationDegrees(MAX_SWEEP * Mth.clamp(signal, 0.0F, 15.0F) / 15.0F),
                DIAL_CENTER_X, DIAL_CENTER_Y, DIAL_DEPTH);
        moth.boxxed.panels.util.PreLoadedModel needle = firstNeedle
                ? ReverserPreloadedModels.PRESSURE_BC_BP_PING
                : ReverserPreloadedModels.PRESSURE_BC_BP_PING_BLACK;
        needle.render(poseStack, RenderType.cutout(), firstNeedle ? LightTexture.FULL_BRIGHT : packedLight);
        if (firstNeedle) needle.render(poseStack, emissive, LightTexture.FULL_BRIGHT);
        poseStack.popPose();
    }

    private int lampColor() {
        if (faulted()) return LAMP_RED;
        return pressureDelta() > matchThreshold() ? LAMP_YELLOW : LAMP_GREEN;
    }

    private boolean faulted() {
        double lead = kpa(LEAD_BP);
        double tail = kpa(EOT_BP);
        double ok = okValue();
        return !Double.isFinite(lead) || !Double.isFinite(tail) || !Double.isFinite(ok) || ok < 0.5;
    }

    private double pressureDelta() {
        return Math.abs(kpa(LEAD_BP) - kpa(EOT_BP));
    }

    private double kpa(String channel) {
        FloatReadingStore.Reading reading = reading(channel);
        if (reading != null && reading.valid()) {
            double converted = InstrumentMath.convert(reading.value(), reading.unit(), "kPa");
            if (Double.isFinite(converted)) return converted;
            if (reading.unit().isEmpty() || "kPa".equals(reading.unit())) return reading.value();
        }
        return Double.NaN;
    }

    private double okValue() {
        FloatReadingStore.Reading reading = reading(EOT_OK);
        if (reading != null && reading.valid() && Double.isFinite(reading.value())) return reading.value();
        return this.okSignal / 15.0;
    }

    private FloatReadingStore.Reading reading(String channel) {
        Module module = this;
        return module instanceof FloatReadingStore store ? store.readings$values().get(channel) : null;
    }

    private double matchThreshold() {
        Double value = this.matchKpa.get();
        return value == null || !Double.isFinite(value) ? DEFAULT_MATCH_KPA : value;
    }

    private boolean ventAllowed() {
        return this.ventLatched && !faulted();
    }

    private int ventAnalog() {
        return ventAllowed() ? 15 : 0;
    }

    private double ventCommand() {
        return ventAllowed() ? 1.0 : 0.0;
    }

    private static double loadSignal(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble(key), 0, 15)
                : Mth.clamp(tag.getInt(key), 0, 15);
    }

    private static float lerp(float partialTick, float previous, float current) {
        return Mth.lerp(partialTick, previous, current);
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, 3, 0.35, 2);
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(0, 0, 3, 2);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getLeadBp", args -> kpa(LEAD_BP));
        consumer.accept("getEotBp", args -> kpa(EOT_BP));
        consumer.accept("getEotOk", args -> okValue());
        consumer.accept("getVent", args -> ventCommand());
        consumer.accept("isFaulted", args -> faulted());
        consumer.accept("isLatched", args -> this.ventLatched);
        consumer.accept("setLatched", args -> {
            if (args.count() != 1 || !(args.get(0) instanceof Boolean value)) return false;
            this.ventLatched = value;
            if (this.parentBlockEntity != null) {
                this.parentBlockEntity.networkUpdate(this.parentBlockEntity.getOrCreate());
                this.parentBlockEntity.setChanged();
                this.parentBlockEntity.blockChanged();
            }
            return true;
        });
    }
}
