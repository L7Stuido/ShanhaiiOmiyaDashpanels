package com.shanhaii.omiyadashpanels.controls;

import java.util.Map;

/** Key assignments owned by an installed DashPanels module. */
public interface ModuleBindings {
    Map<String, KeyBindingValue> controls$bindings();
}
