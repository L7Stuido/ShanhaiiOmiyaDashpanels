package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.content.electronic.DisplayTextureManager;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.signs.SignLayout;
import com.shanhaii.omiyadashpanels.signs.SignRenderer;
import com.shanhaii.omiyadashpanels.signs.SignStrip;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.io.IOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.util.PolyVoxel;
import moth.boxxed.panels.util.FlatAABB;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2i;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A configurable external-image display for ShanhaiiOmiyaDashpanels. */
public class ElectronicDisplayModule extends TransformableModule implements IOutput {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_IMAGES = 16;
    private static final int SIGNAL_SETTLE_TICKS = 20;
    /** The strip moves one frame in roughly 0.4 seconds at 20 TPS. */
    private static final int TRANSITION_TICKS_PER_FRAME = 8;
    /**
     * Panel updates rebuild module instances on the client. Keep the visual animation state
     * outside the module so an unrelated block update cannot rewind a display mid-transition.
     */
    private static final Map<String, ClientAnimationState> CLIENT_ANIMATIONS = new ConcurrentHashMap<>();

    private record ClientAnimationState(String urlsSignature, int targetFrame, float renderPosition,
                                        float animationStartPosition, int animationTargetFrame,
                                        int animationDuration, int transitionTicks) {
    }
    public enum SlideDirection implements StringRepresentable {
        HORIZONTAL("horizontal"),
        VERTICAL("vertical");

        private final String name;

        SlideDirection(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public enum PlaybackOrder implements StringRepresentable {
        NORMAL("normal"),
        REVERSED("reversed");

        private final String name;

        PlaybackOrder(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    private final ModuleConfigValue.DoubleValue width = new ModuleConfigValue.DoubleValue("width", 4.0D, 1.0D, 16.0D);
    private final ModuleConfigValue.DoubleValue height = new ModuleConfigValue.DoubleValue("height", 4.0D, 1.0D, 12.0D);
    private final ModuleConfigValue.StringValue imageUrls = new ModuleConfigValue.StringValue("image_urls", "");
    private final ModuleConfigValue.EnumValue<SlideDirection> slideDirection = new ModuleConfigValue.EnumValue<>(
            "slide_direction", SlideDirection.HORIZONTAL, SlideDirection::values);
    private final ModuleConfigValue.EnumValue<PlaybackOrder> playbackOrder = new ModuleConfigValue.EnumValue<>(
            "playback_order", PlaybackOrder.NORMAL, PlaybackOrder::values);
    private final ModuleConfigValue.BooleanValue risingEdgeScroll = new ModuleConfigValue.BooleanValue(
            "rising_edge_scroll", false);
    private final ModuleConfigValue.BooleanValue emissiveRender = new ModuleConfigValue.BooleanValue(
            "emissive_render", false);

    /** Server-side frame, confirmed destination, and the pending redstone request. */
    private int frame;
    private int targetFrame;
    private int previousSignal;
    private int requestedSignal;
    private int stableSignalTicks;
    private String signJson = "";
    private SignLayout sign;

    public SignLayout signLayout() { return sign; }
    public boolean signPowered() { return previousSignal > 0; }

    /** Client-only animation state. */
    private float renderPosition;
    private float animationStartPosition;
    private int animationTargetFrame;
    private int animationDuration;
    private int transitionTicks = -1;
    private boolean clientAnimationInitialized;
    private String clientUrlsSignature;
    private String renderDiagnosticSignature;

    public ElectronicDisplayModule(int x, int y, int width, int height) {
        super(typeFor(width, height), x, y);
        this.width.set((double) width);
        this.height.set((double) height);
        this.width.withValidator(value -> canResize(value, this.height.get()));
        this.height.withValidator(value -> canResize(this.width.get(), value));
    }

    private static moth.boxxed.panels.api.module.ModuleType<?> typeFor(int width, int height) {
        if (width == 3 && height == 10) {
            return ReverserModules.ELECTRONIC_DISPLAY_3X10.get();
        }
        if (width == 4 && height == 3) {
            return ReverserModules.ELECTRONIC_DISPLAY_4X3.get();
        }
        return ReverserModules.ELECTRONIC_DISPLAY_5X4.get();
    }

    private List<String> urls() {
        List<String> values = Arrays.stream(imageUrls.get().split("(?:\\R|,)"))
                .map(String::trim)
                .filter(s -> s.startsWith("http://") || s.startsWith("https://"))
                .limit(MAX_IMAGES)
                .toList();
        if (playbackOrder.get() == PlaybackOrder.REVERSED) {
            return java.util.stream.IntStream.iterate(values.size() - 1, i -> i >= 0, i -> i - 1)
                    .mapToObj(values::get)
                    .toList();
        }
        return values;
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        super.createConfig(builder);
        width.setRevertable(false);
        height.setRevertable(false);
        builder.add(width);
        builder.add(height);
        builder.add(imageUrls);
        builder.add(slideDirection);
        builder.add(playbackOrder);
        builder.add(risingEdgeScroll);
        builder.add(emissiveRender);
    }

    @Override
    public boolean saveData(CompoundTag tag, HolderLookup.Provider registries) {
        if (!signJson.isEmpty()) tag.putString("omiya_sign", signJson);
        tag.putInt("frame", frame);
        tag.putInt("target_frame", targetFrame);
        tag.putInt("previous_signal", previousSignal);
        tag.putInt("requested_signal", requestedSignal);
        tag.putInt("stable_signal_ticks", stableSignalTicks);
        return super.saveData(tag, registries);
    }

    @Override
    public boolean loadData(CompoundTag tag, HolderLookup.Provider registries) {
        String layout = tag.getString("omiya_sign");
        if (!layout.equals(signJson)) {
            signJson = layout;
            sign = SignLayout.parse(layout);
        }
        int oldTargetFrame = targetFrame;
        boolean wasClientInitialized = clientAnimationInitialized;
        String oldUrlsSignature = clientUrlsSignature;
        frame = Math.max(0, tag.getInt("frame"));
        targetFrame = Math.max(0, tag.contains("target_frame") ? tag.getInt("target_frame") : frame);
        previousSignal = Math.clamp(tag.getInt("previous_signal"), 0, 15);
        requestedSignal = Math.clamp(tag.contains("requested_signal")
                ? tag.getInt("requested_signal") : previousSignal, 0, 15);
        stableSignalTicks = Math.clamp(tag.getInt("stable_signal_ticks"), 0, SIGNAL_SETTLE_TICKS);
        boolean loaded = super.loadData(tag, registries);
        if (sign != null) return loaded;
        List<String> currentUrls = urls();
        if (!currentUrls.isEmpty()) {
            frame %= currentUrls.size();
            targetFrame = Math.clamp(targetFrame, 0, currentUrls.size() - 1);
        } else {
            frame = targetFrame = 0;
        }
        if (parentBlockEntity != null && parentBlockEntity.getLevel() != null
                && parentBlockEntity.getLevel().isClientSide) {
            if (currentUrls.isEmpty()) {
                renderPosition = 0.0F;
                animationStartPosition = 0.0F;
                animationTargetFrame = 0;
                animationDuration = 0;
                transitionTicks = -1;
                clientAnimationInitialized = true;
                clientUrlsSignature = currentUrls.toString();
                forgetClientAnimation();
                return loaded;
            }

            // A packet can rebuild this module while a transition is being rendered. Capture the
            // position at the packet boundary before replacing the server-side target, otherwise
            // a retarget starts from the original frame and visibly repeats part of the motion.
            if (wasClientInitialized) {
                syncAnimatedPosition();
            }
            String newUrlsSignature = currentUrls.toString();
            String animationKey = clientAnimationKey();
            ClientAnimationState savedAnimation = animationKey == null
                    ? null : CLIENT_ANIMATIONS.get(animationKey);
            boolean urlsChanged = !newUrlsSignature.equals(oldUrlsSignature);
            boolean targetChanged = wasClientInitialized && targetFrame != oldTargetFrame;
            if (!wasClientInitialized && savedAnimation != null
                    && newUrlsSignature.equals(savedAnimation.urlsSignature())) {
                // The panel BE recreated this module. Restore the exact fractional strip window
                // and elapsed tick when possible; otherwise retarget from the last visible point.
                renderPosition = Math.clamp(savedAnimation.renderPosition(), 0.0F,
                        currentUrls.size() - 1.0F);
                if (savedAnimation.transitionTicks() >= 0
                        && savedAnimation.animationTargetFrame() == targetFrame) {
                    animationStartPosition = Math.clamp(savedAnimation.animationStartPosition(), 0.0F,
                            currentUrls.size() - 1.0F);
                    animationTargetFrame = Math.clamp(savedAnimation.animationTargetFrame(), 0,
                            currentUrls.size() - 1);
                    animationDuration = Math.max(1, savedAnimation.animationDuration());
                    transitionTicks = Math.clamp(savedAnimation.transitionTicks(), 0, animationDuration);
                } else if (savedAnimation.targetFrame() != targetFrame) {
                    startAnimation(targetFrame, currentUrls.size());
                } else {
                    transitionTicks = -1;
                    renderPosition = targetFrame;
                }
            } else if (!wasClientInitialized) {
                // A block update creates a fresh client module. The server deliberately sends
                // the previous destination in `frame` and the new destination in `target_frame`,
                // so the client must start the strip animation here instead of snapping to the
                // old frame and waiting for the tick loop to rediscover the target.
                renderPosition = Math.clamp(frame, 0.0F,
                        currentUrls.isEmpty() ? 0.0F : currentUrls.size() - 1.0F);
                transitionTicks = -1;
                if (!currentUrls.isEmpty() && frame != targetFrame) {
                    startAnimation(targetFrame, currentUrls.size());
                }
            } else if (urlsChanged) {
                renderPosition = currentUrls.isEmpty()
                        ? 0.0F
                        : Math.clamp(targetFrame, 0.0F, currentUrls.size() - 1.0F);
                transitionTicks = -1;
            } else if (targetChanged && !currentUrls.isEmpty()) {
                // Start from the current position and scroll the whole strip to the new frame.
                renderPosition = Math.clamp(renderPosition, 0.0F, currentUrls.size() - 1.0F);
                startAnimation(targetFrame, currentUrls.size());
            }
            clientAnimationInitialized = true;
            clientUrlsSignature = newUrlsSignature;
            rememberClientAnimation(newUrlsSignature);
        }
        return loaded;
    }

    @Override
    public void setAnalog(int signal) {
        signal = Math.clamp(signal, 0, 15);
        if (sign != null) {
            previousSignal = signal;
            return;
        }
        if (signal != requestedSignal) {
            requestedSignal = signal;
            stableSignalTicks = 0;
        }
        if (risingEdgeScroll.get() && previousSignal == 0 && signal > 0) {
            List<String> values = urls();
            if (!values.isEmpty()) {
                applyTarget((targetFrame + 1) % values.size());
            }
        }
        previousSignal = signal;
    }

    @Override
    public void tick(Level level, BlockPos blockPos, BlockState blockState) {
        if (sign != null) return;
        if (!level.isClientSide) {
            if (!risingEdgeScroll.get()) {
                stableSignalTicks = Math.min(SIGNAL_SETTLE_TICKS, stableSignalTicks + 1);
                if (stableSignalTicks >= SIGNAL_SETTLE_TICKS) {
                    List<String> values = urls();
                    if (!values.isEmpty()) {
                        applyTarget(Math.clamp(requestedSignal, 0, values.size() - 1));
                    } else {
                        frame = targetFrame = 0;
                    }
                }
            }
            return;
        }
        List<String> values = urls();
        if (values.isEmpty()) {
            renderPosition = 0.0F;
            transitionTicks = -1;
            forgetClientAnimation();
            return;
        }
        targetFrame = Math.clamp(targetFrame, 0, values.size() - 1);
        renderPosition = Math.clamp(renderPosition, 0.0F, values.size() - 1.0F);
        if (transitionTicks >= 0) {
            transitionTicks++;
            if (transitionTicks < animationDuration) {
                syncAnimatedPosition();
                rememberClientAnimation(values.toString());
                return;
            }
            transitionTicks = -1;
            renderPosition = animationTargetFrame;
        }
        if (Math.abs(renderPosition - targetFrame) > 0.0001F) {
            startAnimation(targetFrame, values.size());
        }
        rememberClientAnimation(values.toString());
    }

    private String clientAnimationKey() {
        if (parentBlockEntity == null || parentBlockEntity.getLevel() == null || getName().isEmpty()) {
            return null;
        }
        return parentBlockEntity.getLevel().dimension().location() + "|"
                + parentBlockEntity.getBlockPos().asLong() + "|" + getName();
    }

    private void rememberClientAnimation(String urlsSignature) {
        String key = clientAnimationKey();
        if (key == null || urlsSignature == null) {
            return;
        }
        CLIENT_ANIMATIONS.put(key, new ClientAnimationState(urlsSignature, targetFrame, renderPosition,
                animationStartPosition, animationTargetFrame, animationDuration, transitionTicks));
    }

    private void forgetClientAnimation() {
        String key = clientAnimationKey();
        if (key != null) {
            CLIENT_ANIMATIONS.remove(key);
        }
    }

    private void startAnimation(int destination, int frameCount) {
        syncAnimatedPosition();
        animationStartPosition = Math.clamp(renderPosition, 0.0F, frameCount - 1.0F);
        animationTargetFrame = Math.clamp(destination, 0, frameCount - 1);
        float distance = Math.abs(animationTargetFrame - animationStartPosition);
        if (distance < 0.0001F) {
            renderPosition = animationTargetFrame;
            transitionTicks = -1;
            return;
        }
        animationDuration = Math.max(1,
                Math.round(distance * TRANSITION_TICKS_PER_FRAME));
        transitionTicks = 0;
    }

    /**
     * Materializes the current eased position into renderPosition at the tick boundary. The
     * renderer still applies partialTick interpolation, while network reloads and retargets use
     * this materialized value instead of the stale animation start position.
     */
    private void syncAnimatedPosition() {
        if (transitionTicks < 0 || animationDuration <= 0) {
            return;
        }
        float progress = Math.clamp(transitionTicks / (float) animationDuration, 0.0F, 1.0F);
        renderPosition = animationStartPosition
                + (animationTargetFrame - animationStartPosition) * bezierEase(progress);
    }

    private void applyTarget(int requestedFrame) {
        if (requestedFrame == targetFrame) {
            return;
        }
        frame = targetFrame;
        targetFrame = requestedFrame;
        if (parentBlockEntity != null) {
            parentBlockEntity.networkUpdate(parentBlockEntity.getOrCreate());
            parentBlockEntity.setChanged();
        }
    }

    @Override
    public void render(AbstractPanelBlockEntity panelBlockEntity, PoseStack poseStack, float partialTick,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (sign != null) {
            beginDisplay(poseStack, width.get().floatValue()/16f, height.get().floatValue()/16f);
            try {
                SignRenderer.draw(this, poseStack, partialTick, bufferSource, packedLight, packedOverlay);
            } finally {
                poseStack.popPose();
            }
            return;
        }
        List<String> values = urls();
        String diagnosticSignature = values.toString() + "|" + formatSize(width.get()) + "x" + formatSize(height.get())
                + "|" + slideDirection.get() + "|" + emissiveRender.get();
        boolean diagnosticChanged = !diagnosticSignature.equals(renderDiagnosticSignature);
        if (diagnosticChanged) {
            LOGGER.info("Electronic display render: module={}, urls={}, size={}x{}, position={}, direction={}, emissive={}, levelClient={}",
                    getName(), values.size(), formatSize(width.get()), formatSize(height.get()), renderPosition,
                    slideDirection.get(), emissiveRender.get(),
                    panelBlockEntity.getLevel() != null && panelBlockEntity.getLevel().isClientSide);
            renderDiagnosticSignature = diagnosticSignature;
        }
        if (values.isEmpty()) {
            if (diagnosticChanged) {
                LOGGER.warn("Electronic display has no client URLs: module={}, rawImageUrls={}",
                        getName(), imageUrls.get());
            }
            return;
        }
        float displayWidth = width.get().floatValue() / 16f;
        float displayHeight = height.get().floatValue() / 16f;
        int frameWidthPixels = Math.max(1, (int) Math.round(width.get() * 16.0D));
        int frameHeightPixels = Math.max(1, (int) Math.round(height.get() * 16.0D));
        beginDisplay(poseStack,displayWidth,displayHeight);
        float position = renderPosition;
        if (transitionTicks >= 0) {
            float rawProgress = Math.clamp(
                    (transitionTicks + partialTick) / (float) animationDuration, 0f, 1f);
            position = animationStartPosition
                    + (animationTargetFrame - animationStartPosition) * bezierEase(rawProgress);
        }
        DisplayTextureManager.renderStrip(poseStack, bufferSource, values,
                frameWidthPixels, frameHeightPixels, position,
                slideDirection.get() == SlideDirection.VERTICAL, displayWidth, displayHeight,
                emissiveRender.get(), packedLight, packedOverlay);
        poseStack.popPose();
    }

    private void beginDisplay(PoseStack poseStack, float displayWidth, float displayHeight) {
        var preview = (ModuleTransformAccess) com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo.previewTransform(this);
        Vec3 displayOffset = preview.offsetConfig().get();
        Vec3 displayRotation = preview.rotationConfig().get();
        poseStack.pushPose();
        poseStack.translate((float) displayOffset.x(), (float) displayOffset.y(), (float) displayOffset.z());
        float centerX = displayWidth / 2.0F;
        float centerZ = displayHeight / 2.0F;
        poseStack.rotateAround(Axis.YP.rotationDegrees(180.0F), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.XP.rotationDegrees((float) displayRotation.x()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.YP.rotationDegrees((float) displayRotation.y()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.ZP.rotationDegrees((float) displayRotation.z()), centerX, 0.0F, centerZ);
    }

    public String signImage(int slot) {
        List<String> values = urls();
        return slot > 0 && slot <= values.size() ? values.get(slot-1) : "";
    }

    /** Cubic Bezier-style smoothstep: slow at both ends and fastest in the middle. */
    private static float bezierEase(float progress) {
        return SignStrip.ease(progress);
    }

    @Override
    public VoxelShape getVoxelShape() {
        return Block.box(0, 0, 0, width.get(), 0.35, height.get());
    }

    @Override
    public PolyVoxel getShape() {
        return new PolyVoxel(new FlatAABB(0, 0, width.get(), height.get()));
    }

    public String hudImageUrl(){var list=urls();if(list.isEmpty())return "";String url=list.get(Math.clamp(targetFrame,0,list.size()-1));return url.length()<=2048?url:"";}

    public int currentImageNumber() { return urls().isEmpty() ? 0 : targetFrame + 1; }

    public ModuleConfigValue.DoubleValue widthConfig() {
        return width;
    }

    public ModuleConfigValue.DoubleValue heightConfig() {
        return height;
    }

    public ModuleConfigValue.StringValue imageUrlsConfig() {
        return imageUrls;
    }

    public ModuleConfigValue.EnumValue<SlideDirection> slideDirectionConfig() {
        return slideDirection;
    }

    public ModuleConfigValue.EnumValue<PlaybackOrder> playbackOrderConfig() {
        return playbackOrder;
    }

    public ModuleConfigValue.BooleanValue risingEdgeScrollConfig() {
        return risingEdgeScroll;
    }

    public ModuleConfigValue.BooleanValue emissiveRenderConfig() {
        return emissiveRender;
    }

    public ModuleConfigValue.Vec3Value offsetConfig() {
        return offset;
    }

    public ModuleConfigValue.Vec3Value rotationConfig() {
        return rotation;
    }

    private boolean canResize(double candidateWidth, double candidateHeight) {
        if (candidateWidth < 1 || candidateWidth > 16 || candidateHeight < 1 || candidateHeight > 12) {
            return false;
        }
        if (parentBlockEntity == null) {
            return true;
        }
        Vector2i content = parentBlockEntity.getContentArea();
        if (candidateWidth > content.x || candidateHeight > content.y) {
            return false;
        }
        return !parentBlockEntity.polyVoxelCollidesModules(
                new PolyVoxel(new FlatAABB(
                        getPos().x,
                        getPos().y,
                        getPos().x + candidateWidth,
                        getPos().y + candidateHeight)), getName());
    }

    private static String formatSize(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
