# BoatPlus

> Paper/Purpur 1.21.11 插件 · 仓库 `boat-plus` · 版本 `1.1.0`

## 简介

BoatPlus 已合并原 BoatStep：提供船只拴绳交互、冰面/水面自动跨台阶，以及水下防下沉。所有功能开关和可调数值都在 `config.yml` 中，并使用中文注释。

## 功能

- **拴绳交互**
  - Shift + 空手右键任意绳结持有者（船、生物，不含玩家），把它的下游拴绳转移到玩家手中。
  - 船被破坏时，按配置掉落上游/下游拴绳。
  - 可配置是否要求潜行、是否要求空手、是否禁止骑其他实体时转移、搜索半径和每根绳掉落数量。
- **船只跨台阶（原 BoatStep）**
  - 船到达冰面/水面边缘时，提前检测台阶并自动跨越，默认最高 1.1 格。
  - 支持普通方块→冰面、冰面→普通方块、水面→冰面、空船和玩家驾驶的船，每项都可单独开关。
  - 最大台阶高度、最小台阶高度、额外抬高量、提前检测距离、水平提前量、最低速度、冷却 tick 均可配置。
- **水下防下沉（原 BoatStep）**
  - 船完全入水后防止继续下沉；向下速度反向、静止时给向上速度，可分别开关和配置数值。
- **其他**
  - 原版船驾驶、拉回和断绳逻辑保持不变。
  - 原 `BoatStep.jar` 不再需要，合并后请删除旧 BoatStep 插件，避免重复处理船只移动。

## 命令

| 命令 | 用法 | 说明 | 权限 |
| --- | --- | --- | --- |
| `boatplus` | `/boatplus reload` | 重载配置（全部功能开关/数值立即生效） | `boatplus.admin` |
| `boatplus` | `/boatplus debug on\|off\|info\|test` | 调试日志开关、状态查看、测试船生成 | `boatplus.admin` |

## 权限

| 权限 | 说明 | 默认 |
| --- | --- | --- |
| `boatplus.admin` | 使用 `/boatplus` 管理命令 | `op` |

## 配置

默认配置见 [`src/main/resources/config.yml`](src/main/resources/config.yml)，所有注释均为中文。首次启动后在 `plugins/BoatPlus/config.yml` 生成。

主要配置段：

- `debug`：调试日志开关。
- `leash.*`：拴绳转移/破坏掉落的所有开关与参数。
- `step.*`：自动跨台阶的所有开关与参数。
- `anti-sink.*`：水下防下沉的所有开关与参数。

旧版配置中的 `speed.*`、`leash.pull-*` 等速度拉回段落已不在此插件中实现；当前版本不修改船速，也不再使用这些旧选项。

## 构建

### 环境要求

- JDK 21
- Paper API 1.21.11（`paper-api-1.21.11-R0.1-SNAPSHOT.jar`）
- Paper API 的传递依赖（Adventure 4.26.1、Gson 2.13.2 等）；通过 `-LibsDir` 指定所在目录

### 编译

在仓库根目录执行：

```powershell
pwsh ./build.ps1 `
  -JdkHome "C:\path\to\jdk-21" `
  -PaperApiJar "C:\path\to\paper-api-1.21.11-R0.1-SNAPSHOT.jar" `
  -LibsDir "C:\path\to\libs"
```

说明：

- 如果 JDK 21 的 `javac` 已在 `PATH` 中，可以省略 `-JdkHome`。
- `-LibsDir` 会加入目录下所有 `.jar`，其中需要包含 Paper API 的传递依赖（Adventure、Gson、bungeecord-chat 等）。
- 产物：`dist/BoatPlus.jar`；仓库中已包含由当前源码构建的产物。

## 源码结构

```text
src/main/java/      Java 源码（BoatPlus、BoatStepController）
src/main/resources/ plugin.yml、默认 config.yml
build.ps1           构建脚本
dist/               编译后的插件 jar
```
