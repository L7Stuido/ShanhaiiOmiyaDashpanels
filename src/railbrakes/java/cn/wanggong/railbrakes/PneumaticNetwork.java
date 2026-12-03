package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.api.PneumaticConnectable;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.block.BrakePipeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A bounded graph search prevents a long pipe network from stalling a server tick. */
public final class PneumaticNetwork {
    private PneumaticNetwork() { }

    public static boolean canConnect(BlockGetter level, BlockPos pos, Direction direction) {
        BlockState state = level.getBlockState(pos.relative(direction));
        if (state.getBlock() instanceof BrakePipeBlock) return true;
        if (state.getBlock() instanceof PneumaticEndpointBlock) {
            final Direction connectedFace = direction.getOpposite();
            return PneumaticEndpointBlock.isPneumaticPort(state, connectedFace);
        }
        BlockEntity entity = level.getBlockEntity(pos.relative(direction));
        if (entity instanceof PneumaticConnectable connectable) {
            return connectable.railbrakes$acceptsPneumaticConnection(direction.getOpposite());
        }
        if (state.getBlock() instanceof PneumaticConnectable connectableBlock) {
            return connectableBlock.railbrakes$acceptsPneumaticConnection(direction.getOpposite());
        }
        return false;
    }

}
