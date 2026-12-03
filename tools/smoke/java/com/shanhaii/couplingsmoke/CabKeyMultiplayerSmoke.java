package com.shanhaii.couplingsmoke;

import com.mojang.authlib.GameProfile;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.cab.SeatBindingCableItem;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelBlocks;
import moth.boxxed.panels.network.packet.SelectedModulePacket;
import moth.boxxed.panels.network.packet.DefaultModuleUpdatePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import java.util.*;

/** Dedicated-server regressions: independent players, actual selection packets and cable events. */
@GameTestHolder("cab_scope_smoke")
@PrefixGameTestTemplate(false)
public class CabKeyMultiplayerSmoke {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static FakePlayer player(ServerLevel level, String name, BlockPos pos) {
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), name));
        player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        return player;
    }
    private static AbstractPanelBlockEntity panel(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, PanelBlocks.CONTROL_PANEL.get().defaultBlockState());
        var panel = (AbstractPanelBlockEntity) level.getBlockEntity(pos); panel.init(); return panel;
    }
    private static BlockHitResult hit(BlockPos pos) { return new BlockHitResult(pos.getCenter(), Direction.UP, pos, false); }
    private static ItemInteractionResult insert(AbstractPanelBlockEntity panel, FakePlayer player, ItemStack key) {
        return panel.onItemUse(key, panel.getBlockState(), player.level(), panel.getBlockPos(), player, hit(panel.getBlockPos()));
    }
    private static ItemStack takeKey(FakePlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            if (player.getInventory().getItem(i).is(ReverserItems.KEYED_REVERSER_KEY.get())) return player.getInventory().removeItem(i, 1);
        throw new AssertionError("server did not return a key");
    }
    private static void access(ServerLevel level, Module module, CabOutputAuthority.Access access) {
        CabOutputAuthority.commit(level, Map.of(module, access), Set.of(), Set.of(), Set.of());
    }
    @GameTest(template="empty", timeoutTicks=100)
    public static void standby_key_lifecycle_and_remote_lock(GameTestHelper h) {
        var level=h.getLevel(); var pos=h.absolutePos(new BlockPos(1,2,1)); var panel=panel(level,pos);
        var keyModule=CouplingSmoke.module(panel,ReverserModules.KEYED_REVERSER.get(),"key",0);
        var player=player(level,"StandbyKey",pos); panel.setSelectedModule(player,Vec3.ZERO,"key");
        access(level,keyModule,CabOutputAuthority.Access.STANDBY);
        try {
            check(TrainControlNetwork.locked(keyModule),"standby still locks direction commands");
            var blank=new ItemStack(ReverserItems.KEYED_REVERSER_KEY.get());
            check(insert(panel,player,blank)==ItemInteractionResult.SUCCESS && blank.isEmpty(),"neutral standby lock must allow first key binding");
            var key=takeKey(player); var spare=key.copy();
            check(insert(panel,player,key)==ItemInteractionResult.SUCCESS && key.isEmpty() && !keyModule.isEmpty(),"neutral standby lock must accept its bound key");
            check(!CabOutputAuthority.outputAllowed(keyModule) && TrainControlNetwork.locked(keyModule),"inserting a key must not grant driving authority");
            var direction=new CompoundTag();direction.putInt("position",1);
            var update=new DefaultModuleUpdatePacket(pos,"key",direction);
            update.handle(new ServerPayloadContext(player.connection,DefaultModuleUpdatePacket.TYPE.id()));
            check(keyModule.getPosition()==0,"real hold-update packet still cannot change standby direction");
            var other=player(level,"OtherDriver",pos); panel.setSelectedModule(other,Vec3.ZERO,"key");
            check(insert(panel,other,spare)!=ItemInteractionResult.SUCCESS && spare.getCount()==1,"another player cannot insert a second key into an occupied lock");
            player.setShiftKeyDown(true);
            check(panel.onUse(panel.getBlockState(),level,pos,player,hit(pos)).consumesAction() && keyModule.isEmpty(),"neutral standby key can be removed");
            var extracted=takeKey(player); player.setShiftKeyDown(false);
            access(level,keyModule,CabOutputAuthority.Access.REMOTE);
            check(insert(panel,player,extracted)!=ItemInteractionResult.SUCCESS && extracted.getCount()==1 && keyModule.isEmpty(),"remote controlled end must retain its lock");
            System.out.println("CAB_KEY_STANDBY_VERIFIED binding insertion extraction duplicate remote_lock output_gate");
        } finally { CabOutputAuthority.forget(level); level.removeBlock(pos,false); }
        h.succeed();
    }
    @GameTest(template="empty", timeoutTicks=100)
    public static void delayed_selection_keeps_per_player_target(GameTestHelper h) {
        var level=h.getLevel(); var pos=h.absolutePos(new BlockPos(1,2,1)); var panel=panel(level,pos);
        verifyDelayedSelection(level,panel);
        level.removeBlock(pos,false);
        var body=CouplingSmoke.body(h,2);
        try {
            var physical=(AbstractPanelBlockEntity)body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(BlockPos.ZERO);
            physical.init();verifyDelayedSelection(level,physical);
        } finally {
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
        System.out.println("CAB_KEY_SELECTION_VERIFIED world_and_sable delayed_rotation two_players multiple_locks invalid_hit");
        h.succeed();
    }
    private static void verifyDelayedSelection(ServerLevel level,AbstractPanelBlockEntity panel) {
        var pos=panel.getBlockPos();
        var first=CouplingSmoke.module(panel,ReverserModules.KEYED_REVERSER.get(),"first",0);
        var second=CouplingSmoke.module(panel,ReverserModules.KEYED_REVERSER.get(),"second",8);
        var a=player(level,"SelectionA",pos); var b=player(level,"SelectionB",pos);
        var world=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.projectOutOfSubLevel(level,pos.getCenter());
        a.setPos(world.x,world.y,world.z);b.setPos(world.x,world.y,world.z);
        // Player rotation is newer than the selection ray: a normal network/moving-body race.
        check(PanelGeometry.serverHit(a,first)==null,"fixture look must miss the tiny lock");
        select(a,first,first.getVoxelShape().bounds().getCenter());
        select(b,second,second.getVoxelShape().bounds().getCenter());
        check("first".equals(panel.getSelectedModule(a)) && "second".equals(panel.getSelectedModule(b)),"delayed valid local hits remain isolated by player UUID");
        var blankA=new ItemStack(ReverserItems.KEYED_REVERSER_KEY.get());
        var blankB=new ItemStack(ReverserItems.KEYED_REVERSER_KEY.get());
        check(insert(panel,a,blankA)==ItemInteractionResult.SUCCESS && insert(panel,b,blankB)==ItemInteractionResult.SUCCESS,"each player binds the intended lock on a multi-lock panel");
        check(insert(panel,a,takeKey(a))==ItemInteractionResult.SUCCESS && insert(panel,b,takeKey(b))==ItemInteractionResult.SUCCESS,"both bound keys insert independently");
        select(a,second,new Vec3(100,100,100));
        check(panel.getSelectedModule(a).isEmpty(),"fabricated local hit is rejected");
        select(a,first,new Vec3(Double.NaN,0,0));
        check(panel.getSelectedModule(a).isEmpty(),"nonfinite local hit is rejected");
        a.setPos(world.x+100,world.y,world.z);
        select(a,first,first.getVoxelShape().bounds().getCenter());
        check(panel.getSelectedModule(a).isEmpty(),"out-of-reach selection is rejected");
    }
    private static void select(FakePlayer player,Module module,Vec3 local) {
        var packet=new SelectedModulePacket(module.getName(),Optional.of(local.add(module.getPos().x/16.0,0,module.getPos().y/16.0)),module.getParentPos());
        packet.handle(new ServerPayloadContext(player.connection,SelectedModulePacket.TYPE.id()));
    }
    private static void seat(ServerLevel level,BlockPos pos) {
        level.setBlockAndUpdate(pos,net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:white_seat")).defaultBlockState());
    }
    private static void cable(FakePlayer player,BlockPos pos) {
        player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(ReverserItems.SEAT_BINDING_CABLE.get()));
        SeatBindingCableItem.interact(new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,pos,hit(pos)));
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void cable_players_logout_and_reload(GameTestHelper h) {
        var level=h.getLevel();var data=CabBindings.get(level);
        var a=h.absolutePos(new BlockPos(1,2,1));var b=a.offset(0,0,2);var pa=a.offset(3,0,0);var pb=b.offset(3,0,0);
        seat(level,a);seat(level,b);panel(level,pa);panel(level,pb);
        var one=player(level,"CableA",a);var two=player(level,"CableB",b);
        try {
            cable(one,a);cable(two,b);cable(two,pb);cable(one,pa);
            check(data.at(a).panels.getFirst().pos().equals(pa) && data.at(b).panels.getFirst().pos().equals(pb),"interleaved cable clicks bind each player's own endpoints");
            check(!data.bind(level,b,pa),"a panel cannot be claimed by two seats");
            var loaded=CabBindings.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            check(loaded.at(a).panels.equals(data.at(a).panels) && loaded.at(a).editors.contains(one.getUUID()),"binding identities and editor persist");
            data.remove(a);cable(one,a);
            ControlSessions.logout(new PlayerEvent.PlayerLoggedOutEvent(one));cable(one,pa);
            check(data.at(a)==null,"logout must clear unfinished cable selection before reconnect");
            ControlSessions.logout(new PlayerEvent.PlayerLoggedOutEvent(one));cable(one,a);
            CabBindings.remapAssembly(level,new SubLevelAssemblyHelper.AssemblyTransform(a,a.above(),0,Rotation.NONE,level),List.of(a));
            cable(one,pa);
            check(data.at(a)==null,"assembly must invalidate a pending endpoint before its old coordinates are reused");
            System.out.println("CAB_CABLE_VERIFIED interleaved_players exclusive_panel persistence logout pending_assembly");
        } finally { SeatBindingCableItem.clear(); data.remove(a);data.remove(b); }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void persisted_body_mismatch_is_not_adopted(GameTestHelper h) {
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);var embedded=body.getPlot().getEmbeddedLevelAccessor();
        var panel=(AbstractPanelBlockEntity)embedded.getBlockEntity(BlockPos.ZERO);
        embedded.setBlock(new BlockPos(2,0,0),net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:white_seat")).defaultBlockState(),3);
        var pos=panel.getBlockPos().offset(2,0,0);var original=CabBindings.get(level);
        try {
            check(original.bind(level,pos,panel.getBlockPos()),"fixture seat binds");
            var cab=original.at(pos);cab.body=UUID.randomUUID();var staleBody=cab.body;
            var loaded=CabBindings.load(original.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            level.getDataStorage().set("reverser_addon_cabs",loaded);
            check(CabBindings.get(level).at(pos)==null,"first reconciliation must not adopt a different body at reused plot coordinates");
            check(loaded.save(new CompoundTag(),level.registryAccess()).getList("cabs",10).stream().map(t->(CompoundTag)t).anyMatch(t->t.getUUID("id").equals(cab.id)&&t.getUUID("body").equals(staleBody)),"mismatched persisted identity is retained, not overwritten");
            System.out.println("CAB_BODY_ID_VERIFIED restart_reconciliation rejects_recycled_plot");
        } finally { level.getDataStorage().set("reverser_addon_cabs",original);original.remove(pos);
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED); }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void assembly_collision_and_partial_move(GameTestHelper h) {
        var level=h.getLevel();var data=CabBindings.get(level);var a=h.absolutePos(new BlockPos(1,2,1));var b=a.east();var pa=a.south(3);var pb=b.south(3);
        seat(level,a);seat(level,b);panel(level,pa);panel(level,pb);
        check(data.bind(level,a,pa)&&data.bind(level,b,pb),"fixture binds two seats");
        var first=data.at(a);var second=data.at(b);var panelId=first.panels.getFirst().id();
        var transform=new SubLevelAssemblyHelper.AssemblyTransform(a,b,0,Rotation.NONE,level);
        try {
            CabBindings.remapAssembly(level,transform,List.of(a,b,pa,pb));
            check(data.at(b)!=null&&data.at(b).id.equals(first.id)&&data.at(b.east())!=null&&data.at(b.east()).id.equals(second.id),"overlapping assembly remaps must preserve both seats");
            check(data.at(b).panels.getFirst().id().equals(panelId),"whole assembly retains panel identity");
            var movedPanel=transform.apply(pa);
            CabBindings.remapAssembly(level,new SubLevelAssemblyHelper.AssemblyTransform(movedPanel,movedPanel.above(2),0,Rotation.NONE,level),List.of(movedPanel));
            check(data.at(b).panels.getFirst().pos().equals(movedPanel.above(2)) && data.at(b).panels.getFirst().id().equals(panelId),"moving just a panel within the same world/body must retain its binding");
            System.out.println("CAB_ASSEMBLY_VERIFIED overlap whole_move identity partial_same_body");
        } finally {data.remove(a);data.remove(b);data.remove(b.east());}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void partial_assembly_across_bodies_disconnects(GameTestHelper h) {
        var level=h.getLevel();var a=CouplingSmoke.body(h,2);var b=CouplingSmoke.body(h,8);var data=CabBindings.get(level);
        var first=(AbstractPanelBlockEntity)a.getPlot().getEmbeddedLevelAccessor().getBlockEntity(BlockPos.ZERO);
        var second=(AbstractPanelBlockEntity)b.getPlot().getEmbeddedLevelAccessor().getBlockEntity(BlockPos.ZERO);
        var seatState=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:white_seat")).defaultBlockState();
        a.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(2,0,0),seatState,3);
        b.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(2,0,0),seatState,3);
        var oldSeat=first.getBlockPos().offset(2,0,0);var newSeat=second.getBlockPos().offset(2,0,0);
        var transform=new SubLevelAssemblyHelper.AssemblyTransform(first.getBlockPos(),second.getBlockPos(),0,Rotation.NONE,level);
        try {
            check(data.bind(level,oldSeat,first.getBlockPos()),"split fixture binds");var id=data.at(oldSeat).id;
            CabBindings.remapAssembly(level,transform,List.of(first.getBlockPos()));
            check(data.at(oldSeat).panels.isEmpty()&&data.at(oldSeat).id.equals(id),"moving only the panel to another body disconnects the link");
            check(data.bind(level,oldSeat,first.getBlockPos()),"seat can be rewired after split");
            CabBindings.remapAssembly(level,transform,List.of(oldSeat));
            check(data.at(newSeat)!=null&&data.at(newSeat).panels.isEmpty()&&data.at(newSeat).id.equals(id),"moving only the seat preserves cab identity without cross-body panels");
            data.remove(newSeat);
            check(data.bind(level,oldSeat,first.getBlockPos()),"whole-move fixture binds");
            var cab=data.at(oldSeat);var panelId=cab.panels.getFirst().id();
            CabBindings.remapAssembly(level,transform,List.of(oldSeat,first.getBlockPos()));
            check(data.at(newSeat).id.equals(cab.id)&&data.at(newSeat).body.equals(b.getUniqueId())&&data.at(newSeat).panels.getFirst().id().equals(panelId),"moving both endpoints to another body retains stable cab and panel identities");
            System.out.println("CAB_SPLIT_VERIFIED panel_only seat_only whole_body_transfer");
        } finally {
            data.remove(oldSeat);data.remove(newSeat);
            var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            container.removeSubLevel(a,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            container.removeSubLevel(b,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void keyed_rename_regression(GameTestHelper h) { KeyedHandleSmoke.reverser_rename_keeps_key(h); }
    @GameTest(template="empty",timeoutTicks=100)
    public static void single_valve_regression(GameTestHelper h) { KeyedHandleSmoke.single_valve_rename_keeps_handle(h); }
    @GameTest(template="empty",timeoutTicks=100)
    public static void multi_valve_regression(GameTestHelper h) { KeyedHandleSmoke.multi_valve_rename_keeps_handle(h); }
}
