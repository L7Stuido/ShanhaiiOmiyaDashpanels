package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.PlacementManager;
import moth.boxxed.panels.network.packet.SelectedModulePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.Map;
import java.util.Optional;

/** Renders modules on each of ELcontroller's independently oriented faces. */
public class ELControllerRenderer implements BlockEntityRenderer<ELControllerBlockEntity> {
    @Override
    public void render(ELControllerBlockEntity panel, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Direction direction = panel.getBlockState().getValue(ELControllerBlock.FACING);
        poseStack.pushPose();
        applyRootTransform(poseStack, direction);

        LocalPlayer player = Minecraft.getInstance().player;
        Module hitModule = null;
        Vec3 hitPosition = null;
        boolean hitPanel = player != null
                && Minecraft.getInstance().hitResult instanceof BlockHitResult blockHit
                && blockHit.getBlockPos().equals(panel.getBlockPos());
        double hitDistance = Double.MAX_VALUE;

        if (hitPanel) {
            for (Map.Entry<String, Module> entry : panel.getModules()) {
                Module module = entry.getValue();
                if (PlacementManager.isMovingModule(module)) {
                    continue;
                }
                Pair<Double, Vec3> result = clipModule(panel, direction, module, player, partialTick);
                if (result != null && result.getA() < hitDistance) {
                    hitDistance = result.getA();
                    hitModule = module;
                    hitPosition = result.getB();
                }
            }
        }

        if (player != null) {
            if (hitModule == null) {
                if (!panel.getSelectedModule(player).isEmpty()) {
                    PacketDistributor.sendToServer(new SelectedModulePacket(
                            "", Optional.empty(), panel.getBlockPos()));
                    panel.setSelectedModule(player, null, "");
                }
            } else if (!panel.getSelectedModule(player).equals(hitModule.getName())
                    || !hitPosition.equals(panel.getSelectedPosition(player))) {
                PacketDistributor.sendToServer(new SelectedModulePacket(
                        hitModule.getName(), Optional.of(hitPosition), panel.getBlockPos()));
                panel.setSelectedModule(player, hitPosition, hitModule.getName());
            }
        }

        boolean spectator = player != null && player.isSpectator();
        boolean guiHidden = Minecraft.getInstance().options.hideGui;
        for (Map.Entry<String, Module> entry : panel.getModules()) {
            Module module = entry.getValue();
            if (PlacementManager.isMovingModule(module)) {
                continue;
            }

            poseStack.pushPose();
            panel.getIndividualModuleTransform().accept(module, poseStack);
            poseStack.pushPose();
            float aroundX = ((int) module.getSize().x) / 32.0f;
            float aroundY = ((int) module.getSize().y) / 32.0f;
            poseStack.rotateAround(Axis.YP.rotationDegrees(180), aroundX, 0.0f, aroundY);
            poseStack.pushPose();
            if (module instanceof CouplingSocketModule || module instanceof TrainControlModule)
                ModuleTransformUtil.apply(module, poseStack);
            module.render(panel, poseStack, partialTick, bufferSource, packedLight, packedOverlay);
            poseStack.popPose();
            if (hitPanel && !spectator && !guiHidden) {
                poseStack.rotateAround(Axis.YP.rotationDegrees(180), aroundX, 0.0f, aroundY);
                ModuleHitResult localHit = null;
                if (hitModule == module && hitPosition != null) {
                    localHit = new ModuleHitResult(hitPosition.subtract(
                            module.getPos().x / 16.0f, 0.0f, module.getPos().y / 16.0f));
                }
                module.renderOutline(localHit, poseStack, bufferSource, partialTick,
                        hitModule == module ? 0xFFFFFF : 0x000000);
            }
            poseStack.popPose();
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    /** Returns the nearest custom module hit for DashPanels' panel picker. */
    public static Double clipPanelDistance(ELControllerBlockEntity panel, Vec3 eyePosition,
                                           Vec3 view, LocalPlayer player, float partialTick) {
        if (player == null) {
            return null;
        }
        Direction direction = panel.getBlockState().getValue(ELControllerBlock.FACING);
        Vector3d eye = JOMLConversion.toJOML(eyePosition);
        Vector3d viewVector = JOMLConversion.toJOML(view);
        transformToPanelSpace(panel, partialTick, eye, viewVector);

        Double nearest = null;
        for (Module module : panel.getModules().values()) {
            if (PlacementManager.isMovingModule(module)) {
                continue;
            }
            Pair<Double, Vec3> result = clipModule(panel, direction, module, player, partialTick,
                    eye, viewVector);
            if (result != null && (nearest == null || result.getA() < nearest)) {
                nearest = result.getA();
            }
        }
        return nearest;
    }

    private static Pair<Double, Vec3> clipModule(ELControllerBlockEntity panel, Direction direction,
                                                   Module module, LocalPlayer player, float partialTick) {
        Vector3d eye = JOMLConversion.toJOML(
                SableCompanion.INSTANCE.getEyePositionInterpolated(player, partialTick));
        Vector3d view = JOMLConversion.toJOML(player.getViewVector(partialTick));
        transformToPanelSpace(panel, partialTick, eye, view);
        return clipModule(panel, direction, module, player, partialTick, eye, view);
    }

    private static Pair<Double, Vec3> clipModule(ELControllerBlockEntity panel, Direction direction,
                                                   Module module, LocalPlayer player, float partialTick,
                                                   Vector3d eye, Vector3d view) {
        if (module instanceof CouplingSocketModule socket) {
            return com.shanhaii.dashpanels.reverser.content.client.CouplingSocketHit.clip(socket,
                    SableCompanion.INSTANCE.getEyePositionInterpolated(player, partialTick), player.getViewVector(partialTick), partialTick);
        }
        ELControllerSurface surface = ELControllerSurface.forModule(module);
        if (surface == null) {
            return null;
        }

        PoseStack stack = new PoseStack();
        stack.translate(panel.getBlockPos().getX() - eye.x,
                panel.getBlockPos().getY() - eye.y,
                panel.getBlockPos().getZ() - eye.z);
        applyRootTransform(stack, direction);
        panel.getIndividualModuleTransform().accept(module, stack);

        Matrix4f inverse = new Matrix4f(stack.last().pose()).invert();
        Vector3f localEye = inverse.transformPosition(new Vector3f());
        Vector3f localView = inverse.transformDirection(new Vector3f(
                (float) view.x, (float) view.y, (float) view.z));
        localView.mul((float) player.blockInteractionRange()).add(localEye);

        VoxelShape shape = module.getVoxelShape();
        BlockHitResult result = shape.clip(
                new Vec3(localEye.x, localEye.y, localEye.z),
                new Vec3(localView.x, localView.y, localView.z),
                net.minecraft.core.BlockPos.ZERO);
        if (result == null || result.getType() == HitResult.Type.MISS) {
            return null;
        }

        Vec3 local = result.getLocation();
        Vec3 virtualPosition = new Vec3(
                module.getPos().x / 16.0f + local.x,
                local.y,
                module.getPos().y / 16.0f + local.z
        );
        return new Pair<>(Double.valueOf(localEye.distanceSquared(
                (float) local.x, (float) local.y, (float) local.z)), virtualPosition);
    }

    private static void transformToPanelSpace(ELControllerBlockEntity panel, float partialTick,
                                              Vector3d eye, Vector3d view) {
        ClientSubLevelAccess subLevel = SableCompanion.INSTANCE.getContainingClient(panel);
        if (subLevel != null) {
            Pose3dc pose = subLevel.renderPose(partialTick);
            pose.transformPositionInverse(eye);
            pose.transformNormalInverse(view);
        }
    }

    private static void applyRootTransform(PoseStack stack, Direction direction) {
        stack.rotateAround(Axis.YP.rotationDegrees(ELControllerBlock.horizontalModelRotation(direction)),
                0.5f, 0.0f, 0.5f);
    }
}
