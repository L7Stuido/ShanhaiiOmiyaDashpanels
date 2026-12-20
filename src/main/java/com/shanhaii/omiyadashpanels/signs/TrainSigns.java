package com.shanhaii.omiyadashpanels.signs;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.omiyadashpanels.consist.TimetablePlacement;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

import static com.shanhaii.omiyadashpanels.signs.SignStrip.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Reads the resolved trainline after the control tick. Display queries never select or release a run. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID)
public final class TrainSigns {
    private static final Map<ServerLevel,TrainSigns> LEVELS = new IdentityHashMap<>();
    private record Desk(UUID body, UUID module) {
        static Desk of(TrainControlModule lead) {
            return new Desk(CouplingPanels.body(lead).getUniqueId(),((ModuleIdentity)(Object)lead).moduleId());
        }
    }
    private record Car(UUID id, Vec3 center, SignLayout layout, boolean lit) {}
    private record Train(List<Car> cars, long version, SignStrip strip, Motion motion, boolean lit) {}
    private record Seen(long version, Motion motion, boolean lit) {}
    private record Lock(UUID run, Manual manual) {}
    private record Cached(RailwayOperations.Route route, TimetablePlacement.Plan placement,
                          SignStrip strip, long nextCheck) {}
    private final Map<UUID,Cached> routes = new HashMap<>();
    private final Map<ServerPlayer,Map<UUID,Seen>> observers = new IdentityHashMap<>();
    private final Map<Desk,Lock> locks = new HashMap<>();
    private Map<UUID,Train> byBody = Map.of();
    private long version;
    private long sequence;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.getGameTime()%4==0)
            LEVELS.computeIfAbsent(level,k -> new TrainSigns()).update(level);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level);
    }

    private static boolean active(TrainControlModule desk) {
        return desk.status()==TrainControlModule.TRANSMITTING && CouplingPanels.body(desk)!=null;
    }

    private static Run bound(ServerLevel level, TrainControlModule lead) {
        if (lead.noTrainNumber()) return null;
        Desk key = Desk.of(lead);
        Run selected = null;
        for (var run : RailwayOperations.get(level.getServer()).runs()) {
            if (!key.module.equals(run.controller) || !key.body.equals(run.vehicle)
                    || "COMPLETE".equals(run.state) || "CANCELLED".equals(run.state)
                    || run.dimension!=null && !run.dimension.isEmpty() && !level.dimension().location().toString().equals(run.dimension)) continue;
            if (selected != null) return null;
            selected = run;
        }
        return selected;
    }

    private static Boolean lamp(Collection<Module> modules) {
        boolean present = false;
        for (var module : modules) {
            if (module instanceof Instruments.Control control) {
                var data = control.instrument();
                for (int i=0; i<data.definition.channels.size() && i<data.values.length; i++) {
                    if (!"SIGN".equalsIgnoreCase(data.definition.channels.get(i).name)) continue;
                    present = true;
                    if (data.values[i]>0) return true;
                }
            } else if ("标识灯".equals(module.getName()) || "SIGN".equalsIgnoreCase(module.getName())) {
                Object value = CouplingControls.read(module);
                if (Boolean.TRUE.equals(value)) return true;
                if (value instanceof Boolean) present = true;
            }
        }
        return present ? Boolean.FALSE : null;
    }

    private void update(ServerLevel level) {
        var cars = new TreeMap<String,Car>();
        var leads = new ArrayList<TrainControlModule>();
        var isolated = new HashSet<String>();
        for (var panel : CouplingPanels.loaded(level)) for (var module : panel.getModules().values()) {
            if (module instanceof TrainControlModule desk) {
                if (active(desk)) leads.add(desk);
                if (desk.isolateRequested()) isolated.add(CouplingPanels.vehicle(desk));
            } else if (module instanceof ElectronicDisplayModule screen && screen.signLayout()!=null) {
                var body = CouplingPanels.body(screen);
                if (body == null) continue;
                String key = "body:"+body.getUniqueId();
                Car old = cars.get(key);
                var layout = screen.signLayout();
                if (old != null && layout.role()==SignLayout.Role.RUN_CODE) layout = old.layout;
                cars.put(key,new Car(body.getUniqueId(),CouplingPanels.worldPoint(screen),layout,
                        screen.signPowered() || old != null && old.lit));
            }
        }
        if (cars.isEmpty() && byBody.isEmpty() && observers.isEmpty() && locks.isEmpty()) return;
        var groups = new ArrayList<Train>();
        var next = new HashMap<UUID,Train>();
        var keep = new HashSet<Desk>();
        var liveRuns = new HashSet<UUID>();
        for (var lead : leads) {
            var view = TrainControlNetwork.view(level,lead);
            if (view == null || view.transmitter()!=lead) continue;
            var members = new ArrayList<Car>();
            for (var entry : cars.entrySet()) {
                if (!isolated.contains(entry.getKey()) && lead.trainlineCars.contains(entry.getKey()))
                    members.add(entry.getValue());
            }
            if (members.isEmpty()) continue;
            var key = Desk.of(lead);
            keep.add(key);
            var run = bound(level,lead);
            if (run != null) liveRuns.add(run.id);
            var lock = locks.get(key);
            if (lock != null && !lock.run.equals(run==null ? NONE : run.id)) {
                locks.remove(key);
                lock = null;
            }
            var train = resolve(level,run,members,lock==null ? Manual.FOLLOW : lock.manual,lamp(view.source()));
            groups.add(train);
            for (Car car : members) next.put(car.id,train);
        }
        locks.keySet().retainAll(keep);
        routes.keySet().retainAll(liveRuns);
        for (Car car : cars.values()) {
            if (next.containsKey(car.id)) continue;
            var idle = resolve(level,null,List.of(car),Manual.FOLLOW,null);
            groups.add(idle);
            next.put(car.id,idle);
        }
        byBody = next;
        observers.keySet().removeIf(p -> level.getPlayerByUUID(p.getUUID())!=p);
        for (var player : level.players()) {
            if (player.connection.hasChannel(SignPacket.TYPE)) sync(player,groups);
        }
    }

    private SignStrip timetable(ServerLevel level, Run run) {
        if (run == null) return EMPTY;
        long now = level.getGameTime();
        var old = routes.get(run.id);
        if (old != null && old.route==run.route && old.placement==run.placement && now < old.nextCheck)
            return old.strip;
        // Station names can be edited independently of the immutable run route.
        var strip = SignStrip.build(run,DispatchSavedData.get(level.getServer())::getStation);
        if (old != null && old.strip.equals(strip)) strip = old.strip;
        routes.put(run.id,new Cached(run.route,run.placement,strip,now+20));
        return strip;
    }

    private Train resolve(ServerLevel level, Run run, List<Car> members, Manual manual, Boolean light) {
        long now = level.getGameTime();
        var layout = members.stream().map(Car::layout).filter(l -> l.role()==SignLayout.Role.DESTINATION)
                .findFirst().orElse(members.getFirst().layout);
        Train before = null;
        for (var member : members) {
            var old = byBody.get(member.id);
            if (old == null) continue;
            before = old;
            if (run != null && old.strip.run().equals(run.id)) break;
        }
        var plan = timetable(level,run);
        SignStrip strip = manual.apply(plan);
        long revision = before!=null && strip.equals(before.strip) ? before.version : ++version;
        int slot = manual.target(plan,run==null ? 0 : run.step,layout.initial());
        var motion = before==null ? Motion.still(layout.initial()) : before.motion;
        motion = motion.move(slot,now,layout.ticks(),FIXED+strip.stops().size()-1);
        boolean lit = light==null ? members.stream().anyMatch(Car::lit) : light;
        return new Train(members,revision,strip,motion,lit);
    }

    private void sync(ServerPlayer player, List<Train> groups) {
        var previous = observers.getOrDefault(player,Map.of());
        var current = new HashMap<UUID,Seen>();
        for (var train : groups) {
            var update = new ArrayList<UUID>();
            boolean full = false;
            var state = new Seen(train.version,train.motion,train.lit);
            for (var car : train.cars) {
                if (player.distanceToSqr(car.center)>256*256) continue;
                current.put(car.id,state);
                var last = previous.get(car.id);
                if (state.equals(last)) continue;
                if (last==null || last.version!=state.version) full = true;
                update.add(car.id);
            }
            if (!update.isEmpty()) send(player,update,state,full ? train.strip : null);
        }
        var left = new ArrayList<UUID>();
        for (UUID id : previous.keySet()) if (!current.containsKey(id)) left.add(id);
        if (!left.isEmpty()) send(player,left,new Seen(0,Motion.still(0),false),null);
        if (current.isEmpty()) observers.remove(player);
        else observers.put(player,current);
    }

    private void send(ServerPlayer player, List<UUID> ids, Seen state, SignStrip strip) {
        for (int start=0; start<ids.size(); start+=SignPacket.GROUP_SIZE) {
            var bodies = List.copyOf(ids.subList(start,Math.min(ids.size(),start+SignPacket.GROUP_SIZE)));
            PacketDistributor.sendToPlayer(player,new SignPacket(player.serverLevel().dimension().location(),
                    bodies,++sequence,state.version,state.motion,state.lit,strip));
        }
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var root = literal("dp_sign");
        for (String panel : List.of("destination","code")) {
            boolean code = panel.equals("code");
            var branch = literal(panel);
            branch.then(literal("follow").executes(c -> select(c.getSource().getPlayerOrException(),code,null,-1)));
            branch.then(literal("blank").executes(c -> select(c.getSource().getPlayerOrException(),code,BLANK,-1)));
            branch.then(literal("image").then(argument("index",IntegerArgumentType.integer(1,16))
                    .executes(c -> select(c.getSource().getPlayerOrException(),code,
                            new Face("","",IntegerArgumentType.getInteger(c,"index")),-1))));
            branch.then(literal("text").then(argument("value",StringArgumentType.greedyString()).executes(c -> {
                String value = StringArgumentType.getString(c,"value");
                int sep = code ? -1 : value.indexOf('|');
                var face = sep<0 ? new Face(value) : new Face(value.substring(0,sep),value.substring(sep+1),0);
                return select(c.getSource().getPlayerOrException(),code,face,-1);
            })));
            if (!code) branch.then(literal("slot").then(argument("number",IntegerArgumentType.integer(1,FIXED))
                    .executes(c -> select(c.getSource().getPlayerOrException(),false,null,
                            IntegerArgumentType.getInteger(c,"number")-1))));
            root.then(branch);
        }
        event.getDispatcher().register(root);
    }

    private static int select(ServerPlayer player, boolean code, Face face, int slot) {
        var level = player.serverLevel();
        for (var panel : CouplingPanels.loaded(level)) for (var module : panel.getModules().values()) {
            if (!(module instanceof TrainControlModule desk) || !active(desk)
                    || !ControlSessions.authorizesPanel(player,desk)) continue;
            var service = LEVELS.computeIfAbsent(level,k -> new TrainSigns());
            Desk key = Desk.of(desk);
            Run run = bound(level,desk);
            UUID id = run==null ? NONE : run.id;
            var lock = service.locks.get(key);
            var old = lock!=null && lock.run.equals(id) ? lock.manual : Manual.FOLLOW;
            var manual = code ? new Manual(face,old.destination(),old.fixed()) : new Manual(old.code(),face,slot);
            if (manual.equals(Manual.FOLLOW)) service.locks.remove(key);
            else service.locks.put(key,new Lock(id,manual));
            player.sendSystemMessage(Component.literal((code ? "运行编号" : "行先幕")
                    + (slot>=0 ? "已选第 "+(slot+1)+" 幕" : face==null ? "恢复跟随" : "已手动指定")));
            return 1;
        }
        player.sendSystemMessage(Component.literal("请在已投入本务的驾驶席操作电显"));
        return 0;
    }
}
