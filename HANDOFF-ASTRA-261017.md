# ASTRA-261017 工程交接（2026-10-17）

## 基线与构建

- 工程：`C:\Users\Administrator\Desktop\旺宫研究所\dashpanels-shanhaii tools\reverser-addon`
- 模组：`reverser_addon` / `RailwayDashpanels-SORR`。
- 当前版本：`1.1.48`，`gradle.properties` 与 `src/main/resources/META-INF/neoforge.mods.toml` 一致。
- 打包：在工程目录执行 `.\gradlew.bat jar`；Java 21，Gradle Wrapper 9.2.1，Minecraft 1.21.1，NeoForge 21.1.247，Dashpanels 2.1。
- 现有产物：`build/libs/ShanhaiiOmiyaDashpanels-1.1.48+neoforge1.21.1.jar`。
- 现有 JAR SHA-256：`8D810DDB37D1D3D0DF9523850620A2C924BFDCC68628EA81386406282A7ACE89`。
- 接手时该目录没有 Git 仓库；本次将当前文件建立为本地 `main` 基线，再创建工作分支 `ASTRA-261017`。构建缓存、历史产物和反编译目录由 `.gitignore` 排除，仍留在磁盘。
- 本次仅核对源码、元数据、现有产物和交接资料，并建立版本管理；未修改功能、模型或版本，未重新构建或进行游戏内验证。

## 构建依赖注意事项

`build.gradle` 当前直接引用本机 Gradle 缓存中的 Create、Ponder、Flywheel JAR 绝对路径。迁移到其他电脑时需要准备依赖并调整路径；仅复制 Git 仓库不能保证直接构建。

私有依赖默认从工程祖父目录（`旺宫研究所`）下名称以 `sable` 开头的文件夹读取：

- `drivebysable-r1.3.0-beta-blueprint-test.jar`
- `sable-neoforge-1.21.1-2.0.3.jar`

也支持工程内 `.gradle-tmp/deps/drivebysable.jar` 与 `.gradle-tmp/deps/sable.jar` 覆盖；接手时这两个文件均存在，但不纳入 Git。

## 列尾分工与接线

`railbrakes:eot_detector` 已在制动缸工程落地；本附属负责车头仪表。依照当前交接约定，Dashpanels 2.1 的元件按单向源或汇使用，推荐拆分接线：

| 源 | 汇 | 用途 |
| --- | --- | --- |
| `L_AIR_MV.BP` | 双针仪表 `lead_bp` | 本务制动管压力 |
| `eot_detector.EOT_BP` | 双针仪表 `eot_bp` | 列尾制动管压力 |
| 黑色开关 `eot_vent` | `eot_detector.EOT_VENT` | 电平排风，复位关闭 |

压力使用 float / double，单位 kPa；`lead_bp` 与 `eot_bp` 默认量程为 0–500 kPa。黑色开关发布浮点 0/1，并保留整数 0/15 输出。检测机排风阈值为浮点 ≥0.5 或整数 ≥8。

不要使用 `wireless_redstone_relay` 传压力或充当双向总线。组合模块 `eot` 仍注册，但依照用户交接，其在 Dashpanels 2.1 的双向 IO 尚不稳定，不作为推荐方案。

外部接口原文：`C:\Users\Administrator\Desktop\旺宫研究所\制动缸\docs\EOT_DASHPANELS_DRIVEBYSABLE.md`。该文档包含组合仪表设计、`EOT_OK`、差压与断链处理要求；应区分设计要求和当前拆分方案已实现的行为，不应把原组合方案视为当前推荐接法。

## 近期新增与待收口

- `red_rotor_light`：4×4。无信号时灯芯按普通光照绘制且无光柱；有信号时灯芯和光柱发光。光柱用客户端 `Util.getMillis()`，每秒旋转一圈。
- 光柱必须保留 `RenderType.translucent()` 路径，以适配 `PreLoadedModel` 的 remap；用户已报告改为 `entityTranslucentEmissive` 会在专用服场景丢失光柱。
- `m_brake_controller` / `m_throttle_controller`：3×3，9 档，10°/档，支持键位增减与拖拽，沿用 MV 阀切换音效。
- 制动器各档信号：`15,14,12,10,8,6,4,2,0`；节流阀各档信号：`0,2,4,6,8,10,12,14,15`。
- 尚待用户继续调整：转子灯枢轴、灯罩半透明、手柄朝向与偏移；本次未改变这些参数。

## 主要代码入口

以下路径相对 `src/main/java/`：

| 内容 | 文件 |
| --- | --- |
| 模块注册 | `com/shanhaii/dashpanels/reverser/index/ReverserModules.java` |
| 分层模型注册 | `com/shanhaii/dashpanels/reverser/index/ReverserPreloadedModels.java` |
| 转子灯渲染 | `com/shanhaii/dashpanels/reverser/content/RedRotorLightModule.java` |
| 两种 9 档手柄 | `com/shanhaii/dashpanels/reverser/content/MNotchControllerModule.java` |
| 手柄拖拽 | `com/shanhaii/dashpanels/reverser/content/MNotchHoldInteraction.java` |
| 键位适配 | `com/shanhaii/omiyadashpanels/controls/ControlAdapters.java` |
| 列尾双针输入 | `com/shanhaii/dashpanels/reverser/content/DualSpeedometerModule.java` |
| 黑色排风开关 | `com/shanhaii/dashpanels/reverser/content/BlackSwitchModule.java` |
| 保留的组合列尾模块 | `com/shanhaii/dashpanels/reverser/content/EOTControllerModule.java` |
| 浮点通道配置 | `com/shanhaii/omiyadashpanels/telemetry/InstrumentChannelConfig.java` |
| 浮点电缆网络 | `com/shanhaii/omiyadashpanels/telemetry/drive/FloatCableNetwork.java` |
| Drive 发布接口注入 | `com/shanhaii/dashpanels/reverser/mixin/DriveFloatMixinPlugin.java` |

模型、贴图、语言和音效位于 `src/main/resources/assets/reverser_addon/`。旧修改记录见 `MODIFICATION_REPORT.md`，控制会话与键位说明见 `CONTROL_MAPPING.md`；旧记录中版本和验证结果有历史性，当前版本以本交接及实际源码为准。
