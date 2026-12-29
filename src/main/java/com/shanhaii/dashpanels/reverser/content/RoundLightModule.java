package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import net.minecraft.world.item.DyeColor;
import com.shanhaii.omiyadashpanels.telemetry.NormalizedInstrument;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.io.IOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import moth.boxxed.panels.util.PolyVoxel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** A scalable round signal lamp that is invisible while its input is zero. */
public final class RoundLightModule extends TransformableModule implements IOutput, IModuleLuaObject, NormalizedInstrument {
    private static final double MIN_DIAMETER = 0.25D;
    private static final double MAX_DIAMETER = 4.0D;
    private final LampColorValue lightColor;
    /** Relative to the diameter of the replacement round-lamp texture at its default size. */
    private final LampNumberValue diameter = new LampNumberValue("diameter", 1, MIN_DIAMETER, MAX_DIAMETER);
    private final ModuleConfigValue.BooleanValue rectangle = new ModuleConfigValue.BooleanValue("lamp_rectangle", false);
    private final LampNumberValue length = new LampNumberValue("lamp_length", .125, .001, 4);
    private final LampNumberValue width = new LampNumberValue("lamp_width", .063, .001, 4);
    private final ModuleConfigValue.BooleanValue flashing = new ModuleConfigValue.BooleanValue("lamp_flashing", false);
    private final LampNumberValue frequency = new LampNumberValue("lamp_frequency", 1, .05, 10);

    private double signal;

    private RoundLightModule(ModuleType<?> type, boolean white, int x, int y) {
        super(type, x, y);
        this.lightColor = new LampColorValue(white ? DyeColor.WHITE : DyeColor.RED);
    }

    public static RoundLightModule red(int x, int y) {
        return new RoundLightModule(
                ReverserModules.ROUND_RED_LIGHT.get(),
                false,
                x,
                y
        );
    }

    public static RoundLightModule white(int x, int y) {
        return new RoundLightModule(
                ReverserModules.ROUND_WHITE_LIGHT.get(),
                true,
                x,
                y
        );
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        // Keep the lamp-specific setting next to the module name in DashPanels' left sidebar.
        builder.add(lightColor);
        builder.add(rectangle);
        builder.add(diameter);
        builder.add(length);
        builder.add(width);
        builder.add(flashing);
        builder.add(frequency);
        super.createConfig(builder);
    }

    public ModuleConfigValue.DoubleValue diameterConfig() {
        return diameter;
    }

    public double diameter() {
        return diameter.get();
    }

    public DyeColor lightColor() { return lightColor.get(); }

    public boolean powered() { return signal > 0; }
    public boolean rectangular() { return rectangle.get(); }
    public double lengthMeters() { return length.get(); }
    public double widthMeters() { return width.get(); }
    public double flashHz() { return flashing.get() ? frequency.get() : 0; }
    public boolean isSizeSetting(ModuleConfigValue<?, ?> setting) {
        return setting == rectangle || setting == diameter || setting == length || setting == width;
    }
    public static boolean flashOn(double ticks, double hz) {
        return hz == 0 || (ticks * hz / 20D) % 1 < .5;
    }

    @Override
    public void setAnalog(int signal) {
        this.signal = Mth.clamp(signal, 0, 15);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!"".equals(channel) || !Double.isFinite(normalized)) return;
        this.signal = NormalizedInstrument.clamp(normalized, 0, 1) * 15D;
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("signal", this.signal);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        this.signal = tag.contains("signal", net.minecraft.nbt.Tag.TAG_DOUBLE)
                ? NormalizedInstrument.clamp(tag.getDouble("signal"), 0, 15)
                : Mth.clamp(tag.getInt("signal"), 0, 15);
        return super.loadData(tag, registries);
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        var draft = (RoundLightModule) ModuleTransformGizmo.previewTransform(this);
        boolean preview = net.minecraft.client.Minecraft.getInstance().screen instanceof ModuleTransformGizmo.Editor editor
                && editor.sorr$previewLampSize(draft);
        var level = net.minecraft.client.Minecraft.getInstance().level;
        double ticks = (level == null ? 0D : (double)level.getGameTime()) + partialTick;
        float glow = draft.flashHz() > 0 ? (signal > 0 && flashOn(ticks, draft.flashHz()) ? 1 : 0)
                : com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.sample(this,0,signal>0);
        if (preview) glow = 1;
        // These overlay lamps were invisible at zero input; retain that behavior after the afterglow fades.
        poseStack.pushPose();
        // The replacement texture is authored around this pixel-space centre. Scale only
        // across the panel surface so changing diameter never changes the lamp's thickness.
        poseStack.translate(1.25F / 16.0F, 0.25F / 16.0F, 0.75F / 16.0F);
        float size = (float)draft.diameter();
        poseStack.scale(draft.rectangular() ? (float)draft.lengthMeters() * 16 : size, 1,
                draft.rectangular() ? (float)draft.widthMeters() * 16 : size);
        poseStack.translate(-1.25F / 16.0F, -0.25F / 16.0F, -0.75F / 16.0F);
        DyeColor color = draft.lightColor();
        com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps.draw(
                ReverserPreloadedModels.lampMaterial(draft.rectangular() ? ReverserPreloadedModels.RECT_LIGHT : ReverserPreloadedModels.ROUND_WHITE_LIGHTS, color),
                poseStack,bufferSource,LightTexture.FULL_BRIGHT,glow,1,true);
        poseStack.popPose();
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
    }

    @Override
    public VoxelShape getVoxelShape() {
        if (rectangular()) return Block.box(1.25 - lengthMeters()*8, 0, .75 - widthMeters()*8,
                1.25 + lengthMeters()*8, .3, .75 + widthMeters()*8);
        double size = diameter.get();
        return Block.box((1.0D - size) * 0.5D, 0, (1.0D - size) * 0.5D,
                (1.0D + size) * 0.5D, 0.25D, (1.0D + size) * 0.5D);
    }

    @Override
    public PolyVoxel getShape() {
        // A rectangular lens is a render/selection size, not a request to resize
        // the DashPanels layout cell. Keeping its layout footprint stable lets
        // the server accept dimensions that visually overlap adjacent modules.
        if (rectangular()) return new PolyVoxel(0, 0, 1, 1);
        int size = Math.max(1, (int) Math.ceil(diameter.get()));
        int offset = (1 - size) / 2;
        return new PolyVoxel(offset, offset, offset + size, offset + size);
    }

    @Override
    public void getMethods(BiConsumer<String, ReturnMethod<?>> consumer) {
        consumer.accept("getSignal", args -> this.signal);
        consumer.accept("getValue", args -> this.signal);
        consumer.accept("isActive", args -> this.signal > 0);
    }
}
