package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Regression for model offsets crossing the old half-block topology boundary. */
@GameTestHolder("bp_offset_audit") @PrefixGameTestTemplate(false)
public class BpOffsetAudit {
    private static void check(boolean ok, String message) {
        if (!ok) throw new GameTestAssertException(message);
    }

    @GameTest(template="empty", timeoutTicks=100)
    public static void direct_connections(GameTestHelper h) {
        verify(h, false);
    }

    @GameTest(template="empty", timeoutTicks=100)
    public static void pipe_connections(GameTestHelper h) {
        verify(h, true);
    }

    @GameTest(template="empty", timeoutTicks=100)
    public static void pressure_ticks_on_sable_body(GameTestHelper h) {
        var body = CouplingSmoke.body(h, 10);
        // GameTest structures start near the void floor; allow a freely falling fixture to survive.
        body.logicalPose().position().add(0, 128, 0);
        body.updateLastPose();
        RailBrakesIntegrationSmoke.retain(body);
        var world = body.getPlot().getEmbeddedLevelAccessor();
        // Keep the fixtures on one connected body instead of letting Sable split them.
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
            world.setBlock(new BlockPos(x, -1, z), Blocks.STONE.defaultBlockState(), 3);
        List<BpConnectorBlockEntity> connectors = new ArrayList<>();
        List<AirBrakeBlockEntity> hosts = new ArrayList<>();
        List<AirBrakeBlockEntity> remotes = new ArrayList<>();
        try {
            for (String prefix : List.of("", "full_copycat_", "half_copycat_")) {
                for (String length : List.of("", "medium_", "short_")) {
                    int i = connectors.size();
                    var pos = new BlockPos(2 + i % 3 * 5, 0, 2 + i / 3 * 5);
                    var state = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:" + prefix + length + "bp_connector"))
                            .defaultBlockState().setValue(PneumaticEndpointBlock.FACING, Direction.NORTH).setValue(BpConnectorBlock.OPEN, false);
                    var air = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:c_air_ci")).defaultBlockState();
                    world.setBlock(pos, state, 3);
                    world.setBlock(pos.south(), air, 3);
                    world.setBlock(pos.north(), air, 3);
                    var connector = (BpConnectorBlockEntity) world.getBlockEntity(pos);
                    var host = (AirBrakeBlockEntity) world.getBlockEntity(pos.south());
                    var remote = (AirBrakeBlockEntity) world.getBlockEntity(pos.north());
                    connector.onLoad(); host.onLoad(); remote.onLoad();
                    var player=net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),new com.mojang.authlib.GameProfile(new java.util.UUID(2,i+1),"bp_sable"));
                    var point=body.logicalPose().transformPosition(connector.getBlockPos().getCenter());
                    player.setPos(point.x,point.y,point.z);
                    var menu=new cn.wanggong.railbrakes.menu.BpConnectorMenu(1,player.getInventory(),connector);
                    check(menu.setOffset(player,2,192),"Sable menu accepts local offset after world reach check");
                    // A hidden hose replaces the direct front neighbour on every variant.
                    world.removeBlock(pos.north(),false);
                    world.setBlock(pos.north(2),air,3);
                    remote=(AirBrakeBlockEntity)world.getBlockEntity(pos.north(2));remote.onLoad();
                    var cr=connector.endpointReference();var rr=remote.endpointReference();
                    connector.setLink(Direction.NORTH,new PneumaticEndpointBlockEntity.EndpointReference(rr.pos(),rr.subLevelId(),10,false,true));
                    remote.setLink(Direction.SOUTH,new PneumaticEndpointBlockEntity.EndpointReference(cr.pos(),cr.subLevelId(),10,false,true));
                    host.applyBaseState(0, 500, 0, 500);
                    remote.applyBaseState(0, 0, 0, 0);
                    connectors.add(connector); hosts.add(host); remotes.add(remote);
                }
            }
        } catch (RuntimeException | AssertionError failure) {
            RailBrakesIntegrationSmoke.remove(h, List.of(body));
            throw failure;
        }
        h.runAfterDelay(5, () -> {
            try {
                for (int i = 0; i < connectors.size(); i++) {
                    check(remotes.get(i).getBpPressure() == 0, "closed valve isolates actual BP " + i);
                    var connector = connectors.get(i);
                    connector.getLevel().setBlock(connector.getBlockPos(), connector.getBlockState().setValue(BpConnectorBlock.OPEN, true), 3);
                    check(connector.isValveOpen(), "Sable fixture valve opened " + i);
                    check(PneumaticLinkManager.findAirEndpoints(hosts.get(i), Direction.NORTH).contains(remotes.get(i)), "Sable open route " + i);
                }
            } catch (RuntimeException | AssertionError failure) {
                RailBrakesIntegrationSmoke.remove(h, List.of(body));
                throw failure;
            }
        });
        h.runAfterDelay(15, () -> {
            try {
                for (int i = 0; i < connectors.size(); i++) {
                    check(remotes.get(i).getBpPressure() > 0, "open offset valve passes actual BP " + i);
                    check(hosts.get(i).getBpPressure() < 500, "host supplies actual BP " + i);
                    check(!connectors.get(i).hasOpenUncoupledValve(), "connected valve does not leak " + i);
                }
                System.out.println("BP_OFFSET_PRESSURE_VERIFIED variants=9 sable_body offset=3m hidden_hoses menu_world_reach closed_isolates open_passes");
            } finally {
                RailBrakesIntegrationSmoke.remove(h, List.of(body));
            }
            h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void hidden_hose_and_position_menu(GameTestHelper h) {
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(3,3,3));
        var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:bp_connector")).defaultBlockState().setValue(BpConnectorBlock.OPEN,true);
        level.setBlock(pos,state,3);level.setBlock(pos.north(3),state,3);
        var a=(BpConnectorBlockEntity)level.getBlockEntity(pos);var b=(BpConnectorBlockEntity)level.getBlockEntity(pos.north(3));a.onLoad();b.onLoad();
        var player=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"bp_position"));
        player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+2);
        try {
            var hiddenItem=cn.wanggong.railbrakes.registry.ModItems.HIDDEN_BRAKE_PIPE.get();
            check(hiddenItem.getBlock()==cn.wanggong.railbrakes.registry.ModBlocks.BRAKE_PIPE.get(),"hidden tool places ordinary pipe blocks");
            check(hiddenItem.getDescriptionId().equals("item.railbrakes.hidden_brake_pipe"),"hidden tool retains its own translated name");
            check(hiddenItem.getBlock().asItem()==cn.wanggong.railbrakes.registry.ModItems.BRAKE_PIPE.get(),"ordinary pipe retains its normal drop item");
            var menu=new cn.wanggong.railbrakes.menu.BpConnectorMenu(7,player.getInventory(),a);
            check(menu.setOffset(player,0,192),"menu accepts +3m");check(menu.setOffset(player,1,-192),"menu accepts -3m");
            check(!menu.setOffset(player,0,193)&&!menu.setOffset(player,3,0),"menu rejects range and axis");
            check(a.offsetX()==192&&a.offsetY()==-192,"saved offsets are independent");
            player.setPos(pos.getX()+100,pos.getY(),pos.getZ());check(!menu.setOffset(player,0,0),"distant menu writes rejected");
            player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+2);a.setPositionOffset(0,0,0);
            PneumaticLinkManager.selectOrLink(player,a,Direction.NORTH,false,true);
            PneumaticLinkManager.selectOrLink(player,b,Direction.SOUTH,false,true);
            check(a.getLink(Direction.NORTH).hidden()&&b.getLink(Direction.SOUTH).hidden(),"both hose ends remember hidden style");
            check(!a.getLink(Direction.NORTH).linear()&&a.hasValidLink(Direction.NORTH),"hidden hose is ordinary flexible connected hose");
            var tag=a.saveWithFullMetadata(level.registryAccess());
            var loaded=(BpConnectorBlockEntity)BlockEntity.loadStatic(pos,state,tag,level.registryAccess());
            check(loaded.getLink(Direction.NORTH).hidden(),"hidden style survives NBT");
            tag.getCompound("pneumatic_links").getCompound("north").remove("hidden");
            loaded.loadWithComponents(tag,level.registryAccess());check(!loaded.getLink(Direction.NORTH).hidden(),"old hoses remain visible");
            check(PneumaticLinkManager.cutAt(a,Direction.NORTH)&&b.getLink(Direction.SOUTH)==null,"cut removes both hidden ends");
            System.out.println("BP_EDITOR_HIDDEN_VERIFIED range permission reciprocal reload legacy cut");
        } finally {level.removeBlock(pos,false);level.removeBlock(pos.north(3),false);}
        h.succeed();
    }

    private static void verify(GameTestHelper h, boolean pipes) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4,3,4));
        int cases = 0;
        for (String prefix : List.of("", "full_copycat_", "half_copycat_")) {
            for (String length : List.of("", "medium_", "short_")) {
                String id = prefix + length + "bp_connector";
                for (Direction front : List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
                    Direction back = front.getOpposite();
                    var hostPos = pos.relative(back, pipes ? 2 : 1);
                    var remotePos = pos.relative(front, pipes ? 2 : 1);
                    var connectorState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:" + id))
                            .defaultBlockState().setValue(PneumaticEndpointBlock.FACING, front).setValue(BpConnectorBlock.OPEN, true);
                    var airState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:c_air_ci"))
                            .defaultBlockState().setValue(PneumaticEndpointBlock.FACING, front);
                    level.setBlock(pos, connectorState, 3);
                    level.setBlock(hostPos, airState, 3);
                    level.setBlock(remotePos, airState, 3);
                    if (pipes) {
                        var pipe = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:brake_pipe")).defaultBlockState();
                        level.setBlock(pos.relative(front), pipe, 3);
                        level.setBlock(pos.relative(back), pipe, 3);
                    }
                    var connector = (BpConnectorBlockEntity) level.getBlockEntity(pos);
                    var host = (AirBrakeBlockEntity) level.getBlockEntity(hostPos);
                    var remote = (AirBrakeBlockEntity) level.getBlockEntity(remotePos);
                    check(connector != null && host != null && remote != null, "fixture registries " + id);
                    connector.onLoad(); host.onLoad(); remote.onLoad();
                    if (connector instanceof CopycatBpConnectorBlockEntity copycat)
                        copycat.setCamouflage(Blocks.STONE.defaultBlockState(), Blocks.STONE.asItem().getDefaultInstance());
                    try {
                        Vec3 originalPort = PneumaticEndpointBlock.cablePortPosition(connector, front);
                        // Repeated inward/outward motion, boundary values, vertical and diagonal offsets.
                        List<BlockPos> offsets = new ArrayList<>();
                        for (int amount : new int[]{0,31,32,33,64,128,191,192,33,31,0,-31,-32,-33,-64,-128,-191,-192,0})
                            offsets.add(new BlockPos(back.getStepX()*amount, 0, back.getStepZ()*amount));
                        offsets.addAll(List.of(new BlockPos(0,64,0), new BlockPos(0,-64,0),
                                new BlockPos(192,192,192), new BlockPos(-192,-192,-192)));
                        for (BlockPos offset : offsets) {
                            connector.setPositionOffset(offset.getX(), offset.getY(), offset.getZ());
                            String context = id + " " + front + " pipes=" + pipes + " offset=" + offset;
                            check(PneumaticEndpointBlock.connectedNeighbourPos(connector, front).equals(pos.relative(front)), "front anchor " + context);
                            check(PneumaticEndpointBlock.connectedNeighbourPos(connector, back).equals(pos.relative(back)), "rear anchor " + context);
                            check(PneumaticEndpointBlock.cablePortPosition(connector, front)
                                    .distanceTo(originalPort.add(connector.positionOffset())) < 1e-8, "visual hose offset " + context);
                            check(connector.hasPneumaticNeighbour(front) && connector.hasPneumaticNeighbour(back), "physical neighbours " + context);
                            check(!connector.hasOpenUncoupledValve(), "connected valve must not vent " + context);
                            check(PneumaticLinkManager.findAirEndpoints(host, front).contains(remote), "forward open " + context);
                            check(PneumaticLinkManager.findAirEndpoints(remote, back).contains(host), "reverse open " + context);
                            if (!pipes) check(PneumaticLinkManager.findAdjacentAir(connector, back) == host, "adjacent air " + context);
                            level.setBlock(pos, connectorState.setValue(BpConnectorBlock.OPEN, false), 3);
                            check(!PneumaticLinkManager.findAirEndpoints(host, front).contains(remote), "forward closed " + context);
                            check(!PneumaticLinkManager.findAirEndpoints(remote, back).contains(host), "reverse closed " + context);
                            check(!connector.hasOpenUncoupledValve(), "closed valve must not vent " + context);
                            level.setBlock(pos, connectorState, 3);
                            check(PneumaticLinkManager.findAirEndpoints(host, front).contains(remote), "reopened " + context);
                            cases++;
                        }
                        connector.setPositionOffset(back.getStepX()*192, 0, back.getStepZ()*192);
                        var saved = connector.saveWithFullMetadata(level.registryAccess());
                        var loaded = (BpConnectorBlockEntity) BlockEntity.loadStatic(pos, connectorState, saved, level.registryAccess());
                        check(loaded != null && loaded.positionOffset().equals(connector.positionOffset()), "offset NBT preserved " + id);
                        level.removeBlockEntity(pos);
                        level.setBlockEntity(loaded); loaded.onLoad(); connector = loaded;
                        check(PneumaticLinkManager.findAirEndpoints(host, front).contains(remote), "reloaded forward " + id);
                        check(PneumaticLinkManager.findAirEndpoints(remote, back).contains(host), "reloaded reverse " + id);

                        // Explicit hose references continue to resolve independently of model position.
                        connector.setLink(front, remote.endpointReference()); remote.setLink(back, connector.endpointReference());
                        connector.setLink(back, host.endpointReference()); host.setLink(front, connector.endpointReference());
                        check(connector.hasValidLink(front) && connector.hasValidLink(back), "saved hose references " + id);
                        if (pipes) {
                            level.removeBlock(pos.relative(front), false);
                            level.removeBlock(pos.relative(back), false);
                        }
                        check(PneumaticLinkManager.findAirEndpoints(host, front).contains(remote), "explicit hose routing " + id);
                        PneumaticLinkManager.unlinkAll(connector);
                        level.removeBlock(remotePos, false);
                        check(!connector.hasPneumaticNeighbour(front), "empty front cannot connect to self " + id);
                        check(connector.hasOpenUncoupledValve(), "open empty front must vent " + id);
                        level.setBlock(pos, connectorState.setValue(BpConnectorBlock.OPEN, false), 3);
                        check(!connector.hasOpenUncoupledValve(), "closed empty front must not vent " + id);
                        level.setBlock(pos, connectorState, 3);
                        level.setBlock(pos.relative(front), connectorState.setValue(BpConnectorBlock.OPEN, false), 3);
                        check(connector.hasPneumaticNeighbour(front) && !connector.hasOpenUncoupledValve(), "closed neighbour remains physically connected " + id);
                    } finally {
                        level.removeBlock(pos, false);
                        level.removeBlock(hostPos, false);
                        level.removeBlock(remotePos, false);
                        level.removeBlock(pos.relative(front), false);
                        level.removeBlock(pos.relative(back), false);
                    }
                }
                System.out.println("BP_OFFSET_FIXED_VERIFIED " + id + " pipes=" + pipes + " four_facings valves leaks hoses reload");
            }
        }
        System.out.println("BP_OFFSET_REGRESSION_COMPLETE variants=9 pipes=" + pipes + " offset_cases=" + cases);
        h.succeed();
    }

    @GameTest(template="empty", timeoutTicks=60)
    public static void brake_pipe_item_links_brake_cylinders(GameTestHelper h) {
        var level = h.getLevel();
        var firstPos = h.absolutePos(new BlockPos(3, 3, 3));
        var secondPos = h.absolutePos(new BlockPos(7, 3, 3));
        var block = (PneumaticEndpointBlock) BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("railbrakes:c_air_ci"));
        var firstState = block.defaultBlockState().setValue(PneumaticEndpointBlock.FACING, Direction.NORTH);
        var secondState = block.defaultBlockState().setValue(PneumaticEndpointBlock.FACING, Direction.SOUTH);
        level.setBlock(firstPos, firstState, 3);
        level.setBlock(secondPos, secondState, 3);
        var first = (PneumaticEndpointBlockEntity) level.getBlockEntity(firstPos);
        var second = (PneumaticEndpointBlockEntity) level.getBlockEntity(secondPos);
        first.onLoad();
        second.onLoad();

        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "bp_endpoint_link"));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                cn.wanggong.railbrakes.registry.ModItems.BRAKE_PIPE.get().getDefaultInstance());
        var firstHit = new net.minecraft.world.phys.BlockHitResult(
                Vec3.atCenterOf(firstPos), Direction.NORTH, firstPos, false);
        var secondHit = new net.minecraft.world.phys.BlockHitResult(
                Vec3.atCenterOf(secondPos), Direction.SOUTH, secondPos, false);

        check(block.interactWithHoseItem(level, firstPos, player,
                net.minecraft.world.InteractionHand.MAIN_HAND, firstHit).consumesAction(),
                "first brake-cylinder port accepts the hose item");
        check(block.interactWithHoseItem(level, secondPos, player,
                net.minecraft.world.InteractionHand.MAIN_HAND, secondHit).consumesAction(),
                "second brake-cylinder port accepts the hose item");
        check(first.getLink(Direction.NORTH) != null && first.getLink(Direction.NORTH).matches(second),
                "first brake cylinder stores its reciprocal BP link");
        check(second.getLink(Direction.SOUTH) != null && second.getLink(Direction.SOUTH).matches(first),
                "second brake cylinder stores its reciprocal BP link");
        System.out.println("BP_ENDPOINT_ITEM_LINK_VERIFIED brake_cylinders=2 reciprocal=true");
        h.succeed();
    }
}
