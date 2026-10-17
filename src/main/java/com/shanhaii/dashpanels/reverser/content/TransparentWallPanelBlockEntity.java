package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.PanelType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2i;

import java.util.function.BiConsumer;

import com.shanhaii.dashpanels.reverser.index.ReverserBlockEntities;

public class TransparentWallPanelBlockEntity extends AbstractPanelBlockEntity {
    private static final double CONTENT_X = 4.5;
    private static final double CONTENT_Y = 6.5;

    public TransparentWallPanelBlockEntity(BlockPos pos, BlockState blockState) {
        super(PanelType.WALL, ReverserBlockEntities.TRANSPARENT_WALL_PANEL.get(), pos, blockState);
    }

    @Override
    public void transformPanelClipping(PoseStack stack) {
        Direction direction = this.getBlockState().getValue(AbstractPanelBlock.FACING);
        stack.rotateAround(Axis.YP.rotationDegrees(direction.toYRot()
                + (direction.getAxis() == Direction.Axis.Z ? 0 : 180)), 0.5f, 0, 0.5f);
        stack.pushPose();
        stack.rotateAround(Axis.XP.rotationDegrees(90), 0.5f, 0.5f, 0.5f);
        stack.translate(0, 0.125f, 0);
        stack.translate((float) (CONTENT_X / 16.0), 0, (float) (CONTENT_Y / 16.0));
    }

    @Override
    public boolean canPlaceModuleOnSurface(Vec3 position, Direction face) {
        Direction facing = this.getBlockState().getValue(AbstractPanelBlock.FACING);
        if (face != facing) {
            return false;
        }

        double x = Mth.map(position.x, -0.5, 0.5, 0, 16);
        double y = Mth.map(position.y, 0, 1, 16, 0);
        return x >= CONTENT_X && x <= CONTENT_X + 7.0
                && y >= CONTENT_Y && y <= CONTENT_Y + 3.0;
    }

    @Override
    public Vector2i getPosForModule(Vec3 localSpace) {
        double x = Mth.map(localSpace.x, -0.5, 0.5, 0, 16) - CONTENT_X;
        double y = Mth.map(localSpace.y, 0, 1, 16, 0) - CONTENT_Y;
        return new Vector2i((int) Math.round(x), (int) Math.round(y));
    }

    @Override
    public BiConsumer<Module, PoseStack> getIndividualModuleTransform() {
        return (module, stack) -> stack.translate(
                (CONTENT_X + module.getPos().x) / 16.0f,
                0,
                (CONTENT_Y + module.getPos().y) / 16.0f
        );
    }

    @Override
    public void renderTransform(PoseStack poseStack) {
        poseStack.rotateAround(Axis.XP.rotationDegrees(90), 0.5f, 0.5f, 0.5f);
        poseStack.translate(0, 0.125f, 0);
    }

    @Override
    public Vector2i getContentArea() {
        return new Vector2i(7, 3);
    }
}
