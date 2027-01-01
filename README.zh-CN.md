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
| 游戏 | Minecraft 1.7.10，Forge 10.13.4.1614，为 GT New Horizons 2.9 做的 |
| 别的版本 | [1.21.1 NeoForge](https://github.com/LazySlab/AE2-Defrag/tree/main)、[1.20.1 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.20.1)、[1.20.1 Fabric](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.20.1-fabric)、[1.19.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.19.2)、[1.18.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.18.2) |
| 必装 | GTNH 版 Applied Energistics 2，rv3-beta-1104-GTNH 或更新（GTNH 2.9.3 带的就是）。原版 rv3 和 GTNH 2.8 的都不行 |
| 选装 | AE2 Fluid Crafting 的流体元件 |

服务端和每个客户端都要装。随时可以卸：东西都在普通的存储元件里，消失的只有整理元件自己。

## 配方

- **整理元件**：ME-IO端口、ME存储外壳、工程处理器、1k-ME存储组件，随便摆。
- **副整理元件**，给别的驱动器用：ME存储外壳、工程处理器。

不插卡每 tick 搬 256 个。在元件工作台里最多插 3 张卡，倍数和 ME-IO端口一样，可以混着插：

| 卡 | 1 张 | 2 张 | 3 张 |
|---|---|---|---|
| 加速卡 | ×2 | ×4 | ×8 |
| 超级加速卡 | ×16 | ×128 | ×1024 |
| 超光速加速卡 | ×131072 | ×8388608 | ×536870912 |

这是所有驱动器合起来的速度。一个网络里有几张时，最快的那张干活，其余的当副的用。

每搬一个物品或一桶流体 1 AE，和 IO 端口一样；它管着的存储元件，按待机耗电的十倍收。再快也会给网络留够电，不会让网络停掉。

## 特别的元件

- 分过区的元件只放名单上的东西，而且最先放，装满为止。多出来的才去别的盘。
- 数字奇点、人工寰宇和流体元件都认。
- 装了溢出销毁卡的、限定了数量的、存储总线后面的、便携元件，都不动。
- ME存储整理器干活的时候，它停手等着。

## 服务器配置

`config/ae2defrag.cfg`：

| 项 | 默认 | 意思 |
|---|---|---|
| `itemsPerTick` | 256 | 整理元件不插卡每 tick 搬几个 |
| `idlePowerFactor` | 10 | 管一张元件要多少电，按那张元件待机耗电的倍数算 |

## 语言

简体中文、繁體中文、English、日本語、한국어、Русский、Українська、Deutsch、Français、Español、Português (Brasil)、Italiano。哪句别扭，欢迎指正。

## 开发

```bash
tools/gradle.sh build      # 出包，在 build/libs/，第一次要 ONLINE=1
tools/gradle.sh checkAll   # 再在真的服务器里跑测试
```

AE2 从 GTNH 的 Maven 下载，见 [dependencies.gradle](dependencies.gradle)。

## 许可证

[MIT](LICENSE)。AE2 和这里提到的别的模组都没有包含在内，它们各有各的许可证。
