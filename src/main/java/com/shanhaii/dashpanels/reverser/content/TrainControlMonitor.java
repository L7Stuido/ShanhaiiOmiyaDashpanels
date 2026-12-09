package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import java.util.*;
import static com.shanhaii.dashpanels.reverser.content.CouplingModuleStatus.text;
import static com.shanhaii.dashpanels.reverser.content.TrainControlPackets.*;

public final class TrainControlMonitor {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final class Session {
        final UUID token = UUID.randomUUID();
        final TrainControlModule controller;
        long lastQuery;
        long lastActivity;
        long lastVehicleRequest=Long.MIN_VALUE;
        long lastVehicleAction=Long.MIN_VALUE;
        long lastDynamicsRequest=Long.MIN_VALUE;
        Session(TrainControlModule controller, long tick) { this.controller = controller; lastQuery = tick; lastActivity = tick; }
    }
    private TrainControlMonitor() { }
    public static void vehicle(ServerPlayer player,com.shanhaii.dashpanels.reverser.traction.TractionPackets.Edit packet){
        var session=SESSIONS.get(player.getUUID());
        if(session==null||!session.token.equals(packet.token())||!canView(player,session.controller))return;
        long tick=player.serverLevel().getGameTime();if(tick-session.lastActivity>600||tick<session.lastActivity)return;
        // Periodic telemetry reads must not consume the rate limit for a user's save.
        boolean action=packet.save()||packet.calibrate();
        long previous=action?session.lastVehicleAction:session.lastVehicleRequest;
        if(previous!=Long.MIN_VALUE&&tick-previous<2)return;
        if(action)session.lastVehicleAction=tick;
        session.lastVehicleRequest=tick; session.lastActivity=tick;
        session.lastQuery=tick;var c=session.controller;var cab=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(c);
        com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.synchronizeControllers(
                com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.controllersOnBody(c));
        var canonical=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.canonicalController(c);
        boolean editable=player.mayBuild()&&!player.isSpectator()&&(cab==null||cab.canEditShared(player));
        String result="";boolean applied=false;
        if(packet.save()||packet.calibrate()){
            var body=CouplingPanels.body(c);
            boolean zero=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.controllersOnBody(c).stream()
                    .flatMap(peer->com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabModules(peer).stream())
                    .filter(com.shanhaii.dashpanels.reverser.traction.PhysicalTraction::throttle)
                    .allMatch(m->com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.request(m)==0);
            double speed=body==null?0:dev.ryanhcode.sable.Sable.HELPER.getVelocity(player.serverLevel(),body,c.getParentPos().getCenter()).length();
            if(!editable)result="此驾驶位只允许绑定者或管理员修改";
            else if(packet.revision()!=canonical.tractionRevision())result="配置已被修改，请重新打开车辆参数页";
            else if(packet.calibrate()&&(speed>=.05||!zero))result="校准座椅前请停车，并将本车所有牵引控制器回零";
            else if(!packet.settings().valid()||packet.parameters()==null||!packet.parameters().valid())result="参数必须是有限数字，功率/牵引/制动/速度/时间/黏着/加速度须为正";
            else if(packet.calibrate()){
                applied=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.calibrate(player,c);
                result=applied?"已将当前朝向设为驾驶座位前方":"校准失败：请先唯一绑定座椅，并平视车头方向";
                if(applied)com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.saveSharedConfiguration(c,canonical.traction(),canonical.vehicleParameters());
            }else if(packet.parameters().moduleName().isBlank())result="总控元件名称不能为空";
            else if(!packet.parameters().moduleName().equals(c.getName())&&c.parentBlockEntity.getModule(packet.parameters().moduleName())!=null)result="本面板已有同名元件";
            else{
                if(!packet.parameters().moduleName().equals(c.getName()))c.parentBlockEntity.renameModule(c.getName(),packet.parameters().moduleName());
                com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.saveSharedConfiguration(c,packet.settings(),packet.parameters());
                applied=true;result="车辆参数已保存，车次已同步至重联总控";
            }
        }
        var pressure=CouplingPanels.body(c) instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel body
                ?com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.pressures(body):null;
        canonical=com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.canonicalController(c);
        var identity=com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.forDisplay(c);
        var active=com.shanhaii.omiyadashpanels.operations.CabNavigation.displayRun(player.serverLevel(),c,identity.number());
        var vehicle=CouplingPanels.body(c);
        var schedule=com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(player.getServer());
        String match=active!=null ? (active.controller==null?"已匹配，待接管":"已接管")+" · "+active.trainNumber+" · "+active.route.name()+(active.route.untimed()?" · 无时刻":active.pathOnly?" · 通达测试":"")
                : vehicle!=null && schedule.hasScheduledMatch(identity.number(),vehicle.getUniqueId())?"已匹配待发班次 · "+identity.number()
                : identity.number().isBlank()?"未匹配 · 尚未识别车次":"未匹配 · "+identity.number()+" 没有唯一可接管的班次";
        var responseParameters=canonical.vehicleParameters().withModuleName(c.getName());
        PacketDistributor.sendToPlayer(player,new com.shanhaii.dashpanels.reverser.traction.TractionPackets.Data(session.token,canonical.tractionRevision(),editable,applied,canonical.traction(),responseParameters,com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.status(c),result,com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.handles(c),pressure==null?"尚未组装为 Sable 物理体":pressure.summary(),pressure==null?java.util.List.of():pressure.devices(),cab==null?"":c.currentDriver().isBlank()?"—":c.currentDriver(),limit(identity.number(),128),limit(identity.name(),128),limit(identity.color(),128),limit(match,256)));
    }
    public static void clear() { SESSIONS.clear(); }
    public static void forget(UUID player) { SESSIONS.remove(player); }
    public static boolean canView(ServerPlayer player, TrainControlModule controller) {
        return player.isAlive() && controller.parentBlockEntity != null && !controller.parentBlockEntity.isRemoved()
                && CouplingPanels.root(controller) == player.serverLevel()
                && controller.parentBlockEntity.getModule(controller.getName()) == controller
                && (SableDashpanelsAccess.isWithinInteractionRange(player, controller.getParentPos())
                    || com.shanhaii.omiyadashpanels.controls.ControlSessions.authorizesPanel(player,controller));
    }
    public static void open(ServerPlayer player, TrainControlModule controller) {
        if (!canView(player, controller)) return;
        Session previous = SESSIONS.get(player.getUUID());
        long tick = player.serverLevel().getGameTime();
        if (previous != null && tick - previous.lastActivity < 5) return;
        var session = new Session(controller, tick);
        SESSIONS.put(player.getUUID(), session);
        PacketDistributor.sendToPlayer(player, page(controller, session.token, true, 0, false, false, 0, 8, ""));
    }
    public static void query(ServerPlayer player, Query query) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.token.equals(query.token())) return;
        if (query.close()) { forget(player.getUUID()); return; }
        long tick = player.serverLevel().getGameTime();
        if (!canView(player, session.controller) || tick < session.lastActivity || tick - session.lastActivity > 600) {
            forget(player.getUUID());
            PacketDistributor.sendToPlayer(player, new Data(session.token, false, query.generation(), false, 0, false,
                    0, "", "", 0, 0, query.source(), List.of()));
            return;
        }
        if (tick - session.lastQuery < 5) return;
        session.lastQuery = tick;
        session.lastActivity = tick;
        PacketDistributor.sendToPlayer(player, page(session.controller, session.token, false, query.generation(),
                query.source(), query.panels(), query.page(), query.size(), query.filter()));
    }
    public static void dynamics(ServerPlayer player, TrainDynamicsPackets.Query query) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.token.equals(query.token())) return;
        long tick = player.serverLevel().getGameTime();
        if (!canView(player, session.controller) || tick < session.lastActivity || tick - session.lastActivity > 600) {
            var body = CouplingPanels.body(session.controller);
            UUID train = body == null ? new UUID(0, 0) : body.getUniqueId();
            PacketDistributor.sendToPlayer(player, new TrainDynamicsPackets.Frame(session.token, train, tick,
                    0, false, "总控调试会话已过期", List.of()));
            forget(player.getUUID());
            return;
        }
        if (session.lastDynamicsRequest != Long.MIN_VALUE && tick - session.lastDynamicsRequest < 2) return;
        session.lastDynamicsRequest = tick;
        session.lastActivity = tick;
        var body = CouplingPanels.body(session.controller);
        if (!(body instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel physicalBody)) {
            PacketDistributor.sendToPlayer(player, new TrainDynamicsPackets.Frame(session.token, new UUID(0, 0),
                    tick, 0, false, "总控车辆尚未组装为 Sable 物理车体", List.of()));
            return;
        }
        var cab = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(session.controller);
        net.minecraft.core.Direction forward = cab == null ? null : cab.forward;
        if (forward == null && session.controller.parentBlockEntity.getBlockState()
                .hasProperty(moth.boxxed.panels.api.panel.AbstractPanelBlock.FACING)) {
            forward = session.controller.parentBlockEntity.getBlockState()
                    .getValue(moth.boxxed.panels.api.panel.AbstractPanelBlock.FACING);
        }
        PacketDistributor.sendToPlayer(player, com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler.sample(
                session.token, player.serverLevel(), physicalBody.getUniqueId(), session.controller.getParentPos(),
                forward, tick));
    }
    public static void sendCabDynamics(ServerPlayer player, CabBindings.Cab cab, ServerLevel level) {
        if (cab == null || cab.body == null || CabBindings.get(level).at(cab.seat) != cab
                || !cab.seat.equals(CabBindings.occupiedSeat(player))) return;
        PacketDistributor.sendToPlayer(player, com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler.sample(
                cab.id, level, cab.body, cab.seat, cab.forward, level.getGameTime()));
    }
    public static void disconnect(ServerPlayer player, Disconnect packet) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.token.equals(packet.token()) || !canView(player, session.controller)) return;
        long tick = player.serverLevel().getGameTime();
        if (tick < session.lastActivity || tick - session.lastActivity > 600 || tick - session.lastQuery < 2) return;
        session.lastActivity = tick;
        session.lastQuery = tick;
        CabBindings.Cab cab = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(session.controller);
        if (cab != null) CabBindings.get(player.serverLevel()).disconnect(cab, packet.panel());
        PacketDistributor.sendToPlayer(player, page(session.controller, session.token, false, packet.generation(),
                false, true, 0, 8, ""));
    }
    /** Server snapshot: includes every loaded instrument, even when it is not a controllable source. */
    public static Data page(TrainControlModule controller, UUID token, boolean open, int generation,
                            boolean sourceTab, int requestedPage, int requestedSize, String filter) {
        return page(controller,token,open,generation,sourceTab,false,requestedPage,requestedSize,filter);
    }
    public static Data page(TrainControlModule controller, UUID token, boolean open, int generation,
                            boolean sourceTab, boolean panelTab, int requestedPage, int requestedSize, String filter) {
        ServerLevel level = (ServerLevel) CouplingPanels.root(controller);
        var view = TrainControlNetwork.view(level, controller);
        // A newly placed controller can be clicked before the next network tick.
        if (view == null) {
            var local = CouplingPanels.loaded(level).stream().flatMap(p -> p.getModules().values().stream())
                    .filter(m -> CouplingPanels.vehicle(m).equals(CouplingPanels.vehicle(controller))).toList();
            var scoped = Collections.newSetFromMap(new IdentityHashMap<Module, Boolean>());
            scoped.addAll(com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabModules(controller, local));
            view = new TrainControlNetwork.View(local, List.of(), scoped, Set.of(), null, null, 1, 1);
        }
        String search = filter.toLowerCase(Locale.ROOT).strip();
        List<Panel> panelRows = panelRows(controller);
        if (panelTab) {
            int pageSize = Math.clamp(requestedSize, 1, 32);
            int panelPage = Math.clamp(requestedPage, 0, Math.max(0, (panelRows.size() - 1) / pageSize));
            List<Panel> visible = panelRows.subList(panelPage * pageSize,
                    Math.min(panelRows.size(), (panelPage + 1) * pageSize));
            return new Data(token, open, generation, true, controller.status(), controller.isTransmitter(), view.vehicles(),
                    label(controller), view.transmitter() == null ? "" : label(view.transmitter()), panelPage,
                    panelRows.size(), false, true, List.of(), List.copyOf(visible));
        }
        var modules = (sourceTab ? view.source() : view.local()).stream()
                .filter(m -> m.getName().toLowerCase(Locale.ROOT).contains(search))
                .sorted(Comparator.comparing(Module::getName).thenComparing(m -> m.getParentPos().asLong())).toList();
        int size = Math.clamp(requestedSize, 1, MAX_ROWS);
        int page = Math.clamp(requestedPage, 0, Math.max(0, (modules.size() - 1) / size));
        List<Row> rows = new ArrayList<>();
        for (Module module : modules.subList(page * size, Math.min(modules.size(), (page + 1) * size))) {
            // The monitor compares against the whole opposite vehicle so an
            // unbound panel is still diagnosable as a same-name device.  The
            // control scope remains enforced by match(): an unbound local
            // module is grey and never enters TrainControlNetwork's target
            // set, while the source side still exposes only sourceActive.
            List<Module> peers = peerModules(module, view, sourceTab);
            Component peer = text("no_peer");
            if (!peers.isEmpty()) {
                peer = CouplingModuleStatus.describe(peers.getFirst());
                Component first = peer;
                if (peers.stream().skip(1).anyMatch(p -> !CouplingModuleStatus.describe(p).equals(first)))
                    peer = text("different_states", peers.size());
                else if (peers.size() > 1) peer = text("same_states", peer, peers.size());
            }
            if(!sourceTab && view.doorAlignment()==0 && DoorControls.key(module)!=null && !peers.isEmpty())
                peer=text("door_peer_pending");
            var item = ModuleType.getItemFromType(module.type);
            Component type = item == null ? Component.literal(String.valueOf(ModuleType.getKey(module.type)))
                    : Component.translatable(item.getDescriptionId());
            rows.add(new Row(limit(module.getName(), 128), type, panelLocation(module),
                    CouplingModuleStatus.describe(module), peer, match(module, view, sourceTab, controller.status())));
        }
        return new Data(token, open, generation, true, controller.status(), controller.isTransmitter(), view.vehicles(),
                label(controller), view.transmitter() == null ? "" : label(view.transmitter()), page, modules.size(),
                sourceTab, false, List.copyOf(rows), List.copyOf(panelRows));
    }

    public static List<Module> peerModules(Module module, TrainControlNetwork.View view, boolean sourceTab) {
        List<Module> available = sourceTab ? view.local() : view.source();
        int alignment = sourceTab ? 1 : view.doorAlignment();
        List<Module> peers = available.stream()
                .filter(candidate -> sharesMatchKey(candidate, module, alignment)).toList();
        if (!sourceTab && alignment == 0 && DoorControls.key(module) != null && peers.isEmpty())
            return available.stream().filter(candidate -> DoorControls.sameFunction(candidate, module)).toList();
        return peers;
    }

    private static List<Panel> panelRows(TrainControlModule controller) {
        var cab = com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(controller);
        if (cab == null || !(CouplingPanels.root(controller) instanceof ServerLevel level)) return List.of();
        List<Panel> result = new ArrayList<>();
        for (CabBindings.Panel ref : cab.panels) {
            var blockEntity = SableDashpanelsAccess.findBlockEntity(level, ref.pos());
            String name = blockEntity instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity panel
                    && !panel.isRemoved() && panel instanceof PanelNameAccess access ? access.panelName() : "";
            result.add(new Panel(ref.id(), limit(name, 128), ref.pos().toShortString()));
        }
        result.sort(Comparator.comparing(Panel::name).thenComparing(Panel::location));
        return List.copyOf(result);
    }
    private static String panelLocation(Module module) {
        String location = module.getParentPos().toShortString();
        if (module.parentBlockEntity instanceof PanelNameAccess access && !access.panelName().isBlank())
            location = limit(access.panelName(), 80) + " @ " + location;
        return limit(location, 96);
    }
    public static String match(Module module, TrainControlNetwork.View view, boolean sourceTab, int status) {
        if (!sourceTab && !view.controllable().contains(module)) return "other_cab";
        if (view.modeSelectors().contains(module)) return "mode_local";
        if (!CouplingControls.supported(module)) return "display_only";
        if (status == TrainControlModule.CONFLICT) return "conflict";
        if (!sourceTab && CabOutputAuthority.access(module) == CabOutputAuthority.Access.ARMING) return "await_zero";
        if (!sourceTab && status == TrainControlModule.WAITING && CabOutputAuthority.access(module) == CabOutputAuthority.Access.STANDBY) return "standby";
        if (status == TrainControlModule.ISOLATED) return "isolated";
        if (view.transmitter() == null) return "no_transmitter";
        if (!sourceTab && view.doorAlignment() == 0 && DoorControls.key(module) != null
                && view.source().stream().anyMatch(candidate -> DoorControls.sameFunction(candidate, module)
                && CouplingControls.supported(candidate) && CouplingControls.compatible(candidate, module)
                && !view.modeSelectors().contains(candidate))) return "door_direction_unknown";
        var candidates = view.source().stream().filter(m -> sharesMatchKey(m, module, sourceTab ? 1 : view.doorAlignment())
                && CouplingControls.supported(m) && !view.modeSelectors().contains(m)).toList();
        if (candidates.isEmpty()) return "unmatched";
        if (candidates.stream().anyMatch(m -> !CouplingControls.ready(m))) return "not_ready";
        Module leader = CouplingControls.agreedSource(candidates);
        if (leader == null) return "name_conflict";
        if (!CouplingControls.compatible(leader, module)) return "incompatible";
        if (!CouplingControls.ready(module)) return "not_ready";
        if (sourceTab || view.source().contains(module)) return "source";
        return TrainControlNetwork.locked(module) ? "controlled" : "not_controlled";
    }
    private static boolean sharesMatchKey(Module first, Module second, int alignment) {
        return TrainControlNetwork.matchKeys(first).stream()
                .anyMatch(key -> TrainControlNetwork.matchKeys(second).contains(DoorControls.sourceKey(key, alignment)));
    }
    private static String label(TrainControlModule module) {
        return limit(limit(module.getName(), 96) + " · 司机 " + (module.currentDriver().isEmpty() ? "—" : module.currentDriver()) + " @ " + module.getParentPos().toShortString(), 160);
    }
    private static String limit(String value, int length) { return value.substring(0, Math.min(value.length(), length)); }
}
