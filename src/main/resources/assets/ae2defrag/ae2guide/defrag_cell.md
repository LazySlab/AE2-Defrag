---
navigation:
  parent: ae2:items-blocks-machines/items-blocks-machines-index.md
  title: Defrag Cell
  icon: ae2defrag:defrag_cell
  position: 415
categories:
- tools
item_ids:
- ae2defrag:defrag_cell
- ae2defrag:extended_defrag_cell
- ae2defrag:secondary_defrag_cell
---

# The Defrag Cell

<ItemImage id="ae2defrag:defrag_cell" scale="4" />

Put it into a slot of an <ItemLink id="ae2:drive" />, like a [storage cell](ae2:items-blocks-machines/storage_cells.md).
From then on it keeps the cells in that drive in order: every kind of item is on one cell only, and the more there is
of something, the bigger the cell it goes to.

## Several Drives

<ItemImage id="ae2defrag:secondary_defrag_cell" scale="4" />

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

*   [Partitioned](ae2:items-blocks-machines/cell_workbench.md) cells only get what is on their list, before all others, until they are
full. So a <ItemLink id="ae2:matter_cannon" /> that is partitioned for its ammunition gets loaded in the drive.
*   MEGA bulk cells and infinity cells get what they are for. Only partitioned cells are filled from a bulk cell.
*   An empty bulk cell without a partition gets one after a few seconds, for the item there is most of. What another bulk cell, an
infinity cell or a partitioned cell with space left takes does not count.
*   The DISKs of AE2 Things take any number of types, so they come last: they get what the other cells have no space for. Once all
is in order, it only sees to them every ten minutes or so, to go easy on the hard drive.
*   Cells with an <ItemLink id="ae2:void_card" /> are left alone.

## Upgrades

In a <ItemLink id="ae2:cell_workbench" /> it takes up to three <ItemLink id="ae2:speed_card" />. It moves 256 items per tick, and
every one of them doubles that. The greater acceleration cards of Expanded AE fit as well, each makes it eight times as fast.

## Recipe

<RecipeFor id="ae2defrag:defrag_cell" />

<RecipeFor id="ae2defrag:secondary_defrag_cell" />

## The Extended Defrag Cell

<ItemImage id="ae2defrag:extended_defrag_cell" scale="4" />

The same, only faster, and it takes up to five acceleration cards. Made from a defrag cell and a faster IO port. The
cards in the old cell go over into the new one.

*   With ExtendedAE alone: its ME Extended IO Port, 2048 items per tick
*   With Expanded AE: the IO port of that mod, 4194304 items per tick

With less power it is slower. It always leaves the network enough for a second.

<RecipeFor id="ae2defrag:extended_defrag_cell" fallbackText="Needs ExtendedAE or Expanded AE." />
