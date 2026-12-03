package cn.wanggong.railbrakes.registry;

import cn.wanggong.railbrakes.RailBrakes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import cn.wanggong.railbrakes.item.CableCutterItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items REGISTRY = DeferredRegister.createItems(RailBrakes.MOD_ID);
    /** Hidden utility item: rendered only as the creative-tab icon. */
    public static final DeferredItem<Item> MOD_ICON = REGISTRY.register("mod_icon", () -> new Item(new Item.Properties()));
    public static final DeferredItem<BlockItem> BRAKE_PIPE = REGISTRY.register("brake_pipe", () -> new BlockItem(ModBlocks.BRAKE_PIPE.get(), new Item.Properties()));
    public static final DeferredItem<cn.wanggong.railbrakes.item.HiddenBrakePipeItem> HIDDEN_BRAKE_PIPE = REGISTRY.register("hidden_brake_pipe", () -> new cn.wanggong.railbrakes.item.HiddenBrakePipeItem(new Item.Properties()));
    public static final DeferredItem<Item> STRAIGHT_BRAKE_PIPE = REGISTRY.register("straight_brake_pipe", () -> new Item(new Item.Properties()));
    public static final DeferredItem<BlockItem> L_AIR_SV = REGISTRY.register("l_air_sv", () -> new BlockItem(ModBlocks.L_AIR_SV.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> L_AIR_MV = REGISTRY.register("l_air_mv", () -> new BlockItem(ModBlocks.L_AIR_MV.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> L_AUTO_MV = REGISTRY.register("l_auto_mv", () -> new BlockItem(ModBlocks.L_AUTO_MV.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SMALL_L_AIR = REGISTRY.register("small_l_air", () -> new BlockItem(ModBlocks.SMALL_L_AIR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> L_AIR_SG = REGISTRY.register("l_air_sg", () -> new BlockItem(ModBlocks.L_AIR_SG.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> L_AIR_CP = REGISTRY.register("l_air_cp", () -> new BlockItem(ModBlocks.L_AIR_CP.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> C_AIR_CI = REGISTRY.register("c_air_ci", () -> new BlockItem(ModBlocks.C_AIR_CI.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> C_AIR_EV = REGISTRY.register("c_air_ev", () -> new BlockItem(ModBlocks.C_AIR_EV.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> MR_OUTPUT = REGISTRY.register("mr_output", () -> new BlockItem(ModBlocks.MR_OUTPUT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> BC_OUTPUT = REGISTRY.register("bc_output", () -> new BlockItem(ModBlocks.BC_OUTPUT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> IBC_OUTPUT = REGISTRY.register("ibc_output", () -> new BlockItem(ModBlocks.IBC_OUTPUT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> BP_OUTPUT = REGISTRY.register("bp_output", () -> new BlockItem(ModBlocks.BP_OUTPUT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> AUX_OUTPUT = REGISTRY.register("aux_output", () -> new BlockItem(ModBlocks.AUX_OUTPUT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> AUTOMATIC_NOTCH_CONTROLLER = REGISTRY.register("automatic_notch_controller", () -> new BlockItem(ModBlocks.AUTOMATIC_NOTCH_CONTROLLER.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> HB = REGISTRY.register("hb", () -> new BlockItem(ModBlocks.HB.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> ATS_S = REGISTRY.register("ats_s", () -> new BlockItem(ModBlocks.ATS_S.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> ATS_SOUTPUT = REGISTRY.register("ats_soutput", () -> new BlockItem(ModBlocks.ATS_SOUTPUT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> EOT_DETECTOR = REGISTRY.register("eot_detector", () -> new BlockItem(ModBlocks.EOT_DETECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> S_WHISLE = REGISTRY.register("s_whisle", () -> new BlockItem(ModBlocks.S_WHISLE.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> L_WHISLE = REGISTRY.register("l_whisle", () -> new BlockItem(ModBlocks.L_WHISLE.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> HORN = REGISTRY.register("horn", () -> new BlockItem(ModBlocks.HORN.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> STEAMHORN = REGISTRY.register("steamhorn", () -> new BlockItem(ModBlocks.STEAMHORN.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> BP_CONNECTOR = REGISTRY.register("bp_connector", () -> new BlockItem(ModBlocks.BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> MEDIUM_BP_CONNECTOR = REGISTRY.register("medium_bp_connector", () -> new BlockItem(ModBlocks.MEDIUM_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SHORT_BP_CONNECTOR = REGISTRY.register("short_bp_connector", () -> new BlockItem(ModBlocks.SHORT_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> FULL_COPYCAT_BP_CONNECTOR = REGISTRY.register("full_copycat_bp_connector", () -> new BlockItem(ModBlocks.FULL_COPYCAT_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> FULL_COPYCAT_MEDIUM_BP_CONNECTOR = REGISTRY.register("full_copycat_medium_bp_connector", () -> new BlockItem(ModBlocks.FULL_COPYCAT_MEDIUM_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> FULL_COPYCAT_SHORT_BP_CONNECTOR = REGISTRY.register("full_copycat_short_bp_connector", () -> new BlockItem(ModBlocks.FULL_COPYCAT_SHORT_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> HALF_COPYCAT_BP_CONNECTOR = REGISTRY.register("half_copycat_bp_connector", () -> new BlockItem(ModBlocks.HALF_COPYCAT_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> HALF_COPYCAT_MEDIUM_BP_CONNECTOR = REGISTRY.register("half_copycat_medium_bp_connector", () -> new BlockItem(ModBlocks.HALF_COPYCAT_MEDIUM_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> HALF_COPYCAT_SHORT_BP_CONNECTOR = REGISTRY.register("half_copycat_short_bp_connector", () -> new BlockItem(ModBlocks.HALF_COPYCAT_SHORT_BP_CONNECTOR.get(), new Item.Properties()));
    public static final DeferredItem<CableCutterItem> CABLE_CUTTER = REGISTRY.register("cable_cutter", () -> new CableCutterItem(new Item.Properties().durability(128)));
    public static final DeferredItem<cn.wanggong.railbrakes.item.CouplerLinkWireItem> COUPLER_LINK_WIRE = REGISTRY.register(
            "coupler_link_wire", () -> new cn.wanggong.railbrakes.item.CouplerLinkWireItem(new Item.Properties().stacksTo(1)));

    public static boolean isHose(final net.minecraft.world.item.ItemStack stack) {
        return stack.is(BRAKE_PIPE.get()) || stack.is(STRAIGHT_BRAKE_PIPE.get()) || stack.is(HIDDEN_BRAKE_PIPE.get());
    }

    public static boolean isLinearHose(final net.minecraft.world.item.ItemStack stack) {
        return stack.is(STRAIGHT_BRAKE_PIPE.get());
    }

    private ModItems() { }
}
