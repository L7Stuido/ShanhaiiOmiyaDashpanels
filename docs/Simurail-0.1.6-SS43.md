# SS43 双车联调记录 · SOD 1.1.147.1

本版从 SS43 使用的 v1.1.147（888326f）构建。一个 JAR 包含驾驶面板总控、OmiyaSignals 和 RailBrakes。1.1.148 的时刻表和停车改动属于另一条版本线。

## 环境

Windows、Java 21、Minecraft 1.21.1、NeoForge 21.1.248、Create 6.0.10、Sable 2.0.6、Create Simulated 1.3.2、RailX 0.2.0-build.18、Simurail 0.1.6 发布 JAR、OSP 1.0.33-1205、ROP 1.0.16-astra0925.43、DashPanels 2.1、DriveBySable 1.3.0、CEE 1.2.0-127。SOD 的编译依赖和运行依赖均为 Simurail 0.1.6。2026-12-06 复测采用 GitHub 预发布的最终 ROP .43，本机 JAR 与公开附件的 SHA-256 均为 `1f38781c8ee96007340f7b54453da2d40e1bc95a83dcc2bec8b3571dd268ce88`。构建路径可由 `-PsimurailCompilePath` 和 `-PrailxOmiyaJar` 指定。

SOD 1.1.147.1 发布 JAR 的 SHA-256 为 `fbcb84c93301ea3fdd8a9be818e1cde8b685f24515d45125fa129fb8a3424820`。此次普通专服直接加载该 JAR 和最终 ROP。

ROP 项目的独立验收覆盖四轴车复式交分直向与斜向渡线往返、区块卸载重载和 76 项屏蔽门运行时检查。最终 .43 对共享一个端点的候选图边优先匹配指定进路两端。[ROP 验收记录](https://github.com/L7Stuido/RailxOmiyaPlus/blob/b33179870b6d6b6928ad1f792a0080436b64fd49/modules/omiya-plus/docs/SIMURAIL-v43.md) · [配套 ROP JAR](https://github.com/L7Stuido/RailxOmiyaPlus/releases/download/1.0.16-astra0925.43/RailxOmiyaPlus-1.0.16-astra0925.43.jar)

## 结果

| 项目 | 观测 |
| --- | --- |
| Gradle | 61 项单元测试全部通过，无跳过。 |
| 面板及黏着 | 全接管响应挡位与自动驾驶直接牵引、制动、换向。半接管按 BC 连续取值，保持原生 RPM。启用 OSP 限制器时，相同请求的干轨与湿轨冲量分别为 0.37125 和 0.297。 |
| 双车受力 | 两节车各有两个动力转向架。在同一对已连挂的车上，以固定轴速 3 m/s 调用在轨物理入口，对比每根轴两组力累加器的实际增量与最终冲量。全接管牵引、惰行、制动和半接管制动均通过。两车惰行时牵引与制动为零，每车 OSP 阻力约 2.888；全接管制动力约 30.5375，半接管制动力随两车各自 BC 分别为 10.4705 和 0.1193（以上均为游戏物理力单位）。 |
| 编组与仪表 | 两车合计 0.1745 t，各自总控的质量与 Sable 的车体质量一致。驾驶席调试数据包含两个不同车体，各有牵引、阻力、制动、速度、BC、BP。 |
| 占用与 ATS | 实际列车 B 从 27.00 m 外向 A 自动接近，启动制动、ATS 确认及指定目标的连挂许可起效，同一信号为第三列车给出停车码 9。两车间距约 0.047 m 时产生机械接头。 |
| 电钩与原生电节点 | 仅机械连接和单端电钩均无 SOD 列控通路，双端装备电钩后可重联。CEE 在仅有机械接头时已建立三对 0.01 Ω 节点（0 对 0、1 对 2、2 对 1）。摘钩后两套网络均断开。 |
| 摘挂 | 解除机械连接后，自动 BP 软管脱开。用 Sable 速度驱动两车实际分开 2.04 m 并重新接近，原生车钩搜索重新建立接头，电联系统和 BP 均恢复。 |
| 保存和重进 | 保存后退出服务器，启动新 JVM 读取同一测试存档。两端互认原伙伴车体 UUID（`dbad5de4-1464-426e-a446-4c668c77db41`、`b9250c48-544e-46eb-aec5-6e622eb625cf`），物理接头、双端电钩及风管均恢复。重进前后分别对两车风缸施加 450/150 kPa 压差，均观察到 436.804/163.196 kPa。 |
| 发布 JAR | 将交付 JAR 放入独立普通 NeoForge 专服，加载上述模组及两车测试存档的副本，专服进入 Done，Signals 初始化物理列车集成及 WebUI，随后正常停服保存。 |

## 复核与限制

GameTest 使用测试轨道和新造的两节 Sable 车。ATS 接近、自动连挂和风压传播经过服务器物理及游戏 tick。四种受力工况固定轴速并在 ATS 接近测试完成后单独施加总控指令，验证逐轴结算。HUD 通过服务端帧及总控读数核对，SS43 玩家客户端画面和玩家原有整包存档尚未验收。

存档重载时，Sable 记录了一条 holding chunk 未找到指定车体的错误，随后两节原车均恢复并通过 UUID 及风压检查。隔离环境中 DriveBySable 还记录了 advanced_cable_hub 配方和掉落表缺少注册物品。以上为本次测试的日志现象。

`tools/coupling-smoke.gradle` 的 `simurailPortTrial` 配合 `focusedDriveSmoke`、`couplingSmoke`、`railwaySmoke`、`tractionPlusSmoke`、`electricCouplerJar`、`platformDoorTrial` 和 `portCee` 可运行面板及黏着测试。双车测试另加 `-PatsAutomaticTrial -PportNamespaces=consist_port_trial`。首次指定新的 `smokeRunDirectory`，成功后用同一目录加 `-PportReload` 再启动一次。
