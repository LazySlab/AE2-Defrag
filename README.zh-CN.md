[English](README.md) | **简体中文**

<img src="src/main/resources/logo.png" width="128" align="right" alt="">

# AE2 Defrag（AE2 磁盘整理）

**在 ME 驱动器里插一张整理元件，里面的存储元件就一直是整齐的，不用你管。** [应用能源 2](https://www.curseforge.com/minecraft/mc-mods/applied-energistics-2) 的非官方附属。

- **同一种东西只在一张盘上。** 散在几张盘上的，自动合到一起。
- **数量越多，放越大的盘。** 零碎的去小盘。差不多多的不折腾。
- **分过区的盘最优先。** 给元件分了区，它就一直替你装满。给物质炮分好子弹的区，插进驱动器就自动填满。
- **没有要设置的。** 像存储元件一样插进驱动器就行。绿灯是收拾好了，橙灯是正在搬，红灯是电不够或者盘不够。
- **几台驱动器一起整理。** 一个网络有一张整理元件就够，别的驱动器各插一张便宜的副整理元件就能加入。两种都没插的不动。

![整理前：同一种东西散在几张盘上。整理后：每种只在一张盘上，越多的放越大的盘。](docs/images/moving-zh.png)

## 装什么

| | |
|---|---|
| 游戏 | Minecraft 1.20.1，Forge 47.1.3 或更新 |
| 别的版本 | [1.21.1 NeoForge](https://github.com/LazySlab/AE2-Defrag/tree/main)、[1.20.1 Fabric](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.20.1-fabric)、[1.19.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.19.2)、[1.18.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.18.2)、[1.7.10 GTNH](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.7.10) |
| 必装 | Applied Energistics 2 15.2.13 或更新，新版的还要一起装 GuideME |
| 选装 | **ExtendedAE** 或 **Expanded AE**：能做快得多的扩展整理元件 |

服务端和每个客户端都要装。随时可以卸：东西都在普通的存储元件里，消失的只有整理元件自己。

## 配方

- **整理元件**：ME IO端口、ME物品元件外壳、工程处理器、1k ME存储组件，随便摆。
- **副整理元件**，给别的驱动器用：ME物品元件外壳、工程处理器。
- **扩展整理元件**：整理元件加 Expanded AE 的拓充IO端口；没装这个模组，就用 ExtendedAE 的 ME扩展IO端口。原来装好的加速卡会跟过去。

| | 每 tick 搬 | 加速卡 |
|---|---|---|
| 整理元件 | 256 个 | 最多 3 张，每张翻一倍 |
| 扩展整理元件，只有 ExtendedAE | 2048 个 | 最多 5 张 |
| 扩展整理元件，有 Expanded AE | 4194304 个 | 最多 5 张 |

这是所有驱动器合起来的速度。一个网络里有几张时，最快的那张干活，其余的当副的用。Expanded AE 的急速卡两种都能插，一张快八倍。

每搬一个物品 1 AE，和 IO 端口一样；它管着的存储元件，按待机耗电的十倍收。再快也会给网络留够电，不会让网络停掉。

## 特别的元件

- 分过区的元件只放名单上的东西，而且最先放，装满为止。多出来的才去别的盘。
- MEGA 大宗物品存储元件和无限元件：该归它们的都存进去。只有填分区盘时会从大宗里拿，别的时候不往外拿。
- **没分区的空大宗元件**插进去，过几秒会自动分好区：选你数量最多的那种物品。网络里已经有别的大宗元件或者无限元件收着的不选，分区盘还放得下的也不选。想换随时可以去元件工作台改。
- AE2 Things 的 ME 磁盘驱动器（DISK）不限种类，排在最后：别的元件放不下的才归它。
- 装了溢出销毁卡的元件、存储总线后面的、便携元件，都不动。

## 服务器配置

`ae2defrag-server.toml`：

| 项 | 默认 | 意思 |
|---|---|---|
| `itemsPerTick` | 256 | 整理元件不插卡每 tick 搬几个。扩展的是它的 8 倍或 16384 倍 |
| `idlePowerFactor` | 10 | 管一张元件要多少电，按那张元件待机耗电的倍数算 |
| `partitionBulkCells` | true | 没分区的空大宗元件要不要自动分区 |

## 语言

简体中文、繁體中文、English、日本語、한국어、Русский、Українська、Deutsch、Français、Español、Português (Brasil)、Italiano。AE2 指南里的那一页有中文和英文。哪句别扭，欢迎指正。

## 开发

```bash
tools/gradle.sh build                           # 出包，在 build/libs/
tools/gradle.sh -PgameTests runGameTestServer   # 在真的服务器里跑测试
```

AE2 和别的模组从 Modrinth 下载，见 [build.gradle](build.gradle)。

## 许可证

[MIT](LICENSE)。AE2 和这里提到的别的模组都没有包含在内，它们各有各的许可证。
