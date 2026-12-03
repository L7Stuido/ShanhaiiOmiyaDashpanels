package jp.omiyalab.omiyasignals.compat.simurail;

import java.util.Comparator;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;

/** Shared deterministic responder lookup for the WebUI and ATS-S controller. */
final class SimurailResponderLookup {
    private SimurailResponderLookup() {}

    static AtsResponderBlockEntity find(SubLevel body) {
        if (body == null || body.isRemoved()) return null;
        return com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.all().stream()
            .filter(responder -> responder != null && !responder.isRemoved() && responder.getLevel() != null)
            .filter(responder -> {
                try {
                    SubLevel candidate = Sable.HELPER.getContaining(responder);
                    return candidate != null && body.getUniqueId().equals(candidate.getUniqueId());
                } catch (RuntimeException ignored) {
                    return false;
                }
            })
            .min(Comparator.comparingLong(responder -> responder.getBlockPos().asLong()))
            .orElse(null);
    }
}
