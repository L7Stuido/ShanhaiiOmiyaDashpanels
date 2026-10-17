# DashPanels 控制键位附属

该功能位于 `reverser-addon`，不修改 DashPanels 源码。使用 Panel Wrench 右键输入模块时，原配置界面会增加键位项：开关/按钮使用 `press`，旋钮、拉杆和带位置的控制器使用 `increase`/`decrease`，摇杆使用四方向和 `press`。

键位和模块 NBT 一起保存，并通过原有模块配置包同步。客户端右键同一 Sable 物理体内任意仪表台（空手）建立控制会话；服务端以 Sable 物理体 UUID 校验会话，只遍历该物理体已加载 Plot 区域内的仪表台。会话具有单玩家占用、距离/维度/存活状态校验、40 tick 心跳超时，以及掉线、失焦、打开 GUI、松键后的释放处理。

`ControlInputSource`/`ControlInputSink` 是未来实体控制器的接口。控制器在客户端每 tick 提交完整的动作快照，服务端仍复用同一 `ControlAdapters`，因此不会绕过多人游戏的权限和物理体边界。

构建验证需要 Create、Ponder、Flywheel 等依赖；当前环境未缓存这些 Maven 工件，Gradle 无法完成 `compileJava` 下载。代码已完成离线可执行的静态检查范围，建议在完整开发环境运行 `./gradlew build`，再用两名玩家分别测试同一物理体占用、跨物理体拒绝、断线释放和 Sable 组装/拆解。

## 连续浮点仪表与 Drive-By-Sable 接口

浮点部分详见 `MODIFICATION_REPORT.md` 第 36 节。附属模组为每个 DashPanels 输出通道追加数据类型、源通道、最小值和最大值配置，支持制动缸 `MR/BP/BC/IBC/AUX`、`SPEED`、CEE `VOLTAGE/CURRENT` 与自定义源。服务端通过 `FloatCableNetwork` 传播 double；旧整数 0..15 路径在 legacy 映射下继续有效，活动浮点映射不会被整数更新覆盖。

Drive 侧的反射发布入口为 `CableNetworkManager.trySetAnalogAt(Level, BlockPos, String, double, String, double)`。它由附属 Mixin 插件注入 Drive 类，不写入 Drive JAR。源适配器使用可选反射，缺少制动缸、CEE 或 Simulated 时自动停用。

本轮 1.1.35 已完成离线 `build`；产物和 SHA-256 记录在 `MODIFICATION_REPORT.md` 第 37 节。真实多人运行验证仍需在目标实例执行。

控制会话通过“主手空手 + Shift + 右键 Sable 仪表台”启动，退出键为 `ESC`。位置类模块首次按下只变化一档，持续按住后由服务端每 2 tick 重复一档；同一 tick 不会叠加边沿和重复动作，因此不会再出现单击跳两档。

速度表 `SPEED` 默认量程现为 `0-300 km/h`；单针速度表的旧整数输入也按 0-300 km/h 映射。已有自定义量程保存值不变。
