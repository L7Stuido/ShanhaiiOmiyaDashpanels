package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.TelemetryCableItem;
import com.shanhaii.dashpanels.reverser.content.CouplingCableItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ReverserItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ReverserAddon.MOD_ID);

    public static final DeferredItem<BlockItem> TRANSPARENT_WALL_PANEL = ITEMS.registerSimpleBlockItem(
            "transparent_wall_panel_7x3", ReverserBlocks.TRANSPARENT_WALL_PANEL
    );

    public static final DeferredItem<BlockItem> ELCONTROLLER = ITEMS.registerSimpleBlockItem(
            "elcontroller", ReverserBlocks.ELCONTROLLER
    );

    public static final DeferredItem<BlockItem> REVERSER_CLUTCH = ITEMS.registerSimpleBlockItem(
            "reverser_clutch", ReverserBlocks.REVERSER_CLUTCH
    );

    public static final DeferredItem<com.shanhaii.omiyadashpanels.operations.ParkingMarkerItem> PARKING_MARKER=ITEMS.register("parking_marker",()->new com.shanhaii.omiyadashpanels.operations.ParkingMarkerItem(new Item.Properties()));

    public static final DeferredItem<Item> MOD_ICON = ITEMS.register(
            "mod_icon",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ELECTRONIC_DISPLAY_3X10 = ITEMS.register(
            "electronic_display_3x10",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ELECTRONIC_DISPLAY_4X3 = ITEMS.register(
            "electronic_display_4x3",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ELECTRONIC_DISPLAY_5X4 = ITEMS.register(
            "electronic_display_5x4",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> SOUNDBOX = ITEMS.register(
            "soundbox", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ATS_CONFIRM = ITEMS.register(
            "ats_confirm", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ATS_STOP = ITEMS.register(
            "ats_stop", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ELECTRIC_CONTROLLER = ITEMS.register(
            "electric_controller", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> EOT = ITEMS.register(
            "eot", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> RED_ROTOR_LIGHT = ITEMS.register(
            "red_rotor_light", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> M_BRAKE_CONTROLLER = ITEMS.register(
            "m_brake_controller", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> M_THROTTLE_CONTROLLER = ITEMS.register(
            "m_throttle_controller", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<com.shanhaii.omiyadashpanels.cab.SeatBindingCableItem> SEAT_BINDING_CABLE = ITEMS.register(
            "seat_binding_cable", () -> new com.shanhaii.omiyadashpanels.cab.SeatBindingCableItem(new Item.Properties()));

    public static final DeferredItem<Item> DUAL_COUPLING_SOCKET = ITEMS.register(
            "dual_coupling_socket", () -> new Item(new Item.Properties()));
    public static final DeferredItem<com.shanhaii.dashpanels.reverser.content.CouplingPlugItem> COUPLING_PLUG = ITEMS.register(
            "coupling_plug", () -> new com.shanhaii.dashpanels.reverser.content.CouplingPlugItem(new Item.Properties()));

    public static final DeferredItem<Item> COUPLING_SOCKET = ITEMS.register(
            "coupling_socket", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> TRAIN_CONTROL = ITEMS.register(
            "train_control", () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> REVERSER_CONTROLLER = ITEMS.register(
            "reverser_controller",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> KEYED_REVERSER = ITEMS.register(
            "keyed_reverser",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> KEYED_REVERSER_KEY = ITEMS.register(
            "keyed_reverser_key",
            () -> new Item(new Item.Properties().stacksTo(16))
    );

    public static final DeferredItem<Item> MULTIVALVE = ITEMS.register(
            "multivalve",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> MULTIVALVE_CONTROLLER = ITEMS.register(
            "multivalve_controller",
            () -> new Item(new Item.Properties().stacksTo(16))
    );

    public static final DeferredItem<Item> SINGLEVALVE = ITEMS.register(
            "singlevalve",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> SINGLEVALVE_CONTROLLER = ITEMS.register(
            "singlevalve_controller",
            () -> new Item(new Item.Properties().stacksTo(16))
    );

    public static final DeferredItem<Item> THROTTLE = ITEMS.register(
            "throttle",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<TelemetryCableItem> TELEMETRY_CABLE = ITEMS.register(
            "telemetry_cable",
            () -> new TelemetryCableItem(new Item.Properties())
    );

    public static final DeferredItem<CouplingCableItem> COUPLING_CABLE = ITEMS.register(
            "coupling_cable", () -> new CouplingCableItem(new Item.Properties())
    );

    public static final DeferredItem<Item> SPEEDMETER = ITEMS.register(
            "speedmeter",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> DUAL_SPEEDMETER = ITEMS.register(
            "dual_speedmeter",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> BC_BP_PRESSURE_METER = ITEMS.register(
            "bc_bp_pressure_meter",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> MR_AUI_PRESSURE_METER = ITEMS.register(
            "mr_aui_pressure_meter",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> VA_INDICATOR = ITEMS.register(
            "va_indicator",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> VV_INDICATOR = ITEMS.register(
            "vv_indicator",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> AA_INDICATOR = ITEMS.register(
            "aa_indicator",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> BRAKEPISTON_RIGHT = ITEMS.register(
            "brakepiston_right",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> MR_INDICATOR = ITEMS.register(
            "mr_indicator",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> BLACKSWITCH = ITEMS.register(
            "blackswitch",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ROUND_RED_LIGHT = ITEMS.register(
            "round_red_light",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> ROUND_WHITE_LIGHT = ITEMS.register(
            "round_white_light",
            () -> new Item(new Item.Properties())
    );

    public static final DeferredItem<Item> BD_INDICATOR = indicatorItem("bd_indicator");
    public static final DeferredItem<Item> BP_INDICATOR = indicatorItem("bp_indicator");
    public static final DeferredItem<Item> DC_INDICATOR = indicatorItem("dc_indicator");
    public static final DeferredItem<Item> EB_INDICATOR = indicatorItem("eb_indicator");
    public static final DeferredItem<Item> FD_INDICATOR = indicatorItem("fd_indicator");
    public static final DeferredItem<Item> HB_INDICATOR = indicatorItem("hb_indicator");
    public static final DeferredItem<Item> AC_INDICATOR = indicatorItem("ac_indicator");
    public static final DeferredItem<Item> BC_INDICATOR = indicatorItem("bc_indicator");

    private static DeferredItem<Item> indicatorItem(String name) {
        return ITEMS.register(name, () -> new Item(new Item.Properties()));
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }
}
