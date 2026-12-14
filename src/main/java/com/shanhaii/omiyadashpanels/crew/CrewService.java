package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.operations.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Observes completed automatic commands. No train, door or seat writes. */
public final class CrewService {
    private static final Map<ServerLevel,Map<UUID,CrewService>> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerLevel,Crowd> CROWDS = new WeakHashMap<>();
    private List<ModelSeats> cars = List.of();
    private ModelSeats model, tail;
    private Direction facingCab;

    static void refreshModels(ServerLevel level) {
        var services = ACTIVE.get(level);
        if (services!=null) services.values().forEach(s -> s.nextLookup = 0);
    }
    private UUID action;
    private long nextLookup, point, rise, open, close, depart, board, alight;
    private int side, passenger, occupied;
    private String called;
    private boolean waiting;

    public static void tick(ServerLevel level, Set<TrainControlModule> controllers) {
        var active = ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>());
        var crowd = CROWDS.computeIfAbsent(level, ignored -> new Crowd());
        crowd.start(level);
        Set<UUID> seen = new HashSet<>();
        for (var controller : controllers) {
            if (!controller.automatic() || !(CouplingPanels.body(controller) instanceof ServerSubLevel body)) continue;
            var run = CabNavigation.matchingRun(level, controller);
            if (run == null || !body.getUniqueId().equals(run.vehicle) || run.step < 0
                    || run.step >= run.route.steps().size() || !seen.add(run.vehicle)) continue;
            active.computeIfAbsent(run.vehicle, ignored -> new CrewService()).update(level, body, controller, run, crowd);
        }
        active.keySet().retainAll(seen);
        crowd.send(level);
    }

    public static void clear() { ACTIVE.clear(); CROWDS.clear(); }

    private void update(ServerLevel level, ServerSubLevel body, TrainControlModule controller,
                        RailwayOperations.Run run, Crowd crowd) {
        long now = level.getGameTime();
        var cab = PhysicalTraction.cab(controller);
        if (cab == null || cab.forward == null) return;
        int facing = run.automaticDirection < 0 ? -1 : 1;
        var forward = facing > 0 ? cab.forward : cab.forward.getOpposite();
        if (now >= nextLookup || facingCab != forward) {
            cars = ModelSeats.find(level,body);
            facingCab = forward;
            model = cars.stream().filter(c -> c.forward==forward).findFirst().orElse(null);
            tail = cars.stream().filter(c -> c.forward==forward.getOpposite()).findFirst().orElse(null);
            nextLookup = now + 40;
        }
        crowd.train(level,body,cars,forward,run);
        if (model == null) return;
        if (crowd.managed) board = alight = 0;
        var step = run.route.steps().get(run.step);
        boolean station = step.doorSide()!=RailwayOperations.DoorSide.NONE;
        if (station && !run.actionId().equals(action) && (run.doorsOpenedAt != null
                || run.distanceKnown && run.remaining < Math.max(7,run.lastSpeed*5))) {
            action = run.actionId();
            side = (step.doorSide()==RailwayOperations.DoorSide.RIGHT ? -1 : 1);
            rise = now;
            open = close = depart = 0;
            waiting = true;
        }
        if (waiting && run.doorsOpenedAt != null) {
            if (open == 0 || close != 0 && run.doorsClosingAt == null) open = now;
            if (run.doorsClosingAt == null) close = 0;
            else if (close == 0) close = now;
            var ops = RailwayOperations.get(level.getServer());
            double seconds = (run.earliestDeparture()-ops.seconds())/Math.max(.001,ops.clockRate());
            if (!crowd.managed && close==0 && !run.paused && !run.platformObstruction && Math.abs(run.lastSpeed)<.1
                    && seconds > 10 && model.rearDoorOpen(side,now)) {
                if (board==0 && alight==0 && (occupied & 1)==0) {
                    board = now;
                    passenger = run.actionId().hashCode();
                } else if (board!=0 && alight==0 && board<rise) alight = now;
            }
        }
        if (waiting && close>0 && run.doorsOpenedAt==null && Math.abs(run.lastSpeed)>.28) {
            depart = now;
            waiting = false;
            if (alight!=0) board = alight = 0;
        }
        if (now%4==0) {
            signal(level,controller,run,now,facing);
            occupied = 0;
            for (var player : level.players()) {
                var seat = player.getVehicle();
                if (seat == null) continue;
                if (seat.getPersistentData().getInt("OmiyaSeatIndex")==2
                        && seat.position().distanceToSqr(Vec3.atCenterOf(model.anchor()))<100) occupied |= 1;
                var occupiedSeat = CabBindings.occupiedSeat(player);
                if (cab.seat.equals(occupiedSeat) || model.cabSeat().equals(occupiedSeat)) occupied |= 2;
                if (tail != null && tail.cabSeat().equals(occupiedSeat)) occupied |= 4;
            }
        }
        if (now%2!=0) return;
        var command = AutomaticDriving.directCommand(controller);
        var frame = new CrewFrame(body.getUniqueId(),model.anchor(),tail == null ? model.anchor() : tail.anchor(),now,forward.get2DDataValue(),
                side,command==null?0:(float)command.request(),command==null?0:(float)command.brakeDemand(),
                point,rise,open,close,depart,board,alight,passenger,occupied);
        Vec3 world = body.logicalPose().transformPosition(model.anchor().getCenter());
        for (var player : level.players()) {
            if (player.distanceToSqr(world)<128*128 && player.connection.hasChannel(CrewFrame.TYPE))
                PacketDistributor.sendToPlayer(player,frame);
        }
    }

    private void signal(ServerLevel level,TrainControlModule controller,RailwayOperations.Run run,long now,int facing) {
        var provider = SignalRuntimeAccess.provider();
        if (provider==null || OmiyaSignalBlockEntity.LOADED.isEmpty()) return;
        var cab = PhysicalTraction.cab(controller);
        Direction direction = cab == null ? null : cab.forward;
        if (direction==null) return;
        if (facing<0) direction=direction.getOpposite();
        var pos=RailPosition.sample(level,controller.getParentPos(),direction,0);
        if (pos==null) return;
        double closest = 11 + Math.clamp(Math.abs(run.lastSpeed)*5,12,100);
        var scan=TrackPath.forward(pos,closest,DispatchSavedData.get(level.getServer()));
        String target = null;
        for (var signal : OmiyaSignalBlockEntity.LOADED) {
            if (signal.getLevel()!=level || signal.isRemoved()) continue;
            var head = provider.locate(signal);
            if (head==null) continue;
            for (var segment : scan.segments()) {
                if (!segment.id().equals(head.edge())) continue;
                String to=RailIds.node(segment.edge().node2);
                if (!to.equals(head.heading())) continue;
                String from = segment.from().compareTo(to)<0 ? segment.from() : to;
                double distance=segment.distance(head.fraction(),from);
                if (distance<=11 || distance>closest) continue;
                closest=distance;
                target=head.block()+"/"+to;
            }
        }
        if (target!=null && !target.equals(called) && (point==0 || now-point>28)) {
            point=now;
            called=target;
        }
        if (target==null && now-point>40) called=null;
    }
}
