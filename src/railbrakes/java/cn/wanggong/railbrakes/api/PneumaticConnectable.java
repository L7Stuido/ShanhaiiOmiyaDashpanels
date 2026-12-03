package cn.wanggong.railbrakes.api;

import net.minecraft.core.Direction;

/**
 * Public integration point for moving-structure or vehicle mods (for example a Sable adapter).
 * Return true only for a face that has a real pneumatic coupling.
 */
public interface PneumaticConnectable {
    boolean railbrakes$acceptsPneumaticConnection(Direction side);
}
