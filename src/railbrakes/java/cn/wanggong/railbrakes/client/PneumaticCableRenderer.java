package cn.wanggong.railbrakes.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.CopycatBpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.CopycatBpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlocks;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.RandomSource;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/** Renders each manual BP link as a continuous seven-segment, 3-pixel-wide black hose. */
public final class PneumaticCableRenderer implements BlockEntityRenderer<PneumaticEndpointBlockEntity> {
    private static final ResourceLocation BLACK = ResourceLocation.withDefaultNamespace("textures/block/black_concrete.png");
    private static final double HALF_WIDTH = 3.0 / 32.0;
    private static final double SEGMENT_OVERLAP = 2.0 / 32.0;
    private final BlockRenderDispatcher blockRenderer;

    public PneumaticCableRenderer(final BlockEntityRendererProvider.Context context) {
        this.blockRenderer = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(final PneumaticEndpointBlockEntity endpoint, final float partialTick, final PoseStack poseStack,
                       final MultiBufferSource buffers, final int light, final int overlay) {
        // Integrated servers keep server and client block entities in one JVM.
        // Rendering must never pass a server endpoint to Sable's client helper.
        if (endpoint.getLevel() == null || !endpoint.getLevel().isClientSide()) return;
        // A deleted Sable body can leave a client BE instance alive for a few
        // frames after its plot is removed.  Do not draw its old cable while
        // waiting for the normal chunk/entity removal packet.
        if (!cn.wanggong.railbrakes.PneumaticLinkManager.isCurrentBlockEntity(endpoint)) return;
        renderConnector(endpoint, poseStack, buffers, light, overlay);
        renderCamouflage(endpoint, poseStack, buffers, light, overlay);
        if(endpoint instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity c)BpHoseRenderer.render(c,partialTick,poseStack,buffers,light);
        final SubLevel sourceSubLevel = Sable.HELPER.getContainingClient(endpoint);
        final Pose3dc sourcePose = sourceSubLevel instanceof ClientSubLevel source ? source.renderPose() : null;
        for (final Direction face : Direction.values()) {
            if(endpoint instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity c&&c.hoseJoined()&&c.isValveSide(face))continue;
            final PneumaticEndpointBlockEntity.EndpointReference reference = endpoint.getLink(face);
            var viewer = net.minecraft.client.Minecraft.getInstance().player;
            if (reference != null && reference.hidden() && (viewer == null
                    || !(viewer.getMainHandItem().is(cn.wanggong.railbrakes.registry.ModItems.HIDDEN_BRAKE_PIPE.get())
                    || viewer.getOffhandItem().is(cn.wanggong.railbrakes.registry.ModItems.HIDDEN_BRAKE_PIPE.get())))) continue;
            if (reference == null || !PneumaticEndpointBlock.isPneumaticPort(endpoint.getBlockState(), face)) continue;
            final PneumaticEndpointBlockEntity other = endpoint.resolve(reference);
            if (other == null || other.getLevel() == null || !other.getLevel().isClientSide()
                    || !isController(endpoint, other)) continue;
            final Direction otherFace = reverseFace(other, endpoint);
            if (otherFace == null) continue;

            final Vector3d start = toVector(PneumaticEndpointBlock.cablePortPosition(endpoint, face));
            final Vector3d end = toVector(PneumaticEndpointBlock.cablePortPosition(other, otherFace));
            final SubLevel otherSubLevel = Sable.HELPER.getContainingClient(other);
            if (otherSubLevel instanceof ClientSubLevel subLevel) subLevel.renderPose().transformPosition(end);
            if (sourcePose != null) sourcePose.transformPositionInverse(end);

            final Vector3d origin = JOMLConversion.atLowerCornerOf(endpoint.getBlockPos());
            start.sub(origin);
            end.sub(origin);
            final VertexConsumer buffer = buffers.getBuffer(RenderType.entityCutout(BLACK));
            if (reference.linear()) renderStraight(poseStack, buffer, start, end, light);
            else renderSag(poseStack, buffer, start, end, light);
        }
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(final PneumaticEndpointBlockEntity endpoint) {
        var box = new net.minecraft.world.phys.AABB(endpoint.getBlockPos());
        if (endpoint instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity bp)
            box = box.minmax(box.move(bp.positionOffset())).minmax(new net.minecraft.world.phys.AABB(bp.rackAnchor(),bp.rackAnchor()));
        return box.inflate(4.0);
    }

    /** Draw the connector model at its saved local translation. */
    private void renderConnector(final PneumaticEndpointBlockEntity endpoint, final PoseStack poseStack,
                                 final MultiBufferSource buffers, final int light, final int overlay) {
        final BlockState endpointState = endpoint.getBlockState();
        final BlockState connectorState;
        double plateOffsetY = 0;
        if (endpointState.getBlock() instanceof CopycatBpConnectorBlock copycat) {
            final Block connectorBlock = switch (copycat.length()) {
                case LONG -> ModBlocks.BP_CONNECTOR.get();
                case MEDIUM -> ModBlocks.MEDIUM_BP_CONNECTOR.get();
                case SHORT -> ModBlocks.SHORT_BP_CONNECTOR.get();
            };
            connectorState = connectorBlock.defaultBlockState()
                    .setValue(PneumaticEndpointBlock.FACING, PneumaticEndpointBlock.getFront(endpointState))
                    .setValue(BpConnectorBlock.OPEN, endpointState.getValue(BpConnectorBlock.OPEN));
            if (copycat.plate() == CopycatBpConnectorBlock.Plate.HALF) plateOffsetY = 4.0 / 16.0;
        } else if (endpointState.getBlock() instanceof BpConnectorBlock) {
            connectorState = endpointState;
        } else {
            return;
        }
        final Vec3 offset = endpoint instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity connector
                ? connector.positionOffset() : Vec3.ZERO;
        poseStack.pushPose();
        poseStack.translate(offset.x, offset.y + plateOffsetY, offset.z);
        renderModelIgnoringRenderShape(connectorState, poseStack, buffers, light, overlay);
        poseStack.popPose();
    }

    /** Render a model whose block is marked INVISIBLE in the world chunk renderer. */
    private void renderModelIgnoringRenderShape(final BlockState state, final PoseStack poseStack,
                                                final MultiBufferSource buffers, final int light,
                                                final int overlay) {
        final BakedModel model = blockRenderer.getBlockModel(state);
        final ModelData modelData = ModelData.EMPTY;
        final RandomSource random = RandomSource.create(42L);
        for (final RenderType renderType : model.getRenderTypes(state, random, modelData)) {
            blockRenderer.getModelRenderer().renderModel(poseStack.last(),
                    buffers.getBuffer(RenderTypeHelper.getEntityRenderType(renderType, false)), state, model,
                    1.0F, 1.0F, 1.0F, light, overlay, modelData, renderType);
        }
    }

    private void renderCamouflage(final PneumaticEndpointBlockEntity endpoint, final PoseStack poseStack,
                                  final MultiBufferSource buffers, final int light, final int overlay) {
        if (!(endpoint instanceof CopycatBpConnectorBlockEntity copycat) || !copycat.hasCamouflage()) return;
        if (!(endpoint.getBlockState().getBlock() instanceof CopycatBpConnectorBlock copycatBlock)) return;

        final Direction back = PneumaticEndpointBlock.getBack(endpoint.getBlockState());
        final boolean full = copycatBlock.plate() == CopycatBpConnectorBlock.Plate.FULL;
        final float horizontalSpan = 1.0F;
        final float verticalSpan = full ? 1.0F : 0.5F;
        final float thickness = 2.0F / 16.0F;
        // Half camouflage occupies the upper half of the backing face and remains
        // horizontal across its full width.
        final float verticalOffset = full ? 0.0F : 0.5F;
        final Vec3 connectorOffset = endpoint instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity bp
                ? bp.positionOffset() : Vec3.ZERO;

        poseStack.pushPose();
        poseStack.translate(connectorOffset.x, connectorOffset.y, connectorOffset.z);
        switch (back) {
            case NORTH -> {
                poseStack.translate(0, verticalOffset, 0);
                poseStack.scale(horizontalSpan, verticalSpan, thickness);
            }
            case SOUTH -> {
                poseStack.translate(0, verticalOffset, 1.0F - thickness);
                poseStack.scale(horizontalSpan, verticalSpan, thickness);
            }
            case WEST -> {
                poseStack.translate(0, verticalOffset, 0);
                poseStack.scale(thickness, verticalSpan, horizontalSpan);
            }
            case EAST -> {
                poseStack.translate(1.0F - thickness, verticalOffset, 0);
                poseStack.scale(thickness, verticalSpan, horizontalSpan);
            }
            default -> { }
        }
        blockRenderer.renderSingleBlock(copycat.getCamouflageMaterial(), poseStack, buffers, light, overlay);
        poseStack.popPose();
    }

    private static boolean isController(final PneumaticEndpointBlockEntity first, final PneumaticEndpointBlockEntity second) {
        final String a = first.endpointReference().subLevelId() + ":" + first.getBlockPos().asLong();
        final String b = second.endpointReference().subLevelId() + ":" + second.getBlockPos().asLong();
        return a.compareTo(b) <= 0;
    }

    private static Direction reverseFace(final PneumaticEndpointBlockEntity endpoint,
                                         final PneumaticEndpointBlockEntity other) {
        for (final Direction direction : Direction.values()) {
            final PneumaticEndpointBlockEntity.EndpointReference reference = endpoint.getLink(direction);
            if (reference != null && reference.matches(other)) return direction;
        }
        return null;
    }

    private static Vector3d toVector(final Vec3 value) {
        return new Vector3d(value.x, value.y, value.z);
    }

    private static void renderStraight(final PoseStack stack, final VertexConsumer buffer, final Vector3d a,
                                       final Vector3d b, final int light) {
        renderCross(stack, buffer, a, b, light);
    }

    private static void renderSag(final PoseStack stack, final VertexConsumer buffer, final Vector3d a,
                                   final Vector3d b, final int light) {
        final double distance = a.distance(b);
        final double sag = Math.min(distance * 0.25, 2.0);
        final Vector3d[] points = new Vector3d[8];
        for (int i = 0; i <= 7; i++) {
            final double t = i / 7.0;
            // A parabola has zero drop at both couplers and its deepest point in the middle.
            points[i] = a.lerp(b, t, new Vector3d()).add(0, -4.0 * sag * t * (1.0 - t), 0);
        }
        for (int i = 0; i < 7; i++) renderCross(stack, buffer, points[i], points[i + 1], light);
    }

    private static void renderCross(final PoseStack stack, final VertexConsumer buffer, final Vector3d a,
                                    final Vector3d b, final int light) {
        final Vector3d direction = b.sub(a, new Vector3d()).normalize();
        // Extend every segment along its tangent. Adjacent pieces overlap at a bend,
        // so the two different cross-section orientations cannot leave a white seam.
        final Vector3d extendedA = a.fma(-SEGMENT_OVERLAP, direction, new Vector3d());
        final Vector3d extendedB = b.fma(SEGMENT_OVERLAP, direction, new Vector3d());
        Vector3d up = Math.abs(direction.y) > .9 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0);
        final Vector3d right = direction.cross(up, new Vector3d()).normalize();
        up = right.cross(direction, up).normalize();
        quad(stack, buffer, extendedA, extendedB, up, light);
        quad(stack, buffer, extendedA, extendedB, right, light);
    }

    private static void quad(final PoseStack stack, final VertexConsumer buffer, final Vector3d a, final Vector3d b,
                             final Vector3d offset, final int light) {
        final Matrix4f pose = stack.last().pose();
        final Vector3d a1 = a.fma(-HALF_WIDTH, offset, new Vector3d());
        final Vector3d a2 = a.fma(HALF_WIDTH, offset, new Vector3d());
        final Vector3d b1 = b.fma(HALF_WIDTH, offset, new Vector3d());
        final Vector3d b2 = b.fma(-HALF_WIDTH, offset, new Vector3d());
        vertex(buffer, pose, a1, 0, 0, light); vertex(buffer, pose, a2, 0, 1, light);
        vertex(buffer, pose, b1, 1, 1, light); vertex(buffer, pose, b2, 1, 0, light);
        vertex(buffer, pose, b2, 1, 0, light); vertex(buffer, pose, b1, 1, 1, light);
        vertex(buffer, pose, a2, 0, 1, light); vertex(buffer, pose, a1, 0, 0, light);
    }

    private static void vertex(final VertexConsumer buffer, final Matrix4f pose, final Vector3d value,
                               final float u, final float v, final int light) {
        buffer.addVertex(pose, (float) value.x, (float) value.y, (float) value.z)
                .setColor(0xff000000).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(0, 1, 0);
    }
}
