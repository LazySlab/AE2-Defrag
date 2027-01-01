**English** | [简体中文](README.zh-CN.md)

<img src="src/main/resources/logo.png" width="128" align="right" alt="">

# AE2 Defrag

**Put one Defrag Cell into an ME Drive, and your storage cells stay in order. All by itself.** An unofficial addon for [Applied Energistics 2](https://www.curseforge.com/minecraft/mc-mods/applied-energistics-2).

- **Every type on one cell.** Whatever is spread over several cells is put together again.
- **The big piles on the big cells.** The odds and ends go to the small ones. Things that are about equal stay where they are.
- **Your partitions come first.** A cell that is partitioned for something is kept full of it. Partition a Matter Cannon for your ammunition, put it into the drive, and it gets loaded.
- **Nothing to set up.** Put it into a slot of the drive, like any storage cell. Green light: all in order. Orange: moving things. Red: not enough power, or not enough cells.
- **Several drives work as one.** One Defrag Cell is enough for a network. Put a cheap Secondary Defrag Cell into every other drive it should look after. A drive with neither is left alone.

![Before: the same items on several cells. After: every item on one cell, the big piles on the big cells.](docs/images/moving-en.png)

## What to install

| | |
|---|---|
| Game | Minecraft 1.7.10, Forge 10.13.4.1614, made for GT New Horizons 2.9 |
| Other versions | [1.21.1 NeoForge](https://github.com/LazySlab/AE2-Defrag/tree/main), [1.20.1 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.20.1), [1.20.1 Fabric](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.20.1-fabric), [1.19.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.19.2), [1.18.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.18.2) |
| Required | The GTNH version of Applied Energistics 2, rv3-beta-1104-GTNH or newer, as in GTNH 2.9.3. Neither the original rv3 nor the one in GTNH 2.8 will do |
| Optional | AE2 Fluid Crafting for its fluid cells |

Install it on the server and on every client. You can remove it at any time: your items are in ordinary storage cells, only the Defrag Cell itself disappears.

## Recipes

- **Defrag Cell:** ME IO Port, ME Storage Housing, Engineering Processor and 1k ME Storage Component, in any arrangement.
- **Secondary Defrag Cell**, for every other drive: ME Storage Housing and Engineering Processor.

Without cards it moves 256 items per tick. It takes up to 3 cards in a Cell Workbench, in any mix, and they count as much as in an ME IO Port:

| Cards | 1 | 2 | 3 |
|---|---|---|---|
| Acceleration | ×2 | ×4 | ×8 |
| Hyper-Acceleration | ×16 | ×128 | ×1024 |
| Superluminal Acceleration | ×131072 | ×8388608 | ×536870912 |

That is for all drives together. With several of them on a network the fastest does the work, and the others count as secondary.

It takes 1 AE for every item or bucket it moves, like an IO Port, and ten times the idle power of the cells it looks after. It always leaves the network enough power to stay online.

## Cells with rules of their own

- Partitioned cells only get what is on their list, and they get it before all others, until they are full. What is too much for them goes to the other cells.
- Digital Singularity, Artificial Universe and fluid cells are kept in order too.
- Cells with an Overflow Void Card or a set limit, storage buses and portable cells are left alone.
- While the ME Storage Reshuffle is at work, it waits.

## Server config

`config/ae2defrag.cfg`:

| Key | Default | Meaning |
|---|---|---|
| `itemsPerTick` | 256 | Speed of a Defrag Cell without cards |
| `idlePowerFactor` | 10 | What it takes to look after a cell, as a multiple of that cell's idle power |

## Languages

English, 简体中文, 繁體中文, 日本語, 한국어, Русский, Українська, Deutsch, Français, Español, Português (Brasil), Italiano. Corrections are welcome.

## For developers

```bash
tools/gradle.sh build      # the jar ends up in build/libs/, the first time with ONLINE=1
tools/gradle.sh checkAll   # and the tests in a real server
```

AE2 comes from the Maven of GTNH, see [dependencies.gradle](dependencies.gradle).

## License

[MIT](LICENSE). AE2 and the other mods mentioned here are not included, and have licenses of their own.
