package com.shanhaii.omiyadashpanels.pantograph;

import net.minecraft.world.phys.Vec3;

/** Offset stored in the block's facing frame so rotation and blueprint placement remain portable. */
public interface PantographOffsetAccess {
    Vec3 sorr$localOffset();
    void sorr$localOffset(Vec3 offset);
}
