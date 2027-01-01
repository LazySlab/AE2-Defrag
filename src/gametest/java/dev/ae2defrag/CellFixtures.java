package dev.ae2defrag;

import static dev.ae2defrag.DiskFixtures.*;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.gtnewhorizons.horizonqa.api.GameTestHelper;

import appeng.api.AEApi;
import appeng.api.definitions.IItemDefinition;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.tile.networking.TileEnergyCell;
import appeng.tile.storage.TileDrive;
import appeng.util.IterationCounter;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraftforge.event.world.ChunkDataEvent;

final class CellFixtures {
    static final IAEItemStack COBBLE = cobble(), DIRT = AEItemStack.create(new ItemStack(Blocks.dirt)), SAND = AEItemStack.create(new ItemStack(Blocks.sand));

    static ItemStack mainWith(IItemDefinition... cards) {
        var stack = new ItemStack(AE2Defrag.CELL);
        var upgrades = AE2Defrag.CELL.getUpgradesInventory(stack);
        for (int i = 0; i < cards.length; i++) upgrades.setInventorySlotContents(i, cell(cards[i]));
        upgrades.markDirty();
        return stack;
    }

    static ItemStack main(int count) {
        var cards = new IItemDefinition[count];
        Arrays.fill(cards, AEApi.instance().definitions().materials().cardSpeed());
        return mainWith(cards);
    }

    static ItemStack secondary() { return new ItemStack(AE2Defrag.SECONDARY_CELL); }

    static ItemStack craft(GameTestHelper h, IItemDefinition... parts) {
        var grid = new InventoryCrafting(new Container() {
            @Override public boolean canInteractWith(EntityPlayer player) { return false; }
        }, 2, 2);
        for (int i = 0; i < parts.length; i++) grid.setInventorySlotContents(i, cell(parts[i]));
        return CraftingManager.getInstance().findMatchingRecipe(grid, h.getWorld());
    }

    static TileEnergyCell battery(GameTestHelper h) {
        h.setBlock(2, 2, 2, AEApi.instance().definitions().blocks().energyCell().maybeBlock().get());
        return h.assertTileEntityPresent(TileEnergyCell.class, 2, 2, 2);
    }

    static void status(GameTestHelper h, TileDrive drive, int slot, int light, String text) {
        var shown = DefragCell.Status.of(drive.getStackInSlot(slot), h.getWorld());
        h.assertNotNull(shown, "No status in slot " + slot);
        h.assertEquals("gui.ae2defrag." + text, shown.text(), "Status in slot " + slot);
        h.assertEquals(light, drive.getCellStatus(slot), "Light in slot " + slot);
    }

    /** The network monitor may lag behind. Count what is actually in the mounted cells. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Map<IAEStack<?>, Long> all(List<TileDrive> drives, boolean countDisks) {
        var totals = new HashMap<IAEStack<?>, Long>();
        for (var drive : drives) for (int slot = 0; slot < drive.getCellCount(); slot++) {
            var stack = drive.getStackInSlot(slot);
            if (stack == null || stack.getItem() instanceof DefragCell) continue;
            IMEInventory inv = drive.getCellInvBySlot(slot);
            var list = (IItemList<IAEStack>) inv.getAvailableItems(inv.getStackType().createPrimitiveList(), IterationCounter.fetchNewId());
            for (IAEStack kind : list) totals.merge(kind, countDisks ? 1L : kind.getStackSize(), Long::sum);
        }
        return totals;
    }

    /** Read the serialized drive, not its live inventory: the latter could already have changed by the time we check. */
    public static final class Saves {
        private final TileDrive[] drives;
        final long[] counts = {-1, -1};
        final int[] writes = new int[2];

        Saves(TileDrive one, TileDrive two) { drives = new TileDrive[] {one, two}; }

        @SubscribeEvent
        public void saved(ChunkDataEvent.Save event) {
            if (event.world != drives[0].getWorldObj()) return;
            for (int i = 0; i < drives.length; i++) {
                var drive = drives[i];
                if (event.getChunk().xPosition != drive.xCoord >> 4 || event.getChunk().zPosition != drive.zCoord >> 4) continue;
                var tiles = event.getData().getCompoundTag("Level").getTagList("TileEntities", 10);
                for (int j = 0; j < tiles.tagCount(); j++) {
                    var tile = tiles.getCompoundTagAt(j);
                    if (tile.getInteger("x") != drive.xCoord || tile.getInteger("y") != drive.yCoord || tile.getInteger("z") != drive.zCoord) continue;
                    var disk = ItemStack.loadItemStackFromNBT(tile.getCompoundTag("inv").getCompoundTag("item0"));
                    counts[i] = stored(disk, COBBLE);
                    writes[i]++;
                }
            }
        }
    }
}
