package com.shanhaii.omiyadashpanels.consist;

import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import dev.rew1nd.sableschematicapi.survival.BlueprintPlacementPlan;
import dev.rew1nd.sableschematicapi.tool.SableSchematicApiItems;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;

/** Server-thread-only admission, short-lived loading leases and placement ownership. */
@EventBusSubscriber(modid="reverser_addon")
public final class PlacementGuard implements AutoCloseable {
    private static final TicketType<UUID> TICKET=TicketType.create("omiya_consist_placement",UUID::compareTo);
    // Signals refreshes operational and physical train tickets every 10 and 20 ticks.
    // Keep the consist loaded across two scan cycles even when no player is nearby.
    private static final TicketType<UUID> HANDOFF = TicketType.create("omiya_consist_handoff", UUID::compareTo, 40);
    private static final Map<ServerLevel,List<PlacementGuard>> ACTIVE=new IdentityHashMap<>();
    private static final Map<ServerLevel,Map<UUID,PlacementGuard>> OWNERS=new IdentityHashMap<>();
    private static final Set<PlacementGuard> UNDO = new HashSet<>();
    // Keep only the latest terminal explanation per player after dropping the snapshot.
    private record Refusal(UUID firstBody, String message) {}
    private static final Map<MinecraftServer, Map<UUID, Refusal>> REFUSALS = new IdentityHashMap<>();
    private final ServerLevel level;
    private final UUID id=UUID.randomUUID(), playerId;
    private final List<AABB> envelopes;
    private final Set<Long> chunks;
    private final Set<String> edges=new HashSet<>();
    private final Set<UUID> before=new HashSet<>();
    private final Set<UUID> ownTrainTickets=new HashSet<>();
    private final LinkedHashMap<UUID,ServerSubLevel> placed=new LinkedHashMap<>();
    private final int expected;
    private long requested;
    private boolean ready, released, committed;
    private PlacementUndo baseline;

    private PlacementGuard(ServerLevel level,List<AABB> envelopes,ServerPlayer player,int expected) {
        this.level=level;this.envelopes=List.copyOf(envelopes);this.expected=expected;
        this.playerId=player==null?null:player.getUUID();requested=level.getGameTime();
        chunks=PlacementWorld.chunks(envelopes);
    }

    /** An exception containing “正在加载” means retry: its bounded preload lease stays alive. */
    public static PlacementGuard reserve(ServerLevel level,List<SableBlueprint> blueprints,
                                         List<BlueprintPlacementPlan> plans,ServerPlayer player) {
        thread(level);
        if(blueprints==null||plans==null||blueprints.isEmpty()||blueprints.size()!=plans.size()||blueprints.size()>64)
            throw new IllegalStateException("整列蓝图与姿态数量不符，或超过 64 车");
        permission(level,player,plans);
        var boxes=PlacementWorld.envelopes(blueprints,plans);
        for(var box:boxes)if(box.minY<level.getMinBuildHeight()||box.maxY>level.getMaxBuildHeight()
                ||!level.getWorldBorder().isWithinBounds(box))throw new IllegalStateException("放车范围超出世界边界或建造高度");
        int expected=blueprints.stream().mapToInt(b->b.subLevels().size()).sum();
        if(expected<1||expected>256)throw new IllegalStateException("整列刚体数量须在 1～256 之间");
        var active=ACTIVE.computeIfAbsent(level,k->new ArrayList<>());
        PlacementGuard guard=null;
        for(var other:active) {
            if(!other.ready&&Objects.equals(other.playerId,player==null?null:player.getUUID())
                    &&other.envelopes.equals(boxes)&&other.expected==expected) {guard=other;break;}
            if(PlacementWorld.overlap(boxes,other.envelopes))throw new IllegalStateException("放车范围已由其他作业预留，请稍后重试");
        }
        if(guard==null) {
            if(active.size()>=16)throw new IllegalStateException("同时预载/放车作业过多，请稍后重试");
            guard=new PlacementGuard(level,boxes,player,expected);
            active.add(guard);
            try {for(long key:guard.chunks)level.getChunkSource().addRegionTicket(TICKET,new ChunkPos(key),2,guard.id,true);}
            catch(RuntimeException ex){guard.release();throw new IllegalStateException("无法申请放车区块票",ex);}
        }
        guard.requested=level.getGameTime();
        boolean loaded=true;
        try {for(long key:guard.chunks) {
            var pos=new ChunkPos(key);
            if(level.getChunkSource().getChunkNow(pos.x,pos.z)==null) {
                loaded=false;
                // Schedule FULL readiness without joining a future or blocking the server thread.
                level.getChunkSource().getChunkFuture(pos.x,pos.z,ChunkStatus.FULL,true);
            }
        }}catch(RuntimeException ex){guard.release();throw new IllegalStateException("放车区块预载失败，请稍后重试",ex);}
        if(!loaded)throw new IllegalStateException("正在加载无人放车区块，请稍后重试");
        try {
            PlacementWorld.check(level,boxes,Set.of(),player);
            guard.edges.addAll(PlacementInterlock.check(level,boxes,Set.of()));
            for(var body:SubLevelContainer.getContainer(level).getAllSubLevels())guard.before.add(body.getUniqueId());
            guard.ready=true;
            if (player != null) guard.baseline = new PlacementUndo(level);
            return guard;
        } catch(RuntimeException ex) {guard.release();throw ex instanceof IllegalStateException?ex:new IllegalStateException("放车世界预检失败",ex);}
    }

    private static void permission(ServerLevel level,ServerPlayer player,List<BlueprintPlacementPlan> plans) {
        if(player==null)return; // Trusted server scheduler only; never derive this from client input.
        if(player.serverLevel()!=level||!player.isAlive()||player.isSpectator()||!player.mayBuild())
            throw new IllegalStateException("玩家状态或放车维度不允许建造");
        // SS43 Photomancy canUseBlueprintTool: OP2 plus main/offhand BLUEPRINT_TOOL.
        // Its direct placer consumes no materials, including OP survival. Non-OP survival must
        // use Photomancy's projector/build transaction; never bypass it with inventory guesses.
        if(!player.hasPermissions(2)||!(player.getMainHandItem().is(SableSchematicApiItems.BLUEPRINT_TOOL.get())
                ||player.getOffhandItem().is(SableSchematicApiItems.BLUEPRINT_TOOL.get())))
            throw new IllegalStateException("整列直放沿用蓝图工具权限：需要 OP2 且手持蓝图工具；普通生存请使用原投影/建造流程");
        if(plans.getFirst()==null||!Double.isFinite(plans.getFirst().originVec3().lengthSqr())
                ||dev.ryanhcode.sable.Sable.HELPER.distanceSquaredWithSubLevels(level,player.position(),plans.getFirst().originVec3())>96*96)
            throw new IllegalStateException("放车锚点超过蓝图工具 96 格范围");
    }

    /** Call immediately after each successful placer Result, before any follow-up validation. */
    public void track(List<UUID> ids) {
        thread(level);ensureOpen();
        if(ids==null||ids.isEmpty()||new HashSet<>(ids).size()!=ids.size())throw new IllegalStateException("本次刚体登记清单无效");
        var registry=OWNERS.computeIfAbsent(level,k->new HashMap<>());
        var container=SubLevelContainer.getContainer(level);
        var additions=new LinkedHashMap<UUID,ServerSubLevel>();
        for(var uuid:ids) {
            if(uuid==null||before.contains(uuid)||registry.containsKey(uuid)&&registry.get(uuid)!=this)
                throw new IllegalStateException("拒绝登记非本次放置刚体");
            if(!(container.getSubLevel(uuid) instanceof ServerSubLevel body)||body.isRemoved())
                throw new IllegalStateException("本次刚体缺失，无法登记回滚");
            if(!placed.containsKey(uuid))additions.put(uuid,body);
        }
        // Register before checking completeness, so a bad Result is still safely rollbackable.
        additions.forEach((uuid,body)->{placed.put(uuid,body);registry.put(uuid,this);});
        refreshTrainTickets();
        if(placed.size()>expected)throw new IllegalStateException("本次实际生成刚体超过蓝图数量");
        if (playerId != null && !additions.isEmpty())
            PlacementWorld.clearNewCollisions(level, additions.values());
    }

    /** Revalidate permissions, obstacles and track occupation before each batch. */
    public void recheck() {
        thread(level);ensureOpen();
        var player=playerId==null?null:level.getServer().getPlayerList().getPlayer(playerId);
        if(playerId!=null&&(player==null||!player.isAlive()||player.isSpectator()||!player.mayBuild()||player.serverLevel()!=level))
            throw new IllegalStateException("放车玩家已离线或失去建造权限");
        if(player!=null&&(!player.hasPermissions(2)||!(player.getMainHandItem().is(SableSchematicApiItems.BLUEPRINT_TOOL.get())
                ||player.getOffhandItem().is(SableSchematicApiItems.BLUEPRINT_TOOL.get()))))
            throw new IllegalStateException("放车期间需要保持 OP2 且手持蓝图工具");
        PlacementWorld.check(level,envelopes,placed.keySet(),player);
        refreshTrainTickets();
        edges.addAll(PlacementInterlock.check(level,envelopes,ownTrainTickets));
    }

    private void refreshTrainTickets() {
        // Snapshots can still describe pre-coupling groups. Retain identities proven to
        // contain only our bodies; coupling to any foreign body produces a different ID.
        ownTrainTickets.addAll(jp.omiyalab.omiyasignals.compat.simurail.PlacementTrainMembership.ownedTickets(level,placed.keySet()));
    }

    public void commit() {
        thread(level);ensureOpen();
        if(placed.size()!=expected)throw new IllegalStateException("未登记全部生成刚体，不能提交放车");
        recheck();
        boolean reversible = baseline != null && baseline.capture(placed);
        if (playerId == null) {
            for (long chunk : chunks)
                level.getChunkSource().addRegionTicket(HANDOFF, new ChunkPos(chunk), 2, id, true);
        }
        committed=true;release();
        before.clear();ownTrainTickets.clear();
        if (playerId != null) {
            var old = REFUSALS.get(level.getServer());
            if (old != null) old.remove(playerId);
            for (var prior : List.copyOf(UNDO)) {
                if (prior.level.getServer() == level.getServer() && playerId.equals(prior.playerId)) prior.forget();
            }
        }
        if (reversible) UNDO.add(this);
        else rejectAndForget();
    }

    private void rejectAndForget() {
        if (playerId != null && baseline != null && baseline.reason() != null && !placed.isEmpty()) {
            REFUSALS.computeIfAbsent(level.getServer(), ignored -> new HashMap<>())
                    .put(playerId, new Refusal(placed.firstEntry().getKey(), baseline.reason()));
        }
        forget();
    }

    private void forget() {
        UNDO.remove(this);
        if (baseline != null) baseline.close();
        baseline = null;
        var registry = OWNERS.get(level);
        if (registry != null) {
            for (var uuid : placed.keySet()) registry.remove(uuid, this);
            if (registry.isEmpty()) OWNERS.remove(level);
        }
        placed.clear();
    }

    @Override public void close() {
        thread(level);
        if(committed||released)return;
        if(!placed.isEmpty()&&!remove(level,new ArrayList<>(placed.keySet()),false))
            throw new IllegalStateException("回滚未能确认全部刚体已清理，保留放车占用与区块票，请人工核对");
        // Native blueprint-tool direct placement has zero material debit, so refund is zero.
        forget();
        release();
    }

    private void ensureOpen(){if(!ready||released)throw new IllegalStateException("放车预留已关闭或未就绪");}

    private void release() {
        if(released)return;
        for(long key:chunks)level.getChunkSource().removeRegionTicket(TICKET,new ChunkPos(key),2,id,true);
        var list=ACTIVE.get(level);if(list!=null){list.remove(this);if(list.isEmpty())ACTIVE.remove(level);}
        released=true;
    }

    /** Complete operation UUID set required. Unknown/restarted/foreign records never authorize deletion. */
    public static boolean remove(ServerLevel level,List<UUID> ids,boolean undo) {
        return removeChecked(level, ids, undo, null) == null;
    }

    /** A null result means the full transaction was removed. */
    static String undo(ServerPlayer player, List<UUID> ids) {
        return removeChecked(player.serverLevel(), ids, true, player);
    }

    private static String removeChecked(ServerLevel level, List<UUID> ids, boolean undo, ServerPlayer requester) {
        if (level == null || !level.getServer().isSameThread()) return "请在服务器主线程处理放车作业";
        if (ids == null || ids.isEmpty() || ids.size() > 256) return "放车作业缺少有效的刚体清单";
        var unique = new LinkedHashSet<>(ids);
        if (unique.size() != ids.size() || unique.contains(null)) return "放车作业中的刚体编号重复或缺失";
        var registry = OWNERS.getOrDefault(level, Map.of());
        var owner = registry.get(ids.getFirst());
        if (owner == null) {
            if (requester != null) {
                var last = REFUSALS.getOrDefault(level.getServer(), Map.of()).get(requester.getUUID());
                if (last != null && unique.contains(last.firstBody())) return last.message();
            }
            return "找不到本次放车的撤销记录";
        }
        if (!unique.equals(owner.placed.keySet()) || unique.stream().anyMatch(id -> registry.get(id) != owner))
            return "所选刚体与本次放车清单不一致";
        if (undo != owner.committed) return undo ? "放车尚未提交" : "已提交的放车不能按失败作业回滚";
        if (undo) {
            var player = level.getServer().getPlayerList().getPlayer(owner.playerId);
            if (player == null || requester != null && player != requester) return "仅放车本人可以撤销";
            if (player.serverLevel() != level) return "请回到放车所在维度";
            if (!player.isAlive() || player.isSpectator() || !player.mayBuild()) return "当前玩家状态不允许撤销放车";
            if (!player.hasPermissions(2)) return "撤销放车需要 OP2 权限";
            if (!player.isHolding(SableSchematicApiItems.BLUEPRINT_TOOL.get())) return "请手持蓝图工具再撤销";
            if (owner.baseline == null) return "缺少放车时的完整车辆记录";
        }
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return "Sable 刚体容器尚未就绪";
        for (var entry : owner.placed.entrySet()) {
            var body = container.getSubLevel(entry.getKey());
            if (body == null || body.isRemoved()) {
                if (undo) return "原车体已移除或卸载，无法撤销整列";
                continue;
            }
            if (body != entry.getValue()) return "原车体已被替换";
            if (PlacementWorld.occupied(level, entry.getValue())) return "车内或车体附近有玩家、生物或载客实体";
        }
        if (undo && !owner.baseline.matches(owner.placed))
            return Objects.requireNonNullElse(owner.baseline.reason(), "无法确认车辆状态");
        try {
            for(var uuid:new ArrayList<>(owner.placed.keySet()).reversed()) {
                var body=container.getSubLevel(uuid);
                if(body!=null&&!body.isRemoved())container.removeSubLevel(body,SubLevelRemovalReason.REMOVED);
            }
            container.processSubLevelRemovals();
            for (var uuid : ids) {
                var body = container.getSubLevel(uuid);
                if (body != null && !body.isRemoved()) return "刚体清理未完成，请调度员核对现场";
            }
            owner.forget();
            return null;
        } catch (RuntimeException ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Failed removing placement {}", ids, ex);
            return "清理刚体时出现异常，请调度员核对现场";
        }
    }

    /** Signals must query this before setting any path/crossing/turnout route through a placement. */
    public static boolean blocksEdges(ServerLevel level,Collection<String> edges) {
        thread(level);
        return com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.reserved(level,edges)
                || ACTIVE.getOrDefault(level,List.of()).stream().anyMatch(g->!Collections.disjoint(g.edges,edges));
    }

    static void thread(ServerLevel level) {
        if(level==null||!level.getServer().isSameThread())throw new IllegalStateException("放车预检与回滚必须在服务器主线程执行");
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        for (var guard : List.copyOf(UNDO)) {
            if (guard.level.getServer() == event.getServer() && !guard.baseline.active(guard.placed)) guard.rejectAndForget();
        }
        for(var entry:new ArrayList<>(ACTIVE.entrySet()))if(entry.getKey().getServer()==event.getServer())
            for(var guard:new ArrayList<>(entry.getValue())) {
                long age=guard.level.getGameTime()-guard.requested;
                if(!guard.ready&&age>200)guard.release();
                // Ready placement lifetime belongs to its coordinator. Never expire partial
                // bodies and silently free occupied construction space.
            }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST) public static void stop(ServerStoppingEvent event) {
        MinecraftServer server=event.getServer();
        REFUSALS.remove(server);
        for (var guard : List.copyOf(UNDO)) if (guard.level.getServer() == server) guard.forget();
        for(var entry:new ArrayList<>(ACTIVE.entrySet()))if(entry.getKey().getServer()==server)
            for(var guard:new ArrayList<>(entry.getValue())) {
                guard.forget();
                guard.release();
            }
        OWNERS.keySet().removeIf(level->level.getServer()==server);
    }
}
