package com.shanhaii.dashpanels.reverser.content;

import com.simibubi.create.content.kinetics.transmission.SplitShaftBlockEntity;
import com.shanhaii.dashpanels.reverser.index.ReverserBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Kinetic split shaft with forward, neutral, and reverse output modes. */
public class ReverserClutchBlockEntity extends SplitShaftBlockEntity {
    public ReverserClutchBlockEntity(BlockPos pos, BlockState state) {
        super(ReverserBlockEntities.REVERSER_CLUTCH.get(), pos, state);
    }

    @Override
    public float getRotationSpeedModifier(Direction face) {
        if (!hasSource() || face == getSourceFacing()) {
            return 1.0F;
        }
        if (getBlockState().getValue(BlockStateProperties.POWERED)) {
            return 0.0F;
        }
        return getBlockState().getValue(ReverserClutchBlock.REVERSED) ? -1.0F : 1.0F;
    }
}
