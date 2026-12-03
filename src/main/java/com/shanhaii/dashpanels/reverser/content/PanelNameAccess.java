package com.shanhaii.dashpanels.reverser.content;

/** Access to the optional player-facing name stored on every DashPanels panel. */
public interface PanelNameAccess {
    String panelName();
    void panelName(String value);
}
