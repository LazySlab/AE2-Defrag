---
navigation:
  parent: ae2:features/me-network/storage-cells.md
  title: Defrag Cell
  icon: ae2defrag:defrag_cell
  position: 415
categories:
- Storage Cells/Storage Cells
item_ids:
- ae2defrag:defrag_cell
- ae2defrag:secondary_defrag_cell
---

# The Defrag Cell

中文说明在下面。

<ItemGrid>
  <ItemIcon id="ae2defrag:defrag_cell" />
</ItemGrid>

Put it into a slot of an <ItemLink id="ae2:drive" />, like a storage cell.
From then on it keeps the cells in that drive in order: every kind of item is on one cell only, and the more there is
of something, the bigger the cell it goes to.

## Several Drives

<ItemGrid>
  <ItemIcon id="ae2defrag:secondary_defrag_cell" />
</ItemGrid>

One defrag cell is enough for a network. Put a secondary defrag cell into every other drive it should look after. All
these drives are sorted together, as fast as the defrag cell can. A drive with neither is left alone.

The secondary one does nothing by itself, and takes no cards. If there are several defrag cells on a network, the fastest
does the work, and the others count as secondary.

## What It Shows

*   Green: all in order
*   Orange: moving things
*   Red: not enough power, not enough cells, or no defrag cell on the network

## What It Costs

*   1 AE for every item it moves, like an <ItemLink id="ae2:io_port" />
*   Ten times the idle power of every cell it looks after

## Cells With Rules Of Their Own

*   Partitioned cells only get what is on their list, before all others, until they are full. So a matter cannon that is partitioned
for its ammunition gets loaded in the drive.
*   MEGA bulk cells and infinity cells with an overflow destruction card get what they are for. Only partitioned cells are filled from
a bulk cell.
*   An empty bulk cell without a partition gets one after a few seconds, for the item there is most of. What another bulk cell, an
infinity cell or a partitioned cell with space left takes does not count.
*   The DISKs of AE2 Things take any number of types, so they come last: they get what the other cells have no space for. Once all
is in order, it only sees to them every ten minutes or so, to go easy on the hard drive.
*   Ordinary cells with an <ItemLink id="ae2:void_card" /> are left alone.

## Upgrades

In a <ItemLink id="ae2:cell_workbench" /> it takes up to three <ItemLink id="ae2:speed_card" />. It moves 256 items per tick, and
every one of them doubles that.

## Recipe

<RecipeFor id="ae2defrag:defrag_cell" />

<RecipeFor id="ae2defrag:secondary_defrag_cell" />

# 整理元件

<ItemGrid>
  <ItemIcon id="ae2defrag:defrag_cell" />
</ItemGrid>

把它像存储元件一样插进 <ItemLink id="ae2:drive" /> 的一格里，它就一直把这台驱动器里的元件收拾整齐：同一种东西只放在一张元件上，数量越多的放越大的元件。

## 多台驱动器

<ItemGrid>
  <ItemIcon id="ae2defrag:secondary_defrag_cell" />
</ItemGrid>

一个网络有一张整理元件就够。别的驱动器想一起整理，各插一张副整理元件，速度都看整理元件的。两种都没插的不动。

副整理元件自己不干活，也不能装卡。网络里有几张整理元件时，最快的那张干活，其余的当副的用。

## 灯的颜色

*   绿：收拾好了
*   橙：正在搬
*   红：电不够、元件不够，或者网络里没有整理元件

## 花费

*   每搬一个物品 1 AE，和 <ItemLink id="ae2:io_port" /> 一样
*   它管着的每张元件，按待机耗电的十倍收

## 特别的元件

*   分过区的元件只放名单上的东西，而且最先放，装满为止。所以给物质炮分好子弹的区，插进驱动器就会填满。
*   MEGA 大宗物品存储元件和装了虚空卡的无限元件：该归它们的都存进去。只有填分区盘时会从大宗里拿。
*   没分区的空大宗元件，过几秒会自动分好区，选数量最多的那种物品。别的大宗元件、无限元件已经收着的，和分区盘还放得下的，都不选。
*   AE2 Things 的 ME 磁盘驱动器（DISK）不限种类，排在最后：别的元件放不下的才归它。收拾好以后，它的零头大约十分钟收一次，免得老写硬盘。
*   装了 <ItemLink id="ae2:void_card" /> 的普通元件不动。

## 升级

每 tick 搬 256 个物品。在 <ItemLink id="ae2:cell_workbench" /> 里最多装三张 <ItemLink id="ae2:speed_card" />，每多一张翻一倍。
