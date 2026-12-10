# XBlockScaner

XBlockScaner 是一个 Fabric **客户端**模组：扫描已加载下界区块中的**反矿透真远古残骸**，穿墙绘制蓝色高亮框，并跟踪残骸掉落物（绿色框）；HUD 实时显示附近残骸方块与掉落物数量。

## 功能特性

- **反矿透检测**：区分真远古残骸与反矿透插件生成的假残骸（启发式判定）。
- **穿墙高亮**：蓝色 = 真残骸，绿色 = 残骸掉落物；基于 Gizmos 始终置顶渲染，无 Mixin、无额外 GPU 资源。
- **HUD 计数**：显示距相机 256 格内的残骸方块数与掉落物数，显示高度可调。
- **可配置**：扫描总开关、扫描半径（1~16 区块）、HUD 高度、开关键与计数刷新键（Ctrl/Alt/Shift 组合）。
- **纯客户端**：本地读取已加载区块，不向服务器发送额外数据。

## 支持版本

| Minecraft | 分支 | Java | Fabric Loader | Fabric API | Mod Menu |
|---|---|---|---|---|---|
| 26.3 | `master` | 25 | 0.20.1 | 0.169.0+26.3 | 21.0.3 |
| 26.2 | `mc-26.2` | 25 | 0.20.1 | 0.161.1+26.2 | 20.0.5 |
| 1.21.11 | `mc-1.21.11` | 21 | 0.18.4 | 0.141.3+1.21.11 | 11.0.3 |

构建产物按 `xblockscaner-<mod_version>+<minecraft_version>.jar` 命名，例如 `xblockscaner-2.0.0+26.3.jar`，不同 MC 版本不会混用。

## 安装

1. 安装对应 Minecraft 版本的 Fabric Loader。
2. 将 **Fabric API** 放入 `mods/`（必需）。
3. 可选安装 **Mod Menu**，用于在模组列表打开配置界面。
4. 将本模组的 jar 放入 `mods/`。

## 使用

- 默认开关键 `X`：开启/关闭扫描（动作栏提示 `ON` / `OFF`）。
- 默认计数刷新键 `Ctrl+X`：清空当前结果并重新扫描。
- 扫描开启时 HUD 显示：`远古残骸N个 | 残骸掉落物N个`。
- 通过 Mod Menu → XBlockScaner 打开配置：总开关、扫描半径、HUD 高度、开关键与计数刷新键。
- 配置文件：`config/xblockscaner.json`；扫描结果不持久化，进入世界/切换维度会重新扫描。
- 按键绑定仅支持 Ctrl/Alt/Shift；Super/Cmd 组合会被忽略并提示。界面打开时快捷键不触发，且扫描暂停。

## 真伪判定（启发式）

`BlockScanner.isRealDebris()` 的判定逻辑：

1. 任一相邻方块为熔岩 → 真。
2. 否则从 6 个方向分别 BFS：途中触达熔岩 → 真；单方向空气数 ≥23 → 真。
3. 触碰 ≥2 种堡垒方块（下界砖、磨制黑石砖、荧石、骨块）→ 假。

客户端已加载区块中的空 section 视为空气，未加载区块保守处理。判定依赖服务器实际方块数据，不同反矿透实现下的效果可能不同。

## 构建

需要 JDK 25+（26.x）或 JDK 21+（1.21.11）：

```bash
JAVA_HOME=/path/to/jdk-25 ./gradlew build
```

产物位于 `build/libs/`。项目无自动化测试，验证方式为编译通过后使用 `./gradlew runClient` 进游戏手测。

## 多版本说明

- 26.3 / 26.2 使用 Mojang 官方名源码（无 Yarn/intermediary）；1.21.11 使用 Yarn 映射。
- 26.3 键码为 SDL scancode；1.21.11 / 26.2 为 GLFW 键码。共用同一 `config/xblockscaner.json` 时，在 26.3 与旧版本之间切换会重置快捷键（配置会先备份为 `.pre-v3.bak` / `.pre-262.bak`，可手动恢复）。
- 各版本产物名携带 MC 版本号，请注意选择与游戏版本匹配的 jar。

## 许可证

All-Rights-Reserved。
