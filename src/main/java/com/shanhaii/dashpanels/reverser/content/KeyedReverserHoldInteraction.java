package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.interaction.ModuleHoldInteraction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** Client-side drag interaction for the three detents of the keyed reverser. */
public class KeyedReverserHoldInteraction extends ModuleHoldInteraction<KeyedReverserModule> {
    private float dragPosition;
    private int position;

    @Override
    public void start() {
        this.position = this.module.getPosition();
        this.dragPosition = this.position;
    }

    @Override
    public boolean activeMouseMove(double yaw, double pitch) {
        this.dragPosition = Mth.clamp(this.dragPosition + (float) (yaw / 180.0D), -1.0F, 1.0F);
        int newPosition = Mth.clamp(Math.round(this.dragPosition), -1, 1);
        if (newPosition != this.position) {
            this.position = newPosition;
            this.module.applyClientInteractionPosition(this.position);
            CompoundTag tag = new CompoundTag();
            tag.putInt("position", this.position);
            this.update(tag);
        }
        return true;
    }
}
