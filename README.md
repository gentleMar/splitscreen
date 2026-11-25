# Minecraft 本地双人分屏

面向 Windows 上的 Minecraft Java 版 `1.21.1`。两位玩家使用各自的手柄，在原来的 Minecraft 窗口里左右分屏游玩。玩家 2 的客户端在后台渲染，通过 `127.0.0.1` 加入玩家 1 的单人存档，并使用固定的本地身份 `SplitScreenP2`。该存档保存玩家 2 的位置、背包和进度。

## 安装

1. 安装 Minecraft Java 版 `1.21.1` 和 [NeoForge `21.1.265`](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.265/)（已验证版本）。
2. 把 Releases 中的 `splitscreen-0.1.0.jar`、[Controlify `3.0.1+lts`](https://modrinth.com/mod/controlify/version/RqsNKKLK) 和 [YACL `3.8.2`](https://modrinth.com/mod/yacl/version/3.8.2%2B1.21.1-neoforge) 的 NeoForge 版本放进同一个实例的 `mods` 文件夹。

## 游玩

1. 连接两只手柄，启动装有本模组的实例并进入单人存档。首次使用手柄时，先完成 Controlify 的设备引导。
2. 按 `Esc`，点击 **本地双人分屏**。用玩家 1 的手柄按菜单键（Xbox Menu 或 PlayStation Options），然后点击 **启动玩家 2**。
3. 在原窗口的右半屏出现配对提示后，用第二只手柄按菜单键。玩家 2 会自动加入。
4. 在左半屏的暂停菜单点击 **结束本地双人分屏**，玩家 1 的画面会重新占满窗口。退出存档也会结束会话。

在已有局域网会话的存档中，请重新进入存档后开启分屏。建议在同一游戏会话中保持两只手柄连接。玩家 2 的客户端日志位于实例目录下的 `splitscreen/player2`，连接或启动失败时可查看其中的 `logs/latest.log` 和 `crash-reports`。

## 设置和存档

玩家 1 的当前设置会在开启分屏时复制给玩家 2。分屏期间，玩家 1 保存原版设置后，玩家 2 会自动应用视频、声音、语言和资源包等设置。Controlify 仍会根据两只手柄各自的设备配置分配输入。全屏和垂直同步由显示画面的主窗口控制，玩家 2 的后台渲染上下文使用单独的窗口参数。

每次开启分屏都会更新资源包、光影包及其预设、Sodium、Iris 和其他模组的配置文件。在分屏期间修改模组专有设置后，重新开启分屏可让玩家 2 读取新配置。

玩家 2 使用固定的本地 UUID，继续由玩家 1 的整合服务器保存。角色数据、统计和进度分别写入同一存档的 `playerdata`、`stats` 和 `advancements`。再次打开这个存档后，玩家 2 会用原角色继续游玩。换一个存档会使用该存档内的玩家 2 角色数据。

## 构建与隔离试跑

构建使用已安装的 NeoForge 游戏库、实例 `mods` 里的 Controlify，以及 `PATH` 上的 JDK 21 或更新版本。在仓库根目录打开 PowerShell，将下面的路径替换成你的 HMCL 游戏目录和实例名称。

```powershell
.\build.ps1 -MinecraftRoot 'D:\Games\.minecraft' -VersionProfile '1.21.1-NeoForge'
```

JAR 输出到 `build/splitscreen-0.1.0.jar`。加上 `-Install` 可把 JAR 复制到实例的 `mods` 文件夹。默认游戏目录为仓库同级的 `.minecraft`，默认实例名为 `1.21.1-NeoForge`。

```powershell
.\run-isolated.ps1 -MinecraftRoot 'D:\Games\.minecraft' -VersionProfile '1.21.1-NeoForge'
```

隔离试跑使用 `build/playtest` 的独立游戏目录，只加载分屏模组、Controlify 和 YACL。进入单人模式后可以创建测试存档。
