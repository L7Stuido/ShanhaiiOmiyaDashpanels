package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import com.shanhaii.dashpanels.reverser.content.client.PanelTransformScreen;
import com.shanhaii.dashpanels.reverser.content.client.InstrumentEditorMovement;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.index.PanelBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.*;
import java.util.List;

/** Opt-in real-world client fixture. All worlds and captures live under build/gizmo-preview-run. */
@EventBusSubscriber(modid = "coupling_smoke", value = Dist.CLIENT)
public final class ModuleGizmoPreview {
    private static final BlockPos POS = new BlockPos(0, 80, 0);
    private static int stage, ticks, assertions;
    private static long started = System.currentTimeMillis();
    private static ModuleConfigScreen screen;
    private static MRIndicatorModule module;
    private static volatile CompoundTag serverSnapshot;
    private static Vec3 originBefore;
    private static Vec3 playerBeforeWalk;
    private static RoundLightModule lampDraft;
    private static java.util.concurrent.CompletableFuture<Boolean> lampSaved;
    private static boolean waiting;
    private static java.util.concurrent.CompletableFuture<Vec3[]> savedFuture;
    private static java.util.concurrent.CompletableFuture<Boolean> isolatedServerPreview;
    private static PanelTransformScreen panelScreen;
    private static PanelTransform panelBefore;
    private static org.joml.Matrix4f panelBodyBefore, moduleBefore, shapeBefore;
    private static java.util.concurrent.CompletableFuture<PanelTransform> panelSaved;

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("moduleGizmoPreview")) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (System.currentTimeMillis() - started > 180_000) throw new AssertionError("Fixture timed out at stage " + stage);
            if (waiting) return;
            if (stage == 0 && mc.screen != null && mc.level == null && mc.getOverlay() == null) {
                jp.omiyalab.omiyasignals.network.OmiyaNetwork.webUiClientHandler = packet -> {};
                mc.options.pauseOnLostFocus = false;
                mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
                mc.options.guiScale().set(2); mc.options.renderDistance().set(4); mc.options.fov().set(40); mc.resizeDisplay();
                stage = 1;
                mc.createWorldOpenFlows().createFreshLevel("gizmo-" + System.currentTimeMillis(),
                        new LevelSettings("Module gizmo fixture", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(123, false, false),
                        registry -> registry.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(), mc.screen);
            } else if (stage == 1 && mc.level != null && mc.player != null && mc.getSingleplayerServer() != null) {
                stage = 2; ticks = 0;
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    var level = server.overworld();
                    for (int x = -3; x <= 3; x++) for (int z = -3; z <= 4; z++)
                        level.setBlockAndUpdate(new BlockPos(x, 79, z), Blocks.SMOOTH_STONE.defaultBlockState());
                    level.setBlockAndUpdate(POS, PanelBlocks.WALL_CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING, Direction.NORTH));
                    var panel = (AbstractPanelBlockEntity) level.getBlockEntity(POS);
                    panel.init();
                    var m = CouplingSmoke.module(panel, ReverserModules.MR_INDICATOR.get(), "gizmo_meter", 6);
                    CouplingSmoke.module(panel, ReverserModules.ROUND_RED_LIGHT.get(), "lamp", 12);
                    m.setPos(6, 4); m.rotationConfig().set(new Vec3(15, 30, 20)); m.setAnalog(15);
                    ((PanelTransformAccess)panel).panelTransform(new PanelTransform(new Vec3(.1,.1,0),new Vec3(10,20,5),new Vec3(.5,.5,.5)));
                    panel.setChanged(); panel.blockChanged();
                    serverSnapshot = panel.saveWithFullMetadata(level.registryAccess());
                    var player = server.getPlayerList().getPlayer(uuid);
                    player.teleportTo(2.1, 80, -2.1);
                    level.setDayTime(6000);
                });
            } else if (stage == 2 && ++ticks > 60 && mc.level.getBlockEntity(POS) instanceof AbstractPanelBlockEntity panel
                    && panel.getModule("gizmo_meter") instanceof MRIndicatorModule m) {
                module = m;
                System.out.println("GIZMO_RENDERER " + mc.getBlockEntityRenderDispatcher().getRenderer(panel).getClass().getName());
                Vec3 target = PanelGeometry.point(PanelGeometry.model(m), new Vec3(m.getSize().x / 32.0, 0, m.getSize().y / 32.0)).add(Vec3.atLowerCornerOf(POS));
                Vec3 view = target.subtract(mc.player.getEyePosition());
                mc.player.setYRot((float) Math.toDegrees(Math.atan2(-view.x, view.z)));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(view.y, Math.hypot(view.x, view.z))));
                mc.setScreen(screen = new ModuleConfigScreen(m, POS));
                select(m.offsetConfig()); stage = 3; ticks = 0;
            } else if (stage == 3 && ++ticks > 20) {
                Object f = frame(); check(f != null, "world render captured frame");
                check(((List<?>) get(f, "segments")).size() == 3, "three translation axes visible");
                check(screen instanceof ModuleTransformGizmo.Editor, "screen mixin implements editor");
                check(screen.children().stream().noneMatch(w->w instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().contains("整体")),"ordinary module form has no overlapping whole-panel button");
                check(Math.abs((double)invoke(ModuleTransformGizmo.class,"snap",.236,ModuleTransformGizmo.Mode.TRANSLATE,true)-.24)<1e-9,"Shift translation snaps to 0.01 m");
                check(Math.abs((double)invoke(ModuleTransformGizmo.class,"snap",17.36,ModuleTransformGizmo.Mode.ROTATE,true)-17.4)<1e-9,"Shift rotation snaps to 0.1 degree");
                var blocked = new ScreenEvent.MouseButtonPressed.Pre(screen, 25, screen.height / 2.0, 0);
                ModuleTransformGizmo.mousePressed(blocked); check(!blocked.isCanceled(), "left GUI retains mouse clicks");
                originBefore = (Vec3) get(f, "origin");
                reloadLivePanel();
                capture("module-translate-before.png"); stage = 4; ticks = 0;
            } else if (stage == 4 && ++ticks > 5) {
                for (int axis = 0; axis < 3; axis++) dragTranslation(axis, .23);
                check(module.offsetConfig().get().distanceTo(new Vec3(.2, .2, .2)) < 1e-6, "XYZ drag snaps to 0.1 m with pre-rotated model");
                var builder = (ConfigFrameBuilder) field(screen, ModuleConfigScreen.class, "frameBuilder");
                for (int axis = 0; axis < 3; axis++) check(Math.abs(Double.parseDouble(((EditBox)(Object)builder.getWidgets().get(axis,1)).getValue()) - .2) < 1e-6, "drag updates numeric field " + axis);
                assertLiveGeometry("drag preview after server instance replacement");
                ((EditBox)(Object)builder.getWidgets().get(1,1)).setValue("0.6");
                check(module.offsetConfig().get().distanceTo(new Vec3(.2,.6,.2)) < 1e-6,"manual input changes transform without leaving editor");
                assertLiveGeometry("manual input preview uses current rendered instance");
                isolatedServerPreview=mc.getSingleplayerServer().submit(()->{
                    var panel=(AbstractPanelBlockEntity)mc.getSingleplayerServer().overworld().getBlockEntity(POS);
                    var live=panel.getModule("gizmo_meter");
                    return ModuleTransformGizmo.previewTransform(live)==live && ((ModuleTransformAccess)live).offsetConfig().get().equals(Vec3.ZERO);
                });
                stage = 5; ticks = 0;
            } else if (stage == 5 && ++ticks > 10) {
                Object f = frame(); Vec3[] axes = (Vec3[]) get(f, "axes");
                Vec3 expected = originBefore.add(axes[0].scale(.2)).add(axes[1].scale(.6)).add(axes[2].scale(.2));
                check(expected.distanceTo((Vec3)get(f, "origin")) < 1e-5, "world anchor follows all three offsets");
                reloadLivePanel();
                assertLiveGeometry("another server refresh retains the local transform preview");
                capture("module-translate-after.png");
                select(module.rotationConfig()); stage = 6; ticks = 0;
            } else if (stage == 6 && ++ticks > 15) {
                check(((List<?>)get(frame(), "segments")).size() == 192, "three projected rotation circles");
                dragRotation(0, 17.4);
                check(Math.abs(module.rotationConfig().get().x - 32) < .001, "rotation follows circle and snaps to 1 degree");
                stage = 7; ticks = 0;
            } else if (stage == 7 && ++ticks > 10) {
                assertLiveGeometry("rotation preview updates model and white picking bounds");
                check(isolatedServerPreview.join(),"client draft never changes integrated-server geometry");
                capture("module-rotation.png");
                select(module.offsetConfig());
                check(module.rotationConfig().get().distanceTo(new Vec3(32, 30, 20)) < 1e-6, "switching rows preserves dragged values");
                select(module.getConfig().getValues().iterator().next());
                check(frame() == null, "unrelated row hides handles");
                assertLiveGeometry("switching to other config rows retains preview");
                screen.onClose();
                var live=((AbstractPanelBlockEntity)mc.level.getBlockEntity(POS)).getModule("gizmo_meter");
                check(ModuleTransformGizmo.previewTransform(live)==live,"closing the screen releases preview override");
                stage = 8; ticks = 0;
            } else if (stage == 8 && ++ticks > 20) {
                savedFuture=mc.getSingleplayerServer().submit(()->{
                    var serverPanel = (AbstractPanelBlockEntity)mc.getSingleplayerServer().overworld().getBlockEntity(POS);
                    var saved = (ModuleTransformAccess)serverPanel.getModule("gizmo_meter");
                    return new Vec3[]{saved.offsetConfig().get(),saved.rotationConfig().get()};
                });
                stage=9;
            } else if (stage == 9 && savedFuture.isDone()) {
                Vec3[] saved=savedFuture.join();
                check(saved[0].distanceTo(new Vec3(.2,.6,.2)) < 1e-6, "closed editor sends offsets to server");
                check(saved[1].distanceTo(new Vec3(32,30,20)) < 1e-6, "closed editor sends angles to server");
                mc.setScreen(panelScreen = new PanelTransformScreen(module.parentBlockEntity));
                check(mc.screen instanceof PanelTransformScreen, "whole-panel editor opens without Formatter crash");
                System.out.println("MODULE_GIZMO_PASS assertions=" + assertions);
                stage = 10; ticks = 0;
            } else if (stage == 10 && ++ticks > 15) {
                var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
                panelBefore=((PanelTransformAccess)panel).panelTransform();
                serverSnapshot=panel.saveWithFullMetadata(mc.level.registryAccess());
                panelBodyBefore=PanelGeometry.body(panel);
                moduleBefore=PanelGeometry.model(panel.getModule("gizmo_meter"));
                shapeBefore=PanelGeometry.shape(panel.getModule("gizmo_meter"));
                check(((List<?>)get(frame(),"segments")).size()==3,"whole-panel editor has three world translation axes");
                originBefore=(Vec3)get(frame(),"origin");
                var blocked=new ScreenEvent.MouseButtonPressed.Pre(panelScreen,30,panelScreen.height/2.0,0);
                ModuleTransformGizmo.mousePressed(blocked);
                check(!blocked.isCanceled(),"panel sidebar keeps priority over world handles");
                capture("panel-translate-before.png");stage=11;ticks=0;
            } else if (stage == 11 && ++ticks > 5) {
                for(int axis=0;axis<3;axis++)dragTranslation(axis,.23);
                check(panelDraft().offset().distanceTo(new Vec3(.3,.3,.2))<1e-6,"panel XYZ drag uses 0.1 m steps");
                EditBox[] boxes=(EditBox[])field(panelScreen,PanelTransformScreen.class,"fields");
                check(Math.abs(Double.parseDouble(boxes[2].getValue())-.2)<1e-6,"panel drag updates numeric fields");
                boxes[1].setValue("0.6");
                check(panelDraft().offset().distanceTo(new Vec3(.3,.6,.2))<1e-6,"panel manual input updates live draft");
                var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
                Vec3 delta=PanelGeometry.point(PanelGeometry.facing(panel),panelDraft().offset())
                        .subtract(PanelGeometry.point(PanelGeometry.facing(panel),panelBefore.offset()));
                var shift=new org.joml.Matrix4f().translation(delta.toVector3f());
                check(PanelGeometry.body(panel).equals(new org.joml.Matrix4f(shift).mul(panelBodyBefore),1e-5F),"panel body follows offset immediately");
                check(PanelGeometry.model(panel.getModule("gizmo_meter")).equals(new org.joml.Matrix4f(shift).mul(moduleBefore),1e-5F),"mounted instrument follows panel offset");
                check(PanelGeometry.shape(panel.getModule("gizmo_meter")).equals(new org.joml.Matrix4f(shift).mul(shapeBefore),1e-5F),"instrument outline follows panel offset");
                var expected=PanelGeometry.root(panel);
                panel.handleUpdateTag(serverSnapshot.copy(),mc.level.registryAccess());
                check(PanelGeometry.root(panel).equals(expected,1e-5F),"panel draft survives server refresh");
                check(((PanelTransformAccess)panel).panelTransform().equals(panelBefore),"panel preview does not overwrite synchronized state");
                isolatedServerPreview=mc.getSingleplayerServer().submit(()->{
                    var authoritative=(AbstractPanelBlockEntity)mc.getSingleplayerServer().overworld().getBlockEntity(POS);
                    return PanelTransformScreen.preview(authoritative)==null && ((PanelTransformAccess)authoritative).panelTransform().equals(panelBefore);
                });
                stage=12;ticks=0;
            } else if (stage == 12 && ++ticks > 10) {
                Vec3[] axes=(Vec3[])get(frame(),"axes");
                Vec3 expected=originBefore.add(axes[0].scale(.2)).add(axes[1].scale(.5)).add(axes[2].scale(.2));
                check(expected.distanceTo((Vec3)get(frame(),"origin"))<1e-5,"panel world handles follow draft offsets");
                check(isolatedServerPreview.join(),"panel draft stays out of integrated-server geometry");
                capture("panel-translate-after.png");
                selectPanelRow(1);stage=13;ticks=0;
            } else if (stage == 13 && ++ticks > 15) {
                check(((List<?>)get(frame(),"segments")).size()==192,"panel rotation uses three world circles");
                dragRotation(0,17.4);
                check(Math.abs(panelDraft().rotation().x-27)<1e-6,"panel rotation snaps to one degree");
                stage=14;ticks=0;
            } else if (stage == 14 && ++ticks > 10) {
                var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
                check(PanelGeometry.root(panel).equals(PanelGeometry.facing(panel).mul(panelDraft().matrix()),1e-5F),"panel rotation renders the draft");
                check(!PanelGeometry.shape(panel.getModule("gizmo_meter")).equals(shapeBefore,1e-5F),"panel rotation updates mounted outline");
                capture("panel-rotation.png");
                selectPanelRow(2);
                check(frame()==null,"pivot row hides world handles");
                EditBox[] boxes=(EditBox[])field(panelScreen,PanelTransformScreen.class,"fields");
                boxes[0].setValue("0.4");
                check(panelDraft().pivot().x==.4,"pivot edit updates draft");
                panelScreen.onClose();
                check(PanelTransformScreen.preview(panel)==null && PanelGeometry.root(panel).equals(PanelGeometry.facing(panel).mul(panelBefore.matrix()),1e-5F),"cancel removes preview and retains authoritative transform");
                var playerId=mc.player.getUUID();
                mc.getSingleplayerServer().execute(()->mc.getSingleplayerServer().getPlayerList().getPlayer(playerId)
                        .setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(moth.boxxed.panels.index.PanelItems.WRENCH.get())));
                mc.setScreen(panelScreen=new PanelTransformScreen(panel));
                boxes=(EditBox[])field(panelScreen,PanelTransformScreen.class,"fields");boxes[0].setValue("0.4");
                stage=15;ticks=0;
            } else if(stage==15 && ++ticks>10) {
                ((net.minecraft.client.gui.components.Button)field(panelScreen,PanelTransformScreen.class,"save")).onPress();
                check(mc.screen==null && frame()==null,"save closes panel editor and clears handles");
                stage=16;ticks=0;
            } else if(stage==16 && ++ticks>20) {
                panelSaved=mc.getSingleplayerServer().submit(()->((PanelTransformAccess)mc.getSingleplayerServer().overworld().getBlockEntity(POS)).panelTransform());
                stage=17;
            } else if(stage==17 && panelSaved.isDone()) {
                check(panelSaved.join().offset().distanceTo(new Vec3(.4,.1,0))<1e-6,"panel Done button saves transform through server packet");
                check(panelSaved.join().rotation().equals(panelBefore.rotation()),"panel save retains untouched rotation");
                var panel = (AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
                mc.setScreen(screen = new ModuleConfigScreen(panel.getModule("gizmo_meter"), POS));
                select(((ModuleTransformAccess)panel.getModule("gizmo_meter")).offsetConfig());
                stage = 18; ticks = 0;
            } else if (stage == 18 && ++ticks > 5) {
                var builder = (ConfigFrameBuilder)field(screen, ModuleConfigScreen.class, "frameBuilder");
                var box = (EditBox)(Object)builder.getWidgets().get(0, 1);
                screen.setFocused(box);
                var blocked = new ScreenEvent.MouseButtonPressed.Pre(screen, box.getX()+2, box.getY()+2, 1);
                NeoForge.EVENT_BUS.post(blocked);
                check(!InstrumentEditorMovement.looking(), "right click on the field keeps the form editable");
                playerBeforeWalk = mc.player.position();
                var press = new ScreenEvent.MouseButtonPressed.Pre(screen, screen.width - 2, 3, 1);
                NeoForge.EVENT_BUS.post(press);
                check(press.isCanceled() && InstrumentEditorMovement.looking(), "right click over scenery captures the view");
                var key = new ScreenEvent.KeyPressed.Pre(screen, mc.options.keyUp.getKey().getValue(), 0, 0);
                var character = new ScreenEvent.CharacterTyped.Pre(screen, 'w', 0);
                NeoForge.EVENT_BUS.post(key);
                NeoForge.EVENT_BUS.post(character);
                check(key.isCanceled() && character.isCanceled(), "walking key and character do not reach the focused editor");
                // Feed the same deltas that GLFW puts into MouseHandler before the render loop.
                float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
                var mouseType = net.minecraft.client.MouseHandler.class;
                var dx = mouseType.getDeclaredField("accumulatedDX");
                var dy = mouseType.getDeclaredField("accumulatedDY");
                dx.setAccessible(true); dy.setAccessible(true);
                dx.setDouble(mc.mouseHandler, 36); dy.setDouble(mc.mouseHandler, -16);
                mc.mouseHandler.handleAccumulatedMovement();
                check(mc.player.getYRot() != yaw && mc.player.getXRot() != pitch, "vanilla mouse pipeline turns the player inside the editor");
                stage = 19; ticks = 0;
            } else if (stage == 19 && ++ticks > 5) {
                check(mc.screen == screen && playerBeforeWalk.distanceTo(mc.player.position()) > .1, "player walks while the same instrument editor stays open");
                var release = new ScreenEvent.MouseButtonReleased.Pre(screen, screen.width - 2, 3, 1);
                NeoForge.EVENT_BUS.post(release);
                check(release.isCanceled() && !InstrumentEditorMovement.looking(), "releasing right click returns to editing");
                stage = 20; ticks = 0;
            } else if (stage == 20 && ++ticks > 3) {
                check(!mc.player.input.up && mc.player.input.forwardImpulse == 0, "releasing the mouse clears walking before key-up");
                var builder = (ConfigFrameBuilder)field(screen, ModuleConfigScreen.class, "frameBuilder");
                var box = (EditBox)(Object)builder.getWidgets().get(0, 1);
                check(box.isFocused() && Math.abs(Double.parseDouble(box.getValue()) - .2) < 1e-6, "numeric field keeps its focus and value across observation");
                NeoForge.EVENT_BUS.post(new ScreenEvent.MouseButtonPressed.Pre(screen, screen.width - 2, 3, 1));
                screen.onClose();
                check(!InstrumentEditorMovement.looking(), "closing the editor during observation releases the mouse");
                var panel = (AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
                lampDraft = (RoundLightModule)panel.getModule("lamp");
                mc.setScreen(screen = new ModuleConfigScreen(lampDraft, POS));
                select(lampDraft.diameterConfig());
                lampNumberBox().setValue("2.345");
                check(lampDraft.diameter() == 2.345 && ((ModuleTransformGizmo.Editor)screen).sorr$previewLampSize(lampDraft),
                        "unpowered round lamp previews its diameter immediately");
                ((ModuleConfigValue.BooleanValue)lampDraft.getConfig().getValues().stream().filter(v->v.getId().equals("lamp_rectangle")).findFirst().orElseThrow()).set(true);
                selectLamp("lamp_length");
                lampNumberBox().setValue("2.");
                lampNumberBox().insertText("137");
                check(lampNumberBox().getValue().equals("2.137") && lampDraft.lengthMeters() == 2.137, "rectangle length updates as its decimal is typed");
                selectLamp("lamp_width"); lampNumberBox().setValue("1.084");
                check(lampDraft.getShape().getBounds().sizeX() == 1 && lampDraft.getShape().getBounds().sizeY() == 1,
                        "custom lens dimensions retain the original single-cell panel layout footprint");
                check(Math.abs(lampDraft.getVoxelShape().bounds().getXsize() - 2.137) < 1e-6
                                && Math.abs(lampDraft.getVoxelShape().bounds().getZsize() - 1.084) < 1e-6,
                        "custom lens dimensions still expand the physical selection shape");
                ((ModuleConfigValue.BooleanValue)lampDraft.getConfig().getValues().stream().filter(v->v.getId().equals("lamp_flashing")).findFirst().orElseThrow()).set(true);
                selectLamp("lamp_frequency"); lampNumberBox().setValue("2.5");
                selectLamp("lamp_width");
                var snapshot = panel.saveWithFullMetadata(mc.level.registryAccess());
                panel.handleUpdateTag(snapshot, mc.level.registryAccess());
                var liveLamp = panel.getModule("lamp");
                check(liveLamp != lampDraft && ModuleTransformGizmo.previewTransform(liveLamp) == lampDraft
                        && lampDraft.widthMeters() == 1.084 && lampDraft.rectangular(), "rendered lamp still uses both draft dimensions after a panel refresh");
                var lens = com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels.RECT_LIGHT.get();
                check(lens != mc.getModelManager().getMissingModel() && !lens.getQuads(null,null,net.minecraft.util.RandomSource.create()).isEmpty(), "rectangular lens is baked");
                stage = 21; ticks = 0;
            } else if (stage == 21 && ++ticks > 5) {
                screen.onClose();
                stage = 22; ticks = 0;
            } else if (stage == 22 && ++ticks > 12) {
                lampSaved = mc.getSingleplayerServer().submit(()-> {
                    var serverPanel = (AbstractPanelBlockEntity)mc.getSingleplayerServer().overworld().getBlockEntity(POS);
                    var lamp = (RoundLightModule)serverPanel.getModule("lamp");
                    var copy = RoundLightModule.red(0,0);
                    var tag = new CompoundTag(); lamp.saveData(tag,serverPanel.getLevel().registryAccess());
                    copy.loadData(tag,serverPanel.getLevel().registryAccess());
                    return copy.rectangular() && copy.diameter() == 2.345 && copy.lengthMeters() == 2.137
                            && copy.widthMeters() == 1.084 && copy.flashHz() == 2.5;
                });
                stage = 23;
            } else if (stage == 23 && lampSaved.isDone()) {
                check(lampSaved.join(), "lamp dimensions and flashing survive GUI close, server packet and NBT reload");
                var panel = (AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
                lampDraft = (RoundLightModule)panel.getModule("lamp");
                mc.setScreen(screen = new ModuleConfigScreen(lampDraft, POS));
                selectLamp("lamp_length");
                check(lampNumberBox().getValue().equals("2.137"), "reopened wrench shows saved overhanging lamp length");
                selectLamp("lamp_width");
                check(lampNumberBox().getValue().equals("1.084"), "reopened wrench shows saved overhanging lamp width");
                screen.onClose();
                check(RoundLightModule.flashOn(1,2.5) && !RoundLightModule.flashOn(5,2.5) && RoundLightModule.flashOn(9,2.5), "2.5 Hz flash phase");
                var rotor = ReverserModules.RED_ROTOR_LIGHT.get().create(0,0);
                rotor.loadData(new CompoundTag(), mc.level.registryAccess());
                check(rotor.spinAngle(5)==90, "legacy rotor rate is 60 RPM");
                ((LampNumberValue)rotor.getConfig().getValues().stream().filter(v->v.getId().equals("rotor_rpm")).findFirst().orElseThrow()).set(30D);
                ((ModuleConfigValue.BooleanValue)rotor.getConfig().getValues().stream().filter(v->v.getId().equals("rotor_clockwise")).findFirst().orElseThrow()).set(true);
                check(rotor.spinAngle(5)==-45, "30 RPM clockwise reverses the beam angle");
                var rotorTag = new CompoundTag();
                rotor.saveData(rotorTag, mc.level.registryAccess());
                var loadedRotor = ReverserModules.RED_ROTOR_LIGHT.get().create(0,0);
                loadedRotor.loadData(rotorTag, mc.level.registryAccess());
                check(loadedRotor.spinAngle(5)==-45, "rotor speed and direction survive NBT reload");
                checkLayeredWrench(mc);
                System.out.println("PANEL_AND_MODULE_GIZMO_PASS assertions="+assertions);
                mc.stop();stage=24;
            }
        } catch (Throwable failure) {
            failure.printStackTrace(); System.out.println("MODULE_GIZMO_FAIL stage=" + stage);
            mc.stop(); stage = 10; waiting = true;
        }
    }

    private static PanelTransform panelDraft() throws Exception { return (PanelTransform)field(panelScreen,PanelTransformScreen.class,"draft"); }

    private static void checkLayeredWrench(Minecraft mc) throws Exception {
        BlockPos lower = POS.offset(2, 2, 0), upper = lower.above();
        var state = PanelBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(AbstractPanelBlock.FACING, Direction.NORTH);
        mc.level.setBlock(lower, state, 3);
        mc.level.setBlock(upper, state, 3);
        var panel = (AbstractPanelBlockEntity)mc.level.getBlockEntity(lower);
        panel.init();
        var meter = CouplingSmoke.module(panel, ReverserModules.MR_INDICATOR.get(), "covered", 6);
        meter.setPos(6,4);
        var top = (AbstractPanelBlockEntity)mc.level.getBlockEntity(upper);
        top.init();
        var target = PanelGeometry.point(PanelGeometry.shape(meter), meter.getVoxelShape().bounds().getCenter()).add(Vec3.atLowerCornerOf(lower));
        mc.player.moveTo(target.x, target.y + 3 - mc.player.getEyeHeight(), target.z, 0, 90);
        mc.player.xRotO = 90;
        for (var candidate : List.of(panel,top)) moth.boxxed.panels.api.panel.PanelModulesHitHandler.tick(candidate);
        mc.gameRenderer.pick(1);
        check(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && hit.getBlockPos().equals(lower),
                "plain wrench targets instrument below foreground panel");
        // Render the selected panel once to update the native DashPanels selected-module state.
        new com.shanhaii.dashpanels.reverser.content.client.UnifiedPanelRenderer<>().render(panel,1,
                new com.mojang.blaze3d.vertex.PoseStack(),mc.renderBuffers().bufferSource(),0,0);
        var use = Minecraft.class.getDeclaredMethod("startUseItem");
        use.setAccessible(true);
        use.invoke(mc);
        // DashPanels queues the ordinary module screen on the client event loop.
        while (mc.screen == null && mc.pollTask()) { }
        check(mc.screen instanceof ModuleConfigScreen editor && field(editor,ModuleConfigScreen.class,"moduleToConfigure")==meter,
                "plain wrench right click opens the covered instrument's parameters");
        mc.setScreen(null);
        mc.options.keyShift.setDown(true);
        try {
            mc.gameRenderer.pick(1);
            use.invoke(mc);
            check(mc.screen instanceof com.shanhaii.dashpanels.reverser.content.client.PanelNameScreen,
                    "sneak-wrench opens foreground panel name editor");
        } finally { mc.options.keyShift.setDown(false); mc.setScreen(null); }
        mc.level.setBlock(upper, Blocks.STONE.defaultBlockState(), 3);
        mc.gameRenderer.pick(1);
        check(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && hit.getBlockPos().equals(upper),
                "ordinary solid block still occludes the instrument");
    }
    private static void selectLamp(String id) throws Exception {
        select(lampDraft.getConfig().getValues().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow());
    }
    private static EditBox lampNumberBox() throws Exception {
        var builder = (ConfigFrameBuilder)field(screen, ModuleConfigScreen.class, "frameBuilder");
        return (EditBox)(Object)builder.getWidgets().get(1,0);
    }
    private static void selectPanelRow(int row) throws Exception {
        var method=PanelTransformScreen.class.getDeclaredMethod("selectRow",int.class);method.setAccessible(true);method.invoke(panelScreen,row);
    }

    private static void reloadLivePanel() {
        var mc=Minecraft.getInstance();
        var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
        panel.handleUpdateTag(serverSnapshot.copy(),mc.level.registryAccess());
        var live=panel.getModule("gizmo_meter");
        check(live!=module,"panel update recreates the rendered module while editor stays open");
        check(((ModuleIdentity)live).moduleId().equals(((ModuleIdentity)(Object)module).moduleId()),"persistent identity survives module recreation");
    }

    private static void assertLiveGeometry(String message) {
        var mc=Minecraft.getInstance();
        var panel=(AbstractPanelBlockEntity)mc.level.getBlockEntity(POS);
        var live=panel.getModule("gizmo_meter");
        check(live!=module && PanelGeometry.model(live).equals(PanelGeometry.model(module),1e-5F),message);
        check(PanelGeometry.shape(live).equals(PanelGeometry.shape(module),1e-5F),"white outline shares edited model transform");
        check(((ModuleTransformAccess)live).offsetConfig().get().equals(Vec3.ZERO),"authoritative client snapshot remains separate from draft");
        var unrelated=ReverserModules.MR_INDICATOR.get().create(6,4);
        unrelated.setParentBE(panel);
        check(ModuleTransformGizmo.previewTransform(unrelated)==unrelated,"same type and position with different UUID receives no preview");
    }

    private static void dragTranslation(int axis, double distance) throws Exception {
        Object f = frame(); Vec3 origin = (Vec3)get(f, "origin"), direction = ((Vec3[])get(f, "axes"))[axis];
        Object from = project(f, origin.add(direction.scale(.32)));
        Object to = project(f, origin.add(direction.scale(.32 + distance)));
        drag(from, to, axis);
    }

    private static void dragRotation(int axis, double degrees) throws Exception {
        Object f = frame(), ring = ((Object[])get(f, "rings"))[axis];
        Vec3 origin = (Vec3)get(f, "origin"), a = (Vec3)get(ring,"a"), b = (Vec3)get(ring,"b");
        for (int i = 1; i < 64; i++) {
            double angle = i * Math.PI * 2 / 64;
            Object from = project(f, origin.add(a.scale(.42*Math.cos(angle))).add(b.scale(.42*Math.sin(angle))));
            Object hit = invoke(ModuleTransformGizmo.class, "hit", number(from,"x"), number(from,"y"));
            if (hit == null || (int)get(hit,"axis") != axis) continue;
            angle += Math.toRadians(degrees);
            Object to = project(f, origin.add(a.scale(.42*Math.cos(angle))).add(b.scale(.42*Math.sin(angle))));
            drag(from, to, axis); return;
        }
        throw new AssertionError("No pickable rotation segment");
    }

    private static void drag(Object from,Object to,int axis) throws Exception {
        double x=number(from,"x"), y=number(from,"y"), tx=number(to,"x"), ty=number(to,"y");
        var activeScreen=Minecraft.getInstance().screen;
        var press=new ScreenEvent.MouseButtonPressed.Pre(activeScreen,x,y,0);
        ModuleTransformGizmo.mousePressed(press);
        check(press.isCanceled() && (int)field(null,ModuleTransformGizmo.class,"dragAxis")==axis,"axis picked " + axis);
        var drag=new ScreenEvent.MouseDragged.Pre(activeScreen,tx,ty,0,tx-x,ty-y);
        ModuleTransformGizmo.mouseDragged(drag); check(drag.isCanceled(),"drag handled");
        ModuleTransformGizmo.mouseReleased(new ScreenEvent.MouseButtonReleased.Pre(activeScreen,tx,ty,0));
    }

    private static Object project(Object f, Vec3 p) throws Exception {
        return invoke(ModuleTransformGizmo.class,"project",p,get(f,"clip"),get(f,"width"),get(f,"height"));
    }
    private static Object frame() throws Exception { return field(null,ModuleTransformGizmo.class,"frame"); }
    private static Object field(Object owner,Class<?> type,String name) throws Exception {var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static Object get(Object record,String name) throws Exception {var m=record.getClass().getDeclaredMethod(name);m.setAccessible(true);return m.invoke(record);}
    private static double number(Object record,String name) throws Exception {return ((Number)get(record,name)).doubleValue();}
    private static Object invoke(Class<?> type,String name,Object... args) throws Exception {
        for(var m:type.getDeclaredMethods()) if(m.getName().equals(name)){m.setAccessible(true);return m.invoke(null,args);}
        throw new NoSuchMethodException(name);
    }
    private static void select(ModuleConfigValue<?,?> value) throws Exception {
        var m=ModuleConfigScreen.class.getDeclaredMethod("setSelectedValue",ModuleConfigValue.class);m.setAccessible(true);m.invoke(screen,value);
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);assertions++;System.out.println("GIZMO_CHECK "+message);}
    private static void capture(String file){
        waiting=true;var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),message->{System.out.println("GIZMO_CAPTURE "+message.getString());mc.execute(()->waiting=false);});
    }
}
