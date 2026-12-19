package com.shanhaii.omiyadashpanels.cab;

import com.shanhaii.omiyadashpanels.controls.ControlPackets;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.UUID;

/** Only the synchronous, empty-hand door trace of a seated driver can ignore seat targets. */
public final class CabDoorRay {
    private static final ThreadLocal<UUID> BODY = new ThreadLocal<>();

    private CabDoorRay() {}

    public static boolean active() { return BODY.get()!=null; }

    public static boolean driver(ControlPackets.Ticket ticket) {
        return ticket!=null && Math.abs(ticket.end())==1 && ticket.body()!=null;
    }

    public static <T> T trace(ControlPackets.Ticket ticket, java.util.function.Supplier<T> pick) {
        UUID previous=BODY.get();
        BODY.set(ticket.body());
        try { return pick.get(); }
        finally {
            if (previous==null) BODY.remove();
            else BODY.set(previous);
        }
    }

    private static final ClassValue<java.lang.reflect.Field> OWNERS = new ClassValue<>() {
        @Override protected java.lang.reflect.Field computeValue(Class<?> type) {
            try { return type.getField("owner"); }
            catch (NoSuchFieldException absent) { return null; }
        }
    };

    public static boolean sameCar(Object vehicle) {
        try {
            var field=OWNERS.get(vehicle.getClass());
            if (field==null || !(field.get(vehicle) instanceof BlockEntity owner) || owner.getLevel()==null) return false;
            var body=SableCompanion.INSTANCE.getContaining(owner.getLevel(),owner.getBlockPos());
            return body!=null && body.getUniqueId().equals(BODY.get());
        } catch (ReflectiveOperationException | LinkageError unavailable) { return false; }
    }
}
