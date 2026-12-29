package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.consist.TimetablePlacement;
import com.shanhaii.omiyadashpanels.consist.TimetablePlacement.Plan;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Persistent operational time, route revisions and service instances. Never fakes a physical action. */
public final class RailwayOperations extends SavedData {
    public static final double STOPPED_SPEED=1.0/3.6; // m/s, strict timetable threshold
    public static boolean stopped(double speed){return Math.abs(speed)<STOPPED_SPEED;}
    public enum Action { ORIGIN, STOP, PASS, REVERSE, DETACH, ATTACH, TERMINATE, LOOP;
        public boolean passengerStop(){return this==ORIGIN || this==STOP || this==REVERSE || this==TERMINATE;}
    }
    public enum DoorSide { NONE, LEFT, RIGHT, BOTH }
    public record Step(Action action, String station, long offsetSeconds, int loopTo,
                       String edgeId, String fromNodeId, UUID stationId, UUID trackId, UUID approachId,
                       double position, long departureOffsetSeconds, long minimumDwell, double speedLimit,
                       UUID vehicleEndId, UUID targetEndId, DoorSide doorSide, Boolean transit) {
        public Step(Action action,String station,long offsetSeconds,int loopTo,String edgeId,String fromNodeId,
                    UUID stationId,UUID trackId,UUID approachId,double position,long departureOffsetSeconds,
                    long minimumDwell,double speedLimit,UUID vehicleEndId,UUID targetEndId,DoorSide doorSide){
            this(action,station,offsetSeconds,loopTo,edgeId,fromNodeId,stationId,trackId,approachId,position,
                    departureOffsetSeconds,minimumDwell,speedLimit,vehicleEndId,targetEndId,doorSide,null);
        }
        public Step {
            if (doorSide == null || !action.passengerStop()) doorSide = DoorSide.NONE;
        }
        public boolean passengerReversal(){return action==Action.REVERSE && doorSide!=DoorSide.NONE;}
        public Step(Action action,String station,long offsetSeconds,int loopTo,String edgeId,String fromNodeId,
                    UUID stationId,UUID trackId,UUID approachId,double position,long departureOffsetSeconds,
                    long minimumDwell,double speedLimit,UUID vehicleEndId,UUID targetEndId) {
            this(action,station,offsetSeconds,loopTo,edgeId,fromNodeId,stationId,trackId,approachId,position,
                    departureOffsetSeconds,minimumDwell,speedLimit,vehicleEndId,targetEndId,DoorSide.NONE);
        }
        public Step(Action a,String s,long t,int l) { this(a,s,t,l,"","",null,null,null,.5,t,0,80,null,null); }
    }
    public static final class RevisionConflict extends IllegalStateException {
        public RevisionConflict() { super("路径已被其他调度员修改，请重新载入后合并修改"); }
    }
    public record Route(UUID id, String name, int revision, List<Step> steps, boolean published, boolean untimed) {
        public Route(UUID id,String name,int revision,List<Step> steps,boolean published){this(id,name,revision,steps,published,false);}
        public Route(UUID id,String name,int revision,List<Step> steps) { this(id,name,revision,steps,false); }
    }
    public record Service(UUID id, UUID route, String trainNumber, long departureSecond, boolean daily, long effectiveDay,
                          int operatingDays,long finalDay,int maxCycles,long minimumCycleInterval,UUID requiredVehicle,Plan placement) {
        public Service(UUID id,UUID route,String train,long departure,boolean daily,long day,int days,long end,int cycles,long interval,UUID vehicle){
            this(id,route,train,departure,daily,day,days,end,cycles,interval,vehicle,null);
        }
        boolean existing(){return placement==null || placement.source().equals("existing");}
        public Service(UUID id,UUID route,String train,long departure,boolean daily,long day){this(id,route,train,departure,daily,day,127,Long.MAX_VALUE,0,0,null);}
    }
    public record Issue(String group,String edge,String node,String section,String station,String owner,boolean missingSignalBypassAvailable) {
        public Issue(String group,String edge,String node,String section,String station,String owner) {
            this(group,edge,node,section,station,owner,false);
        }
        public static Issue track(String group,String edge){return new Issue(group,edge,"","","","",false);}
    }
    public static final class Run {
        public final UUID id;
        public final UUID service;
        public final String trainNumber;
        public Route route;
        public long departure;
        public boolean pathOnly;
        public Issue issue;
        public int step;
        public List<OperationalPathfinder.Waypoint> entryPath;
        public String state = "WAITING_TIME";
        public UUID vehicle,controller;
        public String dimension="",reason="";
        public long arrived=-1,cycleOffset;
        public int cycle;
        public int maxCycles;
        public long minimumCycleInterval;
        public UUID requiredVehicle;
        public Plan placement;
        public String placementJob;
        /** Body identities in original placement order, independent of the active cab and MU topology. */
        public List<UUID> placementBodies;
        public List<UUID> placementParts;
        public String removalState, removalMessage;
        transient int removalChecks;
        public boolean departureAirPending;
        public UUID instance, previousRun, successor, completedController;
        public Set<Long> berthChunks;
        public boolean pendingPlacement, placementStarted, placementFailed, awaitingCab;
        public int preparationTicks;
        transient int nextPoll;
        public UUID numberVehicle, releasedVehicle;
        public String couplingOwner, couplingPartner;
        public Set<Long> loadingChunks=new HashSet<>();
        public Integer reversalTarget;
        public int automaticDirection;
        /** Original cab polarity while reversing to the current STOP. Zero means normal travel. */
        public int returnDirection;
        public boolean returnMoving;
        public Long doorsOpenedAt, doorsClosingAt;
        transient long lastDoorSample;
        transient int stationaryDoorTicks;

        // A low-speed berth capture stops the train. The doors need a separate, continuous standstill.
        boolean readyToOpenDoors(long tick) {
            if (!(Math.abs(lastSpeed) < 0.05 / 3.6)) stationaryDoorTicks = 0;
            else if (stationaryDoorTicks == 0 || tick != lastDoorSample && tick != lastDoorSample + 1) stationaryDoorTicks = 1;
            else if (tick != lastDoorSample) stationaryDoorTicks = Math.min(5, stationaryDoorTicks + 1);
            lastDoorSample = tick;
            return stationaryDoorTicks >= 5;
        }
        // A reloaded closing cycle gets a fresh real-time clearance interval.
        transient Long closeStartedMillis;
        public boolean leftCloseButton, rightCloseButton;
        public Map<UUID,Integer> platformDoorControls;
        public boolean platformObstruction;
        public String operationStage="";
        public boolean endsSecured;
        public double lastSpeed,remaining;
        public boolean distanceKnown,manualPairSeen,manualWorkDone;
        public int distanceStep,distanceCycle;
        public long lastObserved=-1;
        public boolean paused;
        public boolean ignoreMissingSignal;public UUID manualArrivalAction;
        public UUID warnedStop;
        public String bypassEdge="";
        public List<ActionResult> actual=new ArrayList<>();
        public UUID actionId(){return actionId(step);}
        public UUID actionId(int index){return UUID.nameUUIDFromBytes((id+":"+cycle+":"+index).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        /** PASS points describe the track leading to the next scheduled operation. */
        public Step nextOperation() {
            int index = step;
            while (index+1 < route.steps().size() && route.steps().get(index).action()==Action.PASS) index++;
            return route.steps().get(index);
        }
        public boolean hasTimetable(){return !route.untimed() && !pathOnly;}
        public long earliestDeparture(){
            long dwellEnd=arrived+route.steps.get(step).minimumDwell();
            return hasTimetable()?Math.max(plannedDeparture(),dwellEnd):dwellEnd;
        }
        public boolean departureDue(long now){
            return arrived>=0 && (pathOnly && !route.untimed() || now>=earliestDeparture());
        }
        public long plannedArrival(){return departure+cycleOffset+route.steps.get(step).offsetSeconds;}
        public long plannedDeparture(){return departure+cycleOffset+route.steps.get(step).departureOffsetSeconds;}

        public Run(UUID id, UUID service, String trainNumber, Route route, long departure) {
            this.id = id; this.service = service; this.trainNumber = trainNumber; this.route = route; this.departure = departure;
        }
    }
    public record ActionResult(UUID id,int cycle,int step,long arrived,long departed) {}
    private static final Gson GSON = new Gson();
    private double seconds = 6 * 3600;
    private boolean migrateClock;
    private int realSecondsPerDay; // Zero preserves the world's existing NeoForge day speed.
    private double clockRate = 72;
    private double expectedStepSeconds = 3.6;
    private long lastNanos;
    private int lastServerTick;
    private int lastPlacementTick = Integer.MIN_VALUE;
    private double lastWallStep;
    private final Map<UUID, Route> routes = new LinkedHashMap<>();
    // Only needed while a newer draft shadows a published route.
    private final Map<UUID, Route> previousPublications = new LinkedHashMap<>();
    private Route scheduledRoute(UUID id) {
        Route latest = routes.get(id);
        return latest != null && latest.published ? latest : previousPublications.get(id);
    }

    private final Map<UUID, Service> services = new LinkedHashMap<>();
    private final Map<UUID, Run> runs = new LinkedHashMap<>();
    private final Map<UUID, Long> dispatched = new HashMap<>();
    private transient MinecraftServer runtime;
    public static RailwayOperations get(MinecraftServer server) {
        var ops=server.overworld().getDataStorage().computeIfAbsent(new Factory<>(RailwayOperations::new, RailwayOperations::load), "reverser_addon_operations");
        ops.runtime=server;
        return ops;
    }
    /** Existing module UUIDs survive assembly; blueprint copies receive new UUIDs and cannot claim these runs. */
    public static void remapAssembly(dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform transform,Iterable<net.minecraft.core.BlockPos> moved){
        var level=transform.getLevel();var ops=get(level.getServer());
        for(var old:moved)if(com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,transform.apply(old)) instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity panel)
            for(var m:panel.getModules().values())if(m instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule){
                var id=((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)m).moduleId();var body=com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(m);
                for(var run:ops.runs.values())if(id.equals(run.controller)&&body!=null){
                    if(Objects.equals(run.requiredVehicle,run.vehicle))run.requiredVehicle=body.getUniqueId();
                    run.vehicle=body.getUniqueId();run.dimension=level.dimension().location().toString();
                    OperationalChunkTickets.observe(level,run,panel.getBlockPos());ops.setDirty();
                }
            }
    }
    public double seconds() { return seconds; }
    public Collection<Run> runs() { return List.copyOf(runs.values()); }
    public void checkCatalogRemoval(String id) {
        for (var service : services.values()) {
            if (service.placement!=null && id.equals(service.placement.catalogId()))
                throw new IllegalArgumentException("班次 "+service.trainNumber+" 仍使用此版本，请先更换车辆来源");
        }
        for (var run : runs.values()) {
            if (run.placement!=null && id.equals(run.placement.catalogId()) && !Set.of("COMPLETE","CANCELLED").contains(run.state))
                throw new IllegalArgumentException("运行中的班次 "+run.trainNumber+" 仍使用此版本");
        }
    }
    // Minecraft starts its first solar day at 06:00. Midnight advances the calendar day.
    public double clockRate() { return clockRate; }
    public double expectedStepSeconds() { return expectedStepSeconds; }
    public void resetWallAnchor() { lastNanos = 0; }
    public boolean hasRealDayLength() { return realSecondsPerDay > 0; }

    /** Called in place of the normal daylight increment, only while daylight is actually ticking. */
    public long advanceRealDay(ServerLevel level) {
        int tick = level.getServer().getTickCount();
        long now = System.nanoTime();
        double elapsed = lastNanos != 0 && tick == lastServerTick + 1 ? (now - lastNanos) / 1e9 : 0.05;
        lastNanos = now;
        lastServerTick = tick;
        lastWallStep = elapsed * 86400 / realSecondsPerDay;
        double solarTicks = level.getDayTimeFraction() + elapsed * 24000 / realSecondsPerDay;
        long whole = (long) solarTicks;
        level.setDayTimeFraction((float) (solarTicks - whole));
        return whole;
    }

    public void configureClock(ServerLevel world, Integer length, Integer alignSecond) {
        if (length == null && alignSecond == null) throw new IllegalArgumentException("请输入日长或对齐时刻");
        if (length != null && length < 1) throw new IllegalArgumentException("现实日长必须为正整数秒");
        if (alignSecond != null && (alignSecond < 0 || alignSecond >= 86400))
            throw new IllegalArgumentException("对齐时刻须在 00:00:00 至 23:59:59 之间");

        if (alignSecond != null) {
            long current = world.getDayTime();
            long operatingDay = Math.floorDiv(current, 24000) + (Math.floorMod(current, 24000) >= 18000 ? 1 : 0);
            // A fresh world starts at 06:00. Its first representable pre-dawn is the next morning.
            if (operatingDay == 0 && alignSecond < 21600) operatingDay = 1;
            int tenthTicks = (alignSecond - 21600) * 10;
            world.setDayTime(operatingDay * 24000 + Math.floorDiv(tenthTicks, 36));
            world.setDayTimeFraction(Math.floorMod(tenthTicks, 36) / 36f);
        }
        if (length != null) {
            realSecondsPerDay = length;
            world.setDayTimePerTick(1200f / length);
        }
        resetWallAnchor();
        tickWorld(world);
        world.getServer().forceTimeSynchronization();
        setDirty();
    }

    public void tickWorld(ServerLevel world) {
        float speed = world.getDayTimePerTick();
        clockRate = hasRealDayLength() ? 86400.0 / realSecondsPerDay : 72.0 * (speed > 0 ? speed : 1);
        expectedStepSeconds = hasRealDayLength() ? lastWallStep : clockRate / 20;
        // The saved fractional tick is a float. Round its sub-microsecond error at exact HH:mm:ss.
        double fractionSeconds = Math.round(world.getDayTimeFraction() * 3.6 * 1e6) / 1e6;
        updateWorldSeconds(Math.round((world.getDayTime() % 24000 * 3.6 + fractionSeconds) * 1e6) / 1e6
                + world.getDayTime() / 24000 * 86400.0 + 21600);
        int tick = world.getServer().getTickCount();
        if (tick != lastPlacementTick) {
            lastPlacementTick = tick;
            advancePlacements(run -> TimetablePlacement.dispatch(world.getServer(), run));
            if (tick % 5 == 0) advanceRemovals(run ->
                    com.shanhaii.omiyadashpanels.consist.ConsistService.retire(world.getServer(),run));
        }
    }

    public void tickWorld(long dayTime) {
        updateWorldSeconds(Math.max(0, dayTime) * 3.6 + 21600);
    }

    private void updateWorldSeconds(double worldSeconds) {
        if(migrateClock){
            long days=(long)worldSeconds/86400-(long)seconds/86400;
            long delta=days*86400;
            services.replaceAll((id,s)->new Service(s.id,s.route,s.trainNumber,s.departureSecond,s.daily,
                    s.effectiveDay+days,s.operatingDays,s.finalDay==Long.MAX_VALUE?s.finalDay:s.finalDay+days,
                    s.maxCycles,s.minimumCycleInterval,s.requiredVehicle,s.placement));
            dispatched.replaceAll((id,day)->day+days);
            for(var r:runs.values()){
                r.departure+=delta;
                if(r.arrived>=0)r.arrived=Math.max(0,r.arrived+(long)worldSeconds-(long)seconds);
                if(r.lastObserved>=0)r.lastObserved+=delta;
                r.actual.replaceAll(row->new ActionResult(row.id,row.cycle,row.step,row.arrived+delta,row.departed+delta));
            }
            migrateClock=false;setDirty();
        }
        seconds=worldSeconds;
        tick();
    }

    /** An enabled cab may collect the next service before its published departure. */
    public Run prepareNext(String number, UUID vehicle) {
        String train = CabNavigation.number(number);
        if (standby(train,vehicle)) return null;
        if (train.isEmpty() || runs.size()>=1024 || runs.values().stream().anyMatch(r ->
                train.equals(CabNavigation.number(r.trainNumber)) && !Set.of("COMPLETE","CANCELLED").contains(r.state))) return null;
        var chosen=nextService(train,vehicle);
        return chosen==null?null:dispatch(chosen.service(),chosen.day());
    }

    boolean standby(String number,UUID vehicle) {
        if(vehicle==null)return false;
        String train=CabNavigation.number(number);
        return runs.values().stream().anyMatch(r->"COMPLETE".equals(r.state) && vehicle.equals(r.vehicle)
                && train.equals(CabNavigation.number(r.trainNumber)));
    }

    // A live binding always wins, including a paused or blocked train. A due
    // service behind it stays queued until that binding has finished.
    Run currentRun(String number) {
        String train=CabNavigation.number(number);
        Run first=null;
        boolean tied=false;
        for(var r:runs.values()){
            if(r.pendingPlacement || Set.of("COMPLETE","CANCELLED").contains(r.state) || !train.equals(CabNavigation.number(r.trainNumber)))continue;
            if(first==null || first.controller==null && r.controller!=null ||
                    first.controller==null && r.controller==null && r.departure<first.departure){
                first=r;
                tied=false;
            } else if(first.controller!=null && r.controller!=null ||
                    first.controller==null && r.controller==null && r.departure==first.departure)tied=true;
        }
        return tied?null:first;
    }

    /** A later job collected before coupling may yield while still waiting at its origin. */
    public boolean preselected(Run run){
        return !run.pathOnly && run.departure>seconds && run.cycle==0 && run.step==0 && stopped(run.lastSpeed)
                && !run.paused && run.doorsOpenedAt==null && run.operationStage.isEmpty()
                && Set.of("DWELL","WAITING_TIME","WAITING_ADAPTER").contains(run.state);
    }

    /** Only jobs for members of this control network may change its working number. */
    public Run consistRun(String lead,Set<String> numbers,Set<UUID> bodies){
        Run selected=null;
        var waiting=new ArrayList<Run>();
        for(var run:runs.values()){
            if(run.controller==null || run.vehicle==null || !bodies.contains(run.vehicle)
                    || Set.of("COMPLETE","CANCELLED").contains(run.state))continue;
            String activeNumber=CabNavigation.number(run.trainNumber);
            if(!numbers.contains(activeNumber))return null;
            // A paused job from before a local renumber is not a new request to borrow the rear number.
            if(run.paused && run.numberVehicle==null && !activeNumber.equals(CabNavigation.number(lead)))return null;
            if(preselected(run))waiting.add(run);
            else if(selected==null)selected=run;
            else return null;
        }
        if(selected==null)selected=dueConsistRun(lead,numbers,bodies);
        if(selected==null && waiting.size()==1)return waiting.getFirst();
        for(var future:waiting){
            releaseDesk(future,null);
            future.arrived=-1;
            future.state="WAITING_TIME";
        }
        return selected;
    }

    public Run dueConsistRun(String lead,Set<String> numbers,Set<UUID> bodies){
        Run selected=null;
        for(String number:numbers){
            var run=currentRun(number);
            if(run==null || run.controller!=null || run.paused || !run.route.published()
                    || Set.of("FAULT","EMERGENCY").contains(run.state)
                    || run.vehicle!=null && !bodies.contains(run.vehicle)
                    || run.requiredVehicle!=null && !bodies.contains(run.requiredVehicle)
                    || !run.pathOnly && run.departure>(long)seconds)continue;
            if(selected==null || run.departure<selected.departure
                    || run.departure==selected.departure && number.equals(CabNavigation.number(lead)))selected=run;
        }
        return selected;
    }

    void releaseDesk(Run run,UUID nextVehicle){
        run.releasedVehicle=run.vehicle;
        run.vehicle=nextVehicle;
        run.numberVehicle=null;
        run.controller=null;
        run.entryPath=null;
        run.loadingChunks.clear();
        run.automaticDirection=0;
        run.returnDirection=0;
        run.returnMoving=false;
        run.distanceKnown=false;
        run.state="WAITING_ADAPTER";
        run.reason="";
        setDirty();
    }

    private record NextService(Service service,long day) {}
    Long nextDepartureTime(String number,UUID vehicle){
        var next=nextService(CabNavigation.number(number),vehicle);
        return next==null?null:next.day*86400+next.service.departureSecond;
    }
    public String nextAssignedNumber(UUID vehicle) {
        if(vehicle==null)return "";
        var next=nextService("",vehicle);
        return next==null?"":next.service().trainNumber();
    }
    public boolean hasNumber(String name,UUID body){
        String n=CabNavigation.number(name);
        return runs.values().stream().anyMatch(r->!r.pendingPlacement && !Set.of("COMPLETE","CANCELLED").contains(r.state)
                && CabNavigation.number(r.trainNumber).equals(n) && (r.requiredVehicle==null || body.equals(r.requiredVehicle)))
                || hasScheduledMatch(n,body);
    }
    // Physical ATS-S stores numeric IDs padded to four digits. Preserve exact timetable
    // spelling and accept a shorter spelling only when there is one possible service number.
    public String serviceNumberForAts(String ats) {
        if(ats.length()!=4 || !ats.chars().allMatch(c->c>='0'&&c<='9'))return ats;
        var numbers=new HashSet<String>();
        for(var s:services.values())numericAlias(ats,s.trainNumber,numbers);
        for(var r:runs.values())if(!Set.of("COMPLETE","CANCELLED").contains(r.state))numericAlias(ats,r.trainNumber,numbers);
        return numbers.size()==1?numbers.iterator().next():ats;
    }
    private static void numericAlias(String ats,String value,Set<String> matches){
        String n=CabNavigation.number(value);
        if(!n.isEmpty()&&n.length()<=4 && ("0000".substring(n.length())+n).equals(ats))matches.add(n);
    }
    public boolean hasScheduledMatch(String number,UUID body) {
        return body!=null && !CabNavigation.number(number).isEmpty() && nextService(CabNavigation.number(number),body)!=null;
    }
    private NextService nextService(String train, UUID vehicle) {
        long earliest=Long.MAX_VALUE;
        Service chosen=null;
        boolean ambiguous=false;
        for (var service:services.values()) {
            if ((train.isEmpty() ? !Objects.equals(vehicle,service.requiredVehicle) : !train.equals(CabNavigation.number(service.trainNumber))) ||
                    service.requiredVehicle!=null && !service.requiredVehicle.equals(vehicle)) continue;
            var candidate=nextDeparture(service);
            if(candidate==null)continue;
            long time=candidate;
            if(time==earliest)ambiguous=true;
            if(time<earliest){earliest=time;chosen=service;ambiguous=false;}
        }
        if(chosen==null || ambiguous) return null;
        return new NextService(chosen,earliest/86400);
    }

    private Long nextDeparture(Service service){
        if(!service.existing() || service.departureSecond<0 || scheduledRoute(service.route)==null)return null;
        long first=Math.max((long)seconds/86400,Math.max(service.effectiveDay,dispatched.getOrDefault(service.id,-1L)+1));
        for(long day=first;day<=first+7&&day<=service.finalDay;day++){
            if(!service.daily&&day!=service.effectiveDay)break;
            long time=day*86400+service.departureSecond;
            if(time>=seconds && (service.operatingDays&(1<<Math.floorMod(day,7)))!=0)return time;
        }
        return null;
    }
    record Candidate(UUID id,String number,String route,long departure,boolean scheduled){}
    List<Candidate> candidates(String number,UUID body){
        if(body==null||runs.values().stream().anyMatch(r->body.equals(r.vehicle)&&!Set.of("COMPLETE","CANCELLED").contains(r.state)))return List.of();
        var result=new ArrayList<Candidate>();
        String train=CabNavigation.number(number);
        for(var r:runs.values())if(!r.pendingPlacement&&r.controller==null&&!r.paused&&r.route.published&&!Set.of("COMPLETE","CANCELLED","FAULT","EMERGENCY").contains(r.state)
                &&(r.vehicle==null||body.equals(r.vehicle))&&(r.requiredVehicle==null||body.equals(r.requiredVehicle))
                &&(body.equals(r.requiredVehicle)||train.equals(CabNavigation.number(r.trainNumber))))
            result.add(new Candidate(r.id,r.trainNumber,r.route.name,r.departure,false));
        for(var s:services.values()){
            if(s.requiredVehicle!=null&&!body.equals(s.requiredVehicle)||!body.equals(s.requiredVehicle)&&!train.equals(CabNavigation.number(s.trainNumber)))continue;
            if(runs.values().stream().anyMatch(r->s.id.equals(r.service)&&!Set.of("COMPLETE","CANCELLED").contains(r.state)))continue;
            Long time=nextDeparture(s);
            if(time!=null)result.add(new Candidate(s.id,s.trainNumber,scheduledRoute(s.route).name,time,true));
        }
        result.removeIf(candidate->{
            var active=currentRun(candidate.number());
            return active!=null && !candidate.id.equals(active.id);
        });
        result.sort(Comparator.comparingLong(Candidate::departure));return result;
    }
    Run select(Candidate candidate){
        return candidate.scheduled?(runs.size()<1024?dispatch(services.get(candidate.id),candidate.departure/86400):null):runs.get(candidate.id);
    }
    private Run dispatch(Service s,long day) {
        Route route=scheduledRoute(s.route);
        if(route==null || !route.published || day<=dispatched.getOrDefault(s.id,-1L)) return null;
        Run run=new Run(UUID.randomUUID(), s.id, s.trainNumber, route, day*86400+s.departureSecond);
        prepare(run,s,day+":0");
        runs.put(run.id,run);dispatched.put(s.id,day);setDirty();
        return run;
    }
    private void prepare(Run run,Service service,String occurrence) {
        run.maxCycles=service.maxCycles;
        run.minimumCycleInterval=service.minimumCycleInterval;
        run.requiredVehicle=service.requiredVehicle;
        run.placement=service.placement;
        run.awaitingCab=run.placement!=null && !run.placement.mode().equals("cab");
        if(service.existing())return;
        run.placementJob="timetable:"+service.id+":"+occurrence;
        run.pendingPlacement=true;
        run.awaitingCab=true;
        run.state="WAITING_PLACEMENT";
        run.reason=run.placement.continuation()?"等待上班交车":"已排队，等待放车";
    }
    /** Invoked once per real server tick, even when the operating clock is stopped or accelerated. */
    void advancePlacements(java.util.function.Function<Run, JsonObject> dispatcher) {
        boolean launched=false;
        for (Run run : runs.values()) {
            if (!run.pendingPlacement || run.paused || run.placementFailed || "CANCELLED".equals(run.state)) continue;
            if (!run.placementStarted && launched) continue;
            if (++run.preparationTicks > run.placement.retryTicks()) {
                failPlacement(run, "准备超时，转人工处理 · " + run.reason);
                continue;
            }
            setDirty();
            if (run.nextPoll > 0) {
                run.nextPoll--;
                continue;
            }
            run.nextPoll=9;
            if (run.placement.continuation()) {
                handover(run);
                continue;
            }
            if (!run.placementStarted) {
                launched=true;
                run.placementStarted=true;
            }
            try {
                JsonObject reply=dispatcher.apply(run);
                String message=reply.has("message") && !reply.get("message").isJsonNull() ? reply.get("message").getAsString() : "";
                switch (reply.get("state").getAsString()) {
                    case "waiting" -> run.reason=message.isBlank()?"等待落轨条件":message;
                    case "placing" -> {
                        run.state="PLACING";
                        run.reason=message.isBlank()?"正在落轨与初始化":message;
                        run.nextPoll=0;
                    }
                    case "ready" -> {
                        UUID vehicle=UUID.fromString(reply.get("vehicle").getAsString());
                        List<UUID> bodies=DepartureAir.bodies(reply,run.placement.lead(),vehicle);
                        if (bind(run, UUID.fromString(reply.get("instance").getAsString()),vehicle,
                                UUID.fromString(reply.get("controller").getAsString()),run.placement.dimension())) {
                            run.placementBodies=bodies;
                            if (run.placement.removeOnComplete() && reply.has("placed")) {
                                run.placementParts=new ArrayList<>();
                                for (var part:reply.getAsJsonArray("placed"))
                                    run.placementParts.add(UUID.fromString(part.getAsString()));
                            }
                            run.departureAirPending="auto".equals(run.placement.mode());
                        }
                    }
                    case "failed" -> failPlacement(run, message.isBlank()?"放车服务报告失败":message);
                    default -> failPlacement(run, "未知放车响应，请核对作业");
                }
            } catch (RuntimeException ex) {
                failPlacement(run, "放车作业异常 · " + Objects.toString(ex.getMessage(),ex.getClass().getSimpleName()));
            }
        }
    }

    private void failPlacement(Run run, String reason) {
        run.placementFailed=true;
        run.state="PLACEMENT_FAILED";
        run.reason=reason;
        setDirty();
    }

    private void handover(Run run) {
        // Select the preceding occurrence, never an older train when the current one is late or cancelled.
        Run previous=null;
        for (Run other : runs.values()) {
            if (!other.service.equals(run.placement.previousService()) || other.departure>run.departure) continue;
            if (previous==null || other.departure>=previous.departure) previous=other;
        }
        Service source=services.get(run.placement.previousService());
        if (source!=null && source.departureSecond>=0 && !run.pathOnly) {
            long last=Math.min(Math.floorDiv(run.departure-source.departureSecond,86400),
                    source.daily?source.finalDay:source.effectiveDay);
            for(int offset=0;offset<7 && last-offset>=source.effectiveDay;offset++){
                long day=last-offset;
                if ((source.operatingDays&(1<<Math.floorMod(day,7)))==0)continue;
                if(previous==null || previous.departure<day*86400+source.departureSecond){
                    run.reason="等待第 "+(day+1)+" 日 "+source.trainNumber+" 终到交车";
                    return;
                }
                break;
            }
        }
        if (previous==null || !"COMPLETE".equals(previous.state)) {
            run.reason="等待上班终到交车";
            return;
        }
        if ("REMOVED".equals(previous.removalState)) {
            failPlacement(run,"上一班列车已进入移除流程，无法接续");
            return;
        }
        if (previous.successor!=null || previous.vehicle==null || previous.completedController==null) {
            failPlacement(run, "上一班已交车或缺少本务身份，请核对运行记录");
            return;
        }
        if (bind(run, previous.instance, previous.vehicle, previous.completedController, previous.dimension)) {
            previous.successor=run.id;
            if (previous.removalState!=null) removal(previous,"TRANSFERRED","已接续至下一班，保留列车");
            run.previousRun=previous.id;
            run.placementBodies=previous.placementBodies;
            if(previous.berthChunks!=null){
                run.loadingChunks.addAll(previous.berthChunks);
                previous.berthChunks=null;
            }
        }
    }

    private boolean bind(Run run, UUID instance, UUID vehicle, UUID controller, String dimension) {
        for (Run other : runs.values()) {
            if (other==run || Set.of("COMPLETE","CANCELLED").contains(other.state)) continue;
            boolean inUse=vehicle.equals(other.vehicle) || controller.equals(other.controller)
                    || instance!=null && instance.equals(other.instance);
            boolean sameNumber=CabNavigation.number(run.trainNumber).equals(CabNavigation.number(other.trainNumber));
            if (inUse || sameNumber && (other.controller!=null || other.departure<run.departure)) {
                run.reason="等待 "+other.trainNumber+" 释放本务或车次";
                return false;
            }
        }
        run.pendingPlacement=false;
        run.instance=instance;
        run.vehicle=vehicle;
        run.requiredVehicle=vehicle;
        run.controller=controller;
        run.dimension=dimension;
        if (run.placement.generates()) {
            int x=(int)Math.floor(run.placement.x())>>4;
            int z=(int)Math.floor(run.placement.z())>>4;
            run.loadingChunks.add(net.minecraft.world.level.ChunkPos.asLong(x,z));
        }
        run.state="WAITING_ADAPTER";
        run.reason="等待本务总控确认";
        return true;
    }

    public void tick() {

        long now = (long) seconds;
        if(runs.size()>=1000) pruneCompleted(256);
        // Build the active-service set once. The previous per-service stream
        // scanned every run, which made a large timetable scale as services × runs.
        Set<UUID> activeServices = new HashSet<>();
        for (Run run : runs.values()) {
            if (!Set.of("COMPLETE", "CANCELLED").contains(run.state)) activeServices.add(run.service);
        }
        for (Service s : services.values()) {
            if(s.departureSecond<0)continue; // On-demand service is started by the dispatcher.
            int advance=s.placement==null?0:s.placement.advanceSeconds();
            long dueDay = Math.floorDiv(now+advance-s.departureSecond,86400);
            if(dueDay>s.finalDay || (s.operatingDays&(1<<Math.floorMod(dueDay,7)))==0)continue;
            if (dueDay < s.effectiveDay || (!s.daily && dueDay != s.effectiveDay) || dueDay <= dispatched.getOrDefault(s.id, -1L)) continue;
            // Do not create a second concurrent run for the same service.
            if (activeServices.contains(s.id)) continue;
            if (runs.size() >= 1024) break; // Retention can be explicitly managed, never silently lose active runs.
            var run=dispatch(s,dueDay);
            if(run!=null && run.pendingPlacement && now-run.departure>Math.max(s.placement.expirySeconds(),Math.ceil(expectedStepSeconds))){
                if(s.placement.expired().equals("skip")){
                    run.state="CANCELLED";
                    run.reason="已过发车窗口，按策略跳过";
                }else failPlacement(run,"已过发车窗口，请调度确认后重试");
            }
            activeServices.add(s.id);
        }
        for (Run run : runs.values()) {
            if (run.pendingPlacement||Set.of("COMPLETE","CANCELLED").contains(run.state)||run.controller!=null||run.paused) continue;
            if(run.state.equals("BLOCKED")||run.state.equals("FAULT")||run.state.equals("EMERGENCY"))continue;
            String next = (run.hasTimetable() && now < run.departure + run.route.steps.get(run.step).offsetSeconds || run.route.untimed() && !run.pathOnly && now<run.departure) ? "WAITING_TIME" : "WAITING_ADAPTER";
            if (!run.state.equals(next)) { run.state = next; setDirty(); }
        }
    }
    /** Completion from a verified server-side vehicle adapter; no WebUI shortcut for physical actions. */
    public boolean completeAction(UUID runId,int expectedStep) {
        Run run=runs.get(runId);return run!=null&&completeAction(runId,run.actionId(),expectedStep);
    }
    public boolean completeAction(UUID runId,UUID actionId,int expectedStep) {
        Run run=runs.get(runId);
        if(run!=null && run.platformDoorControls!=null && !run.platformDoorControls.isEmpty())return false;
        if(run==null||run.pendingPlacement||run.step!=expectedStep||!run.actionId().equals(actionId)||run.paused||Set.of("COMPLETE","CANCELLED","WAITING_TIME","FAULT","EMERGENCY").contains(run.state))return false;
        var step=run.route.steps.get(run.step);long now=(long)seconds;
        if(!Boolean.TRUE.equals(step.transit)){
            run.actual.add(new ActionResult(actionId,run.cycle,run.step,run.arrived<0?now:run.arrived,now));
            if(run.actual.size()>4096)run.actual.removeFirst();
        }
        run.couplingOwner=null;
        run.couplingPartner=null;
        if(step.action==Action.LOOP) {
            long period=Math.max(run.minimumCycleInterval,step.departureOffsetSeconds-run.route.steps.get(step.loopTo).offsetSeconds);
            if(!run.route.untimed() && period<=0)throw new IllegalStateException("循环周期无效");
            if(run.maxCycles>0&&run.cycle+1>=run.maxCycles)run.state="COMPLETE";
            else {run.cycleOffset=Math.max(run.cycleOffset+period,now-run.departure-run.route.steps.get(step.loopTo).offsetSeconds);run.cycle++;run.step=step.loopTo;run.state=run.route.untimed()?"WAITING_ADAPTER":"WAITING_TIME";}
        } else if(++run.step>=run.route.steps.size()) {run.step=run.route.steps.size()-1;run.state="COMPLETE";}
        else run.state="WAITING_ADAPTER";
        run.returnDirection=0;run.returnMoving=false;run.manualArrivalAction=null;run.issue=null;run.manualPairSeen=run.manualWorkDone=run.distanceKnown=false;run.arrived=-1;run.reason="";run.reversalTarget=null;run.operationStage="";run.endsSecured=false;
        if("COMPLETE".equals(run.state)){
            run.ignoreMissingSignal=false;
            run.completedController=run.controller;
            if (eligible(run)) removal(run,"PENDING","等待全列停稳并核验放车清单");
            if (!run.loadingChunks.isEmpty() && services.values().stream().anyMatch(s ->
                    s.placement!=null && run.service.equals(s.placement.previousService())))
                run.berthChunks=Set.copyOf(run.loadingChunks);
            run.controller=null;
            if (!"PENDING".equals(run.removalState)) run.loadingChunks.clear();
            run.automaticDirection=0;
        }
        setDirty();return true;
    }
    static boolean eligible(Run run) {
        if (run.placement==null || !run.placement.generates() || !run.placement.removeOnComplete()
                || !"COMPLETE".equals(run.state) || run.paused || run.placementFailed || run.pendingPlacement
                || run.step!=run.route.steps.size()-1 || run.actual.isEmpty()) return false;
        var action=run.route.steps.get(run.step).action;
        return (action==Action.TERMINATE || action==Action.LOOP && run.maxCycles>0 && run.cycle+1>=run.maxCycles)
                && run.actual.getLast().id.equals(run.actionId());
    }

    private void removal(Run run,String status,String message) {
        run.removalState=status;
        run.removalMessage=message;
        if (!"PENDING".equals(status)) {
            if ("BLOCKED".equals(status) && !run.loadingChunks.isEmpty()) run.berthChunks=Set.copyOf(run.loadingChunks);
            run.loadingChunks.clear();
        }
        if ("REMOVED".equals(status)) run.berthChunks=null;
        setDirty();
    }

    private boolean taken(Run run) {
        if (run.successor!=null) return true;
        if (run.placementBodies==null) return false;
        for (var other:runs.values()) {
            if(other==run) continue;
            if (run.instance!=null && run.instance.equals(other.instance) || run.id.equals(other.previousRun)) return true;
            if ("CANCELLED".equals(other.state) || "COMPLETE".equals(other.state)) continue;
            for (UUID id:run.placementBodies)
                if (id.equals(other.vehicle) || id.equals(other.requiredVehicle) || id.equals(other.numberVehicle)
                        || other.placementBodies!=null && other.placementBodies.contains(id)) return true;
        }
        return false;
    }

    void advanceRemovals(java.util.function.Function<Run,String> remove) {
        for (Run run:runs.values()) {
            if (!"PENDING".equals(run.removalState) || !eligible(run)) continue;
            if (taken(run)) {
                removal(run,"TRANSFERRED","车辆已由其他运行接管，保留列车");
                continue;
            }
            if (services.values().stream().anyMatch(s -> s.placement!=null && run.service.equals(s.placement.previousService()))
                    || runs.values().stream().anyMatch(r -> r.pendingPlacement && !"CANCELLED".equals(r.state)
                    && r.placement!=null && run.service.equals(r.placement.previousService()))) {
                removal(run,"BLOCKED","存在接续排班，优先留车交接");
                continue;
            }
            // Give chunk tickets time to load and the train time to settle after the timetable stop.
            if (++run.removalChecks<3) continue;
            String problem=remove.apply(run);
            if (problem==null) removal(run,"REMOVED","本班列车已移除，保留库模板和运行记录");
            else if (!problem.startsWith("等待") || run.removalChecks>=40)
                removal(run,"BLOCKED",problem);
            else run.removalMessage=problem;
        }
    }

    public Run departNow(UUID serviceId) {
        var service=services.get(serviceId);
        if(service==null)throw new IllegalArgumentException("班次不存在");
        var active=runs.values().stream().filter(r->CabNavigation.number(r.trainNumber).equals(CabNavigation.number(service.trainNumber))
                && !Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
        if(!active.isEmpty()){
            var same=active.stream().filter(r->r.service.equals(serviceId)).toList();
            if(same.size()!=1)
                throw new IllegalArgumentException("同车次已有其他运行实例，请先处理正在运行的班次");
            var run=same.getFirst();controlRun(run.id,"depart-now");return run;
        }
        var route=scheduledRoute(service.route);
        if(route==null || !route.published)throw new IllegalArgumentException("请先发布班次的路径");
        if(runs.size()>=1024)throw new IllegalArgumentException("运行记录已满，请先清理完成记录");
        var run=new Run(UUID.randomUUID(),service.id,service.trainNumber,route,(long)seconds);
        run.pathOnly=true;run.state="WAITING_ADAPTER";
        long day=(long)seconds/86400;
        boolean scheduled=service.departureSecond>=0 && day>=service.effectiveDay && day<=service.finalDay
                && (service.daily || day==service.effectiveDay) && (service.operatingDays & (1<<Math.floorMod(day,7)))!=0;
        prepare(run,service,scheduled?day+":0":day+":"+run.id);
        if (scheduled && !service.existing()) {
            for (var prior:runs.values()) {
                if(!service.id.equals(prior.service) || Math.floorDiv(prior.departure,86400)!=day)continue;
                if(prior.instance!=null || prior.vehicle!=null || prior.previousRun!=null || prior.successor!=null
                        || !prior.actual.isEmpty() || "COMPLETE".equals(prior.state))
                    throw new IllegalArgumentException("该运营日已落车、接续或完成，请查看运行记录");
            }
            if(runtime!=null && service.placement.generates())
                run.placementJob=com.shanhaii.omiyadashpanels.consist.ConsistService.retryJob(runtime,run.placementJob,false);
        }
        if(day>=service.effectiveDay && day<=service.finalDay && (service.daily || day==service.effectiveDay)
                && (service.operatingDays & (1<<Math.floorMod(day,7)))!=0)
            dispatched.merge(service.id,day,Math::max);
        runs.put(run.id,run);setDirty();return run;
    }
    public boolean permitsMissing(Run run,jp.omiyalab.omiyasignals.compat.PhysicalSignalSample sample,
                                  jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal signal){
        if(!run.ignoreMissingSignal)return false;
        if(signal==null && sample!=null && sample.edgeId()!=null && sample.edgeId().equals(run.bypassEdge)
                && jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().diagnose(sample).missingSignalBypassAvailable())return true;
        run.ignoreMissingSignal=false;run.bypassEdge="";setDirty();return false;
    }
    private void retryPreparation(Run r) {
        if (runtime!=null && r.placement.generates()) {
            String key=r.placementJob.split(":retry:",2)[0];
            r.placementJob=com.shanhaii.omiyadashpanels.consist.ConsistService.retryJob(runtime,key,true);
        }
        r.placementFailed=false;
        r.preparationTicks=0;
        r.nextPoll=0;
        r.state="WAITING_PLACEMENT";
        r.reason="正在重试原班次放车";
    }

    public void controlRun(UUID id,String action) {
        Run r=runs.get(id);if(r==null)throw new IllegalArgumentException("运行实例不存在");
        switch(action){
            case "retry-removal" -> {
                if (!eligible(r) || !"BLOCKED".equals(r.removalState) || r.successor!=null)
                    throw new IllegalArgumentException("仅能重试本班受阻的终到移除");
                r.removalChecks=0;
                if(r.berthChunks!=null) r.loadingChunks.addAll(r.berthChunks);
                removal(r,"PENDING","正在重新核验本班列车");
                return;
            }
            case "authorize-unattended" -> {
                if (!"WAITING_DRIVER".equals(r.state) || r.paused || r.pendingPlacement || r.placement == null
                        || !r.placement.generates() || !"auto".equals(r.placement.mode()) || r.placement.unattended()
                        || r.vehicle == null || r.controller == null || r.instance == null || r.lastObserved < 0
                        || !stopped(r.lastSpeed) || r.issue == null || !"无人值守".equals(r.issue.group()))
                    throw new IllegalStateException("仅能对已停稳、正在等待无人值守授权的自动班次操作");
                r.placement = r.placement.withUnattended();
                r.state = "WAITING_ADAPTER";
            }
            case "depart-now" -> {
                if(Set.of("COMPLETE","CANCELLED").contains(r.state))throw new IllegalArgumentException("该实例已结束，请从班次排班发起新的通达测试");
                if (r.placementFailed) retryPreparation(r);
                r.pathOnly=true;
                if(r.state.equals("WAITING_TIME"))r.state="WAITING_ADAPTER";
            }
            case "pause" -> {if(Set.of("COMPLETE","CANCELLED").contains(r.state))throw new IllegalArgumentException("已结束的运行不能暂停");r.paused=true;r.state="PAUSED";}
            case "resume" -> {
                if(Set.of("COMPLETE","CANCELLED").contains(r.state))throw new IllegalArgumentException("已结束的运行不能恢复");
                r.paused=false;
                if(r.placementFailed)retryPreparation(r);
                r.state=r.pendingPlacement?"WAITING_PLACEMENT":"WAITING_ADAPTER";
            }
            case "ignore-missing-signal" -> {
                if(!"BLOCKED".equals(r.state) || r.issue==null || !r.issue.missingSignalBypassAvailable())
                    throw new IllegalStateException("当前运行未因未配置信号区间而受阻");
                r.bypassEdge=r.issue.edge();r.ignoreMissingSignal=true;r.paused=false;r.state="WAITING_ADAPTER";r.issue=null;r.reason="";
            }
            case "respect-signals" -> {r.ignoreMissingSignal=false;}
            case "cancel" -> {
                if("COMPLETE".equals(r.state))throw new IllegalArgumentException("该班次已完成");
                r.paused=true;r.state="CANCELLED";r.ignoreMissingSignal=false;
            }
            default -> throw new IllegalArgumentException("无效运行操作");
        }
        if(!action.equals("depart-now") && !r.pendingPlacement){r.issue=null;r.reason="";}
        setDirty();
    }
    /** Recorded paths may lack station bindings; always enter as an unpublished, reviewable draft. */
    public Route importRecording(UUID id,String name,List<Step> steps) {
        if(routes.containsKey(id))return routes.get(id);
        if(routes.size()>=256)throw new IllegalArgumentException("时刻表路径数量已达 256 条");
        if(steps.size()<2)throw new IllegalArgumentException("录制路径须包含至少 2 项");
        var route=new Route(id,name,1,List.copyOf(steps),false);routes.put(id,route);setDirty();return route;
    }
    public Route putRoute(JsonObject request) {
        UUID id = request.has("id") && !request.get("id").getAsString().isBlank() ? UUID.fromString(request.get("id").getAsString()) : UUID.randomUUID();
        Route existing = routes.get(id);
        boolean untimed=request.has("untimed")?request.get("untimed").getAsBoolean():existing!=null && existing.untimed();
        if (existing != null && (!request.has("expectedRevision") || request.get("expectedRevision").getAsInt() != existing.revision)) throw new RevisionConflict();
        String name = text(request, "name", 128); JsonArray input = request.getAsJsonArray("steps");
        if (input == null || input.size() < 2) throw new IllegalArgumentException("路径须包含至少 2 个步骤");
        List<Step> steps = new ArrayList<>(); long previous = -1;
        for (JsonElement value : input) {
            JsonObject n = value.getAsJsonObject(); Action action = Action.valueOf(text(n, "action", 16));
            String station = n.has("station") ? n.get("station").getAsString().trim() : "";
            if (station.length() > 128) throw new IllegalArgumentException("站点名称过长");
            double raw = untimed?0:n.get("offsetSeconds").getAsDouble(); long offset = (long) raw;
            if (!Double.isFinite(raw) || raw != offset || offset < previous || offset > 604800) throw new IllegalArgumentException("步骤时间须递增，范围 0–604800 秒");
            if ((action == Action.ORIGIN || action == Action.STOP) && station.isBlank()) throw new IllegalArgumentException("始发及经停步骤必须指定站点");
            int loop = n.has("loopTo") ? n.get("loopTo").getAsInt() : 0;
            if (action == Action.LOOP && (loop < 0 || loop >= steps.size() || !untimed && offset <= steps.get(loop).offsetSeconds)) throw new IllegalArgumentException("循环必须回到更早的步骤且周期大于零");
            long departure = !untimed && n.has("departureOffsetSeconds") ? n.get("departureOffsetSeconds").getAsLong() : offset;
            long dwell = n.has("minimumDwell") ? n.get("minimumDwell").getAsLong() : 0;
            double position = n.has("position") ? n.get("position").getAsDouble() : .5;
            double speed = n.has("speedLimit") ? n.get("speedLimit").getAsDouble() : 80;
            if (departure < offset || departure > 604800 || dwell < 0 || dwell > 86400 || !Double.isFinite(position)
                    || position < 0 || position > 1 || !Double.isFinite(speed) || speed < 0 || speed > 400)
                throw new IllegalArgumentException("到发时间、停站时间、轨道位置或限速无效");
            DoorSide doorSide=DoorSide.NONE;
            if(action.passengerStop() && n.has("doorSide") && !n.get("doorSide").isJsonNull()){
                try { doorSide=DoorSide.valueOf(n.get("doorSide").getAsString()); }
                catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("停站开门方向无效"); }
            }
            steps.add(new Step(action,station,offset,loop,optionalText(n,"edgeId",512),optionalText(n,"fromNodeId",256),
                    optionalUuid(n,"stationId"),optionalUuid(n,"trackId"),optionalUuid(n,"approachId"),position,departure,dwell,speed,
                    optionalUuid(n,"vehicleEndId"),optionalUuid(n,"targetEndId"),doorSide,n.has("transit") && !n.get("transit").isJsonNull()? action==Action.PASS && n.get("transit").getAsBoolean():null)); previous = offset;
        }
        if (steps.getFirst().action != Action.ORIGIN || steps.getFirst().offsetSeconds != 0) throw new IllegalArgumentException("首项须为 0 秒始发");
        Action end = steps.getLast().action;
        if (end != Action.TERMINATE && end != Action.LOOP) throw new IllegalArgumentException("末项须为终到或循环");
        for (int i = 0; i < steps.size() - 1; i++) if (steps.get(i).action == Action.TERMINATE || steps.get(i).action == Action.LOOP)
            throw new IllegalArgumentException("终到或循环只能位于路径末尾");
        if (!routes.containsKey(id) && routes.size() >= 256) throw new IllegalArgumentException("最多保存 256 条路径");
        Route route = new Route(id, name, routes.containsKey(id) ? routes.get(id).revision + 1 : 1, List.copyOf(steps),false,untimed);
        if (existing != null && existing.published) previousPublications.put(id, existing);
        routes.put(id, route); setDirty(); return route;
    }
    private static String optionalText(JsonObject n,String key,int max) {
        if (!n.has(key) || n.get(key).isJsonNull()) return "";
        String v=n.get(key).getAsString().trim(); if(v.length()>max) throw new IllegalArgumentException("字段过长: "+key); return v;
    }
    private static UUID optionalUuid(JsonObject n,String key) { String s=optionalText(n,key,36);return s.isEmpty()?null:UUID.fromString(s); }
    public Route route(UUID id) { return routes.get(id); }
    public Route publish(UUID id,int expectedRevision) {
        Route r=routes.get(id); if(r==null)throw new IllegalArgumentException("路径不存在");
        if(r.revision!=expectedRevision)throw new RevisionConflict();
        Route published=new Route(r.id,r.name,r.revision+1,r.steps,true,r.untimed);
        for(var service:services.values())if(service.route.equals(id))OperationalResourcePlanner.validate(service,services.values(),key->key.equals(id)?published:scheduledRoute(key));
        var old=scheduledRoute(id);
        services.replaceAll((key,s)-> !s.route.equals(id) || s.placement==null ? s :
                new Service(s.id,s.route,s.trainNumber,s.departureSecond,s.daily,s.effectiveDay,s.operatingDays,s.finalDay,
                        s.maxCycles,s.minimumCycleInterval,s.requiredVehicle,s.placement.rebind(old,published)));
        previousPublications.remove(id);
        routes.put(id,published);
        for (Run run : runs.values()) {
            if (!run.route.id.equals(id) || run.pathOnly || run.cycle != 0 || run.step != 0 || !run.actual.isEmpty()
                    || Set.of("COMPLETE","CANCELLED").contains(run.state)) continue;
            // An already established origin berth may adopt new times, but moving it while
            // doors or platform equipment are active would invalidate the existing operation.
            Step before=run.route.steps.getFirst(), after=published.steps.getFirst();
            if ((run.arrived >= 0 || run.doorsOpenedAt != null) && (!Objects.equals(before.stationId,after.stationId)
                    || !Objects.equals(before.trackId,after.trackId) || !Objects.equals(before.edgeId,after.edgeId)
                    || !Objects.equals(before.fromNodeId,after.fromNodeId) || before.position!=after.position
                    || before.doorSide!=after.doorSide)) continue;
            if(run.placement!=null) run.placement=run.placement.rebind(run.route,published);
            run.route=published;
            run.entryPath=null;
            run.distanceKnown=false;
        }
        setDirty();
        return published;
    }
    public int pruneCompleted(int keep) {
        if(keep<0||keep>1000)throw new IllegalArgumentException("保留数量范围 0–1000");
        var referenced=new HashSet<UUID>();
        for(var service:services.values())if(service.placement!=null && service.placement.continuation())
            referenced.add(service.placement.previousService());
        var last=new HashMap<UUID,Run>();
        for(var run:runs.values())if(referenced.contains(run.service))
            last.merge(run.service,run,(a,b)->a.departure>b.departure?a:b);
        var completed=runs.values().stream().filter(r->r.state.equals("COMPLETE")||r.state.equals("CANCELLED"))
                .filter(r->!"PENDING".equals(r.removalState) && !"BLOCKED".equals(r.removalState))
                .filter(r->last.get(r.service)!=r || r.successor!=null)
                .filter(r->r.operationStage.isEmpty()&&(r.controller==null||r.lastObserved>=0&&stopped(r.lastSpeed))).sorted(Comparator.comparingLong(r->r.departure)).toList();
        int count=Math.max(0,completed.size()-keep);for(int i=0;i<count;i++)runs.remove(completed.get(i).id);if(count>0)setDirty();return count;
    }
    public Service putService(JsonObject request) {
        return putService(request,new JsonArray());
    }
    public Service putService(JsonObject request, JsonArray catalog) {
        UUID id = request.has("id") && !request.get("id").getAsString().isBlank() ? UUID.fromString(request.get("id").getAsString()) : UUID.randomUUID();
        UUID route = UUID.fromString(text(request, "route", 36)); if (!routes.containsKey(route)) throw new IllegalArgumentException("路径不存在");
        if(scheduledRoute(route)==null)throw new IllegalArgumentException("排班须选择已发布路径");
        String train = text(request, "trainNumber", 64);
        double raw = request.has("departureSecond")?request.get("departureSecond").getAsDouble():-1; long departure = (long) raw;
        if (!Double.isFinite(raw) || raw != departure || departure < (scheduledRoute(route).untimed()?-1:0) || departure >= 86400) throw new IllegalArgumentException("发车时间须在 00:00:00–23:59:59 内");
        if (!services.containsKey(id) && services.size() >= 512) throw new IllegalArgumentException("最多保存 512 个班次");
        long day = (long) seconds / 86400;
        if (departure >= 0 && departure < (long) seconds % 86400) day++;
        if(request.has("effectiveDay"))day=request.get("effectiveDay").getAsLong();
        int days=request.has("operatingDays")?request.get("operatingDays").getAsInt():127;
        long finalDay=request.has("finalDay")?request.get("finalDay").getAsLong():Long.MAX_VALUE;
        int maxCycles=request.has("maxCycles")?request.get("maxCycles").getAsInt():0;
        long interval=request.has("minimumCycleInterval")?request.get("minimumCycleInterval").getAsLong():0;
        UUID vehicle=optionalUuid(request,"requiredVehicle");
        if(day<0||finalDay<day||days<1||days>127||maxCycles<0||maxCycles>100000||interval<0||interval>604800)throw new IllegalArgumentException("运营日、循环次数或间隔无效");
        Service old=services.get(id);
        Plan plan=request.has("placement") ? TimetablePlacement.parse(request.getAsJsonObject("placement"),scheduledRoute(route),catalog)
                : old==null?null:old.placement;
        if(plan!=null && !plan.source().equals("existing"))vehicle=null;
        if(plan!=null && plan.continuation()){
            UUID prior=plan.previousService();
            Set<UUID> visited=new HashSet<>();
            visited.add(id);
            while(prior!=null){
                if(!visited.add(prior))throw new IllegalArgumentException("接续班次不可循环引用，可改用路径循环");
                Service previous=services.get(prior);
                if(previous==null)throw new IllegalArgumentException("请选择已保存的上一班");
                prior=previous.placement==null?null:previous.placement.previousService();
            }
        }
        Service service = new Service(id, route, train, departure, request.has("daily") && request.get("daily").getAsBoolean(), day,days,finalDay,maxCycles,interval,vehicle,plan);
        OperationalResourcePlanner.validate(service,services.values(),this::scheduledRoute);
        if(old!=null && !old.equals(service)) {
            // An accepted job owns its original request until cancelled or completed.
            for (var run : runs.values()) {
                if (!id.equals(run.service) || !run.pendingPlacement || run.placementStarted
                        || "CANCELLED".equals(run.state) || run.pathOnly) continue;
                run.state="CANCELLED";
                run.reason="排班已修改，按新计划准备";
                dispatched.computeIfPresent(id,(key,last)->last==run.departure/86400?last-1:last);
            }
        }
        services.put(id, service); setDirty(); return service;
    }
    public void removeService(UUID id) {
        if(services.values().stream().anyMatch(s -> s.placement!=null && id.equals(s.placement.previousService())))
            throw new IllegalArgumentException("后续班次仍引用本班，请先修改接续来源");
        if (services.remove(id) != null) {
            for (Run run : runs.values()) {
                if (id.equals(run.service) && run.pendingPlacement && !"CANCELLED".equals(run.state)) controlRun(run.id,"cancel");
            }
            dispatched.remove(id);
            setDirty();
        }
    }
    private static String text(JsonObject request, String name, int max) {
        String result = request.get(name).getAsString().trim();
        if (result.isEmpty() || result.length() > max) throw new IllegalArgumentException("无效字段: " + name); return result;
    }
    public JsonObject snapshot() {
        JsonObject result = new JsonObject(); result.addProperty("schema", 4); result.addProperty("seconds", seconds);
        result.addProperty("clockSource","minecraft:overworld");
        result.addProperty("realSecondsPerDay", hasRealDayLength() ? realSecondsPerDay : 86400.0 / clockRate);
        result.addProperty("executionAvailable", true);
        result.add("previousPublications", GSON.toJsonTree(previousPublications.values()));
        result.add("routes", GSON.toJsonTree(routes.values())); result.add("services", GSON.toJsonTree(services.values())); result.add("runs", GSON.toJsonTree(runs.values()));
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (hasRealDayLength()) tag.putInt("realSecondsPerDay", realSecondsPerDay);
        tag.putInt("schema", migrateClock?4:6); tag.putDouble("seconds", seconds);
        ListTag routeTags = new ListTag(); routes.values().forEach(r -> routeTags.add(StringTag.valueOf(GSON.toJson(r)))); tag.put("routes", routeTags);
        ListTag publications = new ListTag(); previousPublications.values().forEach(r -> publications.add(StringTag.valueOf(GSON.toJson(r)))); tag.put("previousPublications", publications);
        ListTag serviceTags = new ListTag(); services.values().forEach(s -> serviceTags.add(StringTag.valueOf(GSON.toJson(s)))); tag.put("services", serviceTags);
        ListTag runTags = new ListTag(); runs.values().forEach(r -> runTags.add(StringTag.valueOf(GSON.toJson(r)))); tag.put("runs", runTags);
        CompoundTag cursors = new CompoundTag(); dispatched.forEach((k, v) -> cursors.putLong(k.toString(), v)); tag.put("dispatched", cursors); return tag;
    }
    public static RailwayOperations load(CompoundTag tag, HolderLookup.Provider registries) {
        RailwayOperations data = new RailwayOperations();
        data.seconds = Double.isFinite(tag.getDouble("seconds")) ? Math.max(0, tag.getDouble("seconds")) : 21600;
        data.realSecondsPerDay = Math.max(0, tag.getInt("realSecondsPerDay"));
        data.migrateClock=tag.getInt("schema")<5;
        for (Tag n : tag.getList("routes", Tag.TAG_STRING)) { Route r = GSON.fromJson(n.getAsString(), Route.class); data.routes.put(r.id, r); }
        for (Tag n : tag.getList("previousPublications", Tag.TAG_STRING)) { Route r = GSON.fromJson(n.getAsString(), Route.class); data.previousPublications.put(r.id, r); }
        for (Tag n : tag.getList("services", Tag.TAG_STRING)) {
            JsonObject value=GSON.fromJson(n.getAsString(),JsonObject.class);
            if(tag.getInt("schema")<6)defaultUnattended(value,"placement");
            Service s = GSON.fromJson(value, Service.class);
            if(tag.getInt("schema")<4)s=new Service(s.id,s.route,s.trainNumber,s.departureSecond,s.daily,s.effectiveDay);
            data.services.put(s.id, s);
        }
        for (Tag n : tag.getList("runs", Tag.TAG_STRING)) {
            JsonObject value=GSON.fromJson(n.getAsString(),JsonObject.class);
            if(tag.getInt("schema")<6)defaultUnattended(value,"placement");
            Run run = GSON.fromJson(value, Run.class);
            if(run.actual==null)run.actual=new ArrayList<>();if(run.reason==null)run.reason="";if(run.dimension==null)run.dimension="";
            if(tag.getInt("schema")<3)run.arrived=-1;
            if(run.operationStage==null)run.operationStage="";if(run.loadingChunks==null)run.loadingChunks=new HashSet<>();
            // Saved speeds/pressure are not current proof that an unattended vehicle is secured.
            run.endsSecured=false;if(run.controller!=null)run.lastObserved=-1;
            data.runs.put(run.id, run); }
        var cursors = tag.getCompound("dispatched"); for (String key : cursors.getAllKeys()) data.dispatched.put(UUID.fromString(key), cursors.getLong(key));
        return data;
    }
    private static void defaultUnattended(JsonObject owner,String field) {
        if(owner==null || !owner.has(field) || !owner.get(field).isJsonObject())return;
        JsonObject plan=owner.getAsJsonObject(field);
        if("auto".equals(plan.has("mode")?plan.get("mode").getAsString():"")
                && !plan.has("unattended"))plan.addProperty("unattended",true);
    }
}
