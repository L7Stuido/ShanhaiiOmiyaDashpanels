package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.interaction.ModuleHoldInteraction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** Client-side horizontal gate and vertical six-position drag interaction. */
public class MultiValveHoldInteraction extends ModuleHoldInteraction<MultiValveModule> {
    private static final double SLIDE_THRESHOLD = 90.0D;
    private static final double POSITION_DRAG_SCALE = 45.0D;

    private double horizontalDrag;
    private float positionCursor;
    private int position;
    private boolean engaged;
    private boolean controllerSlidOut;

    @Override
    public void start() {
        this.position = this.module.getPosition();
        this.positionCursor = this.position;
        this.engaged = this.module.isEngaged();
        this.controllerSlidOut = this.module.isControllerSlidOut();
        this.horizontalDrag = 0.0D;
    }

    @Override
    public boolean activeMouseMove(double yaw, double pitch) {
        if (this.controllerSlidOut) {
            this.horizontalDrag += yaw;
            if (this.horizontalDrag >= SLIDE_THRESHOLD) {
                this.engaged = true;
                this.controllerSlidOut = false;
                this.position = MultiValveModule.RECONNECT_POSITION;
                this.positionCursor = this.position;
                this.sendUpdate();
            }
            return true;
        }

        if (!this.engaged) {
            this.horizontalDrag += yaw;
            if (this.horizontalDrag >= SLIDE_THRESHOLD) {
                this.engaged = true;
                this.controllerSlidOut = false;
                this.position = MultiValveModule.RECONNECT_POSITION;
                this.positionCursor = this.position;
                this.sendUpdate();
            } else if (this.horizontalDrag <= -SLIDE_THRESHOLD) {
                this.engaged = false;
                this.controllerSlidOut = true;
                this.position = MultiValveModule.RECONNECT_POSITION;
                this.positionCursor = this.position;
                this.sendUpdate();
            }
            return true;
        }

        if (this.position == MultiValveModule.RECONNECT_POSITION && yaw < 0.0D) {
            this.horizontalDrag += yaw;
            if (this.horizontalDrag <= -SLIDE_THRESHOLD) {
                this.engaged = false;
                this.controllerSlidOut = true;
                this.position = MultiValveModule.RECONNECT_POSITION;
                this.positionCursor = this.position;
                this.sendUpdate();
                return true;
            }
        } else if (yaw > 0.0D) {
            this.horizontalDrag = 0.0D;
        }

        this.positionCursor = Mth.clamp(
                this.positionCursor + (float) (pitch / POSITION_DRAG_SCALE),
                0.0F,
                MultiValveModule.POSITION_ANGLES.length - 1.0F
        );
        int newPosition = Mth.clamp(Math.round(this.positionCursor),
                0, MultiValveModule.POSITION_ANGLES.length - 1);
        if (newPosition != this.position) {
            this.position = newPosition;
            this.sendUpdate();
        }
        return true;
    }

    private void sendUpdate() {
        this.module.applyClientInteractionState(this.position, this.engaged, this.controllerSlidOut);
        CompoundTag tag = new CompoundTag();
        tag.putInt("position", this.position);
        tag.putBoolean("engaged", this.engaged);
        tag.putBoolean("controller_slid_out", this.controllerSlidOut);
        this.update(tag);
    }
}
