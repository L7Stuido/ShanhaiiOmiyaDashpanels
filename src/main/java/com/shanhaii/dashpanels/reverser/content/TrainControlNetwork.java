package com.shanhaii.dashpanels.reverser.content;

import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import edn.lakeopossmc.drivebysable.cable.graph.CableNetworkNode.CableNetworkSink;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.content.modules.PushButtonModule;
import moth.boxxed.panels.content.modules.SwitchModule;
import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import moth.boxxed.panels.content.modules.momentary_switch.MomentarySwitchModule;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import com.shanhaii.omiyadashpanels.operations.CabNavigation;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import java.util.*;

/** One authoritative transmitter per connected set of vehicle bodies, with no relay feedback. */
public final class TrainControlNetwork {
    private static final Map<ServerLevel, Map<UUID, Boolean>> PANTOGRAPHS = new WeakHashMap<>();

    private static final Map<ServerLevel, Map<Long, Integer>> PANTOGRAPH_INPUTS = new WeakHashMap<>();

    /** A connected block-face input with value zero is an explicit lower command. */
    public static Integer pantographInput(ServerLevel level, long position) {
        var inputs = PANTOGRAPH_INPUTS.get(level);
        return inputs == null ? null : inputs.get(position);
    }

    public static Boolean pantographCommand(ServerLevel level, UUID body) {
        var commands = PANTOGRAPHS.get(level);
        return commands == null ? null : commands.get(body);
    }

    private static final Map<ServerLevel, Set<Module>> DRIVEN = new WeakHashMap<>();
    public record View(List<Module> local, List<Module> source, Set<Module> controllable,
                       Set<Module> modeSelectors, TrainControlModule transmitter, TrainControlModule trainNumberSource, int vehicles, int doorAlignment) {
        public View { local=List.copyOf(local);source=List.copyOf(source);controllable=Set.copyOf(controllable);modeSelectors=Set.copyOf(modeSelectors); }
    }
    private static final Map<ServerLevel, Map<TrainControlModule, View>> VIEWS = new WeakHashMap<>();
    private static final class Vehicle {
        List<TrainControlModule> isolated = List.of();
        final List<Module> modules = new ArrayList<>();
        final List<TrainControlModule> controllers = new ArrayList<>();
    }
    private TrainControlNetwork() { }
    public static void clear() { CabOutputAuthority.clear(); com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.clear(); com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler.clear(); com.shanhaii.omiyadashpanels.operations.AutomaticDriving.clear(); com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.clear(); PANTOGRAPH_INPUTS.clear(); PANTOGRAPHS.clear(); DRIVEN.clear(); VIEWS.clear(); TrainControlMonitor.clear(); }
    public static void forget(ServerLevel level) { CabOutputAuthority.forget(level); com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.forget(level); com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler.forget(level); PANTOGRAPH_INPUTS.remove(level); PANTOGRAPHS.remove(level); DRIVEN.remove(level); VIEWS.remove(level); }
    public static View view(ServerLevel level, TrainControlModule controller) {
        return VIEWS.getOrDefault(level, Map.of()).get(controller);
    }
    static List<TrainControlModule> dualDesks(ServerLevel level) {
        return VIEWS.getOrDefault(level,Map.of()).keySet().stream()
                .filter(TrainControlModule::dualCab).toList();
    }

    public static boolean locked(Module module) {
        return CabOutputAuthority.locked(module) || remotelyDriven(module);
    }
    /** Neutral key insertion/removal prepares a standby cab; it never grants output authority. */
    public static boolean keyInteractionLocked(Module module) {
        boolean neutralStandby = CabOutputAuthority.access(module) == CabOutputAuthority.Access.STANDBY
                && (module instanceof KeyedReverserModule reverser && reverser.getPosition() == 0
                || module instanceof SingleValveModule valve && (valve.isEmpty() || valve.getPosition() == SingleValveModule.RUNNING_POSITION)
                || module instanceof MultiValveModule valve && (valve.isEmpty() || valve.getPosition() == MultiValveModule.RECONNECT_POSITION));
        return remotelyDriven(module) || CabOutputAuthority.locked(module) && !neutralStandby;
    }
    /** Permit only the extraction slide at the valve's safe detent, never rotation/engagement. */
    public static boolean standbyValvePreparation(Module module, net.minecraft.nbt.CompoundTag tag) {
        if (CabOutputAuthority.access(module) != CabOutputAuthority.Access.STANDBY || keyInteractionLocked(module)
                || tag.getBoolean("engaged") || !tag.getBoolean("controller_slid_out")) return false;
        return module instanceof SingleValveModule && tag.getInt("position") == SingleValveModule.RUNNING_POSITION
                || module instanceof MultiValveModule && tag.getInt("position") == MultiValveModule.RECONNECT_POSITION;
    }
    private static boolean remotelyDriven(Module module) {
        return com.shanhaii.omiyadashpanels.operations.AutomaticCoupling.owns(module) || com.shanhaii.omiyadashpanels.operations.AutomaticDriving.owns(module) || module != null && CouplingPanels.root(module) instanceof ServerLevel level
                && DRIVEN.getOrDefault(level, Set.of()).contains(module);
    }
    /** Same trainline topology used to distribute master-controller commands. */
    public static Map<String,Set<String>> trainlineConnections(ServerLevel level){
        return vehicleGraph(level,Set.of());
    }
    /** A deliberate identity edit can originate at any desk, including a parked receiver. */
    public static void assignTrainNumber(TrainControlModule source,String number,boolean disabled) {
        if (source.parentBlockEntity==null || !(CouplingPanels.root(source) instanceof ServerLevel level)) return;
        String vehicleId=CouplingPanels.vehicle(source);
        var graph=vehicleGraph(level,Set.of(vehicleId));
        var component=CouplingGraph.components(graph).stream().filter(ids->ids.contains(vehicleId)).findFirst().orElseThrow();
        for (var panel:CouplingPanels.loaded(level)) for (var module:panel.getModules().values()) {
            if (module instanceof TrainControlModule peer && component.contains(CouplingPanels.vehicle(peer)))
                peer.assignLocalNumber(number,disabled);
        }
        source.assignLocalNumber(number,disabled);
    }

    /** An automatic attaching locomotive keeps the desk until separation, even between duties. */
    private static void selectAutomaticLead(ServerLevel level,List<TrainControlModule> transmitters){
        if(transmitters.size()<2)return;
        var byBody=new HashMap<UUID,TrainControlModule>();
        var numbers=new TreeSet<String>();
        for(var desk:transmitters){
            var body=CouplingPanels.body(desk);
            if(!desk.automatic() || desk.separateDisabled() || desk.separateNumber().isBlank() || body==null)return;
            if(byBody.put(body.getUniqueId(),desk)!=null)return;
            numbers.add(CabNavigation.number(desk.separateNumber()));
        }
        if(numbers.size()<2)return;
        TrainControlModule active=null;
        var ops=RailwayOperations.get(level.getServer());
        for(var run:ops.runs()){
            if(run.controller==null || !byBody.containsKey(run.vehicle)
                    || ops.preselected(run) || Set.of("COMPLETE","CANCELLED").contains(run.state))continue;
            if(active!=null)return;
            active=byBody.get(run.vehicle);
        }
        if(active==null){
            var leads=transmitters.stream().filter(TrainControlModule::consistLead).toList();
            if(leads.size()==1)active=leads.getFirst();
            else {
                // Manually coupled in standby: only a unique due desk can establish a new lead.
                var due=ops.dueConsistRun("",numbers,byBody.keySet());
                if(due==null)return;
                var eligible=transmitters.stream().filter(desk->CabNavigation.number(desk.separateNumber())
                        .equals(CabNavigation.number(due.trainNumber))).toList();
                if(eligible.size()!=1)return;
                active=eligible.getFirst();
            }
        }
        transmitters.clear();
        transmitters.add(active);
    }

    private static void synchronizeTrainNumbers(ServerLevel level,List<Vehicle> cars,TrainControlModule transmitter) {
        if(cars.size()<2){
            for(var car:cars)car.controllers.forEach(TrainControlModule::restoreLocalNumber);
            return;
        }
        var source=transmitter;
        if(transmitter!=null)for(var car:cars)for(var peer:car.controllers)peer.consistLead(peer==transmitter);
        if (source==null) {
            // In standby there may be one already configured consist and an unconfigured trailer.
            // Two independently configured consists need a lead cab or an explicit edit.
            for (var car:cars) for (var peer:car.controllers) {
                if (!peer.separateDisabled() && peer.separateNumber().isBlank()) continue;
                if (source!=null && (peer.separateDisabled()!=source.separateDisabled()
                        || !peer.separateNumber().equals(source.separateNumber()))) return;
                source=peer;
            }
        }
        if (source==null) return;
        String working=source.separateNumber();
        boolean disabled=source.separateDisabled();
        if(transmitter!=null && transmitter.automatic()){
            var numbers=new TreeMap<String,UUID>();
            var bodies=new HashSet<UUID>();
            for(var car:cars)for(var peer:car.controllers){
                var body=CouplingPanels.body(peer);
                if(body==null || !car.isolated.isEmpty())continue;
                bodies.add(body.getUniqueId());
                if(!peer.separateDisabled() && !peer.separateNumber().isBlank())
                    numbers.putIfAbsent(CabNavigation.number(peer.separateNumber()),body.getUniqueId());
            }
            if(numbers.size()>1 && !disabled){
                var scheduled=RailwayOperations.get(level.getServer()).consistRun(working,numbers.keySet(),bodies);
                if(scheduled!=null)working=scheduled.trainNumber;
                UUID home=scheduled!=null && scheduled.requiredVehicle!=null
                        ?scheduled.requiredVehicle:numbers.get(CabNavigation.number(working));
                transmitter.selectConsistRun(true,scheduled==null?null:scheduled.id,home);
            }
        }
        for(var car:cars)for(var peer:car.controllers)peer.showConsistNumber(working,disabled);
    }

    private static Map<String, Set<String>> vehicleGraph(ServerLevel level, Set<String> vehicleIds) {
        Map<String, Set<String>> graph = new LinkedHashMap<>();
        for (String id : vehicleIds) graph.put(id, new LinkedHashSet<>());
        com.shanhaii.dashpanels.reverser.compat.ElectricCouplerCompat.addToGraph(level, graph);
        com.shanhaii.omiyadashpanels.consist.ConsistControls.filterElectricContacts(level,graph);
        for (var link : CouplingNetworkSavedData.links(level)) {
            var a = CouplingNetworkSavedData.resolve(level.getServer(), link.first());
            var b = CouplingNetworkSavedData.resolve(level.getServer(), link.second());
            if (a == null || b == null || !a.isCoverOpen() || !b.isCoverOpen()) continue;
            String av = CouplingPanels.vehicle(a), bv = CouplingPanels.vehicle(b);
            // A parked short lead occupies two real ports, but carries no inter-car command.
            if (av.equals(bv)) continue;
            graph.computeIfAbsent(av, ignored -> new LinkedHashSet<>()).add(bv);
            graph.computeIfAbsent(bv, ignored -> new LinkedHashSet<>()).add(av);
        }
        return graph;
    }

    // OSP's legacy tick hook adds all contacts again immediately before components().
    // The graph builder above already sampled those contacts and applied the per-joint selectors.
    private static List<Set<String>> trainlines(Map<String,Set<String>> graph) {
        return CouplingGraph.components(graph);
    }

    /** A wired panel can be the only door endpoint on a trailer. Its installed facing defines local left. */
    private static Vector3d doorForward(Module module) {
        var body=CouplingPanels.body(module);
        if(body==null)return null;
        var cab=PhysicalTraction.cabForModule(module);
        var state=module.parentBlockEntity.getBlockState();
        var facing=net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        var direction=cab!=null?cab.forward:state.hasProperty(facing)?state.getValue(facing):null;
        if(direction==null)return null;
        var axis=body.logicalPose().transformNormal(new Vector3d(direction.getStepX(),0,direction.getStepZ()));
        axis.y=0;
        return axis.lengthSquared()<1e-8?null:axis.normalize();
    }

    /** Carry the heading around curves one trainline connection at a time. */
    private static Map<String, Vector3d> doorHeadings(Map<String, Set<String>> graph, Map<String, Vehicle> vehicles,
                                                      String source, Vector3d forward, Map<TrainControlModule,Vector3d> doorAxes,
                                                      Map<Module,Vector3d> trailerAxes) {
        Map<String, Vector3d> headings = new HashMap<>();
        headings.put(source, forward);
        var pending = new ArrayDeque<String>();
        pending.add(source);
        while (!pending.isEmpty()) {
            String from = pending.remove();
            for (String to : graph.getOrDefault(from, Set.of())) {
                if (headings.containsKey(to)) continue;
                Vector3d direction = headings.get(from);
                Vehicle vehicle = vehicles.get(to);
                if (vehicle != null) {
                    var axis = vehicle.controllers.stream().map(doorAxes::get)
                            .filter(Objects::nonNull).findFirst().orElse(null);
                    if(axis==null)axis=vehicle.modules.stream().map(trailerAxes::get).filter(Objects::nonNull).findFirst().orElse(null);
                    if (axis != null) {
                        int alignment = DoorControls.alignment(direction, axis);
                        // An unresolved local door must not interrupt the rest of the trainline.
                        if (alignment != 0) direction = new Vector3d(axis).mul(alignment);
                    }
                }
                headings.put(to, direction);
                pending.add(to);
            }
        }
        return headings;
    }

    /** The opposite end of a connected multiple-unit consists receives the matching marker light. */
    static Set<String> oppositeTerminalVehicles(Map<String, Set<String>> graph, Set<String> component,
                                                String source) {
        if (source == null || !component.contains(source)) return Set.of();
        Map<String, Integer> distances = new HashMap<>();
        var pending = new ArrayDeque<String>();
        distances.put(source, 0);
        pending.add(source);
        while (!pending.isEmpty()) {
            String from = pending.remove();
            for (String to : graph.getOrDefault(from, Set.of())) {
                if (!component.contains(to) || distances.containsKey(to)) continue;
                distances.put(to, distances.get(from) + 1);
                pending.add(to);
            }
        }

        int farthest = -1;
        Set<String> targets = new LinkedHashSet<>();
        for (var entry : distances.entrySet()) {
            String vehicle = entry.getKey();
            if (vehicle.equals(source)) continue;
            long neighbors = graph.getOrDefault(vehicle, Set.of()).stream()
                    .filter(component::contains).count();
            if (neighbors > 1) continue;
            int distance = entry.getValue();
            if (distance > farthest) {
                farthest = distance;
                targets.clear();
            }
            if (distance == farthest) targets.add(vehicle);
        }
        if (!targets.isEmpty()) return Set.copyOf(targets);

        for (var entry : distances.entrySet()) {
            if (entry.getKey().equals(source)) continue;
            if (entry.getValue() > farthest) {
                farthest = entry.getValue();
                targets.clear();
            }
            if (entry.getValue() == farthest) targets.add(entry.getKey());
        }
        return Set.copyOf(targets);
    }
    public static void tick(ServerLevel level) {
        com.shanhaii.omiyadashpanels.operations.AutomaticCoupling.refreshRouteOwners(level);
        Map<String, Vehicle> vehicles = new LinkedHashMap<>();
        for (var panel : CouplingPanels.loaded(level)) for (Module module : panel.getModules().values()) {
            Vehicle vehicle = vehicles.computeIfAbsent(CouplingPanels.vehicle(module), ignored -> new Vehicle());
            vehicle.modules.add(module);
            if (module instanceof TrainControlModule controller) {
                controller.selectConsistRun(false,null,null);
                controller.refreshSwitch(level);
                vehicle.controllers.add(controller);
            }
        }
        com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.synchronizeControllers(
                vehicles.values().stream().flatMap(v->v.controllers.stream()).toList());
        var atsAudio = new HashMap<UUID,TrainControlModule>();
        Set<Module> nextDriven = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<TrainControlModule, View> nextViews = new IdentityHashMap<>();
        var cables=CableNetworkManager.get(level).getNetwork();
        var doorAxes=new IdentityHashMap<TrainControlModule,Vector3d>();
        Set<Module> modeSelectors = modeSelectors(cables, vehicles.values());
        Map<Module, CabOutputAuthority.Access> permissions = new IdentityHashMap<>();
        Map<Module, Module> localDoorOutputs = new IdentityHashMap<>();
        Set<ModuleInstanceKey> activeTransmitters = new HashSet<>();
        Set<UUID> heldBodies = new HashSet<>();
        for (Vehicle vehicle : vehicles.values()) if (!vehicle.controllers.isEmpty()) {
            var body = CouplingPanels.body(vehicle.controllers.getFirst());
            if (body != null) {
                heldBodies.add(body.getUniqueId());
                var boundPanels = com.shanhaii.omiyadashpanels.cab.CabBindings.get(level).boundPanelPositions(body.getUniqueId());
                for (var module : vehicle.modules) {
                    permissions.put(module, boundPanels.contains(module.getParentPos())
                            ? CabOutputAuthority.Access.STANDBY : CabOutputAuthority.Access.LOCAL);
                }
            }
        }
        var graph = vehicleGraph(level, vehicles.keySet());
        for (Set<String> component : trainlines(graph)) {
            List<TrainControlModule> transmitters = new ArrayList<>();
            boolean duplicateCab = false;
            for (String id : component) {
                Vehicle vehicle = vehicles.get(id);
                if (vehicle == null) continue;
                if(vehicle.controllers.size()>1&&CouplingPanels.body(vehicle.controllers.getFirst())==null)duplicateCab=true;
                Map<java.util.UUID,Integer> cabCounts = new HashMap<>();
                for (var controller : vehicle.controllers) {
                    var cab = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(controller);
                    if (cab != null && cabCounts.merge(cab.id, 1, Integer::sum) > 1) duplicateCab = true;
                }
                vehicle.isolated = vehicle.controllers.stream().filter(TrainControlModule::isolateRequested)
                        .filter(c -> !PhysicalTraction.cabModules(c, vehicle.modules).isEmpty()).toList();
                if (!vehicle.isolated.isEmpty()) {
                    vehicle.controllers.forEach(TrainControlModule::inhibitTransmitter);
                    continue;
                }
                vehicle.controllers.stream().filter(c -> c.isTransmitter()
                        && !com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabModules(c, vehicle.modules).isEmpty())
                        .forEach(transmitters::add);
            }
            if(!duplicateCab)selectAutomaticLead(level,transmitters);
            // Multiple controllers on one body are valid when they belong to different
            // cabs. Duplicate cab ownership or multiple transmitters still conflict.
            boolean duplicate = duplicateCab || transmitters.size() > 1;
            boolean active = CouplingGraph.canTransmit(transmitters.size(), duplicate);
            TrainControlModule sourceController = active ? transmitters.getFirst() : null;
            Vehicle source = sourceController == null ? null : vehicles.get(CouplingPanels.vehicle(sourceController));
            Set<String> lightEndpoints = oppositeTerminalVehicles(graph, component,
                    sourceController == null ? null : CouplingPanels.vehicle(sourceController));
            List<Module> sourceModules = sourceController == null ? List.of()
                    : com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabModules(sourceController, source.modules);
            boolean armed = sourceController != null && (CouplingPanels.body(sourceController) == null
                    || CabOutputAuthority.arm(level, sourceController, sourceModules));
            var allCars=component.stream().map(vehicles::get).filter(Objects::nonNull).toList();
            if (!duplicate) synchronizeTrainNumbers(level,allCars,sourceController);
            var connected=allCars.stream().filter(v->v.isolated.isEmpty()).toList();
            boolean audibleCab = armed && sourceController != null && sourceController.atsEnabled() && sourceController.internalAts();
            boolean wasSounding = audibleCab && sourceController.protection.soundMask() != 0;
            updateAts(level,armed?sourceController:null,sourceModules,connected,allCars,component.size()==allCars.size());
            if (audibleCab && (wasSounding || sourceController.protection.soundMask() != 0)) {
                var id=connected.stream().flatMap(car->car.controllers.stream()).map(d->((ModuleIdentity)(Object)d).moduleId())
                        .min(UUID::compareTo).orElseThrow();
                atsAudio.put(id,sourceController);
            }
            for(String vehicleId:component){
                var vehicle=vehicles.get(vehicleId);
                if(vehicle!=null&&!vehicle.isolated.isEmpty())updateAts(level,null,List.of(),List.of(vehicle),List.of(vehicle),true);
            }
            if (sourceController != null) activeTransmitters.add(ModuleInstanceKey.of(sourceController));
            /*
             * sourceModules is already scoped to the cab bound to the active
             * transmitter.  Do not apply a second transient player-session
             * gate here: a controller can be driven directly from its bound
             * panel (and a receiver must still be able to discover that
             * panel) even when no keyboard/seat session has been opened.
             * Mode selectors are excluded by index() below, so this does not
             * forward 本务/重联 switches.
             */
            List<Module> sourceActive = armed ? List.copyOf(sourceModules) : List.of();
            if (armed && sourceController.previouslyReceiving()) {
                sourceActive.stream().filter(m -> !modeSelectors.contains(m) && DoorControls.key(m) != null)
                        .forEach(DoorControls::release);
            }
            Map<String, List<Module>> sources = index(sourceActive, modeSelectors);
            Integer sign = armed ? PhysicalTraction.reverserSign(sourceController, sourceActive) : null;
            if(armed && sourceController.automatic() && sourceController.traction().full()){
                var run=com.shanhaii.omiyadashpanels.operations.CabNavigation.matchingRun(level,sourceController);
                if(run!=null && run.controller!=null && run.controller.equals(((ModuleIdentity)(Object)sourceController).moduleId())){
                    if(run.automaticDirection!=0)sign=run.automaticDirection;
                    else if(sign==null || sign==0)sign=1;
                }
            }
            var doorCommand=armed ? sourceController.automaticDoors : null;
            if(doorCommand!=null && (doorCommand.tick()<level.getGameTime()-1 || doorCommand.tick()>level.getGameTime()))
                doorCommand=null;
            if(doorCommand!=null)sign=doorCommand.reverse()?-1:1;
            int travelSign = sign == null ? 0 : sourceController.rememberTravelSign(sign);
            var travelForward = armed ? PhysicalTraction.worldForward(sourceController) : null;
            if (travelForward != null && travelSign != 0) travelForward.mul(travelSign);
            // Door labels and relay wiring refer to the fixed vehicle front.
            if (sourceController != null && sourceController.rearActive) travelSign = -travelSign;
            var trailerAxes=new IdentityHashMap<Module,Vector3d>();
            var trailerPanels = new IdentityHashMap<Vehicle, Collection<List<Module>>>();
            Map<String,Vector3d> headings=Map.of();
            if(travelSign!=0 && sources.keySet().stream().anyMatch(k->k.startsWith("door:"))){
                for(var car:allCars)for(var desk:car.controllers){
                    var scope=PhysicalTraction.receiverModules(desk,car.modules);
                    var axis=DoorControls.wiredForward(level,desk,scope,cables,modeSelectors);
                    if(axis==null) {
                        axis=PhysicalTraction.worldForward(desk);
                        if (axis != null && desk.rearActive) axis.negate();
                    }
                    if(axis==null && doorCommand!=null)axis=doorForward(desk);
                    doorAxes.put(desk,axis);
                }
                // A trailer can carry only door panels and jumpers. Resolve both banks
                // across the whole body when the two handles are on different panels.
                for (var car : allCars) {
                    if (!car.controllers.isEmpty()) continue;
                    var doors = car.modules.stream()
                            .filter(m -> !modeSelectors.contains(m) && DoorControls.handle(m) != null).toList();
                    if (doors.isEmpty()) continue;
                    var panels = doors.stream().collect(java.util.stream.Collectors.groupingBy(m -> m.parentBlockEntity));
                    var bodyAxis = DoorControls.wiredForward(level, doors.getFirst(), doors, cables, modeSelectors);
                    for (var panel : panels.values()) {
                        var axis = panels.size() == 1 ? bodyAxis
                                : DoorControls.wiredForward(level, panel.getFirst(), panel, cables, modeSelectors);
                        if (axis == null) axis = bodyAxis;
                        if (axis == null) axis = doorForward(panel.getFirst());
                        for (var door : panel) trailerAxes.put(door, axis);
                    }
                    trailerPanels.put(car, panels.values());
                }
                var forward=doorAxes.get(sourceController);
                if(forward!=null)headings=doorHeadings(graph,vehicles,CouplingPanels.vehicle(sourceController),
                        new Vector3d(forward).mul(travelSign),doorAxes,trailerAxes);
            }
            if (armed) {
                for (var entry : sources.entrySet()) {
                    if (!entry.getKey().startsWith("door:")) continue;
                    entry.getValue().forEach(m -> permissions.put(m, CabOutputAuthority.Access.LOCAL));
                    if (travelSign > 0) continue;
                    Module opposite = CouplingControls.agreedSource(sources.getOrDefault(
                            DoorControls.sourceKey(entry.getKey(), travelSign), List.of()));
                    for (var target : entry.getValue()) {
                        Module peer=opposite;
                        if(peer==null && doorCommand!=null && DoorControls.handle(target)!=null)
                            peer=DoorControls.reversePeer(target,sourceActive.stream().filter(m->!modeSelectors.contains(m)).toList());
                        localDoorOutputs.put(target, peer != null && CouplingControls.compatible(peer, target)
                                && CouplingControls.ready(target) ? peer : null);
                    }
                }
            }
            if (level.getGameTime() % 2 == 0) {
                var feedback = new DoorFeedback();
                if (sourceController != null && travelSign != 0) {
                    for (String id : component) {
                        var vehicle = vehicles.get(id);
                        if (vehicle == null) { feedback.incomplete(); continue; }
                        var axis = vehicle.controllers.isEmpty() ? vehicle.modules.stream()
                                .map(trailerAxes::get).filter(Objects::nonNull).findFirst().orElse(null)
                                : doorAxes.get(vehicle.controllers.getFirst());
                        int alignment = vehicle == source ? travelSign : DoorControls.alignment(headings.get(id),axis);
                        feedback.sample(level, vehicle.modules, alignment, cables);
                    }
                }
                for (var car : allCars) for (var desk : car.controllers) desk.doors = feedback;
            }
            var roomLight = CouplingControls.agreedSource(sources.getOrDefault("name:客室灯",List.of()));
            var pantograph = CouplingControls.agreedSource(sources.getOrDefault("name:受电弓",List.of()));
            for (String id : component) {
                Vehicle vehicle = vehicles.get(id);
                if (vehicle == null) continue;
                if (vehicle.controllers.isEmpty()) {
                    if (relaySwitch(roomLight) || relaySwitch(pantograph)) {
                        for (var target : vehicle.modules) {
                            if (modeSelectors.contains(target) || !relaySwitch(target)) continue;
                            var leader = switch (target.getName()) {
                                case "客室灯" -> roomLight;
                                case "受电弓" -> pantograph;
                                default -> null;
                            };
                            if (relaySwitch(leader) && CouplingControls.copyForNetwork(leader,target)) {
                                permissions.put(target,CabOutputAuthority.Access.REMOTE);
                                nextDriven.add(target);
                            }
                        }
                    }
                    for (var doors : trailerPanels.getOrDefault(vehicle, List.of())) {
                        int alignment = DoorControls.alignment(headings.get(id), trailerAxes.get(doors.getFirst()));
                        if (doorCommand != null) {
                            var roles = doors.stream().map(DoorControls::handle).collect(java.util.stream.Collectors.toSet());
                            for (var door : doors)
                                applyAutomaticDoor(doorCommand, door, alignment, roles, permissions, nextDriven);
                        } else {
                            for (var door : doors)
                                applyManualDoor(sources, door, alignment, permissions, nextDriven);
                        }
                    }
                    continue;
                }
                boolean receivingBody = active && armed && vehicle != source && vehicle.isolated.isEmpty();
                var receiver = receivingBody ? com.shanhaii.dashpanels.reverser.traction.PhysicalTraction
                        .receiverController(vehicle.controllers, travelForward, sign == null || sign == 0) : null;
                for (TrainControlModule controller : vehicle.controllers) {
                    // A receiving controller may be a panel-only endpoint.  Keep
                    // the receiver scope aligned with the physical traction
                    // backend so a receiver without a uniquely bound cab can
                    // still consume the source trainline.
                    List<Module> controllable = receivingBody
                            ? com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.receiverModules(controller, vehicle.modules)
                            : com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabModules(controller, vehicle.modules);
                    boolean isolated = vehicle.isolated.size() == 1 && vehicle.isolated.contains(controller);
                    boolean receiving = receivingBody && controller == receiver;
                    var receiverForward=doorAxes.get(controller);
                    int doorAlignment=receiving?DoorControls.alignment(headings.get(id),receiverForward):0;
                    int matched = 0, rejected = 0;
                    if (receiving) {
                        var indexed=index(controllable, modeSelectors);
                        var doorHandles=EnumSet.noneOf(DoorControls.DoorHandle.class);
                        if(doorCommand!=null)for(var group:indexed.values())for(var module:group){
                            var handle=DoorControls.handle(module);
                            if(handle!=null)doorHandles.add(handle);
                        }
                        for (var entry : indexed.entrySet()) {
                            var targets = entry.getValue();
                            boolean door = entry.getKey().startsWith("door:");
                            boolean trainLight = isTrainLightRole(entry.getKey());
                            if (trainLight && !lightEndpoints.contains(id)) continue;
                            if (door) targets.forEach(m -> permissions.put(m, CabOutputAuthority.Access.STANDBY));
                            var handle=door && doorCommand!=null ? DoorControls.handle(targets.getFirst()) : null;
                            if(handle!=null){
                                for(var target:targets){
                                    if(applyAutomaticDoor(doorCommand,target,doorAlignment,doorHandles,permissions,nextDriven))matched++;
                                    else rejected++;
                                }
                                continue;
                            }
                            var candidates = sources.getOrDefault(sourceKey(entry.getKey(), doorAlignment), List.of());
                            Module leader = CouplingControls.agreedSource(candidates);
                            if (leader == null) {
                                rejected += targets.size();
                                if (door) targets.forEach(DoorControls::release);
                                else if (controller.previouslyReceiving()) targets.forEach(CouplingControls::release);
                                continue;
                            }
                            for (Module target : targets) {
                                if(com.shanhaii.omiyadashpanels.operations.AutomaticCoupling.owns(target)){nextDriven.add(target);continue;}
                                if (CouplingControls.copyForNetwork(leader, target)) {
                                    nextDriven.add(target); matched++;
                                    if (door) permissions.put(target, CabOutputAuthority.Access.REMOTE);
                                } else {
                                    rejected++;
                                    if (door) DoorControls.release(target);
                                    else if (controller.previouslyReceiving()) CouplingControls.release(target);
                                }
                            }
                        }
                    } else if (controller.previouslyReceiving()) {
                        // Also covers a world restart: release only this cab's controls.
                        controllable.stream().filter(m -> !modeSelectors.contains(m)).forEach(TrainControlNetwork::releaseReceiver);
                    }
                    if((active || CouplingPanels.body(controller)!=null) && !controllable.isEmpty() && !isolated && controller != sourceController && controller != receiver) {
                        // The inactive end must not leave a second traction/direction output asserted.
                        for(var module:controllable) {
                            if(modeSelectors.contains(module))continue;
                            CouplingControls.release(module);
                            if(module instanceof KeyedReverserModule)CouplingControls.command(module,0);
                        }
                    }
                    boolean controllerTransmitter = transmitters.contains(controller);
                    int status = controllable.isEmpty() ? TrainControlModule.WAITING
                            : isolated ? TrainControlModule.ISOLATED
                            : vehicle.isolated.size() > 1 || duplicate ? TrainControlModule.CONFLICT
                            : !active || !armed ? TrainControlModule.WAITING
                            : receiving ? TrainControlModule.RECEIVING
                            : controllerTransmitter ? TrainControlModule.TRANSMITTING : TrainControlModule.WAITING;
                    controller.trainlineCars = isolated ? Set.of(id) : component;
                    controller.updateStatus(status, controllable.size(), matched, rejected);
                    if (CouplingPanels.body(controller) != null) {
                        if (controller == sourceController) for (var module : controllable)
                            permissions.put(module, armed ? CabOutputAuthority.Access.LOCAL : CabOutputAuthority.Access.ARMING);
                        if (isolated) for (var module : controllable) permissions.put(module, CabOutputAuthority.Access.LOCAL);
                        if (receiving) for (var module : controllable) if (nextDriven.contains(module))
                            permissions.put(module, CabOutputAuthority.Access.REMOTE);
                        if (isolated || status == TrainControlModule.TRANSMITTING || status == TrainControlModule.RECEIVING && matched > 0)
                            heldBodies.remove(CouplingPanels.body(controller).getUniqueId());
                    }
                    Set<Module> scoped = Collections.newSetFromMap(new IdentityHashMap<>());
                    scoped.addAll(controllable);
                    nextViews.put(controller, new View(List.copyOf(vehicle.modules),
                            vehicle.isolated.isEmpty() ? List.copyOf(sourceActive) : List.of(), scoped, modeSelectors,
                            active && vehicle.isolated.isEmpty() ? sourceController : null, sourceController, component.size(),
                            receiving ? doorAlignment : 1));
                }
            }
        }
        for (Module old : DRIVEN.getOrDefault(level, Set.of())) {
            if (!nextDriven.contains(old) && old.parentBlockEntity != null && !old.parentBlockEntity.isRemoved()) {
                if (!modeSelectors.contains(old)) releaseReceiver(old);
            }
        }
        var commands = PANTOGRAPHS.computeIfAbsent(level, ignored -> new HashMap<>());
        commands.clear();
        var inputs = PANTOGRAPH_INPUTS.computeIfAbsent(level, ignored -> new HashMap<>());
        inputs.clear();
        var manager = CableNetworkManager.get(level);
        for (var vehicle : vehicles.values()) {
            for (var module : vehicle.modules) {
                if (!"受电弓".equals(module.getName()) || !relaySwitch(module)) continue;
                var channels = cables.get(module.getParentPos().asLong());
                if (channels != null) {
                    var channel = edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(
                            module.getName(), module instanceof Instruments.Control ? "PANTO" : "signal");
                    for (var sink : channels.getOrDefault(channel, Set.of())) {
                        if (sink.isModule()) continue;
                        var pos = net.minecraft.core.BlockPos.of(sink.position());
                        var face = net.minecraft.core.Direction.from3DDataValue(sink.direction());
                        inputs.merge(sink.position(), manager.getSignalAt(pos, face), Math::max);
                    }
                }
                var body = CouplingPanels.body(module);
                if (body == null) continue;
                var access = permissions.get(module);
                if (access == CabOutputAuthority.Access.LOCAL || access == CabOutputAuthority.Access.REMOTE) {
                    // Mirrored switches may coexist. A disagreeing pair must not raise the collector.
                    commands.merge(body.getUniqueId(), Boolean.TRUE.equals(CouplingControls.read(module)), Boolean::logicalAnd);
                }
            }
        }
        CabAtsAudio.sync(level,atsAudio);
        DRIVEN.put(level, nextDriven);
        VIEWS.put(level, nextViews);
        com.shanhaii.omiyadashpanels.cab.DeskDisplaySync.tick(level, nextViews);
        CabOutputAuthority.commit(level, permissions, modeSelectors, activeTransmitters, heldBodies, localDoorOutputs);
        com.shanhaii.omiyadashpanels.operations.AutomaticDriving.tick(level);
        com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.tick(level);
        com.shanhaii.omiyadashpanels.consist.CabTurnback.tick(level);
        com.shanhaii.omiyadashpanels.crew.CrewService.tick(level, nextViews.keySet());
        com.shanhaii.omiyadashpanels.operations.TimetableRecorder.tick(level);
    }
    private static boolean observeBrakeHandles(TrainControlModule desk, List<Module> modules) {
        var previous = desk.atsBrakePositions;
        previous.keySet().retainAll(modules);
        boolean applied = false;
        for (var m : modules) {
            int position;
            if (m instanceof Instruments.Control lever && lever.combined() != null)
                position = lever.combined().signal(lever.position(), 1);
            else if (m instanceof MNotchControllerModule notch && !notch.isThrottle()) position = notch.getAnalog();
            else if (m instanceof MultiValveModule valve) position = valve.getAnalog();
            else if (m instanceof SingleValveModule valve) position = valve.getAnalog();
            else continue;
            Integer old = previous.put(m, position);
            if (old == null || position == old) continue;
            if (m instanceof MNotchControllerModule || m instanceof Instruments.Control) applied |= position > old;
            else applied |= position == (m instanceof MultiValveModule ? 13 : 11);
        }
        return applied;
    }
    private static void updateAts(ServerLevel level,TrainControlModule lead,List<Module> handles,List<Vehicle> cars,List<Vehicle> consist,boolean complete){
        var desks=cars.stream().flatMap(v->v.controllers.stream()).toList();
        if(desks.isEmpty())return;
        boolean confirm=false,reset=false;
        for(var c:desks){
            boolean press=c.takeConfirm(),restore=c.takeReset();
            if (c == lead) {
                int edges = c.meters.buttons(handles);
                confirm = press || (edges & 1) != 0;
                reset = restore || (edges & 2) != 0;
            }
        }
        var desk=lead==null?desks.getFirst():lead;
        if (lead != null ? !lead.atsEnabled() || !lead.internalAts() : desks.stream().noneMatch(c->c.atsEnabled() && c.internalAts())) {
            for (var c : desks) if (c.protection.switchOff()) c.parentBlockEntity.setChanged();
            return;
        }
        boolean enabled=lead!=null&&lead.internalAts();
        var protection=desk.protection;
        for(var other:desks)if(other.protection.phase().ordinal()>protection.phase().ordinal())
            protection.copyFrom(other.protection);
        if(!enabled && desks.stream().noneMatch(c->c.protection.needsStandbyUpdate()))return;
        var physical=enabled?com.shanhaii.omiyadashpanels.operations.AutomaticDriving.atsSample(level,lead):null;
        var signals=jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider();
        var signal=physical==null?null:signals.signalForTrain(physical);
        if (lead != null) lead.observedSignal = signal;
        boolean located=physical!=null&&physical.edgeId()!=null&&!physical.edgeId().isBlank();
        boolean bypass=false;
        if(enabled){
            var run=com.shanhaii.omiyadashpanels.operations.CabNavigation.matchingRun(level,desk);
            if(run!=null && run.ignoreMissingSignal){
                var ops=com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(level.getServer());
                bypass=ops.permitsMissing(run,physical,signal);
            }
        }
        boolean stopped=complete;
        if(reset)for(var car:consist){
            var m=car.modules.isEmpty()?null:car.modules.getFirst();
            var body=m==null?null:CouplingPanels.body(m);
            stopped &= body!=null&&dev.ryanhcode.sable.Sable.HELPER.getVelocity(level,body,m.getParentPos().getCenter()).length()<.05;
        }
        var leadBody=lead==null?null:CouplingPanels.body(lead);
        double speed=leadBody==null?0:dev.ryanhcode.sable.Sable.HELPER.getVelocity(level,leadBody,lead.getParentPos().getCenter()).length();
        boolean moving=lead!=null && lead.automatic()
                ? !com.shanhaii.omiyadashpanels.operations.RailwayOperations.stopped(speed) : speed>=.05;
        boolean applied=enabled && observeBrakeHandles(lead, handles);
        if(protection.tick(enabled,signal,moving,bypass,located,confirm,reset,stopped,consist.stream().flatMap(v->v.controllers.stream()).anyMatch(TrainControlModule::emergencyInput),applied,speed*3.6,
                reset && leadBody!=null && com.shanhaii.omiyadashpanels.operations.RailwayOperations.stopped(speed) && protection.atStopTarget(level,physical),System.currentTimeMillis()))
            desk.parentBlockEntity.setChanged();
        for(var c:desks)if(c!=desk&&c.protection.copyFrom(protection))c.parentBlockEntity.setChanged();
    }
    // Always read the active desk, including on the far side of an unpowered trailer.
    private static void applyManualDoor(Map<String, List<Module>> sources, Module target, int alignment,
                                        Map<Module, CabOutputAuthority.Access> permissions, Set<Module> driven) {
        String key = DoorControls.sourceKey(DoorControls.key(target), alignment);
        var leader = CouplingControls.agreedSource(sources.getOrDefault(key, List.of()));
        if (leader != null && CouplingControls.copyForNetwork(leader, target)) {
            permissions.put(target, CabOutputAuthority.Access.REMOTE);
            driven.add(target);
        } else {
            permissions.put(target, CabOutputAuthority.Access.STANDBY);
            DoorControls.release(target);
        }
    }

    private static boolean applyAutomaticDoor(DoorControls.AutomaticCommand command,Module module,int alignment,
                                              Set<DoorControls.DoorHandle> roles,Map<Module,CabOutputAuthority.Access> permissions,
                                              Set<Module> driven) {
        var handle=DoorControls.handle(module);
        boolean split=roles.contains(handle==DoorControls.DoorHandle.LEFT_OPEN
                ? DoorControls.DoorHandle.LEFT_CLOSE : DoorControls.DoorHandle.RIGHT_CLOSE);
        if(alignment!=0 && DoorControls.setPressed(module,command.pressed(handle,alignment,split))){
            permissions.put(module,CabOutputAuthority.Access.REMOTE);driven.add(module);return true;
        }
        permissions.put(module,CabOutputAuthority.Access.STANDBY);DoorControls.release(module);return false;
    }
    private static boolean relaySwitch(Module module) {
        return module instanceof BlackSwitchModule || module instanceof SwitchModule
                || module instanceof Instruments.Control custom
                && custom.instrument().definition.template == com.shanhaii.omiyadashpanels.instrument.Instrument.Template.SWITCH;
    }

    private static void releaseReceiver(Module target) {
        if (DoorControls.key(target) != null) DoorControls.release(target);
        else CouplingControls.release(target);
    }

    /** A mode switch must remain local; forwarding it would turn receivers into transmitters. */
    private static Set<Module> modeSelectors(Map<Long,Map<String,Set<CableNetworkSink>>> cables, Collection<Vehicle> vehicles) {
        record Channel(long position, String name) { }
        Set<Channel> modeInputs = new HashSet<>();
        for (Vehicle vehicle : vehicles) for (TrainControlModule controller : vehicle.controllers) {
            for(String localInput:List.of(TrainControlModule.ISOLATE,TrainControlModule.EMERGENCY,TrainControlModule.ACKNOWLEDGE,TrainControlModule.ATS_CONFIRM,TrainControlModule.ATS_RESET,TrainControlModule.ATS_ENABLE,TrainControlModule.RECORD))modeInputs.add(new Channel(controller.getParentPos().asLong(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(controller.getName(),localInput)));
            modeInputs.add(new Channel(controller.getParentPos().asLong(),edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(controller.getName(),TrainControlModule.AUTO_MODE)));
            modeInputs.add(new Channel(controller.getParentPos().asLong(),
                    edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge
                            .channelName(controller.getName(), TrainControlModule.SWITCH)));
        }
        Set<Channel> sources = new HashSet<>();
        cables.forEach((position, channels) ->
                channels.forEach((name, sinks) -> {
                    if (sinks.stream().anyMatch(sink -> sink.isModule()
                            && modeInputs.contains(new Channel(sink.position(), sink.sinkChannel())))) {
                        sources.add(new Channel(position, name));
                    }
                }));
        Set<Module> result = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Vehicle vehicle : vehicles) for (Module module : vehicle.modules) {
            // A user-named lead/MU switch is a local mode selector even when it
            // has not yet been wired to the total controller. Forwarding it by
            // name would let a receiver feed its own mode signal back into the
            // connected control network.
            if (namedModeSelector(module)
                    || sources.stream().anyMatch(source -> source.position() == module.getParentPos().asLong()
                    && (source.name().equals(module.getName()) || source.name().startsWith(module.getName() + " - "))))
                result.add(module);
        }
        return result;
    }

    private static boolean namedModeSelector(Module module) {
        if (!(module instanceof SwitchModule || module instanceof MomentarySwitchModule
                || module instanceof KeySwitchModule || module instanceof PushButtonModule
                || module instanceof BlackSwitchModule || module instanceof ATSButtonModule
                || module instanceof Instruments.Control custom && !custom.lever())) return false;
        String name = module.getName();
        if (name == null || name.isBlank()) return false;
        return name.contains("本务") || name.contains("本務") || name.contains("重联") || name.contains("重聯");
    }

    private static Map<String, List<Module>> index(List<Module> modules, Set<Module> excluded) {
        Map<String, List<Module>> result = new LinkedHashMap<>();
        for (Module module : modules) {
            if (excluded.contains(module) || !CouplingControls.supported(module)) continue;
            if (module instanceof Instruments.Control control
                    && com.shanhaii.omiyadashpanels.instrument.WiperMotion.selected(control.instrument())>=0) continue;
            for (String key : matchKeys(module)) result.computeIfAbsent(key, ignored -> new ArrayList<>()).add(module);
        }
        return result;
    }

    private static String sourceKey(String targetKey, int doorAlignment) {
        if ("role:headlight".equals(targetKey)) return "role:taillight";
        if ("role:taillight".equals(targetKey)) return "role:headlight";
        return DoorControls.sourceKey(targetKey, doorAlignment);
    }

    public static void automaticLights(View view,int direction) {
        if(direction==0)return;
        for(var module:view.controllable()){
            if(view.modeSelectors().contains(module))continue;
            String role=keywordRole(module);
            if(isTrainLightRole(role))CouplingControls.command(module,"role:headlight".equals(role)==(direction>0));
        }
    }

    public static String placementLight(Module module) {
        String role = keywordRole(module);
        return isTrainLightRole(role) ? role : null;
    }

    private static boolean isTrainLightRole(String role) {
        return "role:headlight".equals(role) || "role:taillight".equals(role);
    }

    /**
     * Normal controls remain name-addressed. Driving handles use role keys so
     * renamed A/B-end controls still represent the same physical function.
     * Head and tail lights use separate keys and cross-match at the far end.
     */
    static List<String> matchKeys(Module module) {
        String door = DoorControls.key(module);
        if (door != null) return List.of(door);
        String role = keywordRole(module);
        if (role != null) return List.of(role);
        return List.of("name:" + module.getName());
    }

    /**
     * Driving handles are physically equivalent even when a copied cab was
     * renamed with an A/B end prefix.  Keep the type checks for normal
     * installations and accept the explicit Chinese/English function words
     * for copied or third-party handles whose module type differs.
     */
    private static String keywordRole(Module module) {
        if (PhysicalTraction.throttle(module)) return "role:traction";
        if (isBrakeRole(module)) return "role:brake";
        if (module instanceof KeyedReverserModule || module instanceof ReverserControllerModule)
            return "role:reverser";
        if (module == null || !CouplingControls.supported(module)) return null;
        String name = module.getName() == null ? "" : module.getName().toLowerCase(Locale.ROOT);
        if (CouplingControls.read(module) instanceof Boolean) {
            String lightName = name.replace(" ", "").replace("_", "").replace("-", "");
            if (containsAny(lightName, "车头灯", "車頭燈", "前照灯", "前照燈", "头灯", "頭燈",
                    "headlight", "frontlight", "headlamp", "frontlamp")) return "role:headlight";
            if (containsAny(lightName, "车尾灯", "車尾燈", "尾灯", "尾燈", "尾标灯", "尾標燈",
                    "taillight", "rearlight", "taillamp", "rearlamp", "markerlight")) return "role:taillight";
        }
        if (containsAny(name, "牵引", "牵引器", "throttle", "traction")) return "role:traction";
        if (containsAny(name, "制动", "刹车", "brake")) return "role:brake";
        if (containsAny(name, "换向", "方向", "reverser")) return "role:reverser";
        return null;
    }

    private static boolean containsAny(String value, String... words) {
        for (String word : words) if (value.contains(word)) return true;
        return false;
    }

    private static boolean isBrakeRole(Module module) {
        return module instanceof MultiValveModule || module instanceof SingleValveModule
                || module instanceof MNotchControllerModule notch && !notch.isThrottle();
    }
}
