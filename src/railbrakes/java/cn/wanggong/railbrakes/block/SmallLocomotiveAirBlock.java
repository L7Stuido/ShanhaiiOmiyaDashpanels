package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.SmallLocomotiveAirBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModItems;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** A no-BP compact locomotive host driven only by an L_AIR_SV input module. */
public final class SmallLocomotiveAirBlock extends AirBrakeBlock {
    private static final MapCodec<SmallLocomotiveAirBlock> CODEC = simpleCodec(SmallLocomotiveAirBlock::new);

    public SmallLocomotiveAirBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends AirBrakeBlock> codec() { return CODEC; }

    @Override
    protected BlockEntityType<? extends AirBrakeBlockEntity> getAirType() {
        return ModBlockEntities.SMALL_L_AIR.get();
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new SmallLocomotiveAirBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        // Unlike L_AIR_MV, the compact unit has no pneumatic interfaces.
        if (ModItems.isHose(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }
}
