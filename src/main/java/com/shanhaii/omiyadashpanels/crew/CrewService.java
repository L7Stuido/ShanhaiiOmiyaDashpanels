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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Observes automatic commands and physical manual stops. No train, door or seat writes. */
public final class CrewService {
    private static final Map<ServerLevel,Map<UUID,CrewService>> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerLevel,Crowd> CROWDS = new WeakHashMap<>();
    private CrewConsist consist;
    private Direction facingCab;

    public record Manifest(UUID body, long anchor, Map<Integer, UUID> seats) {}

    public static List<Manifest> manifests(ServerLevel level, Set<UUID> ids) {
        Crowd crowd = CROWDS.get(level);
        return crowd == null ? List.of() : crowd.manifests(ids);
    }

    public static void resume(ServerLevel level, List<Manifest> saved) {
        CROWDS.computeIfAbsent(level, ignored -> new Crowd()).restore(saved, level.getGameTime());
    }

    static CabinCache cabins(ServerLevel level) {
        return CROWDS.computeIfAbsent(level, ignored -> new Crowd()).cabins;
    }

    static void edited(ServerLevel level, BlockPos anchor) {
        var crowd = CROWDS.get(level);
        if (crowd == null) return;
        crowd.cabins.invalidate(anchor);
        refreshModels(level);
    }

    public static void unload(ServerLevel level) {
        CROWDS.remove(level);
        ACTIVE.remove(level);
    }

    private static void refreshModels(ServerLevel level) {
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
        if (crowd.cabins.tick(level)) refreshModels(level);
        crowd.start(level);
        FiremanFrame.tick(level,controllers);
        Set<UUID> seen = new HashSet<>();
        for (var controller : controllers) {
            boolean automatic = controller.automatic();
            if (controller.status()!=TrainControlModule.TRANSMITTING || !controller.isTransmitter()) continue;
            if (!(CouplingPanels.body(controller) instanceof ServerSubLevel body)) continue;
            if (crowd.observing(level)) {
                // A cab running off timetable can still be photographed.
                var cab = PhysicalTraction.cab(controller);
                if (cab!=null) crowd.observe(body,controller.getParentPos(),cab.forward);
            }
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

    public static void clear() { ACTIVE.clear(); CROWDS.clear(); FiremanFrame.clear(); }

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
        Direction forward = automatic ? automaticDirection(controller,run,cab.forward)
                : manualDirection(controller,cab.forward);
        boolean changedEnd = facingCab!=null && facingCab!=forward;
        if (changedEnd) {
            side = 0;
            // Door and pointing animations belong to the previous operating end.
            rise = open = close = depart = point = board = alight = 0;
            action = null;
            called = null;
            waiting = berthed = false;
        }
        if (now >= nextLookup || facingCab != forward || consist==null) {
            consist = CrewConsist.find(level,body,forward);
            facingCab = forward;
            nextLookup = now + 40;
            occupied = 0;
        }
        Boarding stop = null;
        if (automatic) {
            if (now%Crowd.STEP==0 || !crowd.managed) stop = Boarding.automatic(level,run);
        } else if (manual!=null) {
            stop = manual.observe(level,consist.cars(),speed,now);
        }
        crowd.train(level,consist.cars(),stop,run,manual);
        var front = consist.head();
        var rear = consist.tail();
        if (front==null && rear==null) return;
        ModelSeats model = front==null ? null : front.model();
        ModelSeats tail = rear==null ? null : rear.model();
        updateGuard(run,automatic,speed,stop,crowd.managed,now,model);
        if (now%4==0 && automatic && front!=null)
            signal(level,controller,run,now,forward==cab.forward ? 1 : -1);
        if (!changedEnd && now%2!=0) return;
        occupied = 0;
        for (var player : level.players()) {
            var seat = player.getVehicle();
            if (seat == null) continue;
            if (model!=null && model.cab==null && seat.getPersistentData().getInt("OmiyaSeatIndex")==2
                    && seat.position().distanceToSqr(Vec3.atCenterOf(model.anchor()))<100) occupied |= 1;
            var bound = CabBindings.occupiedSeat(player);
            if (model!=null && (model.occupied(bound,seat) || cab.forward==forward && cab.seat.equals(bound))) occupied |= 2;
            if (tail!=null && (tail.occupied(bound,seat) || cab.forward!=forward && cab.seat.equals(bound))) occupied |= 4;
        }
        if (!automatic || front==null) occupied |= 2;
        if (rear==null) occupied |= 4;
        var command = automatic ? AutomaticDriving.directCommand(controller) : null;
        var uniforms = model==null ? null : model.uniforms;
        if (uniforms==null && tail!=null) uniforms = tail.uniforms;
        int flags = CrewFrame.flags(occupied,uniforms==null ? Uniforms.DEFAULT : uniforms);
        var primary = front==null ? rear : front;
        var last = rear==null ? primary : rear;
        var frame = new CrewFrame(primary.body().getUniqueId(),primary.model().anchor(),last.model().anchor(),
                now,primary.travel().get2DDataValue(),side,
                command==null?0:(float)command.request(),command==null?0:(float)command.brakeDemand(),
                point,rise,open,close,depart,board,alight,passenger,flags);
        boolean legacy = model!=null && model.cab==null && (tail==null || tail.cab==null && rear.body()==front.body());
        var packet = legacy ? frame : new CrewFrame.Placed(body.getUniqueId(),frame,model==null ? null : model.cab,
                tail==null ? null : tail.cab,last.body().getUniqueId(),last.travel().getOpposite().get2DDataValue());
        var start = primary.center();
        var end = last.center();
        for (var player : level.players()) {
            if (Math.min(player.distanceToSqr(start),player.distanceToSqr(end))<128*128 && player.connection.hasChannel(packet.type()))
                PacketDistributor.sendToPlayer(player,packet);
        }
    }

    private Direction automaticDirection(TrainControlModule controller, RailwayOperations.Run run, Direction cab) {
        // A short corrective reverse uses the arrival end throughout. A requested
        // reversal becomes authoritative only after selectDirection succeeds.
        int sign = run.returnDirection!=0 ? run.returnDirection : run.automaticDirection;
        if (sign==0 && run.reversalTarget==null) {
            var actual=PhysicalTraction.reverserSign(controller,PhysicalTraction.cabModules(controller));
            if (actual!=null) sign=actual;
        }
        return confirmedDirection(cab, facingCab, sign);
    }

    static Direction confirmedDirection(Direction cab, Direction previous, int sign) {
        if (sign==0 && previous!=null) return previous;
        return sign<0 ? cab.getOpposite() : cab;
    }

    private Direction manualDirection(TrainControlModule controller, Direction cab) {
        if (manual!=null) return manual.forward;
        var sign = PhysicalTraction.reverserSign(controller,PhysicalTraction.cabModules(controller));
        if (sign==null || sign==0) return facingCab==null ? cab : facingCab;
        return sign<0 ? cab.getOpposite() : cab;
    }

    private void updateGuard(RailwayOperations.Run run, boolean automatic, double speed,
                             Boarding stop, boolean managed, long now, ModelSeats model) {
        if (managed || model==null || model.cab!=null) board = alight = 0;
        var step = manual==null ? run.route.steps().get(run.step) : manual.step;
        var current = manual==null ? run.actionId() : manual.action;
        boolean atStop = automatic ? run.doorsOpenedAt!=null : manual!=null;
        // Passing the stop marker while still braking is not a departure.
        if (waiting && berthed && !atStop && !RailwayOperations.stopped(speed) && (!automatic || close>0)) {
            depart = now;
            waiting = berthed = false;
            if (alight!=0) board = alight = 0;
        }
        // A short next leg can already be in the approach envelope while the guard
        // is looking out. Keep the return timestamps until seated or actually berthed.
        boolean approaching = approachReady(waiting,berthed,depart,now)
                && run.distanceKnown && run.remaining>=-.75 && run.remaining<Math.max(7,speed*5);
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
            if (!managed && model!=null && model.cab==null && stop!=null && stop.seconds()>10 && model.rearDoorOpen(side,now)) {
                if (board==0 && alight==0 && (occupied & 1)==0 && step.action()!=RailwayOperations.Action.TERMINATE) {
                    board = now;
                    passenger = current.hashCode();
                } else if (board!=0 && alight==0 && board<rise) alight = now;
            }
        }
    }

    static boolean approachReady(boolean waiting, boolean berthed, long depart, long now) {
        return !(waiting && berthed) && (depart==0 || now-depart>=96);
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
