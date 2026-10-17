package com.shanhaii.dashpanels.reverser.content;

import com.mojang.math.Axis;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import com.shanhaii.dashpanels.reverser.index.ReverserEntityTypes;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Optional;

/** Invisible one-passenger vehicle anchored to the SEAT_POSITION reference mesh. */
public class EFSeatEntity extends Entity {
    // Coordinates are in the exported, normalized cockpit model.  The source
    // SEAT_POSITION mesh becomes x=6..12 and z=16..22 after bounds
    // normalization. The seat is deliberately offset 2 px toward the rear
    // (positive model Z) so the rider sits back on the blue chair.
    private static final int SEAT_MIN_X = 6;
    private static final int SEAT_MAX_X = 12;
    private static final int SEAT_MIN_Z = 18;
    private static final int SEAT_MAX_Z = 24;
    private static final double SEAT_CENTER_X = 9.0 / 16.0;
    private static final double SEAT_CENTER_Y = (14.025 - 2.0) / 16.0;
    private static final double SEAT_CENTER_Z = 21.0 / 16.0;
    private static final double SEAT_HIT_TOLERANCE = 0.04;
    private static final EntityDataAccessor<Optional<BlockPos>> CONTROLLER_POS =
            SynchedEntityData.defineId(EFSeatEntity.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);

    private BlockPos controllerPos;

    public EFSeatEntity(EntityType<? extends EFSeatEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public static EFSeatEntity createFor(Level level, BlockPos controllerPos, BlockState state) {
        EFSeatEntity seat = ReverserEntityTypes.EF_SEAT.get().create(level);
        if (seat == null) {
            return null;
        }
        seat.setControllerPos(controllerPos);
        seat.updateAnchor(state);
        return seat;
    }

    private void setControllerPos(BlockPos pos) {
        this.controllerPos = pos.immutable();
        this.entityData.set(CONTROLLER_POS, Optional.of(this.controllerPos));
    }

    private BlockPos getControllerPos() {
        if (this.controllerPos == null) {
            this.controllerPos = this.entityData.get(CONTROLLER_POS).orElse(null);
        }
        return this.controllerPos;
    }

    public boolean belongsTo(BlockPos pos) {
        return this.getControllerPos() != null && this.getControllerPos().equals(pos);
    }

    public static boolean isSeatHit(BlockPos blockPos, BlockState state, BlockHitResult hit) {
        Vec3 local = localHit(blockPos, state, hit.getLocation());
        return local.x >= SEAT_MIN_X / 16.0 - SEAT_HIT_TOLERANCE
                && local.x <= SEAT_MAX_X / 16.0 + SEAT_HIT_TOLERANCE
                && local.z >= SEAT_MIN_Z / 16.0 - SEAT_HIT_TOLERANCE
                && local.z <= SEAT_MAX_Z / 16.0 + SEAT_HIT_TOLERANCE;
    }

    private static Vec3 localHit(BlockPos blockPos, BlockState state, Vec3 hit) {
        float rotation = ELControllerBlock.horizontalModelRotation(state.getValue(ELControllerBlock.FACING));
        Vector3f point = new Vector3f(
                (float) (hit.x - blockPos.getX() - 0.5),
                (float) (hit.y - blockPos.getY()),
                (float) (hit.z - blockPos.getZ() - 0.5)
        );
        Axis.YP.rotationDegrees(-rotation).transform(point);
        return new Vec3(point.x + 0.5, point.y, point.z + 0.5);
    }

    private void updateAnchor(BlockState state) {
        if (this.getControllerPos() == null) {
            return;
        }
        float rotation = ELControllerBlock.horizontalModelRotation(state.getValue(ELControllerBlock.FACING));
        Vector3f point = new Vector3f((float) (SEAT_CENTER_X - 0.5),
                (float) SEAT_CENTER_Y,
                (float) (SEAT_CENTER_Z - 0.5));
        Axis.YP.rotationDegrees(rotation).transform(point);
        BlockPos controller = this.getControllerPos();
        Vec3 localPosition = new Vec3(
                controller.getX() + point.x + 0.5,
                controller.getY() + point.y,
                controller.getZ() + point.z + 0.5
        );
        // Sable stores the plot anchor in local coordinates, but vanilla
        // riding and passenger placement always read Entity.position() as a
        // world coordinate. Keep both representations in sync before the
        // entity is added or mounted; Sable's Entity.tick() applies the same
        // logical pose again at the end of the tick.
        Vec3 worldPosition = localPosition;
        if (this instanceof EntityStickExtension stick) {
            stick.sable$setPlotPosition(localPosition);
            SubLevelAccess subLevel = SableCompanion.INSTANCE.getContaining(this.level(), localPosition);
            if (subLevel != null) {
                worldPosition = subLevel.logicalPose().transformPosition(localPosition);
            }
        }
        this.setPos(worldPosition);
        this.setYRot(rotation);
        this.setXRot(0.0f);
    }

    @Override
    public void tick() {
        if (this.getControllerPos() == null) {
            if (!this.level().isClientSide()) {
                this.discard();
            }
            return;
        }

        BlockPos controller = this.getControllerPos();
        BlockState state = this.level().getBlockState(controller);
        if (!(state.getBlock() instanceof ELControllerBlock)) {
            this.discard();
            return;
        }

        // Sable converts plot-local entity positions at the end of
        // Entity.tick(). Supply the local seat anchor before super.tick(), so
        // riders are positioned only after that conversion has completed.
        this.updateAnchor(state);
        super.tick();
        if (!this.level().isClientSide() && this.getPassengers().isEmpty() && this.tickCount > 5) {
            this.discard();
            return;
        }
        for (Entity passenger : this.getPassengers()) {
            this.positionRider(passenger);
        }
    }

    @Override
    public Vec3 getPassengerRidingPosition(Entity passenger) {
        return this.position();
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof Player && this.getPassengers().isEmpty();
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CONTROLLER_POS, Optional.empty());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("ControllerPos")) {
            this.setControllerPos(BlockPos.of(tag.getLong("ControllerPos")));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.getControllerPos() != null) {
            tag.putLong("ControllerPos", this.getControllerPos().asLong());
        }
    }
}
