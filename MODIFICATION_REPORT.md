# RailwayDashpanels-SORR 修改报告

## 1. EL 控制台方向修正

- 调整 `elcontroller` 方块状态的朝向映射，使南北向判定框保持正确。
- 东西向控制台的仪表和模型统一修正 180 度，避免模型正反面与黑色判定框相反。
- 保留既有的方位映射：北 180 度、南 0 度、东 270 度、西 90 度。

## 2. Sable 物理体座椅修正

- 修正 `EFSeatEntity` 在 Sable 物理体上的局部坐标到世界坐标转换。
- 重新处理座椅随物理体旋转、平移时的相对位置，消除就坐后座椅沿箭头方向发生的偏移。

## 3. EL 仪表射线与高亮修正

- 修正 EL 控制台模块的射线命中坐标，使就坐状态下的鼠标准星能够命中右侧仪表白色判定框。
- 保持黑色判定框在特定视角下仍可被指针判定，避免仪表层与判定层坐标不一致。
- 同步修正 Sable 交互距离判断，保证物理体内外的操作距离使用一致的坐标系。

## 4. 新增双针压力表

新增以下两个模块：

- `BC/BP` 双针压力表，两个通道分别命名为 `BC`、`BP`。
- `MR/AUI` 双针压力表，两个通道分别命名为 `MR`、`AUI`。

两者均复用双通道模拟输出逻辑，输入值限制为 0-15，并以 270 度表盘范围平滑驱动两根针。模型导出为底座、发光层和针层；`glowbase` 或对应的发光刻度层使用 `RenderType.eyes` 与满亮度渲染。

## 5. 新增 VA/VV/AA 双通道指示表

- 新增 `VA`、`VV`、`AA` 三种双通道模块。
- 两个输入通道固定为 `Vping` 和 `Aping`，分别驱动左右两根红色指示条。
- 红石信号 0 对应底部位置，信号 15 对应顶部位置，中间值按线性比例平移并进行平滑插值。
- 针层、底座层和 `glowbase` 层分离导出，其中发光层使用满亮度和荧光渲染。
- `AA` 源模型的零位在相反边缘，渲染时增加反向校正，使其与 VA/VV 一致地从底部向顶部变化。

## 6. 注册与资源接入

- 注册 5 个 `ModuleType`、5 个物品和创造模式物品栏条目。
- 增加中英文语言名称和物品模型。
- 将用户提供的 `.bbmodel` 内嵌 PNG 贴图导出到模组资源目录，并转换为 Minecraft 方块模型 JSON。

## 7. 验证结果

执行命令：

```text
gradlew.bat build
```

结果：`BUILD SUCCESSFUL`。构建产物：

`build/libs/ShanhaiiOmiyaDashpanels-1.0.4+neoforge1.21.1.jar`

JAR 已核对包含新模块 class、全部分层模型 JSON、导出贴图、语言项和物品模型。工程当前无自动化测试用例，最终的针位视觉效果仍应在目标 NeoForge 实例中用 0、7、15 红石信号进行游戏内检查。

## 8. 本轮仪表方向与贴图修复

- VA/VV：将底座、刻度和 `glowbase` 荧光层绕模型中心旋转 180 度；指针层不参与该旋转，保持原先已经正确的零位和位置。
- AA：保留源模型整体方向校正，仅反转红色双指针的平移行程，使信号变化方向与表盘一致。
- BC/BP、MR/AUI：重新读取两个 `.bbmodel` 的内嵌纹理数据。修复两个 `base` 贴图此前为 0 字节导致的紫黑缺失贴图，并将各自的 `glowbase` 源纹理正确导出到发光层。
- 进一步修复两个压力表底座模型中的非法 `42.5°` 旋转角；Minecraft 方块模型只支持固定旋转角，已规范为最近的 `45°`，避免模型解析失败后显示紫黑缺失模型。
- 重新执行 `gradlew.bat build`，构建成功。最终 JAR 中 6 张压力表 PNG 均为有效非空文件，并与分层模型路径一致。

## 9. 双指针压力表本轮显示与层次修复

- 将 BC/BP 和 MR/AUI 的文字子组从底座模型中拆出为独立的 `text` 模型，在荧光层之后以微小前置深度绘制，恢复 `BC/BP`、`MR/AUI` 字样显示，同时避免被白色表盘面覆盖。
- 为两种压力表增加独立的黑色指针贴图和模型。第一通道 `BC`、`MR` 继续使用红针并保留荧光渲染；第二通道 `BP`、`AUI` 使用纯黑针并按普通光照绘制。
- 将两根针的层次偏移收窄到中心方形顶面以下（分别为 0.005 px 和 0.01 px），避免第二根针因偏移过大而浮到中心方形上方；0-15 红石信号到 270 度扫角的通道逻辑保持不变。
- 对两个压力表的 `glowbase` 渲染增加 0.995 倍中心缩放，压回边缘微小的荧光漏光；BC/BP 荧光几何额外做水平镜像，使源模型中最左侧的绿色段恢复到表盘左端。MR/AUI 的荧光几何保持原方向。

## 10. 本轮构建验证

- 执行 `gradlew.bat build`，结果为 `BUILD SUCCESSFUL`。
- 构建产物：

  `build/libs/ShanhaiiOmiyaDashpanels-1.0.4+neoforge1.21.1.jar`

- 本轮 JAR SHA-256：

  `802EDB866F80C570BCE24A8618C7BAFDE7C0F3F72CA3BC0373DBB88E77517E8E`

- 已核对 JAR 中包含两个 `text` 模型、两个 `ping_black` 模型及对应 PNG。工程没有自动化游戏内截图测试，针位和颜色最终仍应在目标 NeoForge 实例中用 0、7、15 红石信号各检查一次。

## 11. VA/VV/AA 指针行程方向修复

- 根据最新游戏截图，将 VA、VV、AA 三种指示表的信号位移方向全部反转。
- 现在红石信号 0 对应指针最下方，信号 15 对应指针最上方；VA/VV 使用正向位移，AA 在自身 180 度模型校正下使用对应的反向分支。
- 保留双通道 `Vping`、`Aping`、平滑插值、模型朝向和荧光渲染逻辑不变。
- 再次执行 `gradlew.bat build`，结果为 `BUILD SUCCESSFUL`。
- 最新 JAR SHA-256：

  `4F9B3FB04EDB148ED81354B1ECC79F70BA64B48A364E553FB8D0633EFA1D62A6`

## 23. 电子显示器与客户端图片缓存

- 将电子显示器功能直接并入 `ShanhaiiOmiyaDashpanels` addon，而不是单独构建 Dashpanels JAR。
- 新增 `3x10`、`4x3`、`5x4` 三种电子显示器模块物品，并支持在独立 GUI 中自定义 `1-16` 宽、`1-12` 高的像素格尺寸。
- 支持最多 8 个 HTTP/HTTPS 图片 URL、正序/倒序、URL 上移/下移、水平/垂直滑动切换，以及模拟红石值选择或红石上升沿逐张切换。
- 图片缓存位于客户端游戏目录的 `shanhaii_omiya_dashpanels/display-cache`，以 URL 的 SHA-256 命名；已有缓存直接读取，不会重复下载。
- 下载使用临时文件和原子移动，限制单图 8 MiB，并处理超时、非成功 HTTP 响应和损坏缓存。
- 通过客户端配置入口 mixin 打开电子显示器专用 GUI，服务端不会初始化网络下载或动态纹理逻辑。
- 模组版本更新至 `1.0.6`，并执行 `gradlew.bat build` 验证成功。

## 12. VA/VV/AA 指针终点越界修复

- 修复上一轮只反转信号方向、但未校正指针零位基准的问题。满 15 信号时，指针会沿正确方向继续越过表盘上边界。
- 为 VA/VV 和 AA 增加带模型朝向补偿的固定基准偏移：VA/VV 使用负向基准偏移，AA 使用正向基准偏移。这样三个表的指针都在表盘三像素行程内，从底部 0 平移到顶部 15。
- 不改变上一轮已经正确的信号方向、双通道输入和表盘模型朝向。

## 13. EL 控制台速度表基座朝向修复

- 只调整 EL 控制台左上 `BLUE_STATUS` 速度表挂载面。原先该面在 `X/Y` 平面内旋转 45 度，导致黑色基座和表盘呈菱形。
- 该面现改为竖直的 `Y=-45°` 朝向：水平方向位于 `X/Z` 平面，垂直方向保持世界 Y 轴。其挂载中心保持不变，因此不会额外移动速度表的位置。
- 同步将该区域的细分选择碰撞面改为对应的斜向竖直矩形，保证交互命中面与实际渲染位置一致。
- 未修改速度表模型资源、速度/指针逻辑、其他 EL 控制台面、座椅或新增仪表。
- 执行 `gradlew.bat build`，结果为 `BUILD SUCCESSFUL`。构建产物为
  `build/libs/ShanhaiiOmiyaDashpanels-1.0.4+neoforge1.21.1.jar`，SHA-256：
  `1CBF15BAA9371F5C626A9B3D418FFEDAB3F5B4187D7A174280D35323B5D088DD`。

## 14. EL 左上速度表准星判定范围扩大

- 为左上 `BLUE_STATUS` 黑色速度表框单独扩大交互面范围：沿面法线增加容差，水平方向和竖直方向各增加边缘余量；其他 EL 控制台区域维持原有判定范围。
- 将同一区域的碰撞细条加厚至匹配交互余量，确保 Minecraft 的准星射线能先命中该面，再触发 DashPanels 的白色仪表放置框。
- 未修改速度表的位置、Y 轴 45 度朝向、模型资源或其他仪表的碰撞范围。

## 15. EL 左上速度表挂载位置校正

- 根据用户标注，原先仅围绕旧参考面中心改朝向后，黑框仍沿绿线偏在控制台内侧。
- `BLUE_STATUS` 现使用 Blockbench 蓝色参考方块面向驾驶员的竖直侧面，2x2 区域在该 3x3 面中居中；基座移动至用户标注的红线侧，Y 轴 `-45°` 朝向保持不变。
- 同步移动该区域的加宽碰撞细条，避免出现渲染位置、白色放置框和准星射线命中位置不一致。

## 16. EL 左上速度表高度微调

- 按游戏内截图，将左上速度表的挂载面沿模型 Y 轴整体下移 1 像素（`1/16` 方块）。
- 同步下移该区域的加宽碰撞细条；X/Z 位置、Y 轴 `-45°` 朝向和扩大后的准星判定范围保持不变。

## 17. EL 左上速度表第二次高度下调

- 根据后续截图，速度表仍高于仪表台边缘；再次将其挂载面及碰撞细条沿模型 Y 轴同步下移 1 像素（`1/16` 方块）。
- 保持此前已确定的外侧 X/Z 位置、Y 轴 `-45°` 朝向和加宽后的准星判定范围。

## 18. EL 左上速度表半像素回调

- 根据最新截图，第二次下调后位置略低；将速度表挂载面和碰撞细条沿模型 Y 轴同步上移 0.5 像素（`1/32` 方块）。
- 其余挂载参数不变：外侧 X/Z 位置、Y 轴 `-45°` 朝向和加宽后的准星判定范围继续保留。

## 19. EB 表示器满信号点亮规则

- 将 EB 表示器改为只在接收强度恰好为 `15` 的红石信号时点亮；强度 `0-14` 时保持熄灭。
- 此规则仅应用于 EB。其他状态表示器仍保持“任意非零信号点亮”的既有行为。
- Lua 的 `isActive` 状态复用同一判断，确保程序读取的激活状态与实际发光显示一致。

## 20. 模组版本更新

- 模组版本由 `1.0.4` 更新至 `1.0.5`。
- 同步更新 Gradle 构建版本和 NeoForge 模组元数据，保证 JAR 文件名与游戏内显示版本一致。
- 后续每次实际功能、逻辑或资源修改均需同步递增版本并重新构建。
- 已执行 `gradlew.bat build`，产物为 `build/libs/ShanhaiiOmiyaDashpanels-1.0.5+neoforge1.21.1.jar`，SHA-256：
  `BF5B3C6838E26B5792065541DA942E003C79BD62DD149EB244F0FB0674B0E9FF`。

## 24. 电子显示器 GUI 与红石逐帧切换

- URL 编辑器每条限制为 100 个字符，最多保存 16 个图片地址；超过可视区域时可在 URL 列表上滚动查看和编辑。
- 普通红石等级模式现在把信号直接视为图片编号：信号从 0 跳到 10 时，显示器会依次经过 1、2、3 ... 10，每张图片之间保留滑动转场。
- 保留红石上升沿逐张切换模式，并新增普通渲染/发光渲染按钮；发光模式使用全亮纹理渲染。
- GUI 使用不透明背景并将标题、标签放在控件绘制层之后，避免旧配置界面叠加造成文字模糊。
- 模组版本更新至 `1.0.7`。

## 25. 电子显示器配置包与普通面板位置调整冲突修复

- `ConfigureModulePacket` 现在只在目标面板确实位于 Sable 服务端物理子世界时由附属接管。
- 普通世界和单人模式中的 DashPanels 面板（包括全局位置调整）继续交由 DashPanels 原生处理器，避免附属校验失败后取消数据包导致位置、旋转、偏移和图片等配置不生效。
- 模组版本更新至 `1.1.18`，并重新执行 `gradlew.bat build` 验证成功。

## 26. Dedicated Server 物理面板识别修复

- 配置包分流改用宿主服务端 `Level + BlockPos` 判断 Sable 子世界，不再只依赖物理面板方块实体自身的 `getLevel()`。
- 兼容专用服务器上 Plot 方块实体携带嵌入/局部 Level 的情况，确保电显参数配置包能够进入附属服务端处理逻辑。
- 模组版本更新至 `1.1.19`。

## 27. Dedicated Server 配置同步稳定性修复

- 移除配置包末尾对 `ModulesNetwork` 的强制重编译，避免专用服务器上 Plot 面板网络对象尚未建立时配置处理失败。
- 保留配置值监听器和方块实体更新，用于持久化并同步电显参数。
- 模组版本更新至 `1.1.20`。

## 28. Dedicated Server 交互坐标回退

- Sable 物理面板的服务端距离校验现在支持投影坐标和 Plot 局部坐标回退。
- 局部坐标回退仅对已确认属于 Sable 服务端子世界的位置启用，普通面板的距离校验保持不变。
- 模组版本更新至 `1.1.21`。

## 29. Dedicated Server 电显重复配置修复

- 配置包现在优先从 Sable 物理 Plot 直接解析面板，避免第二次打开 GUI 时因 Sable 子世界判断或普通世界坐标重叠而找不到原面板。
- 电显未改名时不再执行删除/重新添加模块的无效重建，避免重建导致下一次 GUI 使用失效模块引用。
- 电显专用 GUI 不再使用客户端缓存的网格坐标覆盖服务端位置，避免第一次同步后位置缓存导致后续配置包被边界校验拒绝。
- 配置值应用改为带快照回滚，异常数据不会留下部分修改。
- 交互距离优先使用 Sable 对 `Player.canInteractWithBlock` 的子世界坐标转换，保留投影和局部坐标作为兼容回退。
- 模组版本更新至 `1.1.22`。

## 30. Dedicated Server 电显重复配置实时同步

- 配置变更后除标记 Plot 区块更新外，直接向当前追踪该物理 Plot 的玩家发送 BlockEntity 更新包。
- 避免 Sable 物理子世界移动或区块队列延迟导致客户端持续使用第一次打开 GUI 时的旧电显参数。
- 模组版本更新至 `1.1.23`。

## 31. 电显 URL 图片预览

- 在每条图片链接左侧增加 32x32 预览区域。
- 预览复用电显图片缓存和异步下载逻辑，下载完成后自动显示；未下载完成时显示占位纹理。
- URL 输入框右移并缩短，保留上移、下移和删除按钮位置。
- 模组版本更新至 `1.1.24`。

## 32. Dedicated Server 电显同步避免旧区块覆盖

- Sable 物理 Plot 的电显配置变更改为直接发送权威 BlockEntity 数据。
- 不再为同一配置变更追加区块 section 更新，避免物理 Plot 移动时旧区块快照覆盖刚应用的参数。
- 普通世界面板和新进入 Plot 的客户端仍通过原有完整区块同步获得数据。
- 模组版本更新至 `1.1.25`。

## 33. 隔离电显同步与全局位置编辑

- 直接 BlockEntity 推送改为仅在电显配置包处理期间启用。
- 其他仪表和普通面板的 `blockChanged()` 恢复 DashPanels/Sable 原生区块更新路径，避免全局偏移、旋转和位置编辑受到影响。
- 模组版本更新至 `1.1.26`。

## 34. Dedicated Server 电显客户端 Plot 数据包路由

- 新增客户端 `ClientPacketListener` mixin：在主线程收到普通 `ClientboundBlockEntityDataPacket` 后，先从 Sable `ClientSubLevelContainer -> LevelPlot -> PlotChunk` 按全局坐标解析真实方块实体，并直接应用数据包；查找失败时仍保留原版处理路径。
- 已确认 Sable 的 `BlockPos`、`ClientboundBlockEntityDataPacket` 和物理 `LevelChunk` 均使用全局坐标；`plot.toLocal()` 只用于 Plot 内部的 chunk holder 索引。
- 服务端电显配置同步改为对事务中每个目标分别容错，并始终把发起配置的玩家 UUID 加入接收者集合，避免 tracking 列表或包装 Level 短暂不同步而漏发。
- 同步日志记录权威方块实体、全局/本地 chunk、数据包位置/类型/NBT 键数、追踪和发送数量，便于联机环境中继续定位后续旧 chunk 覆盖。
- 模组版本更新至 `1.1.27`。已执行 `gradlew.bat build --no-daemon --rerun-tasks`，结果为 `BUILD SUCCESSFUL`；产物 SHA-256 为 `0B1DA4EE2CAFD434B8F72020B04744080DF92901C0EC85C18C569744154FB6DB`。未提供可用的联机 `runServer`/`runClient` 环境，因此尚未完成真实专用服务器回归验证。

## 35. Sable 物理体电显重复配置收敛

- 修正客户端 BlockEntity 数据包线程处理：vanilla 在网络线程只会排队原始包处理，不会重新进入本 mixin 的方法体；现在由附属显式投递到客户端主线程并执行 Plot 查找。
- 服务端电显配置完成后，从当前 Sable Plot 方块实体连续 4 个 tick 重发权威 BlockEntity 数据，覆盖物理 Plot 后续旧区块同步造成的客户端回滚。
- 普通世界方块实体及其他仪表的同步路径不变。
- 模组版本更新至 `1.1.28`。已执行 `gradlew.bat build --no-daemon --rerun-tasks`，结果为 `BUILD SUCCESSFUL`；未提供可用的真实联机环境，因此尚未完成最终游戏内回归验证。

## 36. DashPanels 键位映射与连续浮点仪表附属接口

本轮所有新增功能均位于 `reverser-addon`，未修改 DashPanels、Drive-By-Sable、Sable 或制动缸模组源码。

### 键位映射

- Panel Wrench 配置界面通过 `MixinModuleBindings` 追加键位字段；已有 DashPanels 配置值和 GUI 流程保持不变。
- 开关/按钮支持单键 `press`；旋钮、拉杆、阀门、节流器、换向器支持 `increase`/`decrease`；摇杆支持方向、轴和按压；未来实体控制器通过 `ControlInputSource`/`ControlInputSink` 接入。
- 客户端只发送完整按键快照和受限硬件输入；服务端在 `ControlSessions` 中按 Sable 物理体 UUID 建立单玩家会话，验证维度、距离、存活状态、目标物理体和输入范围。
- 服务端只遍历当前物理体已加载 Plot 区域中的仪表台。会话超时、掉线、失焦、打开 GUI、拆装/重组物理体时释放瞬时输入；帧队列上限为 8，重复动作由服务端 tick 节奏驱动。

### 连续浮点仪表/Drive 网络

- `InstrumentChannelConfig` 为每个仪表输入通道保存数据类型、源通道、最小值和最大值。内置类型为制动缸压力 `MR/BP/BC/IBC/AUX`、速度 `SPEED`、CEE 电压 `VOLTAGE`、电流 `CURRENT` 和 `CUSTOM`。
- `FloatInstrumentBridge` 在服务端保存原始 double、单位和源最大值，按单位换算和范围归一化后驱动实现 `NormalizedInstrument` 的仪表；旧 `IOutput`/`IMultiOutput` 仍保留 0..15 兼容路径。
- `FloatCableNetwork` 通过 Drive 网络图传播 double，并通过可选 Mixin 插件向 `CableNetworkManager` 暴露 `trySetAnalogAt(Level, BlockPos, String, double, String, double)`。
- 浮点网络在服务端每 tick 更新；旧整数路径仅在没有活动浮点映射时写入，浮点源断线或失效时清零接收端。网络图、Sable 子纬度和蓝图迁移仍由 Drive/Sable 原逻辑负责。
- 制动缸、CEE 和 Simulated 读取器采用反射/可选适配，缺少对应模组时不会初始化其类；Drive 缺失时浮点 Mixin 自动停用。

### 验证状态

- 已完成 Java 源码静态审查并修复 ASM 方法描述符、服务端帧队列、物理体重组释放和浮点网络每 tick 更新问题。
- 当前受限环境的 Gradle 编译在读取本地 `netty-buffer` 缓存 JAR 时被文件权限拦截；自动审批服务返回 503，无法使用提升权限重跑。因此本轮未生成新的最终 JAR，需在完整开发环境执行 `gradlew.bat build` 后再进行两客户端专服回归。

## 37. 1.1.35 构建验证

- 修复 Drive 浮点注入口的 ASM 方法描述符，并为自定义发布值增加服务端缓存、40 tick 过期和源通道校验。
- 浮点网络现在在每个服务端 level tick 传播，避免 Drive 仅在拓扑重建时更新造成仪表停滞。
- 空手右键选择仪表台后取消同一次原生 DashPanels 右键事件，避免重复操作。
- `MixinSubLevelAssemblyHelper` 在 Sable 移动方块前释放活动控制状态，避免按键状态随物理体 NBT 克隆。
- 执行离线构建：`BUILD SUCCESSFUL`。
- 构建产物：[ShanhaiiOmiyaDashpanels-1.1.35+neoforge1.21.1.jar](build/libs/ShanhaiiOmiyaDashpanels-1.1.35+neoforge1.21.1.jar)
- SHA-256：`17F53AA641C465148A271D5DE6A786E84120B71F82DC2E8B06F55CE2EDEB5039`
- 构建没有自动化游戏内测试；多人服务端仍需在目标 NeoForge 实例中进行两客户端回归。

## 38. 启动崩溃修复（1.1.36）

用户提供的错误报告显示，1.1.35 在启动 Mixin 准备阶段触发了：

`MixinTargetAlreadyLoadedException: ... modernfix ... LevelThreadAccessor ... target net.minecraft.world.level.Level was loaded too early`

根因是 `DriveFloatMixinPlugin` 的静态 ASM 描述符使用了 `Level.class`、`BlockPos.class`，并在 Mixin 准备阶段过早解析了 Minecraft 类。现已改为纯字符串 JVM 描述符和纯字符串桥接类名，插件初始化不再加载 `net.minecraft.world.level.Level` 或 `FloatCableNetwork`。已使用独立类加载检查确认插件可初始化且不会加载这些类。

版本更新至 `1.1.36`，离线 Gradle 构建成功。

- 构建产物：[ShanhaiiOmiyaDashpanels-1.1.36+neoforge1.21.1.jar](build/libs/ShanhaiiOmiyaDashpanels-1.1.36+neoforge1.21.1.jar)
- SHA-256：`8AB9C7C1CE6ADA17C0DA5606712E01BF219EBBB96D6EC2B4FF9D6407A0360D35`
- 报告中的 ModernFix 错误不是 DashPanels 仪表运行逻辑异常，而是启动期类加载顺序冲突。

## 39. 长按加减与重复档位修复（1.1.37）

- 控制会话退出键为 `ESC`；配置 GUI 录入键位时 `ESC` 仍表示取消录入，不会保存为控制键。
- 位置类模块首次按下 `increase`/`decrease` 只改变一档。
- 服务端以 20 TPS 的固定节奏每 2 tick（约 10 档/秒）重复长按动作；客户端心跳不会改变速度。
- 同一服务端 tick 内边沿更新和重复更新不会同时执行，因此单击不会再出现一次跳两档。
- 松开按键后立即停止重复，达到最小/最大档位时保持边界。
- 版本更新至 `1.1.37`，构建成功。

构建产物：[ShanhaiiOmiyaDashpanels-1.1.37+neoforge1.21.1.jar](build/libs/ShanhaiiOmiyaDashpanels-1.1.37+neoforge1.21.1.jar)

SHA-256：`057DC93206C34D741BAF6D07DADA5CDE3452E540A3A8BC64B542D287B1DD47DC`

## 40. 速度表量程扩展至 300 km/h（1.1.38）

- 单针速度表 `SpeedometerModule` 的显示上限由 `80 km/h` 改为 `300 km/h`；旧整数 0..15 输入也按 0..300 km/h 映射。
- 浮点仪表 GUI 中 `SPEED` 类型的默认最大值同步改为 `300 km/h`，适用于单针和双针速度表的通道归一化。
- 已有保存的自定义最大值不会被覆盖；只有新建或重置为默认的速度映射使用 300。
- 构建版本更新为 `1.1.38`，Gradle 构建成功。

构建产物：[ShanhaiiOmiyaDashpanels-1.1.38+neoforge1.21.1.jar](build/libs/ShanhaiiOmiyaDashpanels-1.1.38+neoforge1.21.1.jar)

SHA-256：`1D3A7C6501EEAD8DF343D0EE186101E1088D5DF2599DC8D3086A7BF526140518`

## 41. 键盘控制启动手势修正（1.1.39）

- 启动仪表台键盘控制现在必须同时满足：主手空手、按住 Shift、右键 Sable 仪表台。
- 客户端只有满足全部条件时才发送控制选择包并取消该次右键；手持仪表或其他物品右键仍进入 DashPanels 原生放置/交互流程。
- 服务端再次验证空手和 Shift 状态，客户端无法构造选择包绕过启动条件。
- 其余键位、退出方式、长按加减、浮点仪表和网络逻辑未修改。
- 版本更新为 `1.1.39`，Gradle 构建成功。

构建产物：[ShanhaiiOmiyaDashpanels-1.1.39+neoforge1.21.1.jar](build/libs/ShanhaiiOmiyaDashpanels-1.1.39+neoforge1.21.1.jar)

SHA-256：`3A4B6F155CB69636263BA436ACE2BFAE5066D6886CA863921D11A062FB656F7D`
