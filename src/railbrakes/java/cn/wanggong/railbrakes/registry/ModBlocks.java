package cn.wanggong.railbrakes.registry;

import cn.wanggong.railbrakes.RailBrakes;
import cn.wanggong.railbrakes.block.BrakePipeBlock;
import cn.wanggong.railbrakes.block.PressureOutputBlock;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.CopycatBpConnectorBlock;
import cn.wanggong.railbrakes.block.MediumBpConnectorBlock;
import cn.wanggong.railbrakes.block.ShortBpConnectorBlock;
import cn.wanggong.railbrakes.block.AirControlBlock;
import cn.wanggong.railbrakes.block.AutomaticNotchControllerBlock;
import cn.wanggong.railbrakes.block.HbBlock;
import cn.wanggong.railbrakes.block.CarAirBlock;
import cn.wanggong.railbrakes.block.LocomotiveAirBlock;
import cn.wanggong.railbrakes.block.AutoLocomotiveAirBlock;
import cn.wanggong.railbrakes.block.SmallLocomotiveAirBlock;
import cn.wanggong.railbrakes.block.AtsSBlock;
import cn.wanggong.railbrakes.block.AtsSOutputBlock;
import cn.wanggong.railbrakes.block.SWhisleBlock;
import cn.wanggong.railbrakes.block.LWhisleBlock;
import cn.wanggong.railbrakes.block.HornBlock;
import cn.wanggong.railbrakes.block.EndOfTrainDetectorBlock;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks REGISTRY = DeferredRegister.createBlocks(RailBrakes.MOD_ID);
    public static final DeferredBlock<BrakePipeBlock> BRAKE_PIPE = REGISTRY.registerBlock("brake_pipe",
            p -> new BrakePipeBlock(p.noOcclusion().strength(1.0F).sound(SoundType.COPPER)));
    public static final DeferredBlock<AirControlBlock> L_AIR_SV = REGISTRY.registerBlock("l_air_sv",
            p -> new AirControlBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<LocomotiveAirBlock> L_AIR_MV = REGISTRY.registerBlock("l_air_mv",
            p -> new LocomotiveAirBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AutoLocomotiveAirBlock> L_AUTO_MV = REGISTRY.registerBlock("l_auto_mv",
            p -> new AutoLocomotiveAirBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<SmallLocomotiveAirBlock> SMALL_L_AIR = REGISTRY.registerBlock("small_l_air",
            p -> new SmallLocomotiveAirBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AirControlBlock> L_AIR_SG = REGISTRY.registerBlock("l_air_sg",
            p -> new AirControlBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AirControlBlock> L_AIR_CP = REGISTRY.registerBlock("l_air_cp",
            p -> new AirControlBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CarAirBlock> C_AIR_CI = REGISTRY.registerBlock("c_air_ci",
            p -> new CarAirBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AirControlBlock> C_AIR_EV = REGISTRY.registerBlock("c_air_ev",
            p -> new AirControlBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<PressureOutputBlock> MR_OUTPUT = REGISTRY.registerBlock("mr_output", p -> new PressureOutputBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<PressureOutputBlock> BC_OUTPUT = REGISTRY.registerBlock("bc_output", p -> new PressureOutputBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<PressureOutputBlock> IBC_OUTPUT = REGISTRY.registerBlock("ibc_output", p -> new PressureOutputBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<PressureOutputBlock> BP_OUTPUT = REGISTRY.registerBlock("bp_output", p -> new PressureOutputBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<PressureOutputBlock> AUX_OUTPUT = REGISTRY.registerBlock("aux_output", p -> new PressureOutputBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AutomaticNotchControllerBlock> AUTOMATIC_NOTCH_CONTROLLER = REGISTRY.registerBlock("automatic_notch_controller",
            p -> new AutomaticNotchControllerBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<HbBlock> HB = REGISTRY.registerBlock("hb",
            p -> new HbBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AtsSBlock> ATS_S = REGISTRY.registerBlock("ats_s",
            p -> new AtsSBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<AtsSOutputBlock> ATS_SOUTPUT = REGISTRY.registerBlock("ats_soutput",
            p -> new AtsSOutputBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<EndOfTrainDetectorBlock> EOT_DETECTOR = REGISTRY.registerBlock("eot_detector",
            p -> new EndOfTrainDetectorBlock(p.noOcclusion().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<SWhisleBlock> S_WHISLE = REGISTRY.registerBlock("s_whisle",
            p -> new SWhisleBlock(p.noOcclusion().strength(1.0F)));
    public static final DeferredBlock<LWhisleBlock> L_WHISLE = REGISTRY.registerBlock("l_whisle",
            p -> new LWhisleBlock(p.noOcclusion().strength(1.0F)));
    public static final DeferredBlock<HornBlock> HORN = REGISTRY.registerBlock("horn",
            p -> new HornBlock(p.noOcclusion().strength(1.0F)));
    public static final DeferredBlock<HornBlock> STEAMHORN = REGISTRY.registerBlock("steamhorn",
            p -> new HornBlock(p.noOcclusion().strength(1.0F)));
    public static final DeferredBlock<BpConnectorBlock> BP_CONNECTOR = REGISTRY.registerBlock("bp_connector",
            p -> new BpConnectorBlock(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<MediumBpConnectorBlock> MEDIUM_BP_CONNECTOR = REGISTRY.registerBlock("medium_bp_connector",
            p -> new MediumBpConnectorBlock(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<ShortBpConnectorBlock> SHORT_BP_CONNECTOR = REGISTRY.registerBlock("short_bp_connector",
            p -> new ShortBpConnectorBlock(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CopycatBpConnectorBlock.LongFull> FULL_COPYCAT_BP_CONNECTOR = REGISTRY.registerBlock("full_copycat_bp_connector",
            p -> new CopycatBpConnectorBlock.LongFull(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CopycatBpConnectorBlock.MediumFull> FULL_COPYCAT_MEDIUM_BP_CONNECTOR = REGISTRY.registerBlock("full_copycat_medium_bp_connector",
            p -> new CopycatBpConnectorBlock.MediumFull(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CopycatBpConnectorBlock.ShortFull> FULL_COPYCAT_SHORT_BP_CONNECTOR = REGISTRY.registerBlock("full_copycat_short_bp_connector",
            p -> new CopycatBpConnectorBlock.ShortFull(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CopycatBpConnectorBlock.LongHalf> HALF_COPYCAT_BP_CONNECTOR = REGISTRY.registerBlock("half_copycat_bp_connector",
            p -> new CopycatBpConnectorBlock.LongHalf(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CopycatBpConnectorBlock.MediumHalf> HALF_COPYCAT_MEDIUM_BP_CONNECTOR = REGISTRY.registerBlock("half_copycat_medium_bp_connector",
            p -> new CopycatBpConnectorBlock.MediumHalf(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));
    public static final DeferredBlock<CopycatBpConnectorBlock.ShortHalf> HALF_COPYCAT_SHORT_BP_CONNECTOR = REGISTRY.registerBlock("half_copycat_short_bp_connector",
            p -> new CopycatBpConnectorBlock.ShortHalf(p.noOcclusion().dynamicShape().strength(3.5F).sound(SoundType.METAL)));

    private ModBlocks() { }
}
