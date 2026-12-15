package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.dashpanels.reverser.content.ModuleIdentity;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.operations.*;
import dev.ryanhcode.sable.Sable;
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

/** Observes automatic commands and physical manual stops. No train, door or seat writes. */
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
    private ManualStop manual;
    private UUID action;
    private long nextLookup, point, rise, open, close, depart, board, alight;
    private int side, passenger, occupied;
    private String called;
    private boolean waiting, berthed;

    public static void manualArrival(ServerLevel level, RailwayOperations.Run run, Direction forward, boolean neutral) {
        var step = run.route.steps().get(run.step);
        if (step.doorSide()==RailwayOperations.DoorSide.NONE || run.vehicle==null || run.controller==null) return;
        var active = ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>());
        var crew = active.computeIfAbsent(run.vehicle, ignored -> new CrewService());
        var stop = crew.manual;
        if (stop!=null && stop.run==run && stop.action.equals(run.actionId()) && stop.controller.equals(run.controller)) return;
        if (neutral && crew.facingCab!=null) forward = crew.facingCab;
        crew.manual = new ManualStop(run,forward);
    }

    public static void tick(ServerLevel level, Set<TrainControlModule> controllers) {
        var active = ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>());
        var crowd = CROWDS.computeIfAbsent(level, ignored -> new Crowd());
        crowd.start(level);
        Set<UUID> seen = new HashSet<>();
        for (var controller : controllers) {
            boolean automatic = controller.automatic();
            if (!automatic && (controller.status()!=TrainControlModule.TRANSMITTING || !controller.isTransmitter())) continue;
            if (!(CouplingPanels.body(controller) instanceof ServerSubLevel body)) continue;
            var vehicle = body.getUniqueId();
            var desk = ((ModuleIdentity)(Object)controller).moduleId();
            var crew = active.get(vehicle);
            var run = CabNavigation.matchingRun(level,controller);
            if (run==null || !desk.equals(run.controller) || !vehicle.equals(run.vehicle)) {
                if (automatic || crew==null || crew.manual==null || !desk.equals(crew.manual.controller)
                        || !crew.manual.retainTerminal(level.getGameTime())) continue;
                run = crew.manual.run;
            }
            if (!run.route.published() || run.step<0 || run.step>=run.route.steps().size() || !seen.add(vehicle)) continue;
            active.computeIfAbsent(vehicle, ignored -> new CrewService()).update(level,body,controller,run,crowd);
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
        boolean automatic = controller.automatic();
        double speed = Math.abs(run.lastSpeed);
        if ("COMPLETE".equals(run.state))
            speed = Sable.HELPER.getVelocity(level,body,controller.getParentPos().getCenter()).length();
        if (manual!=null && (automatic || manual.run!=run || !RailwayOperations.stopped(speed)
                || run.controller!=null && !manual.controller.equals(run.controller))) manual = null;
        Direction forward = automatic ? (run.automaticDirection<0 ? cab.forward.getOpposite() : cab.forward)
                : manualDirection(controller,cab.forward);
        if (now >= nextLookup || facingCab != forward) {
            cars = ModelSeats.find(level,body);
            facingCab = forward;
            model = cars.stream().filter(c -> c.forward==facingCab).findFirst().orElse(null);
            tail = cars.stream().filter(c -> c.forward==facingCab.getOpposite()).findFirst().orElse(null);
            nextLookup = now + 40;
        }
        Boarding stop = null;
        if (automatic) {
            if (now%Crowd.STEP==0 || !crowd.managed) stop = Boarding.automatic(level,run);
        } else if (manual!=null) {
            stop = manual.observe(level,cars,speed,now);
        }
        crowd.train(level,body,cars,forward,stop);
        if (model == null) return;
        updateGuard(run,automatic,speed,stop,crowd.managed,now);
        if (now%4==0) {
            if (automatic) signal(level,controller,run,now,forward==cab.forward ? 1 : -1);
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
        var command = automatic ? AutomaticDriving.directCommand(controller) : null;
        var uniforms = model.uniforms;
        if (uniforms==null && tail!=null) uniforms = tail.uniforms;
        int flags = CrewFrame.flags(automatic ? occupied : occupied | 2,uniforms==null ? Uniforms.DEFAULT : uniforms);
        var frame = new CrewFrame(body.getUniqueId(),model.anchor(),tail == null ? model.anchor() : tail.anchor(),now,forward.get2DDataValue(),
                side,command==null?0:(float)command.request(),command==null?0:(float)command.brakeDemand(),
                point,rise,open,close,depart,board,alight,passenger,flags);
        Vec3 world = body.logicalPose().transformPosition(model.anchor().getCenter());
        for (var player : level.players()) {
            if (player.distanceToSqr(world)<128*128 && player.connection.hasChannel(CrewFrame.TYPE))
                PacketDistributor.sendToPlayer(player,frame);
        }
    }

    private Direction manualDirection(TrainControlModule controller, Direction cab) {
        if (manual!=null) return manual.forward;
        var sign = PhysicalTraction.reverserSign(controller,PhysicalTraction.cabModules(controller));
        if (sign==null || sign==0) return facingCab==null ? cab : facingCab;
        return sign<0 ? cab.getOpposite() : cab;
    }

    private void updateGuard(RailwayOperations.Run run, boolean automatic, double speed,
                             Boarding stop, boolean managed, long now) {
        if (managed) board = alight = 0;
        var step = manual==null ? run.route.steps().get(run.step) : manual.step;
        var current = manual==null ? run.actionId() : manual.action;
        boolean approaching = run.distanceKnown && run.remaining>=-.75 && run.remaining<Math.max(7,speed*5);
        boolean atStop = automatic ? run.doorsOpenedAt!=null : manual!=null;
        // Passing the stop marker while still braking is not a departure.
        if (waiting && berthed && !atStop && !RailwayOperations.stopped(speed) && (!automatic || close>0)) {
            depart = now;
            waiting = berthed = false;
            if (alight!=0) board = alight = 0;
        }
        if (step.doorSide()!=RailwayOperations.DoorSide.NONE && (atStop || approaching)
                && (!current.equals(action) || atStop && !waiting)) {
            action = current;
            side = step.doorSide()==RailwayOperations.DoorSide.RIGHT ? -1 : 1;
            rise = now;
            open = close = depart = 0;
            waiting = true;
            berthed = false;
        }
        if (waiting && atStop) {
            berthed = true;
            if (manual!=null) side = manual.side;
            boolean opening = automatic ? run.doorsClosingAt==null : manual.opening;
            if (opening) {
                if (open==0 || close!=0) open = now;
                close = 0;
            } else if (open!=0 && close==0) close = now;
            if (!managed && stop!=null && stop.seconds()>10 && model.rearDoorOpen(side,now)) {
                if (board==0 && alight==0 && (occupied & 1)==0 && step.action()!=RailwayOperations.Action.TERMINATE) {
                    board = now;
                    passenger = current.hashCode();
                } else if (board!=0 && alight==0 && board<rise) alight = now;
            }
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
