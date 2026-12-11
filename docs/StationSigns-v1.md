# RailxOmiyaPlus 接入 OmiyaSignals 固定旅客标牌

适用于 SS43 的 ShanhaiiOmiyaDashpanels 1.1.161（Minecraft 1.21.1，NeoForge 21.1.248）。基线是 SS43 实际启用的 1.1.160，SHA-256 为 `a50a832f8cf56d762e361d0f8080b3eaa2edde144e4327c863e25ad7e7c96f75`。核对了该 JAR、内嵌版开发源码和独立 OmiyaSignals 0.1.3 的模型。原版已有站界、股道、线路、颜色和 UUID。内嵌版还提供了股道的精确范围。多语公开名、分线站号与固定站台面来自 1.1.161。

## 在 WebUI 配置

1. 打开线路编辑器，展开「旅客标牌」，填写中日英线路名及代号。线路色使用同一表单里的「线路颜色」。
2. 打开车站，在「旅客标牌」中填写四种站名，按线路添加站号，再添加站台面。车站、线路和股道选项附带 UUID 前缀，同名也能分别选择。
3. 每个站台面绑定一条线路、一条本站股道。设置旅客番线、方向 ID、方向名及译名、列车驶向的 A/B 端、固定方向终点和两个物理端各自的邻站，点击车站表单「保存」。岛式站台两侧各建一个面。同股道兼作机场支线时可添加另一个面，使用同一股道和支线 UUID。环线首站 A 端可引用末站，末站 B 端可引用首站。单向站只配置实际使用的方向。
4. 按轨道位置选择 A、B 端，可用坐标对照现场。普通连续股道留空时采用稳定的两端排序。分岔股道从实际末端列表中选定。清空文本、下拉框或移除整行后保存即可删除相应属性。

## 服务端方法

类名为 `jp.omiyalab.omiyasignals.api.StationSigns`。两个方法均为 `public static`，返回 `com.google.gson.JsonObject`。在 Minecraft 逻辑服务器线程调用，可在 ROP 中用反射探测，沿用原有兼容回退。返回值由本次调用独立持有。

```java
JsonObject snapshotV1(MinecraftServer server, UUID stationId)
JsonObject candidatesV1(MinecraftServer server, String dimension,
                        double x, double y, double z, double radius)
```

WebUI 的同内容只读入口是 `GET /api/v1/station-signs/{stationId}`，沿用现有登录会话。标牌可按站合并查询，再将结果分发给本站的多个牌面。用 `schemaVersion == 1` 校验格式，用 `revision` 比较内容。revision 是 64 位十六进制字符组成的 SHA-256 字符串，只作相等比较。站名、邻站公开名、站号、线路色、绑定以及返回的轨道几何变化都会改变相应快照。

## 主要字段

| 返回值 | 数据来源与语义 |
|---|---|
| `station.id / name / dimension / polygon` | StationZone 的 UUID、调度站名、维度资源位置及站界 X/Z 多边形 |
| `station.names.local / zh / kana / latin` | StationZone.passenger.names。本地文留空时沿用 StationZone.name。其余译名留空由消费方决定显示回退 |
| `station.numbers` | 以 RailLine UUID 为键的站号表，支持同站不同线使用不同站号 |
| `lines[].id / name / color` | RailLine 的 UUID、原线路名和 `#RRGGBB` 线路色 |
| `lines[].passenger.zh / ja / en / code` | 中文名默认沿用 RailLine.name。日、英名和代号可留空 |
| `platformFaces[].id / configured / lineId / trackId / trackName / label` | 显式面的 UUID 随存档保存。番线 label 默认沿用 StationTrack.name。推导面的 ID 从站、股道、线路 UUID 派生，configured 为 false。显式新建面有自己的持久 ID，ROP 可保存站 UUID 与面 UUID 以复查绑定 |
| `directionId / direction.{local,zh,ja,en} / towardEnd` | 本线路面的运行方向标识、显示名和朝向，towardEnd 为 A、B 或 null |
| `terminusId / terminus` | 固定方向终点的 UUID 与解析后的客站信息。Reference 包含 id、names、当前线路上的 number |
| `endA / endB` | 各含 key、geometry、neighborId、neighbor。neighbor 始终是该端显式绑定的相邻客站，快车通过与短交路不改变它 |
| `geometry.ranges[]` | 股道实际覆盖范围。edgeId、start、end 为 StationTrack.spans 的轨段和规范化里程；只有 edgeIds 的旧股道使用全段。points 为该段裁剪后的世界 X/Y/Z 折线，按规范里程增序排列 |
| `geometry.endCandidates[]` | 连通图的物理末端，含稳定 key、世界 position 及二维 outward。key 属于轨道拓扑，在重铺轨后需复查。geometry.complete 表示范围均可定位，simple 表示只有一条连通、无分岔的开放路径 |
| `missingFields` | 站或面的绑定、方向、邻站、终点、几何资料缺项。单向或终端有意留空的邻站也会列出。单项翻译留空直接检查 null |

所有坐标以方块为单位。世界 +X 朝东，+Z 朝南，+Y 朝上。规范里程从该轨段字典序较小的节点起算，范围是 0–1。endA/endB.geometry.outward 是从股道内部朝该端的局部单位切向量。斜轨使用其水平投影。消费方把此向量与当前牌面朝右的世界 X/Z 单位向量做点积，正值放右侧，负值放左侧。翻转到背面时使用背面自己的朝右向量。点积接近零时可交给玩家选定牌面方向。

## 候选与空值

`candidatesV1` 输入标牌在指定维度的世界坐标和三维搜索半径。结果为 `{schemaVersion:1,candidates:[...]}`。每项含 stationId、faceId、lineId、trackId、到股道有效范围的最近 distance 和 missingFields。返回半径内的全部匹配，按距离排序。存档只有站界或几何未就绪时，在站界内可返回 distance 为 null 的候选。玩家选面后保存相应 UUID；相同距离的两个面仍需分别展示。

- 首次打开旧存档时，站名、股道番线和线路名可直接显示。股道与多条线路相交时，每条线路分别返回推导候选。没有可匹配线路时，候选的 lineId 为 null。
- 没有股道时 platformFaces 为空，缺项为 tracks。未知站 UUID 返回 schemaVersion 1、station 为 null、空数组和 station 缺项。
- 普通连续股道默认按末端 key 排序为 A、B。显式指定一个端时可求出另一端。分岔、断链、环形股道或几何不足时，消费方可显示 endCandidates，缺失的端向量为 null。没有自然物理端点的闭合股道可用既有的两端点模式圈定实际站台范围。
- 已删除邻站仍保留可供编辑的引用 UUID，neighbor 为 null。未配置的文本和外键可留空；没有已知距离、端向量或邻站时不应当成零坐标处理。

## 逐车内容

`com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(server).snapshot()` 提供 routes、services、runs 等运行数据。ROP 可按运行实例使用该车的路线版本及 steps，读取 stationId、trackId、action、offsetSeconds、departureOffsetSeconds，并从终到步骤解析当次行先。既有 ROP 读取器还会按 active station route 的 `source = run:<UUID>` 及 trackId 合并实际接车股道。临时终到、临时股道和当次停站应进入逐车显示，固定方向名取自 StationSigns 的 direction，固定邻站取自 endA/endB。已核对的 SS43 ROP .62 仍需在固定站名牌读取器中接入 StationSigns V1。

配置示例取自隔离测试服的实际响应。旧存档示例由发布 JAR 直接读取 1.1.160 的调度存档生成，包括三条股道、两条线路，演示载入轨道几何前的返回值。[已配置示例](StationSigns-v1-example.json) · [旧存档示例](StationSigns-v1-legacy.json)
