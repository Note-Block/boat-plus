# BoatPlus

> Paper/Purpur 1.21.11 插件 · 仓库 `boat-plus` · 版本 `1.0.0`

## 简介

船只拴绳交互增强：空手右键转移拴绳，船被破坏时掉落拴绳。当前源码不修改船速和原版驾驶。

## 功能

- Shift + 空手右键任意绳结持有者（船、生物，不含玩家）：把它的下游拴绳转移到玩家手中。
- 船被破坏时，向上游和下游的每根拴绳各掉落 1 个拴绳。
- 不修改船的移动、速度或原版驾驶逻辑。

## 命令

| 命令 | 用法 | 说明 | 权限 |
| --- | --- | --- | --- |
| `boatplus` | `/boatplus reload \| /boatplus debug info \| /boatplus debug test` | BoatPlus 管理命令 | `boatplus.admin` |

## 权限

| 权限 | 说明 | 默认 |
| --- | --- | --- |
| `boatplus.admin` | — | `op` |

## 配置

默认配置见 [`src/main/resources/config.yml`](src/main/resources/config.yml)。插件首次启动后在服务器 `plugins/` 对应数据目录生成 `config.yml`。

- `debug`：是否输出调试日志（当前源码读取的唯一配置项）。
- 默认配置中保留了历史的 `speed`、`leash` 段落；当前源码不再使用这些选项。

## 注意

- `plugin.yml` 中的简介和默认配置里的速度/拉回选项属于历史文案；以当前源码行为为准。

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
- `-LibsDir` 会加入目录下所有 `.jar`；其中需要包含 Paper API 的传递依赖（Adventure、Gson、bungeecord-chat 等）。仓库不包含 Paper API 及其传递依赖。
- 构建脚本会把 `src/main/resources` 的内容打到 jar 根目录。
- 产物：`dist/BoatPlus.jar`；仓库中已包含一次由当前源码构建的产物。

## 源码结构

```text
src/main/java/      Java 源码
src/main/resources/ plugin.yml、默认配置等资源
build.ps1           构建脚本
dist/               编译后的插件 jar
```
