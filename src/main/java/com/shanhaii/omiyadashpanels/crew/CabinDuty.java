package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/** One outward-facing cab. All points are in sixteenths from the Workshop parent's top center.
 * Seat is the cushion top. Duty and window marks are foot positions, left/right facing out. */
public record CabinDuty(String forward, Mark seat, Mark duty, Mark leftWindow, Mark rightWindow) {
    public record Mark(int x, int y, int z) {
        public Mark {
            if (x < -1024 || x > 1024 || z < -1024 || z > 1024 || y < -128 || y > 128)
                throw new IllegalArgumentException("乘务坐标超出范围");
        }

        public Vec3 local() {
            return new Vec3(.5+x/16d, 1+y/16d, .5+z/16d);
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeShort(x);
            buf.writeShort(y);
            buf.writeShort(z);
        }

        private static Mark read(FriendlyByteBuf buf) {
            return new Mark(buf.readShort(), buf.readShort(), buf.readShort());
        }
    }

    public CabinDuty {
        Direction facing = forward==null ? null : Direction.byName(forward);
        if (facing == null || !facing.getAxis().isHorizontal() || seat == null || duty == null
                || leftWindow == null || rightWindow == null)
            throw new IllegalArgumentException("请配置驾驶室方向、座位、值乘点和左右探窗点");
    }

    public Direction facing() { return Direction.byName(forward); }

    // The rear cab faces opposite to the direction of travel.
    public Mark rearWindow(int travelSide) { return travelSide < 0 ? leftWindow : rightWindow; }

    void write(FriendlyByteBuf buf) {
        buf.writeByte(facing().get2DDataValue());
        seat.write(buf);
        duty.write(buf);
        leftWindow.write(buf);
        rightWindow.write(buf);
    }

    static CabinDuty read(FriendlyByteBuf buf) {
        return new CabinDuty(Direction.from2DDataValue(buf.readByte()).getName(), Mark.read(buf),
                Mark.read(buf), Mark.read(buf), Mark.read(buf));
    }
}
