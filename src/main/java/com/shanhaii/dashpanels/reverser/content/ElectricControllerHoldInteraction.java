package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.interaction.ModuleHoldInteraction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** Client-side drag interaction for the sixteen tram-controller detents. */
public final class ElectricControllerHoldInteraction extends ModuleHoldInteraction<ElectricControllerModule> {
    private static final double POSITION_DRAG_SCALE = 12.0D;

    private float positionCursor;
    private int position;

    @Override
    public void start() {
        this.position = this.module.getPosition();
        this.positionCursor = this.position;
    }

    @Override
    public boolean activeMouseMove(double yaw, double pitch) {
        this.positionCursor = Mth.clamp(
                this.positionCursor + (float) (pitch / POSITION_DRAG_SCALE),
                ElectricControllerModule.MIN_POSITION,
                ElectricControllerModule.MAX_POSITION
        );
        int newPosition = Mth.clamp(Math.round(this.positionCursor),
                ElectricControllerModule.MIN_POSITION, ElectricControllerModule.MAX_POSITION);
        if (newPosition != this.position) {
            this.position = newPosition;
            this.module.applyClientInteractionPosition(this.position);
            this.module.playSwitchSound();
            this.sendUpdate();
        }
        return true;
    }

    @Override
    public void release() {
        this.sendUpdate();
    }

    @Override
    public void stop() {
        this.sendUpdate();
    }

    private void sendUpdate() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("position", this.position);
        this.update(tag);
    }
}
