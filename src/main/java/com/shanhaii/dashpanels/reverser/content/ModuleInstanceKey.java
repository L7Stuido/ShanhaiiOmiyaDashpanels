package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.Module;
import java.util.UUID;

/** Packet replacement keeps this key; Ctrl-pick NBT copies at another location do not share it. */
public record ModuleInstanceKey(UUID id, long panel, int x, int y) {
    public static ModuleInstanceKey of(Module module) {
        return new ModuleInstanceKey(((ModuleIdentity) module).moduleId(),
                module.parentBlockEntity == null ? 0 : module.getParentPos().asLong(), module.getPos().x, module.getPos().y);
    }
}
