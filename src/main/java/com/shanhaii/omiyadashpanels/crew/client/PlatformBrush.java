package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.PlatformPlan;
import com.shanhaii.omiyadashpanels.crew.WalkingSurface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.util.*;

import static com.shanhaii.omiyadashpanels.crew.client.CrewDraft.*;
import static com.shanhaii.omiyadashpanels.crew.PlatformPlan.RADIUS;

/** Rasterize arbitrary outlines into the same inclusive rectangles used by older drafts. */
final class PlatformBrush {
    enum Mode {
        BOX("框选"), PAINT("自由画笔"), ERASE("局部擦除"), FLOOD("探测站台");
        final String name;
        Mode(String name) { this.name=name; }
    }

    private final TreeMap<Integer,BitSet> rows = new TreeMap<>();
    private CrewWorld.Cell last;

    void line(CrewWorld.Cell cell) {
        if (last==null) last=cell;
        int x=last.x(), z=last.z();
        int dx=Math.abs(cell.x()-x), dz=Math.abs(cell.z()-z);
        int error=dx-dz;
        add(x,z,x);
        // Include the crossed side cell so thin diagonal strokes stay walkable.
        while (x!=cell.x() || z!=cell.z()) {
            int twice=2*error;
            if (twice > -dz) {
                error-=dz;
                x+=Integer.signum(cell.x()-x);
                add(x,z,x);
            }
            if (twice < dx) {
                error+=dx;
                z+=Integer.signum(cell.z()-z);
                add(x,z,x);
            }
        }
        last=cell;
    }

    private void add(int x,int z,int end) {
        if (x < -RADIUS || end > RADIUS || Math.abs(z)>RADIUS)
            throw new IllegalArgumentException("请在原点 256 格内绘制");
        rows.computeIfAbsent(z,k->new BitSet()).set(x+RADIUS,end+RADIUS+1);
    }

    int flood(Level level, BlockPos anchor, double plane, CrewWorld.Cell seed, Mark bounds, List<Mark> marks) {
        boolean bounded=bounds.x()!=bounds.endX() || bounds.z()!=bounds.endZ();
        var pending=new ArrayDeque<BlockPos>();
        var seen=new HashSet<BlockPos>();
        for (var m : marks) {
            if (m.tool()!=Tool.BLOCK) continue;
            for (int z=m.z();z<=m.endZ();z++) for (int x=m.x();x<=m.endX();x++)
                seen.add(anchor.offset(x,0,z));
        }
        pending.add(anchor.offset(seed.x(),0,seed.z()));
        int count=0;
        while (!pending.isEmpty()) {
            var pos=pending.removeFirst();
            int x=pos.getX()-anchor.getX(), z=pos.getZ()-anchor.getZ();
            if ((bounded && !bounds.contains(x,z)) || !seen.add(pos)) continue;
            if (!level.hasChunkAt(pos)) throw new IllegalArgumentException("探测到未加载区块，请分段拖框探测");
            double height=WalkingSurface.height(level,pos,plane);
            if (!Double.isFinite(height)) continue;
            if (++count>PlatformPlan.MAX_CELLS || Math.abs(x)>RADIUS || Math.abs(z)>RADIUS)
                throw new IllegalArgumentException("地面范围过大，请拖框限定站台");
            add(x,z,x);
            for (var dir: Direction.Plane.HORIZONTAL) pending.add(pos.relative(dir));
        }
        if (count==0) throw new IllegalArgumentException("起点没有可走地面，请检查高度或禁行区");
        return count;
    }

    private record Span(int x, int end) {}

    List<Mark> rectangles(Tool tool) {
        var result=new ArrayList<Mark>();
        var latest=new HashMap<Span,Integer>();
        rows.forEach((z,bits)->{
            for (int x=bits.nextSetBit(0); x>=0; x=bits.nextSetBit(bits.nextClearBit(x))) {
                var span=new Span(x-RADIUS,bits.nextClearBit(x)-1-RADIUS);
                Integer index=latest.get(span);
                if (index!=null && result.get(index).endZ()==z-1) {
                    result.set(index,new Mark(tool,span.x,result.get(index).z(),span.end,z));
                } else {
                    latest.put(span,result.size());
                    result.add(new Mark(tool,span.x,z,span.end,z));
                }
            }
        });
        return result;
    }

    CrewDraft edit(CrewDraft draft, Tool tool, boolean erase) {
        var merged=new PlatformBrush();
        var marks=new ArrayList<Mark>();
        for (var m:draft.marks()) {
            if (m.tool()!=tool) marks.add(m);
            else for (int z=m.z();z<=m.endZ();z++) merged.add(m.x(),z,m.endX());
        }
        rows.forEach((z,bits)->{
            var target=merged.rows.computeIfAbsent(z,k->new BitSet());
            if (erase) target.andNot(bits);
            else target.or(bits);
        });
        marks.addAll(merged.rectangles(tool));
        if (marks.size()>MAX_MARKS) throw new IllegalArgumentException("区域过于复杂，请简化边缘");
        int total=0;
        for (var m:marks) if (m.tool().area()) total+=(m.endX()-m.x()+1)*(m.endZ()-m.z()+1);
        if (total>PlatformPlan.MAX_CELLS) throw new IllegalArgumentException("区域合计最多 32768 格");
        return draft.markers(marks);
    }
}
