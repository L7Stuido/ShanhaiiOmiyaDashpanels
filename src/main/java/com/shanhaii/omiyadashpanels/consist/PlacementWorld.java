package com.shanhaii.omiyadashpanels.consist;

import com.simibubi.create.content.trains.track.ITrackBlock;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import dev.rew1nd.sableschematicapi.survival.BlueprintPlacementPlan;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.phys.*;
import java.util.*;

/** Conservative per-vehicle envelopes; no downward margin that would reject the track bed. */
public final class PlacementWorld {
    private static final long MAX_CELLS=524288;
    private PlacementWorld() { }
    static List<AABB> envelopes(List<SableBlueprint> blueprints,List<BlueprintPlacementPlan> plans) {
        var result=new ArrayList<AABB>();long cells=0;
        for(int i=0;i<plans.size();i++) {
            var bp=blueprints.get(i);var plan=plans.get(i);
            if(bp==null||bp.isEmpty()||plan==null)throw new IllegalStateException("第 "+(i+1)+" 车蓝图或姿态为空");
            var box=new BoundingBox3d(plan.bounds());
            if(!finite(box))throw new IllegalStateException("第 "+(i+1)+" 车世界包络无效");
            // A supplied plan is verified against every blueprint body, not accepted as a
            // client-provided tiny box. anchorBounds includes the saved physical/model extent.
            for(var entry:bp.subLevels()) {
                var pose=plan.pose(entry);
                if(!pose.position().isFinite()||!pose.scale().isFinite()||pose.scale().x<=0||pose.scale().y<=0||pose.scale().z<=0)
                    throw new IllegalStateException("第 "+(i+1)+" 车刚体姿态无效");
                var actual=new BoundingBox3d(entry.anchorBounds()).transform(pose);
                if(!finite(actual))throw new IllegalStateException("蓝图刚体包络无效");
                box.expandTo(actual);
                if(!entry.unavailablePaletteIds().isEmpty())throw new IllegalStateException("蓝图包含未安装的方块，拒绝缺件放置");
            }
            var world=new AABB(box.minX-.05,box.minY+.001,box.minZ-.05,box.maxX+.05,box.maxY+.10,box.maxZ+.05);
            cells+=cells(world);if(cells>MAX_CELLS)throw new IllegalStateException("整列世界扫描范围超过安全预算");
            result.add(world);
        }
        return List.copyOf(result);
    }
    static boolean finite(BoundingBox3d b) {
        return Double.isFinite(b.minX)&&Double.isFinite(b.minY)&&Double.isFinite(b.minZ)
                &&Double.isFinite(b.maxX)&&Double.isFinite(b.maxY)&&Double.isFinite(b.maxZ)
                &&b.minX<b.maxX&&b.minY<b.maxY&&b.minZ<b.maxZ
                &&Math.abs(b.minX)<29999984&&Math.abs(b.maxX)<29999984&&Math.abs(b.minZ)<29999984&&Math.abs(b.maxZ)<29999984;
    }
    static long cells(AABB b) {
        double volume=(Math.floor(b.maxX)-Math.floor(b.minX)+1)*(Math.floor(b.maxY)-Math.floor(b.minY)+1)*(Math.floor(b.maxZ)-Math.floor(b.minZ)+1);
        return !Double.isFinite(volume)||volume>MAX_CELLS?MAX_CELLS+1:(long)volume;
    }
    static Set<Long> chunks(List<AABB> boxes) {
        var result=new TreeSet<Long>();
        for(var box:boxes) {
            if(cells(box)>MAX_CELLS)throw new IllegalStateException("放车空间过大");
            int ax=((int)Math.floor(box.minX))>>4,bx=((int)Math.floor(box.maxX))>>4;
            int az=((int)Math.floor(box.minZ))>>4,bz=((int)Math.floor(box.maxZ))>>4;
            for(int x=ax;x<=bx;x++)for(int z=az;z<=bz;z++) {
                result.add(ChunkPos.asLong(x,z));
                if(result.size()>256)throw new IllegalStateException("放车区块超过 256 个");
            }
        }
        return Set.copyOf(result);
    }
    static boolean overlap(List<AABB> a,List<AABB> b){for(var x:a)for(var y:b)if(x.intersects(y))return true;return false;}
    public static AABB box(dev.ryanhcode.sable.companion.math.BoundingBox3dc b){return new AABB(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ());}

    public static void check(ServerLevel level,List<AABB> boxes,Set<UUID> own,ServerPlayer player) {
        check(level,boxes,own,player,player!=null);
    }

    // A scheduled placement has no player. Like a manual placement it runs through
    // PlacementGuard, including post-place player clearance. Fleet restores do not.
    static void check(ServerLevel level,List<AABB> boxes,Set<UUID> own,ServerPlayer player,
                      boolean directPlacement) {
        var container=SubLevelContainer.getContainer(level);
        if(container==null)throw new IllegalStateException("Sable 刚体容器尚未就绪");
        for(var bounds:boxes) {
            if(bounds.minY<level.getMinBuildHeight()||bounds.maxY>level.getMaxBuildHeight()
                    ||!level.getWorldBorder().isWithinBounds(bounds))throw new IllegalStateException("放车超出世界边界或建造高度");
            for (var entity : level.getEntities((Entity) null, bounds, e -> e.isAlive()
                    && !(directPlacement && e instanceof Player) && !ownEntity(level, e, own))) {
                throw new IllegalStateException("放车包络内有实体：" + entity.getName().getString());
            }
            if (!directPlacement) {
                for (var p : level.players()) {
                    if (bounds.intersects(projectEntity(level, p)))
                        throw new IllegalStateException("放车包络内有玩家：" + p.getGameProfile().getName());
                }
            }
            for(var body:container.getAllSubLevels()) {
                if(body.isRemoved()||own.contains(body.getUniqueId()))continue;
                var current=body.boundingBox();
                var last=new BoundingBox3d(body.getPlot().getBoundingBox()).transform(body.lastPose());
                if(!body.latestLinearVelocity.isFinite()||!body.latestAngularVelocity.isFinite())
                    throw new IllegalStateException("现有刚体速度未知，无法确认放车安全");
                var center=body.logicalPose().position();
                var sweep=swept(box(current),box(last),new Vec3(center.x,center.y,center.z),
                        new Vec3(body.latestLinearVelocity.x,body.latestLinearVelocity.y,body.latestLinearVelocity.z),
                        body.latestAngularVelocity.length(),2*Math.acos(Math.min(1,Math.abs(body.logicalPose().orientation().dot(body.lastPose().orientation())))));
                if(sweep.intersects(bounds))throw new IllegalStateException("现有车辆扫掠包络占用放车范围："+body.getUniqueId());
            }
            int count=0;
            for(var pos:BlockPos.betweenClosed(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ))) {
                if(++count>MAX_CELLS)throw new IllegalStateException("世界扫描超出预算");
                if(!level.hasChunkAt(pos))throw new IllegalStateException("放车区块尚未就绪，请稍后重试");
                if (player != null && !level.mayInteract(player, pos))
                    throw new IllegalStateException("放车区域受到服务器保护：" + pos.toShortString());
                // The model AABB can include platform edges and overhead fixtures.
                // Only fleet restoration reserves the entire static block volume.
                if (directPlacement) continue;
                var state=level.getBlockState(pos);
                if(state.getBlock() instanceof ITrackBlock||state.getBlock() instanceof BaseRailBlock)continue;
                for(var b:state.getCollisionShape(level,pos).toAabbs())if(b.move(pos).intersects(bounds))
                    throw new IllegalStateException("放车包络遇到障碍方块："+pos.toShortString());
            }
        }
    }
    // Resolve an actual overlap in the same tick as placement. Sable's normal
    // horizontal push can otherwise knock a player off a narrow elevated track.
    static void clearNewCollisions(ServerLevel level, Collection<ServerSubLevel> bodies) {
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || player.isPassenger()) continue;
            var original = player.getBoundingBox();
            var target = original;
            for (int pass = 0; pass < 12; pass++) {
                double floor = target.minY;
                for (var body : bodies) {
                    // body.boundingBox() is empty until the next Sable physics tick.
                    var world = new BoundingBox3d(body.getPlot().getBoundingBox()).transform(body.logicalPose());
                    if (!box(world).intersects(target)) continue;
                    floor = Math.max(floor, collisionTop(level, body, target));
                }
                if (floor <= target.minY) {
                    if (target != original && level.noCollision(player, target)) {
                        player.teleportTo(player.getX(), target.minY, player.getZ());
                        player.resetFallDistance();
                    }
                    break;
                }
                target = original.move(0, floor - original.minY + .02, 0);
                if (target.minY - original.minY > 6 || target.maxY > level.getMaxBuildHeight()) break;
            }
        }
    }

    private static double collisionTop(ServerLevel level, ServerSubLevel body, AABB bounds) {
        var pose = body.logicalPose();
        var local = box(new BoundingBox3d(bounds).transformInverse(pose));
        if (cells(local) > 4096) return bounds.minY;
        double top = bounds.minY;
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(local.minX, local.minY, local.minZ),
                BlockPos.containing(local.maxX, local.maxY, local.maxZ))) {
            var state = level.getBlockState(pos);
            for (var shape : state.getCollisionShape(level, pos).toAabbs()) {
                var solid = shape.move(pos);
                if (solid.intersects(local))
                    top = Math.max(top, new BoundingBox3d(solid).transform(pose).maxY);
            }
        }
        return top;
    }

    static AABB swept(AABB current,AABB last,Vec3 center,Vec3 velocity,double angularSpeed,double poseAngle) {
        // Endpoint boxes alone miss a rotating corner's arc. Bound its extra travel by
        // radius * angle (at most the diameter), including the last physics pose and .25 s.
        double x=Math.max(Math.abs(current.minX-center.x),Math.abs(current.maxX-center.x));
        double y=Math.max(Math.abs(current.minY-center.y),Math.abs(current.maxY-center.y));
        double z=Math.max(Math.abs(current.minZ-center.z),Math.abs(current.maxZ-center.z));
        double radius=Math.sqrt(x*x+y*y+z*z);
        double angle=Math.abs(poseAngle)+Math.abs(angularSpeed)*.25;
        if(!Double.isFinite(radius)||!Double.isFinite(angle))throw new IllegalStateException("现有刚体姿态未知，无法确认放车安全");
        return current.minmax(last).expandTowards(velocity.scale(.25)).inflate(.15+radius*Math.min(2,angle));
    }
    static boolean ownEntity(ServerLevel level,Entity e,Set<UUID> own) {
        if(e instanceof LivingEntity)return false;
        var body=Sable.HELPER.getContaining(level,e.position());
        return body!=null&&own.contains(body.getUniqueId());
    }
    public static AABB projectEntity(ServerLevel level,Entity entity) {
        var body=Sable.HELPER.getContaining(level,entity.position());
        return body==null?entity.getBoundingBox():box(new BoundingBox3d(entity.getBoundingBox()).transform(body.logicalPose()));
    }
    public static boolean occupied(ServerLevel level,ServerSubLevel body) {
        var bounds=box(body.boundingBox()).inflate(.3);
        for(var p:level.players())if(bounds.intersects(projectEntity(level,p))||body.getPlot().contains(p.position()))return true;
        for(var entity:level.getAllEntities()) {
            if(!entity.isAlive())continue;
            if(entity instanceof LivingEntity&&(bounds.intersects(projectEntity(level,entity))||body.getPlot().contains(entity.position())))return true;
            if(body.getPlot().contains(entity.position())&&!entity.getPassengers().isEmpty())return true;
        }
        return false;
    }
}
