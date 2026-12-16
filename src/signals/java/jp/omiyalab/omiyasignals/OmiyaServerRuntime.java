package jp.omiyalab.omiyasignals;

import net.neoforged.neoforge.network.PacketDistributor;
import jp.omiyalab.omiyasignals.network.WebUiPackets;
import jp.omiyalab.omiyasignals.web.GameWebRequests;
import jp.omiyalab.omiyasignals.chunk.PhysicalTrainChunkLoader;
import jp.omiyalab.omiyasignals.config.OmiyaConfig;
import jp.omiyalab.omiyasignals.data.DispatchLog;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService;
import jp.omiyalab.omiyasignals.rail.StationRouteService;
import jp.omiyalab.omiyasignals.web.OmiyaWebServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalSample;
import jp.omiyalab.omiyasignals.block.EmergencyStopBlock;
import jp.omiyalab.omiyasignals.block.EmergencyStopBlockEntity;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;

public class OmiyaServerRuntime {
    private final MinecraftServer server;
    private final OmiyaConfig config;
    private final DispatchSavedData data;
    private final RailSnapshotService snapshots = new RailSnapshotService();
    private final StationRouteService stationRoutes = new StationRouteService();
    private final PhysicalTrainChunkLoader chunkLoader = new PhysicalTrainChunkLoader();
    private final OmiyaWebServer webServer;
    private final GameWebRequests gameWeb;
    RailSnapshotService snapshotsFor(MinecraftServer owner) { return server == owner ? snapshots : null; }

    public OmiyaServerRuntime(MinecraftServer server) {
        this.server = server;
        this.config = OmiyaConfig.load();
        this.data = DispatchSavedData.get(server);
        this.webServer = new OmiyaWebServer(server, config, data, snapshots, stationRoutes);
        this.gameWeb = new GameWebRequests(webServer);
        DispatchManager.attach(server, data);
    }

    public void start() {
        SignalRuntimeAccess.install(new SignalRuntimeAccess.Provider() {
            public String trainLabel(String id) {
                return snapshots.physicalTrains().stream().filter(t -> id.equals(t.id()))
                        .map(t -> t.trainNumber().isBlank() ? t.name() : t.trainNumber())
                        .filter(s -> !s.isBlank()).findFirst().orElse(id);
            }
            public String bindTrack(ServerLevel level, BlockPos clicked) { return snapshots.signalSections().bindTrack(level, clicked); }
            public String bindTrack(ServerLevel level, BlockPos clicked, net.minecraft.world.phys.Vec3 look) { return snapshots.signalSections().bindTrack(level, clicked, look); }
            public java.util.List<SignalRuntimeAccess.Source> sources(ServerLevel world,BlockPos pos,int radius) { return snapshots.signalSections().sources(world,pos,radius); }
            public SignalRuntimeAccess.Indication indication(String key) { return snapshots.signalSections().indication(key); }
            public SignalRuntimeAccess.Indication indication(String key,BlockPos pos){return snapshots.signalSections().indication(key,Long.toString(pos.asLong()));}
            public jp.omiyalab.omiyasignals.model.SignalPoint locate(jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity be){return snapshots.signalSections().locate(be);}
            public int aspectPower(String binding, String direction) {
                try { return snapshots.signalSections().indication(binding).power(); }
                catch (IllegalArgumentException ignored) { return 9; }
            }
            public SignalRuntimeAccess.SignalProblem diagnose(PhysicalSignalSample sample) {
                return sample==null||sample.edgeId()==null ? SignalRuntimeAccess.Provider.super.diagnose(sample) : snapshots.signalSections().diagnose(sample);
            }
            public boolean withinOneSection(java.util.List<com.simibubi.create.content.trains.graph.TrackEdge> path, double from, double to) {
                return snapshots.signalSections().withinOneSection(path, from, to);
            }
            public SignalRuntimeAccess.TrainSignal signalForTrain(PhysicalSignalSample sample) { return snapshots.signalSections().signalForTrain(sample); }
            public SignalRuntimeAccess.StopAhead firstStopAhead(PhysicalSignalSample train,
                    java.util.List<com.simibubi.create.content.trains.graph.TrackEdge> path,
                    double position, double horizon) {
                return snapshots.signalSections().firstStopAhead(train, path, position, horizon);
            }
            public boolean toggleEmergency(ServerLevel level, BlockPos pos) {
                java.util.UUID id = emergencyId(level, pos);
                DispatchSavedData.EmergencyStop previous = data.getEmergencyStop(id);
                boolean active = previous != null && previous.active();
                if (active) {
                    data.clearEmergencyStop(id);
                    DispatchLog.record(data, server, DispatchLog.ACTOR_INGAME, "emergency.clear", id.toString(), pos.toShortString());
                } else {
                    data.setEmergencyStop(new DispatchSavedData.EmergencyStop(id, level.dimension().location().toString(), pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5, 100, true, server.getTickCount()));
                    DispatchLog.record(data, server, DispatchLog.ACTOR_INGAME, "emergency.set", id.toString(), pos.toShortString() + " / 100m");
                }
                snapshots.rebuildState(server, data); return !active;
            }
            public void clearEmergency(ServerLevel level, BlockPos pos) {
                java.util.UUID id = emergencyId(level, pos);
                data.clearEmergencyStop(id);
                DispatchLog.record(data, server, DispatchLog.ACTOR_INGAME, "emergency.clear", id.toString(), pos.toShortString() + " / 拆除");
                snapshots.rebuildState(server, data);
            }
            public void syncEmergencyButton(ServerLevel level, BlockPos pos) {
                BlockState state = level.getBlockState(pos);
                if (!(state.getBlock() instanceof EmergencyStopBlock)) return;
                DispatchSavedData.EmergencyStop stop = data.getEmergencyStop(emergencyId(level, pos));
                boolean active = stop != null && stop.active();
                if (state.getValue(EmergencyStopBlock.ACTIVE) != active) {
                    level.setBlock(pos, state.setValue(EmergencyStopBlock.ACTIVE, active), 3);
                }
            }
        });
        snapshots.rebuildTopology();
        snapshots.rebuildState(server, data);
        syncEmergencyButtons();
        webServer.start();
    }

    public void tick() {
        com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(server).tickWorld(server.overworld());
        int tick = server.getTickCount();
        if (tick % 100 == 0) gameWeb.expire();
        if(tick%10==0)com.shanhaii.omiyadashpanels.operations.OperationalChunkTickets.tick(server);
        if (tick % config.topologyUpdateTicks == 0) {
            snapshots.rebuildTopology();
        }
        if (tick % config.stateUpdateTicks == 0) {
            syncEmergencyButtons();
            snapshots.rebuildState(server, data);
        }
        if (tick % 10 == 0) {
            stationRoutes.tick(server, data, snapshots.physicalTrains());
        }
        if (config.keepPhysicalTrainsLoaded && tick % 20 == 0) {
            chunkLoader.update(server, snapshots.physicalTrains(), config.physicalTrainChunkRadius);
        }
    }

    private final jp.omiyalab.omiyasignals.network.GogglesPackets.Stream goggles = new jp.omiyalab.omiyasignals.network.GogglesPackets.Stream();

    public void goggles(ServerPlayer player, jp.omiyalab.omiyasignals.network.GogglesPackets.Request request) {
        goggles.request(player, request, snapshots);
    }

    public void webRequest(ServerPlayer player, WebUiPackets.Request packet) {
        if (player.getServer() == server && player.connection.hasChannel(WebUiPackets.Reply.TYPE))
            PacketDistributor.sendToPlayer(player, gameWeb.receive(player, packet));
    }

    public void openWebUi(ServerPlayer player) {
        webServer.openFor(player);
    }

    public void closeWebUi(ServerPlayer player) {
        goggles.forget(player);
        gameWeb.logout(player);
        webServer.closeFor(player);
    }

    public void stop() {
        gameWeb.close();
        webServer.stop();
        chunkLoader.clear();
        com.shanhaii.omiyadashpanels.operations.OperationalChunkTickets.clear();
        EmergencyStopBlockEntity.clearLoaded();
        AtsResponderBlockEntity.clearLoaded();
        SignalRuntimeAccess.reset();
        DispatchManager.detach();
    }

    private static java.util.UUID emergencyId(ServerLevel level, BlockPos pos) {
        return java.util.UUID.nameUUIDFromBytes((level.dimension().location()+":"+pos.asLong()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Force creation of button block entities for saved positions in already
     * loaded chunks, then synchronize every loaded button. Older worlds may
     * contain the block state without a block-entity NBT entry because the
     * entity was introduced after the button was placed.
     */
    private void syncEmergencyButtons() {
        for (DispatchSavedData.EmergencyStop stop : data.emergencyStops()) {
            for (ServerLevel level : server.getAllLevels()) {
                if (!level.dimension().location().toString().equals(stop.dimension())) continue;
                BlockPos pos = BlockPos.containing(stop.x(), stop.y(), stop.z());
                if (!level.hasChunkAt(pos) || !(level.getBlockState(pos).getBlock() instanceof EmergencyStopBlock)) continue;
                BlockEntity entity = level.getBlockEntity(pos);
                if (entity == null && level.getBlockState(pos).getBlock() instanceof EmergencyStopBlock button) {
                    BlockEntity created = button.newBlockEntity(pos, level.getBlockState(pos));
                    if (created != null) {
                        level.setBlockEntity(created);
                    }
                }
                break;
            }
        }
        EmergencyStopBlockEntity.syncLoaded(server);
    }
}
