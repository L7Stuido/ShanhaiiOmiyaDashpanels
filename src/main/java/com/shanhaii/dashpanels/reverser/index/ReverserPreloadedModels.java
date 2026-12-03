package com.shanhaii.dashpanels.reverser.index;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import moth.boxxed.panels.util.PreLoadedModel;
import net.minecraft.world.item.DyeColor;

public class ReverserPreloadedModels {
    private static final java.util.Map<PreLoadedModel, PreLoadedModel> BLACK_SHELLS = new java.util.IdentityHashMap<>();
    private static final java.util.Map<PreLoadedModel, PreLoadedModel[]> LAMP_FADES = new java.util.IdentityHashMap<>();
    private static final java.util.Map<PreLoadedModel, PreLoadedModel> NEUTRAL_LAMPS = new java.util.IdentityHashMap<>();
    public static final PreLoadedModel
            REVERSER_BASE = regular("reverser_base"),
            REVERSER_CONTROLLER = regular("reverser_controller"),
            MULTIVALVE_BASE = regular("multivalve_base"),
            MULTIVALVE_CONTROLLER = regular("multivalve_controller"),
            SINGLEVALVE_BASE = regular("singlevalve_base"),
            SINGLEVALVE_CONTROLLER = regular("singlevalve_controller"),
            THROTTLE_BASE = regular("throttle_base"),
            THROTTLE_CONTROLLER = regular("throttle_controller"),
            THROTTLE_LOCKER = regular("throttle_locker"),
            SPEEDMETER_BASE = shell("speedmeter_base"),
            SPEEDMETER_BASE_GLOW = regular("speedmeter_base_glow"),
            SPEEDMETER_PING = regular("speedmeter_ping"),
            SPEEDMETER_PING_BLACK = regular("speedmeter_ping_black"),
            PRESSURE_BC_BP_BASE = shell("pressure_bc_bp_base"),
            PRESSURE_BC_BP_TEXT = shell("pressure_bc_bp_text"),
            PRESSURE_BC_BP_GLOW = regular("pressure_bc_bp_glow"),
            PRESSURE_BC_BP_PING = regular("pressure_bc_bp_ping"),
            PRESSURE_BC_BP_PING_BLACK = regular("pressure_bc_bp_ping_black"),
            PRESSURE_MR_AUI_BASE = shell("pressure_mr_aui_base"),
            PRESSURE_MR_AUI_TEXT = shell("pressure_mr_aui_text"),
            PRESSURE_MR_AUI_GLOW = regular("pressure_mr_aui_glow"),
            PRESSURE_MR_AUI_PING = regular("pressure_mr_aui_ping"),
            PRESSURE_MR_AUI_PING_BLACK = regular("pressure_mr_aui_ping_black"),
            VA_INDICATOR_BASE = shell("va_indicator_base"),
            VA_INDICATOR_GLOW = regular("va_indicator_glow"),
            VA_INDICATOR_VPING = regular("va_indicator_vping"),
            VA_INDICATOR_APING = regular("va_indicator_aping"),
            VV_INDICATOR_BASE = shell("vv_indicator_base"),
            VV_INDICATOR_GLOW = regular("vv_indicator_glow"),
            VV_INDICATOR_VPING = regular("vv_indicator_vping"),
            VV_INDICATOR_APING = regular("vv_indicator_aping"),
            AA_INDICATOR_BASE = shell("aa_indicator_base"),
            AA_INDICATOR_GLOW = regular("aa_indicator_glow"),
            AA_INDICATOR_VPING = regular("aa_indicator_vping"),
            AA_INDICATOR_APING = regular("aa_indicator_aping"),
            BRAKEPISTON_BASE = regular("brakepiston_base"),
            BRAKEPISTON_GEAR = regular("brakepiston_gear"),
            BRAKEPISTON_VALVE = regular("brakepiston_valve"),
            MR_INDICATOR_BASE = shell("mr_indicator_base"),
            MR_INDICATOR_GLOW = shell("mr_indicator_glow"),
            MR_INDICATOR_GLOW_WHITE = regular("mr_indicator_glow_white"),
            ROUND_RED_LIGHTS = regular("roundredlights"),
            ROUND_WHITE_LIGHTS = regular("roundwhitelights"),
            RECT_LIGHT = regular("rect_light"),
            BLACKSWITCH_BASE = regular("blackswitch_base"),
            BLACKSWITCH_SWITCH = regular("blackswitch_switch"),
            BD_INDICATOR_BASE = shell("bd_indicator_base"),
            BP_INDICATOR_BASE = shell("bp_indicator_base"),
            DC_INDICATOR_BASE = shell("dc_indicator_base"),
            EB_INDICATOR_BASE = shell("eb_indicator_base"),
            FD_INDICATOR_BASE = shell("fd_indicator_base"),
            HB_INDICATOR_BASE = shell("hb_indicator_base"),
            AC_INDICATOR_BASE = shell("ac_indicator_base"),
            BC_INDICATOR_BASE = shell("bc_indicator_base"),
            SOUNDBOX_BASE = shell("soundbox_base"),
            SOUNDBOX_BUTTON_001 = regular("soundbox_button_001"),
            SOUNDBOX_BUTTON_002 = regular("soundbox_button_002"),
            SOUNDBOX_BUTTON_003 = regular("soundbox_button_003"),
            SOUNDBOX_BUTTON_004 = regular("soundbox_button_004"),
            ELECTRIC_CONTROLLER_BASE = regular("electric_controller_base"),
            ELECTRIC_CONTROLLER_HANDLE = regular("electric_controller_handle"),
            ATS_CONFIRM_BASE = shell("ats_confirm_base"),
            ATS_CONFIRM_BUTTON = regular("ats_confirm_button"),
            ATS_STOP_BASE = shell("ats_stop_base"),
            ATS_STOP_BUTTON = regular("ats_stop_button"),
            RED_ROTOR_BASE = regular("red_rotor_base"),
            RED_ROTOR_STAND = regular("red_rotor_stand"),
            RED_ROTOR_SHADE = regular("red_rotor_shade"),
            RED_ROTOR_CORE = regular("red_rotor_core"),
            RED_ROTOR_CORE_ON = regular("red_rotor_core_on"),
            RED_ROTOR_BEAM = regular("red_rotor_beam"),
            M_CONTROLLER_BASE = regular("m_controller_base"),
            M_BRAKE_HANDLE = regular("m_brake_handle"),
            M_THROTTLE_HANDLE = regular("m_throttle_handle"),
            TRAIN_CONTROL = regular("train_control"),
            COUPLING_SOCKET_BASE = regular("coupling_socket_base"),
            TRAIN_CONTROL_RED = regular("train_control_red"),
            TRAIN_CONTROL_YELLOW = regular("train_control_yellow"),
            TRAIN_CONTROL_GREEN = regular("train_control_green"),
            TRAIN_CONTROL_RED_ON = regular("train_control_red_on"),
            TRAIN_CONTROL_YELLOW_ON = regular("train_control_yellow_on"),
            TRAIN_CONTROL_GREEN_ON = regular("train_control_green_on");

    public static final PreLoadedModel[] COUPLING_SOCKET_LIDS = java.util.Arrays.stream(net.minecraft.world.item.DyeColor.values())
            .map(color -> regular("coupling_socket_lid_" + color.getName())).toArray(PreLoadedModel[]::new);

    public static final PreLoadedModel[] COUPLING_SOCKET_PLUGS = java.util.Arrays.stream(net.minecraft.world.item.DyeColor.values())
            .map(color -> regular("coupling_socket_plug_" + color.getName())).toArray(PreLoadedModel[]::new);

    private static PreLoadedModel regular(String name) {
        return PreLoadedModel.create(ReverserAddon.path("block/" + name));
    }

    private static PreLoadedModel shell(String name) {
        PreLoadedModel green = regular(name);
        BLACK_SHELLS.put(green, regular(name + "_black"));
        return green;
    }

    public static PreLoadedModel shellVariant(PreLoadedModel green, boolean black) {
        return black ? BLACK_SHELLS.getOrDefault(green, green) : green;
    }

    public static void init() {
        for (String name : java.util.List.of("roundwhitelights", "red_rotor_shade", "red_rotor_core",
                "red_rotor_core_on", "red_rotor_beam")) {
            NEUTRAL_LAMPS.put(regular(name), regular("lamp_tint/" + name));
        }
        for(String name: java.util.List.of("mr_indicator_glow","mr_indicator_glow_black","roundredlights","roundwhitelights",
                "train_control_red_on","train_control_yellow_on","train_control_green_on","red_rotor_core_on","red_rotor_beam",
                "lamp_tint/roundwhitelights","lamp_tint/red_rotor_core_on","lamp_tint/red_rotor_beam")) {
            var frames=new PreLoadedModel[32];
            for(int i=0;i<frames.length;i++)frames[i]=regular("lamp_fade/"+name+"_"+(i+1));
            LAMP_FADES.put(regular(name),frames);
        }
    }
    public record LampMaterial(PreLoadedModel model, int rgb) {}

    public static LampMaterial lampMaterial(PreLoadedModel original, DyeColor color) {
        if (original == RECT_LIGHT) return new LampMaterial(original, color == DyeColor.WHITE ? 0xffffff : color.getTextureDiffuseColor());
        if (original == ROUND_RED_LIGHTS || original == ROUND_WHITE_LIGHTS) {
            if (color == DyeColor.RED) return new LampMaterial(ROUND_RED_LIGHTS, 0xFFFFFF);
            if (color == DyeColor.WHITE) return new LampMaterial(ROUND_WHITE_LIGHTS, 0xFFFFFF);
            original = ROUND_WHITE_LIGHTS;
        } else if (color == DyeColor.RED) {
            return new LampMaterial(original, 0xFFFFFF);
        }
        var neutral = NEUTRAL_LAMPS.get(original);
        return neutral == null ? new LampMaterial(original, 0xFFFFFF)
                : new LampMaterial(neutral, color.getTextureDiffuseColor());
    }
    public static PreLoadedModel lampFrame(PreLoadedModel model,float brightness) {
        var frames=LAMP_FADES.get(model);
        return frames==null?model:frames[Math.clamp(Math.round(brightness*32)-1,0,31)];
    }
}
