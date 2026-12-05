package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.BpHose;
import cn.wanggong.railbrakes.SimurailCouplerLinkManager;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import com.crystaelix.simurail.content.SimurailCouplers;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("railbrakes_nov8_smoke")
@PrefixGameTestTemplate(false)
public final class RailBrakesCouplerLinkSmoke {
    private record Car(ServerSubLevel body, AutomaticCouplerBlockEntity coupler,
                       BpConnectorBlockEntity connector) { }

    @GameTest(template = "empty", timeoutTicks = 220)
    public static void enabled_bp_hoses_join_and_release_with_cross_sable_coupler_joint(GameTestHelper helper) {
        var level = helper.getLevel();
        Car first = makeCar(helper, 2, Direction.EAST);
        Car second = makeCar(helper, 3, Direction.WEST);
        check(SimurailCouplerLinkManager.isSimurailCoupler(first.coupler())
                        && SimurailCouplerLinkManager.isSimurailCoupler(second.coupler()),
                "both blueprint-style equipment blocks resolve as SimuRail couplers");

        first.connector().setSimurailCouplerReference(reference(first.body(), first.coupler()));
        second.connector().setSimurailCouplerReference(reference(second.body(), second.coupler()));
        first.connector().setSimurailCouplingEnabled(true);
        second.connector().setSimurailCouplingEnabled(true);
        first.coupler().setCouplerPartner(second.coupler().getBlockPos());
        check(first.coupler().getCouplerPartner().equals(second.coupler().getBlockPos())
                        && second.coupler().getCouplerPartner().equals(first.coupler().getBlockPos()),
                "SimuRail stores reciprocal partner coordinates across physical bodies");

        helper.startSequence()
                .thenWaitUntil(() -> {
                    first.coupler().sable$physicsTick(first.body(), RigidBodyHandle.of(first.body()), .05);
                    second.coupler().sable$physicsTick(second.body(), RigidBodyHandle.of(second.body()), .05);
                    helper.assertTrue(first.coupler().hasCouplerJoint() || second.coupler().hasCouplerJoint(),
                            "waiting for the actual cross-body SimuRail joint");
                })
                .thenWaitUntil(() -> helper.assertTrue(BpHose.peer(first.connector()) == second.connector()
                                && BpHose.peer(second.connector()) == first.connector()
                                && first.connector().automaticCouplingLinked()
                                && second.connector().automaticCouplingLinked(),
                        "paired connectors auto-join after the physical coupler joint"))
                .thenExecute(() -> {
                    check(first.connector().getLink(PneumaticEndpointBlock.getFront(first.connector().getBlockState()))
                                    .matches(second.connector()),
                            "automatic BP link stores the cross-Sable peer identity");
                    first.coupler().removeCouplerJoint();
                    second.coupler().removeCouplerJoint();
                    first.coupler().removeCouplerPartner();
                    second.coupler().removeCouplerPartner();
                })
                .thenWaitUntil(() -> helper.assertTrue(BpHose.peer(first.connector()) == null
                                && BpHose.peer(second.connector()) == null
                                && !first.connector().automaticCouplingLinked()
                                && !second.connector().automaticCouplingLinked(),
                        "automatic BP link releases when the mechanical coupler separates"))
                .thenExecute(() -> {
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level)
                            .removeSubLevel(first.body(), dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level)
                            .removeSubLevel(second.body(), dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
                    System.out.println("RAILBRAKES_CROSS_SABLE_HOSE_LINK_VERIFIED coupled=auto_join uncoupled=auto_release");
                }).thenSucceed();
    }

    private static Car makeCar(GameTestHelper helper, int x, Direction facing) {
        ServerSubLevel body = CouplingSmoke.body(helper, x);
        var plot = body.getPlot().getEmbeddedLevelAccessor();
        for (int support = 0; support <= 5; support++) {
            plot.setBlock(new BlockPos(support, -1, 0), Blocks.IRON_BLOCK.defaultBlockState(), 3);
        }
        BlockPos hookPosition = new BlockPos(4, 0, 0);
        var hookBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:automatic_coupler"));
        plot.setBlock(hookPosition, hookBlock.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing), 3);
        var coupler = (AutomaticCouplerBlockEntity) plot.getBlockEntity(hookPosition);
        coupler.setCouplerType(SimurailCouplers.KNUCKLE);

        BlockPos connectorPosition = new BlockPos(5, 0, 0);
        var connectorBlock = (BpConnectorBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:bp_connector"));
        plot.setBlock(connectorPosition, connectorBlock.defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING, facing)
                .setValue(BpConnectorBlock.OPEN, true), 3);
        var connector = (BpConnectorBlockEntity) plot.getBlockEntity(connectorPosition);
        return new Car(body, coupler, connector);
    }

    private static BpConnectorBlockEntity.SimurailCouplerReference reference(
            ServerSubLevel body, AutomaticCouplerBlockEntity coupler) {
        var containing = Sable.HELPER.getContaining(coupler);
        return new BpConnectorBlockEntity.SimurailCouplerReference(coupler.getBlockPos(),
                containing == null ? body.getUniqueId() : containing.getUniqueId());
    }
}
