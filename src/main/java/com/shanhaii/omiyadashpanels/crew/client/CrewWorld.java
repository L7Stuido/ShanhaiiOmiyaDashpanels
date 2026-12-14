package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.Util;
import com.shanhaii.omiyadashpanels.crew.CabinWalk;
import com.shanhaii.omiyadashpanels.crew.WalkingSurface;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static com.shanhaii.omiyadashpanels.crew.client.CrewDraft.*;

/** The edit plane and the mouse ray share a camera-relative transform, including on Sable vehicles. */
final class CrewWorld {
    record Cell(int x, int z) {}
    private final BlockPos anchor;
    private Matrix4f inverse;
    private Cell start;
    private List<Vec3> path = List.of();
    private long started;
    private boolean arrived;

    CrewWorld(BlockPos anchor) { this.anchor = anchor; }

    Cell pick(double mx, double my) {
        if (inverse == null) return null;
        var window = Minecraft.getInstance().getWindow();
        float x = (float)(2*mx/window.getGuiScaledWidth()-1);
        float y = (float)(1-2*my/window.getGuiScaledHeight());
        var near = inverse.transformProject(new Vector3f(x, y, -1));
        var direction = inverse.transformProject(new Vector3f(x, y, 0)).sub(near).normalize();
        float length = -near.y/direction.y;
        if (!Float.isFinite(length) || length < 0 || length > 256) return null;
        near.fma(length, direction);
        if (near.x < -512 || near.x >= 513 || near.z < -512 || near.z >= 513) return null;
        return new Cell((int)Math.floor(near.x), (int)Math.floor(near.z));
    }

    void begin(Cell cell) { start = cell; }
    void cancel() { start = null; }
    Mark selection(Cell cell, Tool tool) {
        if (cell == null) return null;
        if (start == null || !tool.area()) return new Mark(tool, cell.x, cell.z, cell.x, cell.z);
        return new Mark(tool, Math.min(start.x,cell.x), Math.min(start.z,cell.z),
                Math.max(start.x,cell.x), Math.max(start.z,cell.z));
    }
    Mark finish(Cell cell, Tool tool) {
        Mark mark = start == null ? null : selection(cell, tool);
        cancel();
        return mark;
    }

    void stop() {
        path = List.of();
        arrived = false;
        inverse = null;
    }

    String trialLabel() {
        if (path.isEmpty()) return "乘客试走";
        return arrived ? "已到达 · 重试" : "停止试走";
    }

    boolean trial(CrewDraft draft) {
        if (!path.isEmpty() && !arrived) {
            stop();
            return true;
        }
        // Use the first marked door and first destination. Only traverse their shared section of aisle.
        var aisle = new ArrayList<Mark>();
        Mark door = null, target = null;
        for (var mark : draft.marks()) {
            if (mark.tool() == Tool.AISLE) aisle.add(mark);
            if (door == null && mark.tool() == Tool.DOOR) door = mark;
            if (target == null && (mark.tool() == Tool.SEAT || mark.tool() == Tool.STAND)) target = mark;
        }
        if (aisle.isEmpty() || door == null || target == null) return false;
        int from = nearest(aisle, door), to = nearest(aisle, target);
        var route = new ArrayList<Mark>();
        route.add(door);
        for (int i = from; ; i += Integer.signum(to-from)) {
            route.add(aisle.get(i));
            if (i == to) break;
        }
        route.add(target);
        double deck=1+draft.floorOffset()/16d;
        path=route.stream().map(m->new Vec3(m.centerX(),deck,m.centerZ())).toList();
        var level=Minecraft.getInstance().level;
        if (WalkingSurface.marked(level,anchor)) {
            path=new CabinWalk(level,anchor,draft.floorOffset()).route(path);
            if (path.isEmpty()) return false;
        }
        arrived = false;
        started = Util.getMillis();
        return true;
    }

    private static int nearest(List<Mark> aisle, Mark point) {
        int best = 0;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < aisle.size(); i++) {
            var mark = aisle.get(i);
            double candidate = Math.hypot(mark.centerX()-point.centerX(), mark.centerZ()-point.centerZ());
            if (candidate < distance) {
                distance = candidate;
                best = i;
            }
        }
        return best;
    }

    private void drawPassenger(Matrix4f matrix, VertexConsumer buffer, CrewDraft draft) {
        if (path.isEmpty()) return;
        double walked = (Util.getMillis()-started)*draft.flow().speedTenths()/10000.0;
        double remaining = walked;
        for (int i = 1; i < path.size(); i++) {
            var a = path.get(i-1);
            var b = path.get(i);
            float dx = (float)(b.x-a.x), dz = (float)(b.z-a.z);
            double length = Math.hypot(dx, dz);
            if (remaining >= length && i < path.size()-1) {
                remaining -= length;
                continue;
            }
            arrived = remaining >= length;
            float f = arrived ? 1 : (float)(remaining/length);
            var pose = new Matrix4f(matrix).translate((float)a.x+f*dx, 0, (float)a.z+f*dz)
                    .rotateY((float)Math.atan2(dx,dz));
            CrewPreview.walker(pose, buffer, arrived ? 0 : (float)Math.sin(walked*5),
                    draft.poses().get(Role.PASSENGER.ordinal()).slim());
            return;
        }
    }

    void render(RenderLevelStageEvent event, CrewDraft draft, Tool tool, double mx, double my) {
        var mc = Minecraft.getInstance();
        var transform = relativePose(event, anchor, 1.018+draft.floorOffset()/16d);
        inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(transform).invert();
        draw(event, draft, tool, mx, my, transform, mc);
    }

    static Matrix4f relativePose(RenderLevelStageEvent event, BlockPos anchor, double height) {
        var mc = Minecraft.getInstance();
        var camera = event.getCamera().getPosition();
        var origin = Vec3.atLowerCornerOf(anchor).add(0, height, 0);
        Matrix4f transform = new Matrix4f();
        if (SableCompanion.INSTANCE.getContaining(mc.level, anchor) instanceof ClientSubLevel body) {
            var pose = body.renderPose(event.getPartialTick().getGameTimeDeltaPartialTick(false));
            origin = pose.transformPosition(origin);
            var x = pose.transformNormalInverse(new Vec3(1,0,0));
            var y = pose.transformNormalInverse(new Vec3(0,1,0));
            var z = pose.transformNormalInverse(new Vec3(0,0,1));
            transform.set((float)x.x,(float)y.x,(float)z.x,0, (float)x.y,(float)y.y,(float)z.y,0,
                    (float)x.z,(float)y.z,(float)z.z,0, 0,0,0,1);
        }
        var relative = origin.subtract(camera);
        transform.setTranslation((float)relative.x, (float)relative.y, (float)relative.z);
        return transform;
    }

    private void draw(RenderLevelStageEvent event, CrewDraft draft, Tool tool, double mx, double my,
                      Matrix4f transform, Minecraft mc) {
        var matrix = new Matrix4f(event.getPoseStack().last().pose()).mul(transform);
        var source = mc.renderBuffers().bufferSource();
        var layer = RenderType.debugStructureQuads();
        var buffer = source.getBuffer(layer);
        var previous = new EnumMap<Tool,Mark>(Tool.class);
        for (var mark : draft.marks()) {
            if (mark.tool().area() != tool.area()) continue;
            if (mark.tool().route()) {
                Mark last = previous.put(mark.tool(),mark);
                if (last != null) segment(matrix, buffer, last, mark);
            }
            region(matrix, buffer, mark, false);
        }
        var cursor = selection(pick(mx,my), tool);
        if (mx >= 0 && cursor != null) region(matrix, buffer, cursor, true);
        source.endBatch(layer);
        if (!path.isEmpty()) {
            drawPassenger(matrix, source.getBuffer(RenderType.debugQuads()), draft);
            source.endBatch(RenderType.debugQuads());
        }
    }

    private static void region(Matrix4f m, VertexConsumer out, Mark mark, boolean hover) {
        int color = hover ? 0xfff1fff5 : mark.tool().color;
        float pad = mark.tool().area() ? .01f : .26f;
        float x = mark.x()+pad, z = mark.z()+pad, u = mark.endX()+1-pad, v = mark.endZ()+1-pad;
        if (!mark.tool().area()) {
            x = mark.centerX()-.16f;
            z = mark.centerZ()-.16f;
            u = x+.32f;
            v = z+.32f;
        }
        int fill = mark.tool().color & 0xffffff | (hover ? 0x95000000 : 0x63000000);
        quad(m, out, x,z,u,v, fill);
        quad(m, out, x,z,u,z+.045f, color);
        quad(m, out, x,v-.045f,u,v, color);
        quad(m, out, x,z,x+.045f,v, color);
        quad(m, out, u-.045f,z,u,v, color);
    }

    private static void quad(Matrix4f m, VertexConsumer out, float x, float z, float u, float v, int color) {
        out.addVertex(m,x,0,z).setColor(color);
        out.addVertex(m,x,0,v).setColor(color);
        out.addVertex(m,u,0,v).setColor(color);
        out.addVertex(m,u,0,z).setColor(color);
    }

    private static void segment(Matrix4f m, VertexConsumer out, Mark a, Mark b) {
        float dx = b.centerX()-a.centerX(), dz = b.centerZ()-a.centerZ();
        float length = (float)Math.hypot(dx,dz);
        var line = new Matrix4f(m).translate(a.centerX(),.01f,a.centerZ()).rotateY((float)Math.atan2(dx,dz));
        quad(line, out, -.04f,0,.04f,length,a.tool().color);
    }
}
