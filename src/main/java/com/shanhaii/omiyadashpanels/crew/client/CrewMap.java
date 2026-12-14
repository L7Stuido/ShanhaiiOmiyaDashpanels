package com.shanhaii.omiyadashpanels.crew.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import static com.shanhaii.omiyadashpanels.crew.client.CrewDraft.*;

/** Top-down editor at the anchor's Y level. A left drag draws, a middle drag pans. */
final class CrewMap {
    private final BlockPos anchor;
    private final Map<Long, Integer> floor = new HashMap<>();
    private int left, top, right, bottom, panX, panZ, floorLevel;
    private int grid = 14;
    private int startX, startZ;
    private boolean drawing;

    CrewMap(BlockPos anchor) { this.anchor = anchor; }

    void home() {
        panX = panZ = 0;
        grid = 14;
        floor.clear();
    }

    void pan(int dx, int dz) {
        panX = Math.clamp(panX + dx, -512*grid, 512*grid);
        panZ = Math.clamp(panZ + dz, -512*grid, 512*grid);
    }

    void zoom(int delta) {
        int next = Math.clamp(grid+delta*2, 2, 40);
        panX = Math.round((float)panX*next/grid);
        panZ = Math.round((float)panZ*next/grid);
        grid = next;
    }

    private int originX() { return (left+right)/2 + panX - grid/2; }
    private int originZ() { return (top+bottom)/2 + panZ - grid/2; }
    int x(int mx) { return Math.floorDiv(mx-originX(), grid); }
    int z(int my) { return Math.floorDiv(my-originZ(), grid); }
    boolean inside(int mx, int my) {
        return mx >= left && mx < right && my >= top && my < bottom
                && Math.abs(x(mx)) <= 512 && Math.abs(z(my)) <= 512;
    }

    void begin(int mx, int my) {
        startX = x(mx);
        startZ = z(my);
        drawing = true;
    }
    void cancel() { drawing = false; }
    Mark finish(Tool tool, int mx, int my) {
        if (!drawing) return null;
        cancel();
        return inside(mx, my) ? selection(tool, mx, my) : null;
    }
    private Mark selection(Tool tool, int mx, int my) {
        int x = x(mx), z = z(my);
        if (!tool.area()) return new Mark(tool, x, z, x, z);
        return new Mark(tool, Math.min(startX,x), Math.min(startZ,z), Math.max(startX,x), Math.max(startZ,z));
    }

    private int floorColor(int dx, int dz) {
        long key = BlockPos.asLong(dx, 0, dz);
        Integer cached = floor.get(key);
        if (cached != null) return cached;
        var level = Minecraft.getInstance().level;
        var pos = anchor.offset(dx, floorLevel, dz);
        if (level == null || !level.hasChunkAt(pos)) return 0xff101716;
        var block = level.getBlockState(pos);
        int color = block.isAir() ? 0xff101716 :
                0xff14201f + ((block.getMapColor(level, pos).col & 0x00fcfcfc) >>> 2);
        if (floor.size() > 65536) floor.clear();
        floor.put(key, color);
        return color;
    }

    void render(GuiGraphics g, int left, int top, int right, int bottom, CrewDraft draft,
                Tool tool, int mouseX, int mouseY) {
        this.left = left;
        this.right = right;
        this.top = top;
        this.bottom = bottom;
        if (draft.layer() != floorLevel) {
            floorLevel = draft.layer();
            floor.clear();
        }
        int ox = originX(), oz = originZ();
        g.enableScissor(left, top, right, bottom);
        // Batch the entire block grid instead of submitting a draw call for every cell.
        g.drawManaged(() -> drawLayer(g, draft, tool, mouseX, mouseY, ox, oz));
        g.disableScissor();
    }

    private void drawLayer(GuiGraphics g, CrewDraft draft, Tool tool, int mouseX, int mouseY, int ox, int oz) {
        g.fill(left, top, right, bottom, 0xff18231f);
        for (int dx = x(left); dx <= x(right); dx++) {
            for (int dz = z(top); dz <= z(bottom); dz++) {
                int xx = ox+dx*grid, yy = oz+dz*grid;
                g.fill(xx+1, yy+1, xx+grid, yy+grid, floorColor(dx, dz));
            }
        }
        g.fill(ox, top, ox+1, bottom, 0xff66867e);
        g.fill(left, oz, right, oz+1, 0xff66867e);
        g.renderOutline(ox, oz, grid, grid, 0xfff2fff9);
        var previous = new EnumMap<Tool, Mark>(Tool.class);
        for (var mark : draft.marks()) {
            if (mark.tool().area() != tool.area()) continue;
            if (mark.tool().route()) {
                var last = previous.put(mark.tool(), mark);
                if (last != null) connect(g, last, mark);
            }
            draw(g, mark, false);
        }
        if (inside(mouseX, mouseY)) {
            if (drawing) draw(g, selection(tool, mouseX, mouseY), true);
            else g.renderOutline(ox+x(mouseX)*grid, oz+z(mouseY)*grid, grid, grid, tool.color);
        }
    }

    private void draw(GuiGraphics g, Mark mark, boolean preview) {
        int x = originX()+mark.x()*grid, y = originZ()+mark.z()*grid;
        int w = (mark.endX()-mark.x()+1)*grid, h = (mark.endZ()-mark.z()+1)*grid;
        if (x+w <= left || x >= right || y+h <= top || y >= bottom) return;
        int color = mark.tool().color;
        if (mark.tool().area()) {
            g.fill(x, y, x+w, y+h, color & 0xffffff | (preview ? 0x90000000 : 0x60000000));
            g.renderOutline(x, y, w, h, color);
            var font = Minecraft.getInstance().font;
            int labelWidth = font.width(mark.tool().label);
            int tx = Math.max(x, left), ty = Math.max(y, top);
            if (Math.min(x+w,right)-tx >= labelWidth+8 && Math.min(y+h,bottom)-ty >= 15) {
                g.fill(tx+1, ty+1, tx+labelWidth+7, ty+13, 0xe514211d);
                g.drawString(font, mark.tool().label, tx+4, ty+3, color, false);
            }
        } else {
            int cx = originX()+Math.round(mark.centerX()*grid), cy = originZ()+Math.round(mark.centerZ()*grid);
            g.fill(cx-4, cy-4, cx+4, cy+4, 0xff101716);
            g.fill(cx-3, cy-3, cx+3, cy+3, color);
            if (mark.tool().route()) g.fill(cx-1, cy-1, cx+1, cy+1, 0xff101716);
        }
    }

    private void connect(GuiGraphics g, Mark a, Mark b) {
        int dx = Math.round((b.centerX()-a.centerX())*grid), dz = Math.round((b.centerZ()-a.centerZ())*grid);
        int x = originX()+Math.round(a.centerX()*grid), z = originZ()+Math.round(a.centerZ()*grid);
        int length = Math.max(Math.abs(dx), Math.abs(dz));
        if (length == 0) return;
        // Visit only the visible portion of the dominant axis, even on long platforms.
        boolean horizontal = Math.abs(dx) >= Math.abs(dz);
        int start = horizontal ? x : z;
        int step = Integer.signum(horizontal ? dx : dz);
        int lo = ((horizontal ? left : top)-start)*step;
        int hi = ((horizontal ? right : bottom)-start)*step;
        for (int i = Math.max(0, Math.min(lo,hi)); i <= Math.min(length, Math.max(lo,hi)); i++) {
            if (i % 7 >= 5) continue;
            int px = x+Math.round(i*(float)dx/length);
            int pz = z+Math.round(i*(float)dz/length);
            g.fill(px-1, pz-1, px+1, pz+1, b.tool().color);
        }
    }
}
