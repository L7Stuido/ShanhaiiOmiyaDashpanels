package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CabinPlan.Pose;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import moth.boxxed.panels.index.PanelTags;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import com.shanhaii.omiyadashpanels.crew.CabinAnchor;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.IntConsumer;

import com.shanhaii.omiyadashpanels.crew.PlatformEditor;
import com.shanhaii.omiyadashpanels.crew.PlatformEditor.Action;
import net.neoforged.neoforge.network.PacketDistributor;
import com.shanhaii.omiyadashpanels.crew.CabinPlan;
import com.shanhaii.omiyadashpanels.crew.Uniforms;
import static com.shanhaii.omiyadashpanels.crew.client.CrewDraft.*;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class CrewScreen extends Screen {
    private static final int INK = 0xffe7f4ee, SECONDARY = 0xffa5bab3, GREEN = 0xff64e6a3, DARK = 0xff07291c;
    private static final int BG = 0xff101816, PANEL = 0xff182420, BAR = 0xff1d2d27, RULE = 0xff31473e;
    private static final int HOVER = 0xff30483e, SELECTED = 0xff204e39, ALERT = 0xffffad86;
    private static final String[] TABS = {"乘务校准", "车厢路线", "站台客流"};
    private static final String[][] ACTIONS = {{"就坐", "指差", "推柄"}, {"就坐", "按门钮", "探窗"}, {"就坐", "转头", "起身"}};
    private static final int HEADER = 27, FOOTER = 19;
    private final BlockPos platformHit;
    private final String dimension;
    private List<Long> activePlatforms=List.of();
    private String revision="";
    private boolean queriedPlatform;
    private CrewDraft pendingDraft;
    private Action pending;
    private long platformRequest, deadline;
    private Path file;
    private BlockPos anchor;
    private CrewMap map;
    private CrewWorld world;
    private boolean inWorld;
    private final List<Hit> hits = new ArrayList<>();
    private final Deque<CrewDraft> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private CrewDraft draft, saved;
    private Role role = Role.DRIVER;
    private Tool tool = Tool.AISLE;
    private int tab, action, left, right, end, mouseX, mouseY, step, row;
    private float yaw = 34, pitch = 15, zoom = 1;
    private long actionStart;
    private boolean dragging;
    private PlatformBrush.Mode mode=PlatformBrush.Mode.BOX;
    private PlatformBrush brush;
    private CrewWorld.Cell seed;
    private CrewDraft preview;
    private boolean detecting;

    private CrewDraft displayDraft() { return preview==null ? draft : preview; }
    private static long nextRequest;
    private long cabinRequest;
    private boolean askedCabin;
    private boolean manualRead;
    private String status = "";
    private boolean error;

    private record Hit(int x, int y, int width, int height, Runnable action) {
        boolean contains(int mx, int my) {
            return mx >= x && mx < x+width && my >= y && my < y+height;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void wrench(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND || mc.screen != null
                || mc.player == null || mc.player.isSpectator() || !hasAltDown() || hasControlDown() || hasShiftDown()
                || !mc.player.getMainHandItem().is(PanelTags.Items.WRENCH)
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        try {
            mc.setScreen(new CrewScreen(hit.getBlockPos()));
        } catch (IOException ex) {
            mc.player.displayClientMessage(Component.literal("乘务草稿读取失败 · " + ex.getMessage()), true);
        }
    }

    public CrewScreen(BlockPos pos) throws IOException {
        super(Component.literal("乘务与客流"));
        platformHit=pos.immutable();
        dimension=Minecraft.getInstance().level.dimension().location().toString();
        selectOrigin(CabinAnchor.resolve(Minecraft.getInstance().level,pos));
    }

    private void selectOrigin(BlockPos pos) throws IOException {
        var path = CrewDraft.location(Minecraft.getInstance(),pos);
        var local = CrewDraft.load(path);
        resetOrigin(pos,path,local);
    }

    private void resetOrigin(BlockPos pos,Path path,CrewDraft local) {
        if (world != null) {
            stopDrag();
            world.stop();
            undo.clear();
            redo.clear();
        }
        anchor = pos.immutable();
        file = path;
        map = new CrewMap(anchor);
        world = new CrewWorld(anchor);
        saved = draft = local;
    }

    @Override protected void init() {
        left = Math.clamp(width/5, 70, 145);
        right = width-Math.clamp(width/4, 96, 174);
        end = height-FOOTER;
        stopDrag();
        if (!askedCabin && minecraft.player.hasPermissions(2) &&
                (CabinPlan.isWorkshop(minecraft.level.getBlockEntity(anchor))
                        || SableCompanion.INSTANCE.getContaining(minecraft.level,anchor)!=null)) {
            askedCabin = true;
            if (java.nio.file.Files.notExists(file)) requestCabin(false);
        }
    }

    private void detectCabin() {
        var connection=minecraft.getConnection();
        if (connection==null || !connection.hasChannel(CabinPlan.Scan.TYPE)) {
            message("服务器未启用车厢探测",true);
            return;
        }
        detecting=true;
        cabinRequest=++nextRequest;
        message("正在探测车厢",false);
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new CabinPlan.Scan(anchor,cabinRequest));
    }

    private void requestCabin(boolean manual) {
        detecting=false;
        var connection = minecraft.getConnection();
        if (connection==null || !connection.hasChannel(CabinPlan.Query.TYPE)) {
            if (manual) message("服务器未启用车厢读取",true);
            return;
        }
        manualRead = manual;
        cabinRequest = ++nextRequest;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new CabinPlan.Query(anchor,cabinRequest));
    }

    void receiveCabin(CabinPlan.Snapshot packet) {
        if (cabinRequest == 0 || packet.request()!=cabinRequest) return;
        cabinRequest = 0;
        if (!packet.anchor().equals(anchor)) {
            if (!CabinAnchor.sameBody(minecraft.level,anchor,packet.anchor())) return;
            try {
                selectOrigin(packet.anchor());
                if (!detecting && !manualRead && java.nio.file.Files.exists(file)) return;
            } catch (IOException ex) {
                message("乘务草稿读取失败 · " + ex.getMessage(),true);
                return;
            }
        }
        if (detecting) {
            detecting=false;
            if (!packet.json().startsWith("{")) {
                message(packet.json(),true);
                return;
            }
            try {
                var result=packet.detection();
                change(draft.detected(result));
                message("探测 "+result.seats().size()+" 座 · 客门 "+result.doors().size()+"/"+result.totalDoors(),false);
            } catch (RuntimeException bad) {
                message("探测结果超出标记范围",true);
            }
            return;
        }
        if (packet.json().isEmpty()) {
            if (manualRead) message("本车尚未应用自定义路线",true);
            return;
        }
        try {
            var plan = packet.plan();
            var restored = plan.defaultRoute() ? draft.fittings(plan) : CrewDraft.fromCabin(plan);
            if (manualRead) change(restored);
            else saved = draft = restored;
            message(plan.defaultRoute() ? "已读取乘务配置 · 本车使用默认路线" : "已读取本车路线",false);
        } catch (RuntimeException invalid) {
            message("车厢配置无效",true);
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    private boolean worldView() { return inWorld && tab != 0; }

    public boolean overWorld(double x, double y) { return worldView() && viewHit(x,y); }

    @SubscribeEvent public static void renderWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof CrewScreen screen) || !screen.worldView()) return;
        double x = mc.mouseHandler.xpos() * screen.width / mc.getWindow().getScreenWidth();
        double y = mc.mouseHandler.ypos() * screen.height / mc.getWindow().getScreenHeight();
        screen.world.render(event, screen.displayDraft(), screen.tool, screen.overWorld(x,y) ? x : -1, y);
    }

    @SubscribeEvent public static void hand(RenderHandEvent event) {
        if (Minecraft.getInstance().screen instanceof CrewScreen screen && screen.worldView()) event.setCanceled(true);
    }

    private void toggleView() {
        stopDrag();
        world.stop();
        inWorld = !inWorld;
    }

    private void change(CrewDraft next) {
        cabinRequest = 0;
        if (draft.equals(next)) return;
        world.stop();
        undo.push(draft);
        if (undo.size() > 60) undo.removeLast();
        redo.clear();
        draft = next;
        message("", false);
    }

    private void history(Deque<CrewDraft> from, Deque<CrewDraft> to) {
        if (from.isEmpty()) return;
        cabinRequest = 0;
        stopDrag();
        world.stop();
        to.push(draft);
        draft = from.pop();
        message("", false);
    }

    private void message(String text, boolean failure) {
        status = text;
        error = failure;
    }

    private void save() {
        try {
            if (java.nio.file.Files.exists(file)) {
                var previous=CrewDraft.load(file);
                if (!previous.equals(draft)) PlatformHistory.archive(file,previous,"保存前");
            }
            draft.save(file);
            saved = draft;
            message("已保存到本地", false);
        } catch (IOException e) {
            message("保存失败 · 请检查目录权限", true);
        }
    }

    @Override public void onFilesDrop(List<Path> files) {
        if (files.size() != 1 || !java.nio.file.Files.isRegularFile(files.getFirst())) {
            message("请拖入一份乘务草稿", true);
            return;
        }
        try {
            CrewDraft imported = CrewDraft.load(files.getFirst());
            stopDrag();
            change(imported);
            map.home();
            if (tab == 0 && !draft.marks().isEmpty()) {
                tool = draft.marks().getFirst().tool();
                tab = tool.area() ? 2 : 1;
            }
            message("草稿已导入 · Ctrl + S 保存", false);
        } catch (IOException e) {
            message("无法导入乘务草稿", true);
        }
    }

    @Override public void onClose() {
        if (draft.equals(saved)) super.onClose();
        else minecraft.setScreen(new ConfirmScreen(discard -> minecraft.setScreen(discard ? null : this),
                Component.literal("放弃未保存的修改？"), Component.literal("返回后可按 Ctrl + S 保存本地草稿"),
                Component.literal("放弃修改"), Component.literal("返回编辑")));
    }

    private void text(GuiGraphics g, String value, int x, int y, int color) {
        g.drawString(font, value, x, y, color, false);
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String title, boolean selected, Runnable click) {
        Hit hit = new Hit(x, y, w, h, click);
        int fill = selected ? SELECTED : hit.contains(mouseX, mouseY) ? HOVER : BAR;
        if (click == null) fill = PANEL;
        g.fill(x, y, x+w, y+h, fill);
        if (selected) g.fill(x, y, x+2, y+h, GREEN);
        text(g, title, x+(w-font.width(title))/2, y+(h-8)/2,
                click == null ? 0xff71867e : selected ? GREEN : INK);
        if (click != null) hits.add(hit);
    }

    private void header(GuiGraphics g) {
        g.fill(0, 0, width, HEADER, BAR);
        g.fill(0, HEADER-1, width, HEADER, RULE);
        int start = width >= 475 ? 102 : 4;
        if (start > 4) {
            g.fill(10, 7, 23, 19, GREEN);
            g.fill(12, 9, 21, 14, DARK);
            g.fill(16, 9, 17, 14, GREEN);
            g.fill(12, 16, 14, 18, DARK);
            g.fill(19, 16, 21, 18, DARK);
            g.fill(11, 20, 22, 21, GREEN);
            text(g, "乘务与客流", 31, 10, INK);
        }
        int w = Math.min(73, (width-start-140)/3);
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            int x = start+i*w;
            button(g, x, 0, w, HEADER-1, TABS[i], i == tab, () -> {
                if (index == tab) return;
                stopDrag();
                world.stop();
                tab = index;
                mode=PlatformBrush.Mode.BOX;
                tool = tab == 2 ? Tool.SPAWN : Tool.AISLE;
                map.home();
                if (tab==2 && !queriedPlatform) {
                    queriedPlatform=true;
                    cabinRequest=0;
                    requestPlatform(Action.READ,platformHit);
                }
            });
            if (tab == i) g.fill(x, HEADER-2, x+w, HEADER, GREEN);
        }
        button(g, width-134, 4, 27, 19, "撤销", false, undo.isEmpty() ? null : () -> history(undo,redo));
        button(g, width-105, 4, 27, 19, "重做", false, redo.isEmpty() ? null : () -> history(redo,undo));
        var hit = new Hit(width-75, 4, 49, 19, this::save);
        hits.add(hit);
        g.fill(width-75, 4, width-26, 23, hit.contains(mouseX,mouseY) ? 0xff9cf9c3 : GREEN);
        text(g, "保存草稿", width-50-font.width("保存草稿")/2, 10, DARK);
        button(g, width-23, 4, 19, 19, "×", false, this::onClose);
    }

    private void title(GuiGraphics g, String name, int x, int y, int w) {
        text(g, name, x+8, y+5, SECONDARY);
        g.fill(x+8, y+17, x+w-8, y+18, RULE);
    }

    private void tools(GuiGraphics g) {
        title(g, tab == 0 ? "人物" : tab == 1 ? "路线标记" : "区域画笔", 0, HEADER+4, left);
        int y = HEADER+28;
        int h = Math.clamp((end-y-30)/6, tab==1 ? 12 : 17, 29);
        if (tab==1) h = Math.clamp((end-y-50)/6,11,29);
        if (tab==2) h = Math.clamp((end-y-50)/5,11,29);
        if (tab == 0) {
            for (Role current : Role.values()) {
                button(g, 6, y, left-12, h-1, current.label, role == current, () -> {
                    role = current;
                    play(0);
                });
                y += h;
            }
            title(g, "动作预览", 0, y+3, left);
            y += 25;
            for (int i = 0; i < 3; i++) {
                int index = i;
                button(g, 6, y, left-12, h-1, ACTIONS[role.ordinal()][i], action == i, () -> play(index));
                y += h;
            }
        } else {
            for (Tool type : Tool.values()) {
                if (type==Tool.QUEUE || type.area() != (tab == 2)) continue;
                button(g, 6, y, left-12, h-1, type.label, tool == type, () -> {
                    stopDrag();
                    tool = type;
                    if (mode==PlatformBrush.Mode.FLOOD) mode=PlatformBrush.Mode.BOX;
                });
                g.fill(11, y+h/2-3, 16, y+h/2+2, type.color);
                y += h;
            }
            int size = (int) draft.marks().stream().filter(m -> m.tool() == tool).count();
            if (end-y>=66) text(g, "已绘制  " + size, 9, y+9, SECONDARY);
            if (tab==2) {
                for (var item : PlatformBrush.Mode.values()) {
                    int col=item.ordinal()%2, line=item.ordinal()/2;
                    int half=(left-12)/2;
                    String label=half<44 ? switch (item) {
                        case BOX -> "框选";
                        case ERASE -> "擦除";
                        case PAINT -> "画笔";
                        case FLOOD -> "探测";
                    } : item.name;
                    button(g,6+col*half,end-47+line*22,half-1,20,label,mode==item,()->{
                        stopDrag();
                        mode=item;
                        if (item==PlatformBrush.Mode.FLOOD) tool=Tool.WALK;
                    });
                }
            }
            if (tab==1) button(g,6,end-47,left-12,20,"探测座位和门",false,this::detectCabin);
            if (tab==1) button(g,6,end-25,left-12,20,left<80 ? "读取路线" : "读取本车路线",true,() -> requestCabin(true));
        }
    }

    private void play(int index) {
        action = index;
        actionStart = Util.getMillis();
    }

    private void number(GuiGraphics g, String label, String display, int value, int min, int max, IntConsumer update) {
        int x = right+6, w = width-right-12;
        int y = row;
        text(g, label, x+1, y+(step-8)/2, INK);
        int center = width-36;
        text(g, display, center-font.width(display)/2, y+(step-8)/2, GREEN);
        button(g, width-66, y+1, 14, step-2, "−", false,
                value == min ? null : () -> update.accept(Math.max(min, value-(hasShiftDown()?5:1))));
        button(g, width-20, y+1, 14, step-2, "+", false,
                value == max ? null : () -> update.accept(Math.min(max, value+(hasShiftDown()?5:1))));
        if (w > 122) {
            g.fill(x, y+step-3, x+w-65, y+step-2, RULE);
            g.fill(x, y+step-3, x+(w-65)*(value-min)/(max-min), y+step-2, GREEN);
            hits.add(new Hit(x, y+step-7, w-65, 7, () -> {
                float fraction = (mouseX-x)/(float)(w-66);
                update.accept(min+Math.round(fraction*(max-min)));
            }));
        }
        row += step;
    }

    private void editPose(Pose next) { change(draft.pose(role, next)); }

    private void posture(GuiGraphics g) {
        var p = draft.poses().get(role.ordinal());
        int x = p.lateral(), y = p.height(), z = p.forward(), turn = p.yaw(), lean = p.lean(), legs = p.legs();
        boolean slim = p.slim();
        if (role!=Role.PASSENGER) {
            step = Math.clamp((end-row-2)/11,12,26);
            title(g, role.label+"制服", right, HEADER+4, width-right);
            var outfit = draft.outfit();
            boolean driver = role==Role.DRIVER;
            int w = (width-right-12)/3;
            for (var style : Uniforms.Style.values()) {
                button(g,right+6+style.ordinal()*w,row,w-1,step-1,style.label,
                        style==(driver ? outfit.driver() : outfit.conductor()), () ->
                        change(draft.dressed(driver ? new Uniforms(style,outfit.conductor())
                                : new Uniforms(outfit.driver(),style))));
            }
            row += step;
            button(g,right+6,row,width-right-12,step-1,"应用两套制服",true,this::publishUniforms);
            row += step;
            text(g,"坐姿 · 1/16 格",right+8,row+(step-8)/2,SECONDARY);
            row += step;
        } else {
            step = Math.clamp((end-row-2)/8,14,30);
            title(g,"坐姿 · 1/16 格",right,HEADER+4,width-right);
        }
        number(g, "左右", ""+x, x, -32, 32, v -> editPose(new Pose(v,y,z,turn,lean,legs,slim)));
        number(g, "高度", ""+y, y, -32, 32, v -> editPose(new Pose(x,v,z,turn,lean,legs,slim)));
        number(g, "前后", ""+z, z, -32, 32, v -> editPose(new Pose(x,y,v,turn,lean,legs,slim)));
        number(g, "朝向", turn+"°", turn, -180, 180, v -> editPose(new Pose(x,y,z,v,lean,legs,slim)));
        number(g, "前倾", lean+"°", lean, -20, 40, v -> editPose(new Pose(x,y,z,turn,v,legs,slim)));
        number(g, "抬腿", legs+"°", legs, 30, 100, v -> editPose(new Pose(x,y,z,turn,lean,v,slim)));
        int half = (width-right-14)/2;
        button(g, right+6, row+1, half, step-2, "宽臂", !slim, () -> editPose(new Pose(x,y,z,turn,lean,legs,false)));
        button(g, right+8+half, row+1, half, step-2, "细臂", slim, () -> editPose(new Pose(x,y,z,turn,lean,legs,true)));
        button(g, right+6, row+step+1, width-right-12, step-2, "重置坐姿", false, () -> editPose(initial(role)));
    }

    private void publishUniforms() {
        var connection = minecraft.getConnection();
        if (connection==null || !connection.hasChannel(CabinPlan.Outfit.TYPE)) {
            message("服务器未启用乘务制服",true);
            return;
        }
        cabinRequest = 0;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new CabinPlan.Outfit(anchor,draft.outfit()));
        message("已提交两套制服，请查看服务器消息",false);
    }

    private void publishCabin(boolean enabled) {
        cabinRequest = 0;
        var connection = Minecraft.getInstance().getConnection();
        if (connection==null || !connection.hasChannel(CabinPlan.Apply.TYPE)) {
            message("服务器未启用车厢路线",true);
            return;
        }
        try {
            var plan = enabled ? draft.cabin() : null;
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(CabinPlan.Apply.of(anchor,plan));
            message("已提交，请查看服务器消息",false);
        } catch (IllegalArgumentException invalid) {
            message(invalid.getMessage(),true);
        }
    }

    private void publish(boolean enabled) {
        if (revision.isEmpty() && (!enabled || !activePlatforms.isEmpty())) {
            message("请在生效与历史中选择站台",true);
            return;
        }
        requestPlatform(enabled ? Action.APPLY : Action.REMOVE,anchor);
    }

    PlatformEditor.Request hours(long id,String json) {
        return new PlatformEditor.Request(id,dimension,platformHit,anchor,Action.HOURS,revision,null,json);
    }

    private void requestPlatform(Action action,BlockPos target) {
        if (platformRequest!=0) return;
        var connection=minecraft.getConnection();
        if (connection==null || !connection.hasChannel(PlatformEditor.Request.TYPE)) {
            message("站台回读与应用需要服务器更新 DP .13",true);
            return;
        }
        try {
            var plan=action==Action.APPLY ? draft.platform() : null;
            if (plan!=null) PlatformHistory.archive(file,draft,"提交稿");
            var request=new PlatformEditor.Request(++nextRequest,dimension,platformHit,target,action,revision,plan,"");
            platformRequest=request.id();
            pending=action;
            pendingDraft=draft;
            deadline=Util.getMillis()+10000;
            PacketDistributor.sendToServer(request);
            message(action==Action.READ ? "正在读取生效站台" : "正在提交站台",false);
        } catch (IOException failure) {
            message("无法备份提交稿，请检查本地目录权限",true);
        } catch (IllegalArgumentException invalid) {
            message(invalid.getMessage(),true);
        }
    }

    @Override public void tick() {
        if (platformRequest!=0 && Util.getMillis()>deadline) {
            platformRequest=0;
            message("站台请求超时，草稿保留，请重读",true);
        }
    }

    void receivePlatform(PlatformEditor.Reply reply) {
        if (platformRequest==0 || reply.id()!=platformRequest) return;
        platformRequest=0;
        if (!dimension.equals(minecraft.level.dimension().location().toString())) return;
        var result=reply.result();
        if (!result.error().isEmpty()) {
            message(result.error()+" · 草稿保留",true);
            return;
        }
        if (pending!=Action.READ) {
            revision=result.revision();
            var active=new ArrayList<>(activePlatforms);
            active.remove(anchor.asLong());
            if (result.plan()!=null) active.addFirst(anchor.asLong());
            activePlatforms=List.copyOf(active);
            if (pending==Action.APPLY) saved=pendingDraft;
            message(result.message()+(draft.equals(saved) ? "" : " · 当前修改保留"),false);
            return;
        }
        activePlatforms=result.matches();
        if (tab!=2 || draft!=pendingDraft || !draft.equals(saved) || dragging || brush!=null) {
            message("保留当前编辑 · 保存后可重读",false);
            return;
        }
        if (result.plan()==null) {
            revision="";
            if (!activePlatforms.isEmpty()) {
                message("多个生效站台，请在生效与历史中选择",true);
                openHistory();
            } else {
                message("此格无生效站台 · 可查生效与历史",false);
            }
            return;
        }
        var pos=BlockPos.of(result.origin());
        var path=CrewDraft.location(minecraft,pos);
        try {
            var local=CrewDraft.load(path);
            resetOrigin(pos,path,local.withPlatform(result.plan()));
            revision=result.revision();
            centerPlatform();
            message("服务器生效 · "+result.plan().areas().size()+" 条区域",false);
        } catch (IOException | IllegalArgumentException broken) {
            resetOrigin(pos,path,CrewDraft.empty().withPlatform(result.plan()));
            revision=result.revision();
            centerPlatform();
            message("已读取生效站台 · 本地草稿异常",true);
        }
    }

    private void centerPlatform() {
        map.home();
        map.pan((anchor.getX()-platformHit.getX())*14,(anchor.getZ()-platformHit.getZ())*14);
    }

    private void openHistory() {
        if (platformRequest!=0) return;
        try {
            var entries=PlatformHistory.find(file.getParent(),platformHit,anchor);
            minecraft.setScreen(new PlatformHistoryScreen(this,activePlatforms,entries));
        } catch (IOException ex) {
            message("无法读取站台历史目录",true);
        }
    }

    void readPlatform(BlockPos pos) {
        if (minecraft.screen!=this) minecraft.setScreen(this);
        if (!draft.equals(saved)) {
            message("当前有修改，请先保存草稿或撤销",true);
            return;
        }
        requestPlatform(Action.READ,pos);
    }

    void restore(PlatformHistory.Entry entry) {
        minecraft.setScreen(this);
        if (!draft.equals(saved)) {
            message("当前有修改，请先保存草稿或撤销",true);
            return;
        }
        if (revision.isEmpty() && !activePlatforms.isEmpty()) {
            message("请先选择要编辑的生效站台",true);
            return;
        }
        try {
            var restored=PlatformHistory.restore(entry,anchor,draft);
            restored.platform();
            change(restored);
            centerPlatform();
            message("已恢复历史 · 核对后应用",false);
        } catch (IllegalArgumentException outside) {
            message("超出绘制范围，请从历史原点打开",true);
        }
    }

    private void mapProperties(GuiGraphics g) {
        int w = width-right;
        if (tab == 2) {
            title(g, "客流参数", right, HEADER+4, w);
            Flow f = draft.flow();
            int rate = f.perMinute(), max = f.capacity(), share = f.alighting(), speed = f.speedTenths();
            int morning = f.morning()==null ? rate : f.morning();
            int evening = f.evening()==null ? rate : f.evening();
            step = Math.clamp((end-row-3)/12,11,28);
            number(g, "人/分", ""+rate, rate, 0, 120, v -> change(draft.traffic(new Flow(v,max,share,speed,f.morning(),f.evening(),f.photographers()))));
            number(g, "上限", ""+max, max, 1, 500, v -> change(draft.traffic(new Flow(rate,v,share,speed,f.morning(),f.evening(),f.photographers()))));
            number(g, "下车", share+"%", share, 0, 100, v -> change(draft.traffic(new Flow(rate,max,v,speed,f.morning(),f.evening(),f.photographers()))));
            number(g, "步速", ""+(speed/10.0), speed, 5, 30, v -> change(draft.traffic(new Flow(rate,max,share,v,f.morning(),f.evening(),f.photographers()))));
            number(g,"7–9时",""+morning,morning,0,120,v -> change(draft.traffic(new Flow(rate,max,share,speed,v,f.evening(),f.photographers()))));
            number(g,"17–19时",""+evening,evening,0,120,v -> change(draft.traffic(new Flow(rate,max,share,speed,f.morning(),v,f.photographers()))));
            number(g,"摄影",f.photographers()+"%",f.photographers(),0,100,
                    v -> change(draft.traffic(new Flow(rate,max,share,speed,f.morning(),f.evening(),v))));
            number(g,"高度",""+draft.floorOffset(),draft.floorOffset(),-128,128,v -> change(draft.floor(v)));
            button(g,right+6,row+1,w-12,step-2,"应用到站台",true,() -> publish(true));
            button(g,right+6,row+step+1,w-12,step-2,"分时客流",false,
                    ()->{
                        if (platformRequest!=0) return;
                        if (revision.isEmpty()) message("请先读取或应用生效站台",true);
                        else minecraft.setScreen(new TrafficScreen(this,anchor));
                    });
            button(g,right+6,row+2*step+1,w-12,step-2,"生效与历史",false,this::openHistory);
            int half=(w-12)/2;
            button(g,right+6,row+3*step+1,half-1,step-2,"重读",false,()->readPlatform(anchor));
            button(g,right+6+half,row+3*step+1,half,step-2,"停用",false,()->publish(false));
            return;
        }
        button(g,right+6,end-48,w-12,20,"应用到车厢",true,() -> publishCabin(true));
        button(g,right+6,end-25,w-12,20,"恢复默认路线",false,() -> publishCabin(false));
        if (worldView()) {
            step = Math.clamp((end-row-138)/3,14,28);
            number(g, "高度", ""+draft.floorOffset(), draft.floorOffset(), -128, 128, v -> change(draft.floor(v)));
            text(g, "单位 1/16 格", right+8, row+4, SECONDARY);
            text(g, "右键观察 + WASD", right+8, row+18, SECONDARY);
            text(g, "中键擦除", right+8, row+32, SECONDARY);
            if (tab == 1) {
                button(g, right+6, row+49, w-12, 20, world.trialLabel(), true, () -> {
                    if (!world.trial(draft)) message("检查客门、过道、乘位与实体地板连通性", true);
                    else message("", false);
                });
                var current = draft.marks().reversed().stream().filter(mark -> mark.tool() == tool).findFirst();
                if (current.isPresent()) {
                    var point = current.get();
                    text(g, "末点微调", right+8, row+75, SECONDARY);
                    row += 87;
                    number(g, "X", ""+point.offsetX(), point.offsetX(), -8, 7, v -> adjust(point,v,point.offsetZ()));
                    number(g, "Z", ""+point.offsetZ(), point.offsetZ(), -8, 7, v -> adjust(point,point.offsetX(),v));
                } else text(g, "先标记"+tool.label, right+8, row+79, SECONDARY);
            }
            return;
        }
        title(g, "图层  Y " + (anchor.getY()+draft.layer()), right, row, w);
        String coordinates = map.inside(mouseX, mouseY) ? "X "+map.x(mouseX)+"   Z "+map.z(mouseY) : "相对坐标";
        text(g, coordinates, right+8, row+24, GREEN);
        text(g, "中键拖动平移", right+8, row+39, SECONDARY);
        text(g, "右键擦除", right+8, row+53, SECONDARY);
        if (tab == 1) {
            text(g, tool.route() ? "按点击顺序连线" : "单击添加标记", right+8, row+75, tool.color);
            text(g, "顶视图  ·  北朝上", right+8, row+91, SECONDARY);
        }
    }

    private void adjust(Mark point, int x, int z) {
        var marks = new ArrayList<>(draft.marks());
        marks.set(marks.lastIndexOf(point), new Mark(tool, point.x(), point.z(), point.endX(), point.endZ(), x, z, point.yaw()));
        change(draft.markers(marks));
    }

    private void resetView() {
        yaw = 34;
        pitch = 15;
        zoom = 1;
        map.home();
    }

    private void viewport(GuiGraphics g) {
        int mx = (left+right)/2, my = (HEADER+end)/2;
        int top = HEADER+23, bottom = end-20;
        if (tab == 0) {
            g.fillGradient(left, top, right, bottom, 0xff111c19, 0xff192d25);
            g.drawManaged(() -> {
                for (int x = left+8; x < right; x+=14)
                    for (int y = top+6; y < bottom; y+=14) g.fill(x, y, x+1, y+1, RULE);
            });
            g.enableScissor(left, top, right, bottom);
            float scale = Math.min((right-left)/39f, (bottom-top)/43f)*zoom;
            float progress = Math.clamp((Util.getMillis()-actionStart)/550f, 0, 1);
            float blend = progress*progress*(3-2*progress);
            CrewPreview.render(g, mx, my, scale, yaw, pitch, draft.poses().get(role.ordinal()), role, action, blend, draft.outfit());
            g.disableScissor();
        } else if (!worldView()) map.render(g, left, top, right, bottom, displayDraft(), tool, mouseX, mouseY);
        g.fill(left, HEADER, right, top, BG);
        String current = tab == 0 ? role.label+"  /  "+ACTIONS[role.ordinal()][action] : tool.label;
        text(g, current, left+8, HEADER+8, GREEN);
        if (tab == 0) button(g, right-50, HEADER+3, 44, 17, "复位视角", false, this::resetView);
        else {
            if (!worldView() && right-left >= 180)
                button(g, right-101, HEADER+3, 44, 17, "复位视角", false, this::resetView);
            button(g, right-55, HEADER+3, 50, 17, worldView() ? "俯视图 V" : "世界视图 V", true, this::toggleView);
        }
        g.fill(left, bottom, right, end, BG);
        String hint = tab == 0 ? "拖动旋转  ·  滚轮缩放" : tab == 1 ? "点击落点  ·  滚轮缩放" : "拖动框选  ·  滚轮缩放";
        if (worldView()) {
            var cell = world.pick(mouseX, mouseY);
            hint = tab == 1 ? "左键落点" : "左键框选";
            if (cell != null && viewHit(mouseX,mouseY)) hint += "  X "+cell.x()+"  Z "+cell.z();
        }
        if (tab==2 && mode!=PlatformBrush.Mode.BOX) hint=switch (mode) {
            case PAINT -> "左键拖动自由绘制";
            case ERASE -> "左键擦除当前图层";
            default -> right-left<190 ? "点选连通区或拖框" : "单击整片站台  ·  拖框限定探测范围";
        };
        text(g, hint, mx-font.width(hint)/2, bottom+6, SECONDARY);
    }

    @Override public void render(GuiGraphics g, int x, int y, float partialTick) {
        hits.clear();
        mouseX = x;
        mouseY = y;
        g.fill(0, 0, left, height, PANEL);
        g.fill(right, 0, width, height, PANEL);
        header(g);
        viewport(g);
        tools(g);
        row = HEADER+26;
        if (tab == 0) posture(g);
        else mapProperties(g);
        g.fill(0, end, width, height, BG);
        g.fill(0, end, width, end+1, RULE);
        String info = status.isEmpty() ? (draft.equals(saved) ? "本地草稿" : "有未保存的修改") : status;
        text(g, info, 9, end+6, error ? ALERT : GREEN);
        String origin = "原点  "+anchor.toShortString();
        text(g, origin, width-font.width(origin)-9, end+6, SECONDARY);
        String keys = tab==2 ? "站内地面设原点    V 切换视角    Shift 加速调节" : "Shift 加速调节    拖入草稿    Ctrl + S 保存";
        if (width > 2*Math.max(font.width(info),font.width(origin))+font.width(keys)+32)
            text(g, keys, (width-font.width(keys))/2, end+6, SECONDARY);
    }

    private void place(Mark mark) {
        if (mark == null) return;
        if (mark.tool().route()) {
            for (var earlier : draft.marks().reversed()) {
                if (earlier.tool() != mark.tool()) continue;
                if (mark.equals(earlier)) return;
                break;
            }
        } else if (draft.marks().contains(mark)) return;
        if (draft.marks().size() == MAX_MARKS) {
            message("已达到标记上限", true);
            return;
        }
        var marks = new ArrayList<>(draft.marks());
        marks.add(mark);
        change(draft.markers(marks));
    }

    private void remove(int x, int y) {
        var marks = new ArrayList<>(draft.marks());
        for (int i = marks.size()-1; i >= 0; i--) {
            Mark mark = marks.get(i);
            if (mark.tool().area() == tool.area() && mark.contains(x, y)) {
                marks.remove(i);
                change(draft.markers(marks));
                return;
            }
        }
    }

    private CrewWorld.Cell cellAt(double x,double y) {
        if (!viewHit(x,y)) return null;
        if (worldView()) return world.pick(x,y);
        return new CrewWorld.Cell(map.x((int)x),map.z((int)y));
    }

    private void paint(CrewWorld.Cell cell) {
        if (cell==null) return;
        try {
            brush.line(cell);
            preview=brush.edit(draft,tool,mode==PlatformBrush.Mode.ERASE);
        } catch (IllegalArgumentException error) {
            stopDrag();
            message(error.getMessage(),true);
        }
    }

    private void finishArea(Mark mark) {
        if (mark==null || mode!=PlatformBrush.Mode.FLOOD || seed==null) {
            place(mark);
            return;
        }
        try {
            var selection=new PlatformBrush();
            int count=selection.flood(minecraft.level,anchor,anchor.getY()+1+draft.floorOffset()/16d,
                    seed,mark,draft.marks());
            change(selection.edit(draft,Tool.WALK,false));
            message("已选通行区 "+count+" 格 · Ctrl + Z 撤销",false);
        } catch (IllegalArgumentException failure) {
            message(failure.getMessage(),true);
        }
    }

    private void stopDrag() {
        brush=null;
        seed=null;
        preview=null;
        dragging = false;
        map.cancel();
        world.cancel();
    }

    private boolean viewHit(double x, double y) {
        return x >= left && x < right && y >= HEADER+23 && y < end-20;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            for (var hit : hits) {
                if (hit.contains((int)x, (int)y)) {
                    mouseX = (int)x;
                    hit.action().run();
                    return true;
                }
            }
        }
        if (!viewHit(x,y)) return false;
        if (tab==2 && button==0) {
            seed=cellAt(x,y);
            if (mode==PlatformBrush.Mode.PAINT || mode==PlatformBrush.Mode.ERASE) {
                brush=new PlatformBrush();
                paint(seed);
                return true;
            }
        }
        if (worldView()) {
            var cell = world.pick(x,y);
            if (button == 0) world.begin(cell);
            if (button == 2 && cell != null) remove(cell.x(),cell.z());
        } else if (tab == 0 || button == 2) dragging = true;
        else if (map.inside((int)x,(int)y)) {
            if (button == 0) map.begin((int)x,(int)y);
            if (button == 1) remove(map.x((int)x), map.z((int)y));
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (brush!=null && button==0) {
            paint(cellAt(x,y));
            return true;
        }
        if (!dragging) return false;
        if (tab == 0) {
            yaw += (float)dx;
            pitch = Math.clamp(pitch-(float)dy, -25, 75);
        } else map.pan((int)Math.round(dx), (int)Math.round(dy));
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (brush!=null && button==0) {
            paint(cellAt(x,y));
            if (preview!=null) change(preview);
        } else if (worldView() && button == 0 && viewHit(x,y)) finishArea(world.finish(world.pick(x,y), tool));
        else if (tab != 0 && button == 0 && viewHit(x,y)) finishArea(map.finish(tool, (int)x, (int)y));
        stopDrag();
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double delta) {
        if (!viewHit(x,y) || worldView()) return false;
        if (tab == 0) zoom = Math.clamp(zoom+(float)delta*.1f, .35f, 3);
        else map.zoom((int)Math.signum(delta));
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (tab != 0 && key == GLFW.GLFW_KEY_V && !hasControlDown()) { toggleView(); return true; }
        if (hasControlDown()) {
            if (key == GLFW.GLFW_KEY_S) { save(); return true; }
            if (key == GLFW.GLFW_KEY_Z) { history(undo,redo); return true; }
            if (key == GLFW.GLFW_KEY_Y) { history(redo,undo); return true; }
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
