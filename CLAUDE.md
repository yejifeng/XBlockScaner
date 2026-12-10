# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 构建注意事项（重要）

- 本机默认 `java` 是 17，但 Fabric Loom 1.16 要求 Gradle JVM ≥ 21，直接 `./gradlew build` 会失败。本机使用 RustRover 自带 JDK 25（含 javac）：

```bash
JAVA_HOME=/Applications/RustRover.app/Contents/jbr/Contents/Home ./gradlew build --console=plain
# 运行客户端同理
JAVA_HOME=/Applications/RustRover.app/Contents/jbr/Contents/Home ./gradlew runClient
```

- 换机器时需自备 JDK 21+，不要在本工程固化本机绝对路径。
- 首次构建需下载依赖并 remap Minecraft，约 4~5 分钟；无测试套件，验证方式 = 编译通过 + `runClient` 进游戏手测。
- 构建产物：`build/libs/xblockscaner-1.0.0.jar`。版本统一在 `gradle.properties`。
- 目录名 `XBlockScaner` 仅作工程目录名；mod id 固定为小写 `xblockscaner`。

## 项目概述

- Fabric 客户端模组（MC 1.21.11 / Java 21 / Loom split source sets），包名 `org.daemony.xblockscaner`，`environment: client`，依赖 Fabric API 与 Mod Menu（11.0.3，TerraformersMC 仓库）。
- 配置：单页 Mod Menu 配置界面（`ModConfigScreen`，入口 `ModMenuIntegration`），含扫描总开关、扫描半径、HUD 显示高度（滑块）、开关键与计数刷新键（按键捕获）；持久化到 `config/xblockscaner.json`（`ModConfig`）。
- 功能：扫描区块内反矿透真远古残骸（`ANCIENT_DEBRIS`）并跟踪残骸掉落物实体，穿墙高亮显示 + HUD 计数。
- 代码裁剪自父项目 `philosothyFarm` 的 `BlockScanner` / `BlockRenderPipeline`；**父项目后续改动不会自动同步**，若扫描/判定逻辑在父项目有修复，需手动合入。
- 入口 `XBlockScanerClient`：开关键（默认 X，无修饰）开关扫描、计数刷新键（默认 Ctrl+X）清空结果并重扫；绑定支持任意 Ctrl/Alt/Shift 组合，运行时对修饰键精确匹配（无修饰绑定不会被带修饰按下触发，故默认 Alt+X 无效果）。`ClientTickEvents.END_CLIENT_TICK` 驱动扫描；按键为 `ModConfig.toggleKeyCode()` / `clearKeyCode()` 的 GLFW 原始轮询（带按下边沿检测），`currentScreen != null` 时只消费边沿不触发功能；不再注册 KeyBinding。HUD 恒显（扫描启用时），无显隐开关。
- 渲染：`BlockRenderPipeline` 注册 `POSITION_COLOR_SNIPPET` + `DepthTestFunction.NO_DEPTH_TEST` 管线，在 `WorldRenderEvents.BEFORE_TRANSLUCENT` 绘制蓝框（真残骸）与绿框（残骸掉落物）；`GameRendererMixin` 在 `GameRenderer.close` 时释放缓冲。
- 真残骸判定 `BlockScanner.isRealDebris()`：任一相邻方块为熔岩 → 真；否则从 6 个方向分别 BFS，BFS 途中触达熔岩也判真，单次 BFS 空气数 ≥23 → 真；触碰 ≥2 种堡垒方块（下界砖/磨制黑石砖/荧石/骨块）→ 假。
- `scanIfNeeded` 检测到 `world != lastWorld`（切换世界/维度）时自动 `loadPositions()` 并重置扫描游标；world 变为 null 时先保存坐标。
- 数据文件：`xblockscaner_scanner.json`（残骸坐标，游戏目录；单一全局文件，所有世界共用）、`config/xblockscaner.json`（ModConfig：`blockScanner` / `scanRadiusChunks` / `hudHeightPercent` / `toggleKeyCode` / `toggleKeyMods` / `clearKeyCode` / `clearKeyMods` / `configVersion`；修饰键位掩码 Ctrl=1 / Alt=2 / Shift=4；HUD 高度钳制 5~95，默认 25；渲染时另按快捷栏高度钳制 y，保证文字位于底部快捷栏上方）。
- 旧配置文件缺少按键字段时，Gson 反序列化不执行字段初始化（值为 0），`ModConfig.load()` 会回退为默认 X；无 `configVersion`（<2）的旧配置按旧语义为计数刷新键（原清除键）补回 Ctrl 修饰。

## 关键约定

- 扫描参数：半径来自 `ModConfig.scanRadiusChunks()`（默认 9，钳制 1~16）、每 tick 处理 15 个区块槽位（未加载的区块跳过但仍计入配额）、2 秒冷却；一轮扫完后在本轮范围内用 `removeIf` 清理方块已消失/变假的记录。`toggle` 关闭时清空内存集合并保存，重新开启时从文件加载。
- 总开关 `ModConfig.blockScanner()` 为 false 时：所有快捷键无效、停止扫描、隐藏 HUD 且不渲染高亮框；按键边沿状态仍在每 tick 采样消费，重新开启不会误解发。
- 存档写入为临时文件 + 原子替换，读写异常打印到 stderr；内存集合上限 20000 条（`MAX_SAVED_BLOCKS`），每轮全量扫描结束后超出部分按距玩家距离由远及近淘汰。
- 设置界面滑块拖动期间只更新内存（`setHudHeightPercentNoSave`），「完成」与 Esc 均走 `close()` 统一保存；点击任意控件会先结束按键监听（`mouseClicked` 重置 `listeningFor`）。
- 查询缓存：`getAntiXrayBlocks()` 返回脏标记快照，任何修改 `antiXrayBlocks` 的位置都必须置 `blocksDirty = true`；HUD 计数用零拷贝的 `getAntiXrayCount()`；`getDebrisItems()` 有 100ms TTL 缓存，HUD 与渲染共用。
- 本项目有意去掉了父项目的辉矿扫描、挖矿路径/拐点/目标渲染、`ModConfig` 主开关与 `toggleMushroomVisible` 死代码，不要重新引入。
- 用户可见聊天消息使用 `§` 颜色码；代码注释保持中文、简短。
