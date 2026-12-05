# Sable Precision 1.0.0

适用于 Minecraft 1.21.1、NeoForge 和 Sable 2.0.6，支持 Windows x86-64 与使用 glibc 的 Linux x86-64。补丁在 Rapier 每次积分时保留世界坐标舍入产生的位移余量，并随刚体带入下一步。多人游戏的车体物理由服务器计算，单人游戏由客户端内置服务器计算。

## SS43 服务器安装

1. 停服，保留服务器 `mods` 中原有的 `sable-neoforge-1.21.1-2.0.6.jar`。
2. 将 `SablePrecision-1.0.0+mc1.21.1-sable2.0.6.jar` 放进同一目录。JAR 内含两个系统的原生库，启动时自动选择。
3. 使用新版时刻表时，将旧版 ShanhaiiOmiyaDashpanels 移出 `mods` 或改名为 `.jar.disabled`，放入 `ShanhaiiOmiyaDashpanels-1.1.151+neoforge1.21.1.jar`。玩家客户端同步更新主模组。
4. 启服并加载世界，在 `logs/latest.log` 搜索 `Sable Precision 1.0.0 active`，该行同时列出实际加载的 DLL 或 SO。用 1.4 km/h 在平直轨道行驶 100 个游戏 tick，正常情况下约前进 1.94 m。

## 时刻表

在 WebUI 的「路径编排」选择「无时刻 · 按经由与停站时长运行」，按需设置各点限速、最小停站秒数和开门侧。始发、经停和终到均可选择左侧、右侧、两侧或不开门。保存后发布。无时刻路径的班次可以设置启动时间，也可以留空并由调度点击「立刻发车」。沿途按实际到达和最小停站时长办理，车门及屏蔽门作业完成后推进到下一步。

## 构建

原生构建锁定上游 Sable 的 NeoForge 2.0.6 源码和对应 Rapier 提交。工作流 `.github/workflows/sable-precision.yml` 编译 Windows 和 Linux 原生库。将其分别命名为 `sable_rapier_x86_64_windows.dll` 和 `sable_rapier_x86_64_linux.so`，放进仓库的 `build/precision-natives/`，运行 `gradlew -PprecisionPatch precisionJar`。Gradle 将独立补丁写入 `build/libs/`。
