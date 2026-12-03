package cn.wanggong.railbrakes.registry;

import cn.wanggong.railbrakes.RailBrakes;
import cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.CopycatBpConnectorBlockEntity;
import cn.wanggong.railbrakes.block.CopycatBpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.CarAirBlockEntity;
import cn.wanggong.railbrakes.blockentity.LocomotiveAirBlockEntity;
import cn.wanggong.railbrakes.blockentity.AutoLocomotiveAirBlockEntity;
import cn.wanggong.railbrakes.blockentity.SmallLocomotiveAirBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirControlBlockEntity;
import cn.wanggong.railbrakes.blockentity.AutomaticNotchControllerBlockEntity;
import cn.wanggong.railbrakes.blockentity.HbBlockEntity;
import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.blockentity.AtsSOutputBlockEntity;
import cn.wanggong.railbrakes.blockentity.WhistleBlockEntity;
import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;

import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> REGISTRY = DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE, RailBrakes.MOD_ID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LocomotiveAirBlockEntity>> L_AIR_MV = REGISTRY.register("l_air_mv",
            () -> BlockEntityType.Builder.of(LocomotiveAirBlockEntity::new, ModBlocks.L_AIR_MV.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AutoLocomotiveAirBlockEntity>> L_AUTO_MV = REGISTRY.register("l_auto_mv",
            () -> BlockEntityType.Builder.of(AutoLocomotiveAirBlockEntity::new, ModBlocks.L_AUTO_MV.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallLocomotiveAirBlockEntity>> SMALL_L_AIR = REGISTRY.register("small_l_air",
            () -> BlockEntityType.Builder.of(SmallLocomotiveAirBlockEntity::new, ModBlocks.SMALL_L_AIR.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CarAirBlockEntity>> C_AIR_CI = REGISTRY.register("c_air_ci",
            () -> BlockEntityType.Builder.of(CarAirBlockEntity::new, ModBlocks.C_AIR_CI.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AirControlBlockEntity>> AIR_CONTROL = REGISTRY.register("air_control",
            () -> BlockEntityType.Builder.of(AirControlBlockEntity::new,
                    ModBlocks.L_AIR_SV.get(), ModBlocks.L_AIR_SG.get(), ModBlocks.L_AIR_CP.get(), ModBlocks.C_AIR_EV.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressureOutputBlockEntity>> PRESSURE_OUTPUT = REGISTRY.register("pressure_output",
            () -> BlockEntityType.Builder.of(PressureOutputBlockEntity::new, ModBlocks.MR_OUTPUT.get(), ModBlocks.BC_OUTPUT.get(), ModBlocks.IBC_OUTPUT.get(), ModBlocks.BP_OUTPUT.get(), ModBlocks.AUX_OUTPUT.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AutomaticNotchControllerBlockEntity>> AUTOMATIC_NOTCH_CONTROLLER = REGISTRY.register("automatic_notch_controller",
            () -> BlockEntityType.Builder.of(AutomaticNotchControllerBlockEntity::new, ModBlocks.AUTOMATIC_NOTCH_CONTROLLER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HbBlockEntity>> HB = REGISTRY.register("hb",
            () -> BlockEntityType.Builder.of(HbBlockEntity::new, ModBlocks.HB.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AtsSBlockEntity>> ATS_S = REGISTRY.register("ats_s",
            () -> BlockEntityType.Builder.of(AtsSBlockEntity::new, ModBlocks.ATS_S.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AtsSOutputBlockEntity>> ATS_SOUTPUT = REGISTRY.register("ats_soutput",
            () -> BlockEntityType.Builder.of(AtsSOutputBlockEntity::new, ModBlocks.ATS_SOUTPUT.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EndOfTrainDetectorBlockEntity>> EOT_DETECTOR = REGISTRY.register("eot_detector",
            () -> BlockEntityType.Builder.of(EndOfTrainDetectorBlockEntity::new, ModBlocks.EOT_DETECTOR.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WhistleBlockEntity>> WHISTLE = REGISTRY.register("whistle",
            () -> BlockEntityType.Builder.of(WhistleBlockEntity::new, ModBlocks.S_WHISLE.get(), ModBlocks.L_WHISLE.get(),
                    ModBlocks.HORN.get(), ModBlocks.STEAMHORN.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BpConnectorBlockEntity>> BP_CONNECTOR = REGISTRY.register("bp_connector",
            () -> BlockEntityType.Builder.of((pos, state) -> state.getBlock() instanceof CopycatBpConnectorBlock
                            ? new CopycatBpConnectorBlockEntity(pos, state)
                            : new BpConnectorBlockEntity(pos, state),
                    ModBlocks.BP_CONNECTOR.get(), ModBlocks.MEDIUM_BP_CONNECTOR.get(),
                    ModBlocks.SHORT_BP_CONNECTOR.get(), ModBlocks.FULL_COPYCAT_BP_CONNECTOR.get(),
                    ModBlocks.FULL_COPYCAT_MEDIUM_BP_CONNECTOR.get(), ModBlocks.FULL_COPYCAT_SHORT_BP_CONNECTOR.get(),
                    ModBlocks.HALF_COPYCAT_BP_CONNECTOR.get(), ModBlocks.HALF_COPYCAT_MEDIUM_BP_CONNECTOR.get(),
                    ModBlocks.HALF_COPYCAT_SHORT_BP_CONNECTOR.get()).build(null));

    private ModBlockEntities() { }
}
