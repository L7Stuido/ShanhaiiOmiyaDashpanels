
# 旺宫仪表工坊 · 2026-12-13

基线 4bbcc39（1.1.166），独立工作树 iw26/reverser-addon，分支 codex/instrument-workshop。离线 compileJava 通过。构建使用 SS43 的 RailX .64、Simurail 0.1.6、主工作区 .gradle-tmp/deps 内 Sable 与 Drive。并行开发边界为 src/main、src/test 和仪表样本，避开 src/signals。

目标为 BB 5 动画、独立热载、制作台、元件库、独立包和随车依赖、0.3.36 采光、控制与 HUD。按阶段记录验证。

## 模型与格式

参考本地 OmiyaDoors 的 BbAnimation、BbModelDefinition、TextureSlot 与运行时材质包实现，移植通用几何、PBR、动画曲线，去除车门依赖。仪表包使用内容寻址的 definition.json 和 model.bbmodel，发布时嵌入 PNG 并移除贴图外部路径。归档依赖以 instrument_hash 为键。下一项接入服务端物品、元件及车包扫描。

## 运行时与车包接入

已清除临时注册，按模板注册 16 种载体和制作台。仪表继承原控制模块或使用归一化接收器，手柄档位支持按比例重联，制动沿用九档。加入放置、拆回、中键复制和预览钩子。蓝图扫描 instrument_hash，独立导出按内容取文件，联机导出由服务端从存档取依赖，含仪表写 v2。待验证编译、Mixin 注入点、车包往返、客户端热载和游戏实机。

## 2026-12-14 · 分发与光照

安装按存档分离，通过 24 KiB 分片和内容校验分发。临时模型、客户端缓存及材质引用有独立生命周期。InstrumentView 共用动画、灯效、可见性和文字渲染。附属内可选 Mixin 监听 PanelLights.collect，通过 0.3.36 的 emit 接入灯心、朝向、昼夜和跨车设置。待做 Screen、资源、编译与运行验证。

## 实机进展

1.1.167 主代码编译成功。build/workshop.gradle 和 build/iw-fixture/InstrumentTrial.java 为隔离临时客户端验证器，命令存于 smoke。首次检查修复相机视角和工作台材质。第二、三轮新建超平坦世界，在真实工作台位置打开 Screen，拖入 src/test/resources/instruments.zip，点击生成，经服务端获得物品，按型号放置和 ModuleInfo 序列化读回，均得到 IW_MIXINS_OK、IW_OPEN_OK、IW_ROUNDTRIP_OK。第三轮已加载时装工坊 + Omiya Train Lighting 0.3.36，预览截图 build/hud-preview-run/screenshots/workshop-mid.png。尚需验证灯光收集、车包和全部测试、GitHub 同步。

## 交付与使用

1.1.167。独立测试世界中验证了新建面板、手柄档位、模块加入、重建物品及采光。实测发现直接创建的模块尚未编译 nameConfig，在服务端正式加入面板前调用 saveData 完成配置初始化后通过。九档自定义牵引得到 IW_POWER_OK。使用时装工坊 0.3.36 的 PanelLights.collect 驱动测试面板上的旋转灯，LocalLights 采光列表增加 1 条。最终 test jar 共 79 项测试通过，无失败或跳过。测试依赖使用 SS43 的 sable-photomancy-1.0.27-joint-blueprint-fix.1.jar。单人集成服务端已验证，独立多人跨机、真实列车重联和自动驾驶线路尚未实测。

- 在创造栏选择仪表制作台，或在合成台上排放铁锭、时钟、铁锭，下一排放红石、工作台、红石。右键进入。
- 从 Blockbench 拖入 .bbmodel，或导入 src/test/resources/instruments.zip 示例。BB 中以模型中心为原点，正脸朝 +Z，面板按每格 16 像素换算。外置 PNG 放在 BB 同级目录，建议直接嵌入。打开文件后每 12 刻检查源模型保存。草稿在游戏目录 omiya_instruments/drafts，导出的包在 omiya_instruments/exports。
- 在“基本”选择模板和型号。通过“通道”定义接线名、信号源、量程和动画，点击骨骼栏动画条目即可绑定。曲线支持 Linear、Step、Catmull-Rom、Bezier，使用数值关键帧。全局旋转、四元数及表达式请先烘焙。VALUE 为归一化量程，NOTCH 为档位，BOOLEAN 为阈值，ONCE 为上升沿，LOOP 为循环，AND 读取指定的另一通道。
- 在“灯光”新增灯，点击骨骼栏指定灯心，Shift 点击指定发光面。通道 -1 常亮，编号从 0 起。区域定义占地和分区动作，文字使用 {0}、{1} 等占位。手柄输出按英文逗号分隔，制动沿用原九档。每元件最多 16 个通道，驾驶 HUD 传输前 8 路。
- 中间拖动旋转、滚轮缩放、右键复位，底部滑块或测试键驱动模拟输入。回车确认编辑，Ctrl+Z / Y 撤销和重做，Ctrl+S 保存。Ctrl 多选后导出，生成元件始终使用当前编辑项目。
- 安装使用存档所有者或管理员权限，服务器按存档分发，物品和列车以内容哈希锁定型号版本。旧车继续使用原版，更新某件时生成新版并替换。Omiya 车包导出自动收集依赖，含仪表的包版本为 2。客户端与服务端应同步升级。
