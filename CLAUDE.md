# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 构建注意事项（重要）

- 本机默认 `java` 是 17，但 MC 26.2 / Loom 1.19 要求 Gradle JVM 与游戏运行时均为 JDK 25，直接 `./gradlew build` 会失败。本机使用 RustRover 自带 JBR 25（含 javac）：

```bash
JAVA_HOME=/Applications/RustRover.app/Contents/jbr/Contents/Home ./gradlew build --console=plain
# 运行客户端同理
JAVA_HOME=/Applications/RustRover.app/Contents/jbr/Contents/Home ./gradlew runClient
```

- 换机器时需自备 JDK 25+，不要在本工程固化本机绝对路径。
- 首次构建需下载 Gradle 9.8.2、Loom 1.19、MC 26.2 与依赖（26.x 已去混淆，无需 remap），约 4~5 分钟；无测试套件，验证方式 = 编译通过 + `runClient` 进游戏手测。
- 构建产物：`build/libs/xblockscaner-<mod_version>+<minecraft_version>.jar`（如 `xblockscaner-2.0.0+26.2.jar`，版本号来自 `gradle.properties`）。
- 目录名 `XBlockScaner` 仅作工程目录名；mod id 固定为小写 `xblockscaner`。

## 项目概述

- Fabric 客户端模组（MC 26.2 / Java 25 / Loom 1.19 split source sets，Mojang 官方名源码，无 Yarn/intermediary），包名 `org.daemony.xblockscaner`，`environment: client`，依赖 Fabric API（0.161.1+26.2）、Fabric Loader 0.20.1 与 Mod Menu（20.0.5，TerraformersMC 仓库）。
- 配置：单页 Mod Menu 配置界面（`ModConfigScreen`，入口 `ModMenuIntegration`），含扫描总开关、扫描半径、HUD 显示高度（滑块）、开关键与计数刷新键（按键捕获）；持久化到 `config/xblockscaner.json`（`ModConfig`）。
- 功能：扫描区块内反矿透真远古残骸（`ANCIENT_DEBRIS`）并跟踪残骸掉落物实体，穿墙高亮显示 + HUD 计数。
- 代码裁剪自父项目 `philosothyFarm` 的 `BlockScanner` / `BlockRenderPipeline`；**父项目后续改动不会自动同步**，若扫描/判定逻辑在父项目有修复，需手动合入。
- 入口 `XBlockScanerClient`：开关键（默认 X，无修饰）开关扫描、计数刷新键（默认 Ctrl+X）清空结果并重扫；绑定仅支持 Ctrl/Alt/Shift（捕获时忽略 Super 组合并在按钮上提示），运行时对修饰键精确匹配（无修饰绑定不会被带修饰按下触发，故默认 Alt+X 无效果）。`ClientTickEvents.END_CLIENT_TICK` 驱动扫描；按键为 `ModConfig.toggleKeyCode()` / `clearKeyCode()` 的 `InputConstants.isKeyDown(window, code)` 原始轮询（GLFW 后端，键码为 GLFW key code，带按下边沿检测），`client.gui.screen() != null` 时同步按键边沿、暂停扫描且不触发功能；不再注册 KeyBinding。HUD 恒显（扫描启用时），无显隐开关。
- 渲染：`BlockRenderPipeline` 监听 `LevelRenderEvents.BEFORE_GIZMOS`，用 `Gizmos.cuboid(...).setAlwaysOnTop()` 绘制蓝框（真残骸）与绿框（残骸掉落物）；无自定义 GPU 管线、无 Mixin、无需手动释放资源。
- 真残骸判定 `BlockScanner.isRealDebris()`：任一相邻方块为熔岩 → 真；否则从 6 个方向分别 BFS，BFS 途中触达熔岩也判真，单次 BFS 空气数 ≥23 → 真；触碰 ≥2 种堡垒方块（下界砖/磨制黑石砖/荧石/骨块）→ 假。客户端已加载区块的空 section 视为空气，仅未加载 chunk / null section 保守处理。
- 扫描结果**不持久化**：每次进入世界/切换维度（`world != lastWorld`）清空集合并从头重扫；无残骸坐标存档文件。
- 数据文件：仅 `config/xblockscaner.json`（ModConfig：`blockScanner` / `scanRadiusChunks` / `hudHeightPercent` / `toggleKeyCode` / `toggleKeyMods` / `clearKeyCode` / `clearKeyMods` / `keyCodeType` / `configVersion`；按键码为 GLFW 键码（`keyCodeType=glfw`，当前 configVersion=2）；修饰键位掩码 Ctrl=1 / Alt=2 / Shift=4；HUD 高度钳制 5~95，默认 25；渲染时另按快捷栏高度钳制 y，保证文字位于底部快捷栏上方）。
- 旧配置文件缺失或非法键码（<32 或 >348）时，`ModConfig.load()` 回退为默认 X；`keyCodeType` 记录键码空间（glfw/sdl），缺失时按版本推断（v>2 → sdl）；sdl 配置先备份为 `xblockscaner.json.pre-262.bak`，再重置默认绑定并回写 glfw/v2；`configVersion < 2` 的旧配置为计数刷新键补回 Ctrl 修饰；配置解析失败时先备份原文件为 `.bak`，再回退默认并覆盖。

## 关键约定

- 扫描参数：半径来自 `ModConfig.scanRadiusChunks()`（默认 9，钳制 1~16）、每 tick 处理 15 个区块槽位（未加载的区块跳过但仍计入配额）、2 秒冷却；一轮扫完后在本轮范围内用 `removeIf` 清理方块已消失/变假的记录。`toggle` 关闭时清空集合与扫描进度，重新开启时从头重扫。
- 总开关 `ModConfig.blockScanner()` 为 false 时：所有快捷键无效、停止扫描、隐藏 HUD 且不渲染高亮框；按键边沿状态仍在每 tick 采样消费，重新开启不会误解发。
- 会话内集合上限 20000 条（`MAX_SAVED_BLOCKS`），每轮全量扫描结束后超出部分按距玩家距离由远及近淘汰；清理 `removeIf` 在方块所在区块未加载时保守保留；真伪复判要求 ±2 区块全部加载（覆盖 BFS 23 格范围）并分帧执行（每 tick 最多 16 条），清理队列在关闭扫描/重扫/切维度时清空。
- 渲染仅绘制距相机 ≤256 且当前方块仍为 `ANCIENT_DEBRIS` 的条目（防幻影框/控制 gizmo 数量）。
- 设置界面滑块拖动期间只更新内存（`setHudHeightPercentNoSave`），「完成」与 Esc 均走 `onClose()` 统一保存；配置写入为临时文件 + 原子替换，失败打印 stderr；点击任意控件会先结束按键监听（`mouseClicked` 重置 `listeningFor`）。
- 按键捕获冲突拦截：候选与另一功能「键+修饰」完全相同时忽略输入、按钮红字提示并保持监听；捕获时拒绝 Super 组合与非法 GLFW 键码（<32 或 >348），按钮显示对应提示；`ModConfig.load()` 对已存在的相同绑定翻转计数刷新键的 Ctrl 位。
- 查询缓存：`getAntiXrayBlocks()` 返回只读的脏标记快照，任何修改 `antiXrayBlocks` 的位置都必须置 `blocksDirty = true`；HUD 计数用 `getAntiXrayCountNear(cameraPos, CULL_DISTANCE²)` 并校验方块仍为残骸，与渲染共用同一距离/校验口径；`getDebrisItems()` 有 100ms TTL 缓存，HUD 与渲染共用。
- 本项目有意去掉了父项目的辉矿扫描、挖矿路径/拐点/目标渲染、`ModConfig` 主开关与 `toggleMushroomVisible` 死代码，不要重新引入。
- 用户可见聊天消息使用 `§` 颜色码；代码注释保持中文、简短。
