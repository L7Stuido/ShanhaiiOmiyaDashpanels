package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.index.PanelShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Static OBJ cockpit shell with thin hit volumes over each instrument face. */
public class ELControllerBlock extends AbstractPanelBlock {
    private static final double MODEL_Y_OFFSET = 2.0;
    private static final double BLUE_STATUS_HIT_THICKNESS = 0.8;

    // Generated from the six DP__ reference faces in the Blockbench source.
    // The two inclined faces are split into narrow strips, so their selectable
    // area tracks the visible panel instead of exposing a large empty AABB.
    private static final Map<Direction, VoxelShape> SURFACE_SHAPES =
            PanelShapes.forHorizontal(createSurfaceBoxes());

    public ELControllerBlock(Properties properties) {
        super(properties);
    }

    public static float horizontalModelRotation(Direction direction) {
        return direction.toYRot() + (direction.getAxis() == Direction.Axis.Z ? 0.0f : 180.0f);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level,
                                               BlockPos pos, Player player, BlockHitResult hit) {
        if (EFSeatEntity.isSeatHit(pos, state, hit)) {
            if (player.isPassenger()) {
                return InteractionResult.PASS;
            }
            if (!level.isClientSide()) {
                EFSeatEntity seat = level.getEntitiesOfClass(EFSeatEntity.class,
                                new AABB(pos).inflate(1.0), candidate -> candidate.belongsTo(pos))
                        .stream().findFirst().orElse(null);
                if (seat == null) {
                    seat = EFSeatEntity.createFor(level, pos, state);
                    if (seat != null) {
                        level.addFreshEntity(seat);
                    }
                }
                if (seat != null && seat.getPassengers().isEmpty()) {
                    player.startRiding(seat, true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    public boolean isConnecting(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return false;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SURFACE_SHAPES.get(state.getValue(FACING));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(SHAPE, Shape.SINGLE);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return state.setValue(SHAPE, Shape.SINGLE);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos blockPos, BlockState blockState) {
        return new ELControllerBlockEntity(blockPos, blockState);
    }

    private static AABB[] createSurfaceBoxes() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(modelBox(14.0, 18.025, 7.0, 20.0, 18.025, 16.0));
        boxes.add(modelBox(2.0, 17.0, 9.25, 5.0, 17.0, 12.25));
        boxes.add(modelBox(0.0, 21.0, 7.25, 3.0, 21.0, 10.25));
        // SEAT_POSITION reference mesh after OBJ bounds normalization. Its
        // 6x6 surface is moved 2 px along positive Z, toward the rear of the
        // driver's chair. The model is lowered by 2px in modelBox().
        boxes.add(modelBox(6.0, 14.025, 18.0, 12.0, 14.025, 24.0));
        // The blue status surface is a vertical panel yawed 45 degrees around Y.
        // Use narrow columns along its diagonal so the selectable volume follows
        // the visible speedometer instead of filling its enclosing box. Its
        // collision strip is deliberately wider to make the small 2x2 target
        // practical to select from oblique viewing angles.
        addYawedColumns(boxes, 1.25, 21.0, 5.4571068,
                2.6642136, 4.0428932, 2.0, 8, BLUE_STATUS_HIT_THICKNESS);
        addInclinedRows(boxes, 14.0, 20.0, 18.034867, 7.058263, 21.721254, 3.680312, 5);
        addInclinedRows(boxes, 3.0, 14.0, 17.025126, 6.231981, 21.974874, 1.282233, 7);
        return boxes.toArray(AABB[]::new);
    }

    private static void addInclinedRows(List<AABB> boxes, double minX, double maxX,
                                        double startY, double startZ, double endY, double endZ,
                                        int rows) {
        for (int row = 0; row < rows; row++) {
            double t0 = (double) row / rows;
            double t1 = (double) (row + 1) / rows;
            boxes.add(modelBox(minX,
                    lerp(startY, endY, t0), lerp(startZ, endZ, t0),
                    maxX,
                    lerp(startY, endY, t1), lerp(startZ, endZ, t1)));
        }
    }

    private static void addYawedColumns(List<AABB> boxes, double startX, double minY, double startZ,
                                        double endX, double endZ, double height, int columns,
                                        double thickness) {
        for (int column = 0; column < columns; column++) {
            double t0 = (double) column / columns;
            double t1 = (double) (column + 1) / columns;
            boxes.add(modelBox(lerp(startX, endX, t0), minY, lerp(startZ, endZ, t0),
                    lerp(startX, endX, t1), minY + height, lerp(startZ, endZ, t1), thickness));
        }
    }

    private static AABB modelBox(double minX, double minY, double minZ,
                                 double maxX, double maxY, double maxZ) {
        return modelBox(minX, minY, minZ, maxX, maxY, maxZ, 0.05);
    }

    private static AABB modelBox(double minX, double minY, double minZ,
                                 double maxX, double maxY, double maxZ, double thickness) {
        return new AABB(
                (Math.min(minX, maxX) - thickness) / 16.0,
                (Math.min(minY, maxY) - thickness - MODEL_Y_OFFSET) / 16.0,
                (Math.min(minZ, maxZ) - thickness) / 16.0,
                (Math.max(minX, maxX) + thickness) / 16.0,
                (Math.max(minY, maxY) + thickness - MODEL_Y_OFFSET) / 16.0,
                (Math.max(minZ, maxZ) + thickness) / 16.0
        );
    }

    private static double lerp(double start, double end, double t) {
        return start + (end - start) * t;
    }
}
