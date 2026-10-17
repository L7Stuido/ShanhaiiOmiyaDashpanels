package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.interaction.ModuleHoldInteraction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** Vertical drag across the nine 10-degree detents. */
public final class MNotchHoldInteraction extends ModuleHoldInteraction<MNotchControllerModule> {
    private static final double POSITION_DRAG_SCALE = 18.0D;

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
                0.0F, MNotchControllerModule.NOTCH_COUNT - 1.0F);
        int next = Mth.clamp(Math.round(this.positionCursor), 0, MNotchControllerModule.NOTCH_COUNT - 1);
        if (next != this.position) {
            this.position = next;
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
