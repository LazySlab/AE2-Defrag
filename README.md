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
| Game | Minecraft 1.20.1, Forge 47.1.3 or newer |
| Other versions | [1.21.1 NeoForge](https://github.com/LazySlab/AE2-Defrag/tree/main), [1.20.1 Fabric](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.20.1-fabric), [1.19.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.19.2), [1.18.2 Forge](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.18.2), [1.7.10 GTNH](https://github.com/LazySlab/AE2-Defrag/tree/mc/1.7.10) |
| Required | Applied Energistics 2 15.2.13 or newer, with the GuideME it may ask for |
| Optional | **ExtendedAE** or **Expanded AE** for the Extended Defrag Cell, which is a lot faster |

Install it on the server and on every client. You can remove it at any time: your items are in ordinary storage cells, only the Defrag Cell itself disappears.

## Recipes

- **Defrag Cell:** ME IO Port, ME Item Cell Housing, Engineering Processor and 1k ME Storage Component, in any arrangement.
- **Secondary Defrag Cell**, for every other drive: ME Item Cell Housing and Engineering Processor.
- **Extended Defrag Cell:** Defrag Cell and the Expanded IO Port of Expanded AE. Without that mod, the ME Extended IO Port of ExtendedAE. The acceleration cards in the old cell are kept.

| | Items per tick | Acceleration Cards |
|---|---|---|
| Defrag Cell | 256 | up to 3, each doubles it |
| Extended Defrag Cell with ExtendedAE | 2,048 | up to 5 |
| Extended Defrag Cell with Expanded AE | 4,194,304 | up to 5 |

That is for all drives together. With several of them on a network the fastest does the work, and the others count as secondary. The Greater Acceleration Card of Expanded AE fits into both, and makes them eight times as fast.

It takes 1 AE for every item it moves, like an IO Port, and ten times the idle power of the cells it looks after. It always leaves the network enough power to stay online.

## Cells with rules of their own

- Partitioned cells only get what is on their list, and they get it before all others, until they are full. What is too much for them goes to the other cells.
- MEGA bulk cells and infinity cells get what they are made for. Partitioned cells are filled from a bulk cell too, apart from that nothing is taken out.
- An **empty bulk cell without a partition** gets one a few seconds after you put it in: for the item you have most of. It skips what another bulk cell or an infinity cell on the network has or takes already, and what partitioned cells still have space for. You can change it at a Cell Workbench at any time.
- The **DISKs** of AE2 Things take any number of types, so they come last: they get what the other cells have no space for.
- Cells with an Overflow Destruction Card, storage buses and portable cells are left alone.

## Server config

`ae2defrag-server.toml`:

| Key | Default | Meaning |
|---|---|---|
| `itemsPerTick` | 256 | Speed of a Defrag Cell without cards. The extended one does 8 or 16384 times as many |
| `idlePowerFactor` | 10 | What it takes to look after a cell, as a multiple of that cell's idle power |
| `partitionBulkCells` | true | Whether empty bulk cells without a partition get one |

## Languages

English, 简体中文, 繁體中文, 日本語, 한국어, Русский, Українська, Deutsch, Français, Español, Português (Brasil), Italiano. The page in the AE2 guide is in English and Chinese. Corrections are welcome.

## For developers

```bash
tools/gradle.sh build                           # the jar ends up in build/libs/
tools/gradle.sh -PgameTests runGameTestServer   # the tests in a real server
```

AE2 and the other mods come from Modrinth, see [build.gradle](build.gradle).

## License

[MIT](LICENSE). AE2 and the other mods mentioned here are not included, and have licenses of their own.
