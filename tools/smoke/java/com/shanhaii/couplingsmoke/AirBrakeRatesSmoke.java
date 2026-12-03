package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("railbrakes_nov8_smoke")
@PrefixGameTestTemplate(false)
public final class AirBrakeRatesSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void charge_speed_settings_follow_connected_sable_brake_network(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerSubLevel firstBody = CouplingSmoke.body(helper, 2);
        ServerSubLevel secondBody = CouplingSmoke.body(helper, 8);
        ServerSubLevel isolatedBody = CouplingSmoke.body(helper, 14);
        try {
            AirBrakeBlockEntity first = addBrakeHost(firstBody, new BlockPos(0, 0, 0));
            AirBrakeBlockEntity second = addBrakeHost(secondBody, new BlockPos(0, 0, 0));
            AirBrakeBlockEntity isolated = addBrakeHost(isolatedBody, new BlockPos(0, 0, 0));
            BpConnectorBlockEntity firstConnector = addConnector(firstBody, new BlockPos(0, 0, -1));
            BpConnectorBlockEntity secondConnector = addConnector(secondBody, new BlockPos(0, 0, -1));

            firstConnector.setLink(Direction.NORTH, new PneumaticEndpointBlockEntity.EndpointReference(
                    secondConnector.getBlockPos(), secondBody.getUniqueId(), 0, false));
            secondConnector.setLink(Direction.NORTH, new PneumaticEndpointBlockEntity.EndpointReference(
                    firstConnector.getBlockPos(), firstBody.getUniqueId(), 0, false));
            firstConnector.setHoseJoined(true);
            secondConnector.setHoseJoined(true);

            first.setCompressorSpeedMultiplier(2);
            first.setAuxiliaryChargeSpeedMultiplier(3);
            first.setBpChargeSpeedMultiplier(4);
            first.setBcChargeSpeedMultiplier(5);
            PneumaticLinkManager.registerEndpoint(firstConnector);
            PneumaticLinkManager.registerEndpoint(secondConnector);
            AirBrakeNetwork.synchronizeChargeSpeedSettings(first);

            check(second.compressorSpeedMultiplier() == 2, "compressor setting syncs across connected Sable vehicles");
            check(second.auxiliaryChargeSpeedMultiplier() == 3, "AUX rate syncs across connected Sable vehicles");
            check(second.bpChargeSpeedMultiplier() == 4, "BP rate syncs across connected Sable vehicles");
            check(second.bcChargeSpeedMultiplier() == 5, "BC rate syncs across connected Sable vehicles");
            check(isolated.compressorSpeedMultiplier() == 1 && isolated.auxiliaryChargeSpeedMultiplier() == 1
                            && isolated.bpChargeSpeedMultiplier() == 1 && isolated.bcChargeSpeedMultiplier() == 1,
                    "isolated brake host keeps its own rates");

            var saved = second.saveWithoutMetadata(level.registryAccess());
            check(saved.getInt("auxiliary_charge_speed_multiplier") == 3
                            && saved.getInt("bp_charge_speed_multiplier") == 4
                            && saved.getInt("bc_charge_speed_multiplier") == 5,
                    "all new charge rates persist in brake-host NBT");
            System.out.println("RAILBRAKES_CHARGE_RATES_VERIFIED connectedHosts=2 isolatedHosts=1 rates=MR2,AUX3,BP4,BC5");
        } finally {
            var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            for (ServerSubLevel body : List.of(firstBody, secondBody, isolatedBody)) {
                container.removeSubLevel(body, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            }
        }
        helper.succeed();
    }

    private static AirBrakeBlockEntity addBrakeHost(ServerSubLevel body, BlockPos pos) {
        var level = body.getPlot().getEmbeddedLevelAccessor();
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:l_air_mv"));
        level.setBlock(pos, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);
        var host = (AirBrakeBlockEntity) level.getBlockEntity(pos);
        AirBrakeNetwork.register(host);
        return host;
    }

    private static BpConnectorBlockEntity addConnector(ServerSubLevel body, BlockPos pos) {
        var level = body.getPlot().getEmbeddedLevelAccessor();
        var block = (BpConnectorBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:bp_connector"));
        level.setBlock(pos, block.defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING, Direction.NORTH)
                .setValue(BpConnectorBlock.OPEN, true), 3);
        return (BpConnectorBlockEntity) level.getBlockEntity(pos);
    }
}
