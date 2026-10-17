# RailwayDashpanels-SORR — Introduction for the DashPanels Author

**To:** BoxxedDev (DashPanels / control-panels)  
**From:** Shanhaii  
**Addon:** `reverser_addon` · display name **RailwayDashpanels-SORR** · version **1.1.42**  
**Target:** Minecraft 1.21.1 · NeoForge 21.1.247 · DashPanels `[2.1,)`

This document introduces the addon to the DashPanels author: what it adds, how it uses the public API, which Mixins it applies, and the source that implements those hooks. DashPanels itself is **not forked**.

---

本文面向 DashPanels 原作者，说明附属模组做了什么、如何使用公开 API、注入了哪些 Mixin，以及对应源码。附属**没有修改 / 分叉 DashPanels 源码**。

---

## 1. Purpose / 目的

**EN.** RailwayDashpanels-SORR is a Japanese-style railway cab overlay for DashPanels. It registers extra `ModuleType`s (throttle, brake valves, gauges, ATS buttons, electronic displays, …), a few extra panel blocks, keyboard/controller occupancy on a Sable physical body, and a continuous `double` telemetry path that sits next to DashPanels’ existing 0..15 analog IO.

The design rule is: **extend DashPanels, do not replace it.** Ordinary-world panels keep the vanilla DashPanels packet handlers. Mixins only intercept Sable plot / occupancy / float-mapping cases that the base mod does not cover.

**中文.** RailwayDashpanels-SORR 是一套日式铁路驾驶台叠加层。它注册额外 `ModuleType`（主控、制动阀、仪表、ATS、电显等）、少量面板方块、基于 Sable 物理体的键位占用会话，以及与既有 0..15 模拟 IO 并行的连续 `double` 遥测。

原则是：**扩展 DashPanels，而不是替换它。** 普通世界面板仍走原版数据包处理。Mixin 只拦截基模未覆盖的 Sable Plot / 占用 / 浮点映射路径。

---

## 2. Dependencies / 依赖

| Mod | Relation |
|-----|----------|
| `dashpanels` `[2.1,)` | required, `AFTER` |
| `create` `[6.0.0,)` | required (reverser clutch) |
| `sable` `[2.0.3,)` | required (physical bodies / plots) |
| `drivebysable` `[1.3.0,)` | required (cable graph + analog publish) |
| `simulated` / `aeronautics` `[1.3.0,)` | optional, reflection adapters |

Gradle coordinates live in `gradle.properties` (`mod_id=reverser_addon`, `mod_version=1.1.39`).

---

## 3. What the addon registers / 附属注册了什么

### 3.1 Panel modules / 面板模块

All modules are registered on DashPanels’ `ModulesRegistry.MODULE_REGISTRY` via `DeferredRegister`. Source: `ReverserModules.java`.

**Controls / 操纵器**

| id | class | behaviour |
|----|-------|-----------|
| `reverser_controller` | `ReverserControllerModule` | 3-position reverser |
| `keyed_reverser` | `KeyedReverserModule` | keyed 3-position reverser |
| `throttle` | `ThrottleModule` | 0–15 detent + momentary lock |
| `electric_controller` | `ElectricControllerModule` | tram master controller |
| `singlevalve` | `SingleValveModule` | automatic brake valve |
| `multivalve` | `MultiValveModule` | single brake valve |
| `brakepiston_right` | `BrakePistonModule` | air-brake cylinder animation |
| `blackswitch` | `BlackSwitchModule` | 2-position switch |
| `ats_confirm` / `ats_stop` | `ATSButtonModule` | ATS confirm / cancel |
| `eot` | `EOTControllerModule` | lead/tail BP, match lamp, latching dump valve |
| `soundbox` | `SoundboxModule` | 4 configurable sound channels |

**Instruments / 仪表**

| id | class | notes |
|----|-------|-------|
| `speedmeter` | `SpeedometerModule` | 0–300 km/h, `IOutput` + `NormalizedInstrument` |
| `dual_speedmeter` | `DualSpeedometerModule` | two needles |
| `bc_bp_pressure_meter` / `mr_aui_pressure_meter` | `DualPressureMeterModule` | dual analog needles, 270° |
| `va_indicator` / `vv_indicator` / `aa_indicator` | `DualIndicatorModule` | dual bar channels `Vping`/`Aping` |
| `mr_indicator` | `MRIndicatorModule` | MR lamp |
| `bd/bp/dc/eb/fd/hb/ac/bc_indicator` | `StatusIndicatorModule` | lamps; **EB lights only at analog 15** |
| `round_red_light` / `round_white_light` | `RoundLightModule` | round lamps |
| `electronic_display_3x10/4x3/5x4` | `ElectronicDisplayModule` | URL image strip, client cache |

Shared base: `TransformableModule` adds DashPanels config values `offset` / `rotation` so cab instruments can be micro-aligned on irregular faces.

### 3.2 Blocks / 方块

| id | class | role |
|----|-------|------|
| `transparent_wall_panel_7x3` | `TransparentWallPanelBlock extends AbstractPanelBlock` | 7×3 transparent wall panel, tagged into `dashpanels:panels` |
| `elcontroller` | `ELControllerBlock extends AbstractPanelBlock` | EF-style cockpit shell + seat entity + per-face hit volumes |
| `reverser_clutch` | `ReverserClutchBlock extends Create ClutchBlock` | 0 = disconnect, mid = forward, 15 = reverse |

### 3.3 Extra items / 其他物品

- `telemetry_cable` — continuous instrument cable (pairs with `InstrumentDataSource`)
- `keyed_reverser_key` / valve controller keys — physical handles for keyed modules
- Gunwood panel skins (`gunmu_default` / `gunmu_wall` / `gunmu_ceiling`)

---

## 4. How we use the DashPanels API / 如何使用 DashPanels API

We treat the following as the supported surface:

- `ModuleType` + `ModulesRegistry.MODULE_REGISTRY`
- `Module` / `ModuleConfig` / `ModuleConfigValue` (including `buildGuiFrame`)
- `IInput` / `IOutput` / `IMultiOutput` / `IExternalUpdatable`
- `AbstractPanelBlock` / `AbstractPanelBlockEntity`
- `IModuleLuaObject` (ComputerCraft)
- `ConfigureModulePacket` and the existing module NBT (`config` compound)

Addons should not need a DashPanels fork to:

1. add modules that look and configure like stock ones;
2. persist extra config values through the existing configure packet;
3. keep 0..15 analog compatibility.

Two things the public API currently does **not** provide, which is why Mixins exist:

1. **Per-module key bindings** on the stock config screen (`MixinModuleBindings`).
2. **Continuous `double` analog** on the same cable graph as 0..15 (`IFloat*` + Drive mixin plugin).

If DashPanels later exposes either as a first-class API, the Mixins can be deleted.

---

当前公开 API 还缺两件事，因此才有 Mixin：

1. 原配置界面上的**每模块键位字段**。
2. 与 0..15 共用电缆图的**连续 double 模拟量**。

若上游日后提供一等公民 API，这些 Mixin 可以删除。

---

## 5. Keyboard / controller occupancy / 键位占用会话

### Behaviour / 行为

- Bindings are extra `ModuleConfigValue`s (`control_key_press`, `increase`/`decrease`, joystick directions, soundbox buttons). They save in the same NBT compound as stock config and sync with the existing configure packet.
- Start a session: **empty main hand + Shift + right-click a Sable panel**. ESC exits. Server re-checks empty hand and Shift; the client cannot spoof the start packet.
- One player per Sable body UUID. Busy body → `controls.reverser_addon.busy`.
- Server only walks panels in **loaded plots of that body**. Timeout 40 ticks. Logout / GUI / unfocus / disassembly releases latched inputs.
- First `increase`/`decrease` press moves **one detent**. Hold repeats every **2 server ticks** (~10 steps/s). Edge and repeat never run in the same tick (no double-step on click).
- Client sends a full key/hardware snapshot; omitted actions are released. Frame queue cap = 8.

### Future controllers / 未来手柄、MIDI

`ControlInputSource` / `ControlInputSink` are the extension point. A client-only mod registers a source; the server still runs the same `ControlAdapters`, so occupancy and body bounds stay authoritative.

---

## 6. Continuous float telemetry / 连续浮点遥测

Each instrument input channel gets `InstrumentChannelConfig`:

| `DataType` | default max | unit | source channels |
|------------|-------------|------|-----------------|
| `legacy` | 15 | — | (stock 0..15) |
| `pressure` | 1000 | kPa | `MR` `BP` `BC` `IBC` `AUX` `EOT_BP` |
| `speed` | 300 | km/h | `SPEED` |
| `voltage` | 1000 | V | `VOLTAGE` |
| `current` | 40 | A | `CURRENT` |
| `custom` | 1 | — | free string |

Pipeline:

1. Drive / brake-cylinder / CEE / Simulated adapters publish a raw `double` + unit.
2. `FloatCableNetwork` walks the Drive graph **every server tick** (Drive itself only rebuilds on topology change).
3. `FloatInstrumentBridge` maps source units into the channel min..max, then calls `NormalizedInstrument.setNormalizedValue`.
4. Active float mappings **do not** get overwritten by the integer 0..15 path. Legacy stays if the mapping is `legacy`.

Drive is not patched on disk. `DriveFloatMixinPlugin` ASM-injects:

```text
CableNetworkManager.trySetAnalogAt(Level, BlockPos, String, double, String, double)
```

The plugin uses **string JVM descriptors only** so it does not load `net.minecraft.world.level.Level` during mixin preparation (ModernFix `MixinTargetAlreadyLoadedException` in 1.1.35).

Optional brake-cylinder / CEE / Simulated readers are reflection. Missing mods never initialize those classes. Missing Drive disables the float mixin set (`required: false`).

---

## 7. Mixins (honest list) / Mixin 清单

Config: `shanhaii_omiya_dashpanels.mixins.json` (required) and `drive_float.mixins.json` (optional).

**Common**

| Mixin | Target | Why |
|-------|--------|-----|
| `MixinModuleBindings` | `Module` | append key-binding config values after `compileConfig` / `loadData` |
| `MixinInstrumentMappings` | instrument mapping GUI/config | float type / source / min / max fields |
| `MixinFloatReadings` / `MixinFloatPanelTick` | panel tick / analog write | keep float and legacy paths from clobbering each other |
| `MixinModuleTransform` | module transform | offset/rotation used by `TransformableModule` |
| `MixinConfigureModulePacket` | `ConfigureModulePacket.handle` | **only** Sable plot panels: name/config sanitizer, electronic-display resize, dedicated-server plot resolve |
| `MixinPlaceModulePacket` / `MixinSelectedModulePacket` / `MixinDefaultModuleUpdatePacket` / `MixinSetPanelSkinPacket` / `MixinPanelLinkSaveEntriesPacket` / `MixinConfigureStrippedCablePacket` | corresponding packets | interaction range + plot-local vs world coordinates on dedicated servers |
| `MixinAbstractPanelBlock` / `MixinAbstractPanelBlockEntity` / `MixinBaseBlockEntity` | panel block/BE | Sable sublevel lookup / interaction distance |
| `MixinSubLevelAssemblyHelper` | Sable assembly | release control sessions before block NBT is cloned onto a moving body |

**Client**

| Mixin | Why |
|-------|-----|
| `MixinModuleConfigScreenOpener` | electronic-display dedicated GUI |
| `MixinModuleConfigScreenLivePreview` | live preview of transform / display |
| `MixinPanelModulesHitHandler` | EL cockpit / seated raycast |
| `MixinAbstractPanelRenderer` / `MixinFancySubLevelRenderDispatcher` / `MixinClientSkin` | plot rendering / gunwood skins |
| `MixinClientPacketListener` | route `ClientboundBlockEntityDataPacket` through Sable `ClientSubLevelContainer` so plot BE updates are not applied to the wrong world chunk |

**Drive (optional plugin)**

`MixinFloatCableNetworkManager`, `MixinFloatDashPanelSink`, `MixinFloatElectricGaugeSource`, `MixinFloatVelocitySensorSource`.

Ordinary-world DashPanels panels **fall through** to the original handlers. `MixinConfigureModulePacket` returns immediately unless the panel is inside a Sable server sublevel.

---

## 8. Dedicated-server Sable work / 专用服务器上的 Sable 问题

A large part of 1.1.18–1.1.28 is **not** cab content. It is making DashPanels module config survive Sable physical plots on a dedicated server:

- Plot BE `getLevel()` may be an embedded/local level; we resolve via host `Level + BlockPos`.
- Interaction distance needs plot-local / projected coordinates, not only overworld `Player.canInteractWithBlock`.
- Electronic-display config must not rebuild the module (which invalidates the next GUI handle).
- After config apply we push authoritative `ClientboundBlockEntityDataPacket` to tracking players (and re-send for 4 ticks) so a later plot chunk snapshot cannot roll the client back.
- Direct BE push is **scoped to the electronic-display transaction** so the global position editor still uses DashPanels/Sable’s native section updates.

If DashPanels ever owns “configure a module that lives in a Sable plot on a dedicated server”, most of these packet mixins can go away.

---

1.1.18–1.1.28 的大部分工作不是驾驶台内容，而是让模块配置在**专用服务器的 Sable 物理 Plot** 上存活。若 DashPanels 日后正式支持“在专用服务器 Sable Plot 里配置模块”，这些数据包 Mixin 大半可以去掉。

---

## 9. Architecture map / 架构

```
reverser-addon/src/main/java
├── com.shanhaii.dashpanels.reverser          // cab content
│   ├── ReverserAddon.java                    // @Mod entry
│   ├── index/                                // registries
│   ├── content/                              // modules, blocks, seat, clutch
│   ├── mixin/                                // DashPanels + Drive mixins
│   └── compat/                               // Sable plot lookup, packet validation
└── com.shanhaii.omiyadashpanels              // addon platform (not DashPanels)
    ├── api/                                  // InstrumentDataSource registry
    ├── controls/                             // sessions, packets, adapters, key bindings
    └── telemetry/                            // float mapping, cable network, GUI
```

---

## 10. Source code / 源码

Paths are under `reverser-addon/src/main/java/`.

### 10.1 Mod entry — `ReverserAddon.java`

Registers content, built-in instrument sources, control packets/sessions, and ticks the float cable network every server level tick.

```java
@Mod(ReverserAddon.MOD_ID)
public class ReverserAddon {
    public static final String MOD_ID = "reverser_addon";

    public ReverserAddon(IEventBus modEventBus) {
        ReverserBlocks.register(modEventBus);
        ReverserBlockEntities.register(modEventBus);
        ReverserEntityTypes.register(modEventBus);
        ReverserItems.register(modEventBus);
        ReverserModules.register(modEventBus);
        ReverserCreativeTabs.register(modEventBus);
        ReverserSounds.register(modEventBus);
        InstrumentDataSources.registerBuiltInSources();
        modEventBus.addListener(ControlPackets::register);
        NeoForge.EVENT_BUS.addListener(ControlSessions::tick);
        NeoForge.EVENT_BUS.addListener(ControlSessions::logout);
        NeoForge.EVENT_BUS.addListener(ControlSessions::serverStopped);
        NeoForge.EVENT_BUS.addListener(ReverserAddon::onLevelTick);
        NeoForge.EVENT_BUS.addListener(ReverserAddon::onBlockBreak);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TelemetryNetworkSavedData.tick(level);
            SableDashpanelsAccess.tick(level);
            // Drive only rebuilds its graph on topology change.
            FloatCableNetwork.tick(level, CableNetworkManager.get(level));
            FloatInstrumentBridge.flush(level);
        }
    }
}
```

### 10.2 Module registry — `index/ReverserModules.java`

```java
public static final DeferredRegister<ModuleType<?>> MODULES =
        DeferredRegister.create(ModulesRegistry.MODULE_REGISTRY, ReverserAddon.MOD_ID);

public static final Supplier<ModuleType<ThrottleModule>> THROTTLE =
        MODULES.register("throttle", () ->
                new ModuleType<>(ThrottleModule::new, ReverserItems.THROTTLE.get()));

public static final Supplier<ModuleType<SpeedometerModule>> SPEEDMETER =
        MODULES.register("speedmeter", () ->
                new ModuleType<>(SpeedometerModule::new, ReverserItems.SPEEDMETER.get()));
```

Full list is in the same file (reverser, valves, gauges, lamps, displays, ATS, soundbox, electric controller).

### 10.3 Shared transform config — `content/TransformableModule.java`

This is the pattern we use so cab instruments can share DashPanels’ config GUI instead of a custom screen:

```java
public abstract class TransformableModule extends Module implements ModuleTransformAccess {
    protected final ModuleConfigValue.Vec3Value offset =
            new ModuleConfigValue.Vec3Value("offset", Vec3.ZERO);
    protected final ModuleConfigValue.Vec3Value rotation =
            new ModuleConfigValue.Vec3Value("rotation", Vec3.ZERO);

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        super.createConfig(builder);
        builder.add(offset);
        builder.add(rotation);
    }

    public void applyRenderTransform(PoseStack poseStack) {
        float centerX = (float) (getSize().x / 32.0D);
        float centerZ = (float) (getSize().y / 32.0D);
        Vec3 position = offset.get();
        Vec3 angles = rotation.get();
        poseStack.translate(position.x(), position.y(), position.z());
        poseStack.rotateAround(Axis.XP.rotationDegrees((float) angles.x()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.YP.rotationDegrees((float) angles.y()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.ZP.rotationDegrees((float) angles.z()), centerX, 0.0F, centerZ);
    }
}
```

### 10.4 Stock analog + float — `content/SpeedometerModule.java`

Integer `IOutput.setAnalog` remains. Float mapping writes a normalized 0..1 and briefly suppresses the integer path so a stale 0..15 update cannot snap the needle.

```java
public class SpeedometerModule extends TransformableModule
        implements IOutput, InstrumentReceiver, IModuleLuaObject, NormalizedInstrument {

    private static final float MAX_SPEED = 300.0F;
    private double speed;
    private int telemetryTicks;

    @Override
    public void setAnalog(int signal) {
        if (this.telemetryTicks > 0) return;
        this.speed = Mth.clamp(signal, 0, 15) * (MAX_SPEED / 15.0F);
    }

    @Override
    public void setNormalizedValue(String channel, double normalized) {
        if (!"".equals(channel) || !Double.isFinite(normalized)) return;
        this.speed = NormalizedInstrument.clamp(normalized, 0, 1) * MAX_SPEED;
        this.telemetryTicks = 5;
    }
}
```

### 10.5 Key bindings without forking Module — `mixin/MixinModuleBindings.java`

```java
@Mixin(Module.class)
public abstract class MixinModuleBindings implements ModuleBindings {
    @Shadow private ModuleConfig config;
    @Unique private final Map<String, KeyBindingValue> controls$keys = new LinkedHashMap<>();

    @Inject(method = "compileConfig", at = @At("TAIL"))
    private void controls$appendBindings(CallbackInfo ci) {
        controls$rebuildConfig();
    }

    @Unique
    private void controls$rebuildConfig() {
        ModuleConfig.Builder builder = new ModuleConfig.Builder();
        for (ModuleConfigValue<?, ?> value : config.getValues()) {
            if (value.getId().startsWith("control_key_")) continue;
            controls$addValue(builder, value);
        }
        for (String action : ControlAdapters.actions((Module) (Object) this)) {
            builder.add(controls$keys.computeIfAbsent(action, KeyBindingValue::new));
        }
        config = builder.build();
    }
}
```

`ControlAdapters.actions` maps module classes to action names. Stock DashPanels modules are included so a vanilla knob/lever/joystick on a railway panel can be keyed without a custom subclass:

```java
public static List<String> actions(Module module) {
    if (module instanceof JoystickModule) return List.of("left", "right", "up", "down", "press");
    if (module instanceof PushButtonModule) return BUTTONS; // button_0 .. button_7
    if (module instanceof KnobModule || module instanceof ControlLeverModule
            || module instanceof ThrottleModule || module instanceof ElectricControllerModule
            || module instanceof SingleValveModule || module instanceof MultiValveModule
            || module instanceof KeyedReverserModule) return List.of("increase", "decrease");
    if (module instanceof IInput || module instanceof KeySwitchModule) return List.of("press");
    return List.of();
}
```

Third-party modules can `ControlAdapters.register(moduleTypeId, adapter)` instead of Mixining us.

### 10.6 Occupancy session start — `controls/ControlSessions.java`

```java
/** Server-owned sessions; a body may have one keyboard/controller operator at a time. */
public static void select(ServerPlayer player, BlockPos pos) {
    if (!player.isAlive() || player.isSpectator() || !player.isShiftKeyDown()
            || !player.getMainHandItem().isEmpty()
            || !SableDashpanelsAccess.isWithinInteractionRange(player, pos)
            || !(SableDashpanelsAccess.findBlockEntity(player.level(), pos)
                instanceof AbstractPanelBlockEntity)) return;
    ServerSubLevel body = bodyAt(player.serverLevel(), pos);
    if (body == null) return;
    for (State other : new ArrayList<>(SESSIONS.values())) {
        if (other.player != player && other.level == player.serverLevel()
                && other.body.equals(body.getUniqueId())) {
            player.displayClientMessage(Component.translatable("controls.reverser_addon.busy"), true);
            return;
        }
    }
    State state = new State(player, pos, body.getUniqueId());
    SESSIONS.put(player.getUUID(), state);
    PacketDistributor.sendToPlayer(player, new ControlPackets.Session(true));
}
```

Incoming frames are validated (key ids, action length, finite −1..1, same body). Repeat cadence:

```java
private static final int TIMEOUT = 40;
private static final int REPEAT_INTERVAL_TICKS = 2; // 10 steps/s at 20 TPS
```

### 10.7 External controller API — `controls/api/`

```java
@FunctionalInterface
public interface ControlInputSource {
    /** Client tick thread only. Publish the complete current state every sample. */
    void sample(ControlInputSink sink);
}

@FunctionalInterface
public interface ControlInputSink {
    /** Buttons 0/1; axes -1..1. Server re-validates module/action. Max 64 pairs/frame. */
    void accept(BlockPos pos, String module, String action, float value);
}

public interface ControlAdapter {
    List<String> actions(Module module);
    void apply(Module module, ServerPlayer player,
               Map<String, Float> current, Map<String, Float> previous, boolean repeat);
}
```

### 10.8 Float IO proposed as a DashPanels-shaped API — `telemetry/api/`

These mirror `IInput` / `IOutput` / `IMultiOutput` with `double` + unit. They live in the addon today; they are the shape we would prefer upstream if DashPanels grows analog precision.

```java
public interface IFloatInput {
    double getAnalogFloat();
}

public interface IFloatOutput {
    void setAnalogFloat(double value, String unit, double sourceMaximum);
}

public interface IMultiFloatInput {
    void getFloatValues(BiConsumer<String, FloatResult> consumer);
    interface FloatResult { double getAnalogFloat(); }
}

public interface IMultiFloatOutput {
    void setFloatValues(BiConsumer<String, FloatRunnable> consumer);
    interface FloatRunnable {
        void setAnalogFloat(double value, String unit, double sourceMaximum);
    }
}

public interface NormalizedInstrument {
    /** Empty channel = single input; multi-input names match setValues. */
    void setNormalizedValue(String channel, double normalized);
}
```

Channel mapping GUI values (saved in the same module config NBT):

```java
public enum DataType implements StringRepresentable {
    LEGACY("legacy", 15, "", ""),
    PRESSURE("pressure", 1000, "kPa", "MR", "BP", "BC", "IBC", "AUX"),
    SPEED("speed", 300, "km/h", "SPEED"),
    VOLTAGE("voltage", 1000, "V", "VOLTAGE"),
    CURRENT("current", 40, "A", "CURRENT"),
    CUSTOM("custom", 1, "", "");
}
```

### 10.9 Third-party instrument sources — `api/InstrumentDataSource.java`

```java
public interface InstrumentDataSource {
    ResourceLocation id();
    InstrumentReading read(Level level, InstrumentDataTarget target);

    record InstrumentReading(double value, String unit, boolean available) {
        public static InstrumentReading of(double value, String unit) {
            return new InstrumentReading(value, unit, Double.isFinite(value));
        }
    }
}

// Common init:
InstrumentDataSources.register(new RedstoneInstrumentDataSource());
InstrumentDataSources.register(new SimulatedInstrumentDataSource());
```

### 10.10 Configure packet: only intercept Sable plots — `mixin/MixinConfigureModulePacket.java`

This is the Mixin we most want the DashPanels author to review. Ordinary panels return immediately.

```java
@Inject(method = "handle", at = @At("HEAD"), cancellable = true)
private void shanhaii$handlePlotConfiguration(ServerPayloadContext context, CallbackInfo ci) {
    ConfigureModulePacket packet = (ConfigureModulePacket) (Object) this;
    Level level = context.player().level();
    BlockEntity plotEntity = SableDashpanelsAccess.findServerSubLevelBlockEntity(level, packet.pos());
    BlockEntity blockEntity = plotEntity != null
            ? plotEntity : SableDashpanelsAccess.findBlockEntity(level, packet.pos());
    if (!(blockEntity instanceof AbstractPanelBlockEntity panel)) return;

    // Ordinary-world panels, including the global position editor, stay on DashPanels.
    if (plotEntity == null
            && !SableDashpanelsAccess.isInServerSubLevel(level, packet.pos())
            && !SableDashpanelsAccess.isInServerSubLevel(panel)) {
        return;
    }

    if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
        ci.cancel();
        return;
    }
    // ... name/config sanitizer, electronic-display resize, snapshot rollback ...
}
```

### 10.11 Drive entry without touching Drive’s jar — `mixin/DriveFloatMixinPlugin.java`

```java
public final class DriveFloatMixinPlugin implements IMixinConfigPlugin {
    private static final String TARGET = "edn.lakeopossmc.drivebysable.cable.CableNetworkManager";
    private static final String NAME = "trySetAnalogAt";
    // String descriptors only — do not load Level.class during mixin prep.
    private static final String DESC =
            "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Ljava/lang/String;DLjava/lang/String;D)V";
    private static final String BRIDGE =
            "com/shanhaii/omiyadashpanels/telemetry/drive/FloatCableNetwork";

    @Override
    public void postApply(String targetClassName, ClassNode targetClass,
                          String mixinClassName, IMixinInfo mixinInfo) {
        if (!TARGET.equals(targetClassName)) return;
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, NAME, DESC, null, null);
        // aload level, pos, channel; dload value; aload unit; dload maximum
        // invokestatic FloatCableNetwork.trySetAnalogAt
    }
}
```

### 10.12 Extra panel block — `content/TransparentWallPanelBlock.java`

```java
public class TransparentWallPanelBlock extends AbstractPanelBlock {
    private static final Map<Direction, VoxelShape> PANEL_SHAPES = PanelShapes.forHorizontal(new AABB(
            4.5 / 16.0, 6.5 / 16.0, 0.0,
            11.5 / 16.0, 9.5 / 16.0, 2.0 / 16.0
    ));

    @Override
    public boolean isConnecting(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        BlockState otherState = level.getBlockState(pos.relative(face));
        Direction facing = state.getValue(FACING);
        if (otherState.getBlock() instanceof AbstractPanelBlock) {
            return otherState.getValue(FACING) == facing && face.getAxis() != facing.getAxis();
        }
        return face == facing.getOpposite();
    }
}
```

Tagged into `data/dashpanels/tags/block/panels.json` and `item/panels.json`.

### 10.13 Reverser clutch (Create) — `content/ReverserClutchBlock.java`

```java
/** 0 disconnects, ordinary non-zero transmits, full-strength redstone reverses. */
public class ReverserClutchBlock extends ClutchBlock {
    public static final BooleanProperty REVERSED = BooleanProperty.create("reversed");
}
```

---

## 11. What we would like from upstream / 希望上游考虑的点

These are requests, not demands. The addon already works as a Mixin overlay.

**EN**

1. **Official module key-binding / occupancy API** — or a documented config-value extension point so addons do not Mixin `Module.compileConfig`. Occupancy scoped to a Sable body UUID is the hard part; we already have a working server session if DashPanels does not want to own that.
2. **First-class analog wider than 0..15** — `IFloatInput` / `IFloatOutput` (or a `double` on the existing IO) plus a “this mapping is active, ignore integer writes” flag. That removes `MixinFloatReadings` / `MixinFloatPanelTick`.
3. **Dedicated-server Sable plot packet routing** — `ConfigureModulePacket` and `ClientboundBlockEntityDataPacket` resolving the plot BE from host `Level + BlockPos`, plus interaction range in plot space. This is the Mixin set we are least happy maintaining.
4. **Datapack custom module types** (already on the DashPanels roadmap) would let some of our purely visual lamps / round lights move out of Java.

**中文**

1. **正式的模块键位 / 占用 API**，或文档化的配置值扩展点，避免 Mixin `Module.compileConfig`。按 Sable 物理体 UUID 占用是难点；若上游不打算管占用，我们已有可用的服务端会话。
2. **宽于 0..15 的一等模拟量**（`IFloat*` 或现有 IO 上的 `double`），外加“浮点映射激活时忽略整数写入”的标志，即可去掉浮点 Mixin。
3. **专用服务器 Sable Plot 数据包路由**——用宿主 `Level + BlockPos` 解析 Plot 方块实体，交互距离用 Plot 坐标。这是我们最不想长期维护的一组 Mixin。
4. Roadmap 里的 **数据包自定义模块类型** 可以让部分纯视觉灯具离开 Java。

---

## 12. What we deliberately did not do / 刻意没有做的事

- No DashPanels source patch, no relocated `moth.boxxed.panels` classes.
- No replacement of ComputerCraft objects; railway modules implement `IModuleLuaObject` the same way stock modules do.
- No Fabric port (waiting on DashPanels multi-loader).
- Float Drive injection is optional and string-descriptor-only so it does not disturb mixin classloading.

---

## 13. Build / 构建

```text
Minecraft 1.21.1 / NeoForge 21.1.247 / DashPanels 2.1+
./gradlew build
→ build/libs/ShanhaiiOmiyaDashpanels-1.1.39+neoforge1.21.1.jar
SHA-256: 3A4B6F155CB69636263BA436ACE2BFAE5066D6886CA863921D11A062FB656F7D
```

There are no automated in-game tests. Multiplayer occupancy (two clients, one body busy / other body rejected / disconnect release / assemble-disassemble) still needs a real dedicated instance.

---

## 14. Contact / 联系

Author of the addon: **Shanhaii**.  
Source tree to review: `reverser-addon/` in this workspace.  
Internal change log (Chinese, version-by-version): `reverser-addon/MODIFICATION_REPORT.md`.  
Control-session notes: `reverser-addon/CONTROL_MAPPING.md`.

Thank you for DashPanels. This addon exists because the module registry, config values, analog IO and panel blocks were already a usable API.

感谢 DashPanels。附属能做成独立模组，是因为模块注册、配置值、模拟 IO 和面板方块已经是一套能用的 API。
