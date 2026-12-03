package com.shanhaii.couplingsmoke;

import com.mojang.authlib.GameProfile;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.cab.*;
import com.shanhaii.omiyadashpanels.controls.*;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.*;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class CabSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void seated_ownership_and_persistence(GameTestHelper helper) throws Exception {
        var level = helper.getLevel(); var body = CouplingSmoke.body(helper, 2); var other = CouplingSmoke.body(helper, 8);
        var front = panel(body, 0); var rear = panel(body, 1); var foreign = panel(other, 0);
        var power = CouplingSmoke.module(front, ReverserModules.M_THROTTLE_CONTROLLER.get(), "power", 0);
        var rearPower = CouplingSmoke.module(rear, ReverserModules.M_THROTTLE_CONTROLLER.get(), "power", 0);
        var controller=CouplingSmoke.module(front,ReverserModules.TRAIN_CONTROL.get(),"master",6);
        ((ModuleBindings)(Object)controller).controls$bindings().get("open_gui").set(71);
        ((ModuleBindings) (Object) power).controls$bindings().get("increase").set(65);
        ((ModuleBindings) (Object) rearPower).controls$bindings().get("increase").set(65);
        var accessor = body.getPlot().getEmbeddedLevelAccessor();
        accessor.setBlock(new BlockPos(2, 0, 0), net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:white_seat")).defaultBlockState(), 3);
        BlockPos seatPos = front.getBlockPos().offset(2, 0, 0);
        var bindings = CabBindings.get(level);
        bindings.remove(seatPos); // A reused test plot must not inherit prior smoke-world cab configuration.
        check(bindings.bind(level, seatPos, front.getBlockPos()), "seat binds to a physical panel");
        check(!bindings.bind(level, seatPos, foreign.getBlockPos()), "cross-body seat binding rejected");
        var cab = bindings.at(seatPos); String key = cab.panels.getFirst().id() + "/" + ((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object) power).moduleId();
        UUID realBody = cab.body; cab.body = UUID.randomUUID();
        check(bindings.at(seatPos) == null, "recycled plot coordinates cannot claim a previous body's cab");
        cab.body = realBody;
        cab.layout.put(key, new CabBindings.Widget(.75, .2, 1.4, false));
        var loaded = CabBindings.load(bindings.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        check(loaded.at(seatPos).layout.equals(cab.layout) && loaded.at(seatPos).panels.equals(cab.panels), "cab identity, panel identity and HUD survive restart");
        var fake = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "CabConnection"));
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "CabDriver"), net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = fake.connection;
        SeatEntity seat = new SeatEntity(level); seat.setPos(seatPos.getX() + .5, seatPos.getY(), seatPos.getZ() + .5);
        level.addFreshEntity(seat); player.startRiding(seat, true);
        try {
            check(seatPos.equals(CabBindings.occupiedSeat(player)), "actual ridden seat resolved without player feet");
            ControlSessions.pollSeat(player);
            ControlSessions.receive(player, new ControlPackets.Frame(new int[]{65}, List.of(), false));
            var tick = new ServerTickEvent.Post(() -> true, level.getServer()); ControlSessions.tick(tick);
            check(power.getPosition() == 1 && rearPower.getPosition() == 0, "only explicitly bound panels receive seated keys: front="
                    + power.getPosition() + " rear=" + rearPower.getPosition() + " source=" + ControlSessions.isActiveSource(power)
                    + " seat=" + CabBindings.occupiedSeat(player) + " alive=" + player.isAlive() + " mode=" + player.gameMode.getGameModeForPlayer());
            check(ControlSessions.isActiveSource(power) && !ControlSessions.isActiveSource(rearPower), "total controller uses active cab only");
            check(ControlSessions.authorizesPanel(player,controller),"seated GUI access authorized for bound controller");
            ControlSessions.receive(player,new ControlPackets.Frame(new int[]{71},List.of(),false));ControlSessions.tick(tick);
            var monitor=com.shanhaii.dashpanels.reverser.content.TrainControlMonitor.class;var sessionsField=monitor.getDeclaredField("SESSIONS");sessionsField.setAccessible(true);
            var sessions=(Map<?,?>)sessionsField.get(null);var session=sessions.get(player.getUUID());check(session!=null,"GUI key opens a real server monitor session");
            ControlAdapters.apply(controller,player,Map.of("open_gui",1F),Map.of("open_gui",1F),true);
            check(sessions.get(player.getUUID())==session,"holding GUI key cannot reopen the session");
            var tokenField=session.getClass().getDeclaredField("token");tokenField.setAccessible(true);var token=(UUID)tokenField.get(session);
            cab.editors.add(player.getUUID());com.shanhaii.dashpanels.reverser.content.CouplingControls.command(power,0);
            com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.tick(level);
            var params=new com.shanhaii.dashpanels.reverser.content.TrainControlModule.VehicleParameters("T970","GUI 保存","司机","blue","power","","","",12000,50,"renamed-master");
            var vehicle=new com.shanhaii.dashpanels.reverser.traction.TractionSettings(false,90000,5000,5000,900,50,2,2);
            com.shanhaii.dashpanels.reverser.content.TrainControlMonitor.vehicle(player,new com.shanhaii.dashpanels.reverser.traction.TractionPackets.Edit(token,controller.tractionRevision(),true,false,vehicle,params));
            check(controller.vehicleParameters().equals(params)&&controller.traction().equals(vehicle)&&front.getModule("renamed-master")==controller,"authorized GUI packet saves business/physics settings and rename atomically");
            cab.editors.remove(player.getUUID());
            ControlSessions.saveLayout(player, new CabPackets.Layout(UUID.randomUUID(), Map.of()));
            check(cab.layout.containsKey(key), "foreign cab layout token rejected");
            ControlSessions.saveLayout(player, new CabPackets.Layout(cab.id, Map.of(key, new CabBindings.Widget(Double.NaN, 4, 99, true), "foreign", new CabBindings.Widget(0,0,1,false))));
            var personal=cab.personalLayouts.get(player.getUUID());
            check(personal.size()==1&&personal.get(key).y()==1&&personal.get(key).scale()==3,"personal layout bounds and module authorization enforced");
            check(cab.layout.get(key).y()==.2,"personal changes do not overwrite shared layout");
            ControlSessions.saveLayout(player,new CabPackets.Layout(cab.id,Map.of(),true,cab.layoutRevision));
            check(cab.layout.containsKey(key),"non-editor cannot change shared layout");
            cab.editors.add(player.getUUID());
            ControlSessions.saveLayout(player,new CabPackets.Layout(cab.id,Map.of(key,new CabBindings.Widget(.4,.3,1,false)),true,cab.layoutRevision));
            check(cab.layout.get(key).x()==.4&&cab.layoutRevision==1,"authorized shared edit advances revision");
            ControlSessions.saveLayout(player,new CabPackets.Layout(cab.id,Map.of(),true,0));
            check(cab.layout.containsKey(key),"stale shared edit rejected");
            String orphan=cab.panels.getFirst().id()+"/"+UUID.randomUUID();
            cab.layout.put(orphan,new CabBindings.Widget(.1,.2,1,false));
            ControlSessions.saveLayout(player,new CabPackets.Layout(cab.id,Map.of(key,cab.layout.get(key))));
            check(cab.layout.containsKey(orphan)&&!cab.layoutFor(player.getUUID()).containsKey(orphan),"personal deletion suppresses an inherited orphan without changing shared layout");
            var restoredCab=CabBindings.load(bindings.save(new CompoundTag(),level.registryAccess()),level.registryAccess()).at(seatPos);
            check(!restoredCab.layoutFor(player.getUUID()).containsKey(orphan)&&restoredCab.layout.containsKey(orphan),"orphan dismissal survives save/reload");
            UUID otherDriver=UUID.randomUUID();cab.personalLayouts.put(otherDriver,new LinkedHashMap<>(cab.layout));
            ControlSessions.saveLayout(player,new CabPackets.Layout(cab.id,Map.of(key,cab.layout.get(key)),true,cab.layoutRevision));
            check(!cab.layout.containsKey(orphan)&&!cab.layoutFor(otherDriver).containsKey(orphan),"shared orphan deletion cannot reappear from old merged personal drafts");
            check(cab.layoutFor(player.getUUID()).containsKey(key),"cleanup retains live controls");
            var stable=((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)power).moduleId();
            power.setName("renamed_power");
            check(stable.equals(((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)power).moduleId()),"rename keeps widget identity");
            var saved=new CompoundTag();power.saveData(saved,level.registryAccess());
            var restored=ReverserModules.M_THROTTLE_CONTROLLER.get().create(0,0);restored.setParentBE(front);restored.loadData(saved,level.registryAccess());
            check(stable.equals(((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)restored).moduleId()),"module identity survives reload");
            ControlSessions.receive(player, new ControlPackets.Frame(new int[0], List.of(), true));
            ControlSessions.pollSeat(player);
            check(!ControlSessions.isActiveSource(power), "explicit exit does not instantly reactivate the occupied seat");
            player.stopRiding(); ControlSessions.pollSeat(player); player.startRiding(seat, true); ControlSessions.pollSeat(player);
            check(ControlSessions.isActiveSource(power), "dismount and remount rearm the seat");
            player.stopRiding(); ControlSessions.tick(tick);
            check(!ControlSessions.authorizesPanel(player,controller),"dismount revokes GUI seat authorization");
            check(!ControlSessions.isActiveSource(power), "dismount revokes control source ownership");
            var transform = new dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform(
                    seatPos, seatPos.offset(0, 5, 0), 0, net.minecraft.world.level.block.Rotation.CLOCKWISE_90, level);
            CabBindings.remapAssembly(level, transform, List.of(seatPos, front.getBlockPos()));
            var moved = bindings.at(transform.apply(seatPos));
            check(moved != null && moved.id.equals(cab.id) && moved.panels.getFirst().pos().equals(transform.apply(front.getBlockPos()))
                    && moved.layout.equals(cab.layout), "assembly rotation relocates both references while preserving HUD identity");
            bindings.remove(moved.seat);
        } finally {
            ControlSessions.logout(new PlayerEvent.PlayerLoggedOutEvent(player)); seat.discard(); bindings.remove(seatPos);
        }
        helper.succeed();
    }
}
