package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.interaction.ModuleHoldInteraction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** Client-side hold interaction for the sixteen throttle detents. */
public class ThrottleHoldInteraction extends ModuleHoldInteraction<ThrottleModule> {
    private static final double POSITION_DRAG_SCALE = 12.0D;

    private float positionCursor;
    private int position;
    private boolean holding;

    @Override
    public void start() {
        this.position = this.module.getPosition();
        this.positionCursor = this.position;
        this.holding = true;
        this.module.setLockerReleased(true);
        this.module.playStartSound();
        this.sendUpdate();
    }

    @Override
    public boolean activeMouseMove(double yaw, double pitch) {
        this.positionCursor = Mth.clamp(
                this.positionCursor + (float) (pitch / POSITION_DRAG_SCALE),
                ThrottleModule.MIN_POSITION,
                ThrottleModule.MAX_POSITION
        );
        final int newPosition = Mth.clamp(Math.round(this.positionCursor),
                ThrottleModule.MIN_POSITION, ThrottleModule.MAX_POSITION);
        if (newPosition != this.position) {
            this.position = newPosition;
            this.module.playSwitchSound();
            this.sendUpdate();
        }
        return true;
    }

    @Override
    public void release() {
        this.releaseLocker();
    }

    @Override
    public void stop() {
        this.releaseLocker();
    }

    private void releaseLocker() {
        if (!this.holding) {
            return;
        }

        this.holding = false;
        this.module.playStopSound();
        this.module.setLockerReleased(false);
        this.sendUpdate();
    }

    private void sendUpdate() {
        final CompoundTag tag = new CompoundTag();
        tag.putInt("position", this.position);
        tag.putBoolean("locker_released", this.holding);
        this.update(tag);
    }
}
