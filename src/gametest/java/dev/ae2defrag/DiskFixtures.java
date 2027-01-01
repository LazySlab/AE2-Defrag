package dev.ae2defrag;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.ICellWorkbenchItem;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import com.gtnewhorizons.horizonqa.api.GameTestHelper;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

/** TileDrive declares even its fluid slots as item inventories. */
@SuppressWarnings({"rawtypes", "unchecked"})
final class DiskFixtures {
    private static final BaseActionSource US = new BaseActionSource();

    static void power(GameTestHelper h) {
        h.setBlock(2, 2, 2, AEApi.instance().definitions().blocks().creativeEnergyController().maybeBlock().get());
    }

    static TileDrive drive(GameTestHelper h, int x, ItemStack... stacks) { return driveAt(h, x, 2, stacks); }

    static TileDrive driveAt(GameTestHelper h, int x, int z, ItemStack... stacks) {
        h.setBlock(x, 2, z, AEApi.instance().definitions().blocks().drive().maybeBlock().get());
        var drive = h.assertTileEntityPresent(TileDrive.class, x, 2, z);
        for (int i = 0; i < stacks.length; i++) drive.setInventorySlotContents(i, stacks[i]);
        return drive;
    }

    static IMEMonitor<IAEItemStack> network(GameTestHelper h, TileDrive drive) {
        var node = drive.getProxy().getNode();
        h.assertTrue(node != null && node.isActive(), "Drive not active");
        IStorageGrid grid = node.getGrid().getCache(IStorageGrid.class);
        return grid.getItemInventory();
    }

    static ItemStack cell(IItemDefinition def) { return def.maybeStack(1).get(); }
    static ItemStack fluidCell() { return fluidCell("CELL1K"); }
    static ItemStack fluidCell(String name) {
        String id = switch (name) {
            case "CELL1K" -> "fluid_storage1";
            case "CELL64K" -> "fluid_storage64";
            case "CELL64KM" -> "multi_fluid_storage64";
            case "ARTIFICIAL_UNIVERSE_CELL" -> "fluid_storage.Universe";
            default -> throw new IllegalArgumentException(name);
        };
        var item = GameRegistry.findItem("ae2fc", id);
        if (item == null) throw new AssertionError("Missing ae2fc:" + id);
        return new ItemStack(item);
    }

    static IAEItemStack cobble() { return AEItemStack.create(new ItemStack(Blocks.cobblestone)); }
    static IAEFluidStack water() { return AEFluidStack.create(new FluidStack(FluidRegistry.WATER, 1)); }

    static void upgrade(ItemStack stack, IItemDefinition card) {
        var upgrades = ((ICellWorkbenchItem) stack.getItem()).getUpgradesInventory(stack);
        for (int i = 0; i < upgrades.getSizeInventory(); i++) if (upgrades.getStackInSlot(i) == null) {
            upgrades.setInventorySlotContents(i, cell(card));
            return;
        }
        throw new AssertionError("No free upgrade slot");
    }

    static void partition(ItemStack stack, IAEStack<?>... kinds) {
        var list = ((ICellWorkbenchItem) stack.getItem()).getConfigAEInventory(stack);
        for (int i = 0; i < kinds.length; i++) list.putAEStackInSlot(i, kinds[i].copy());
    }

    static IMEInventoryHandler<?> open(ItemStack stack, IAEStack<?> kind) {
        return AEApi.instance().registries().cell().getHandler(stack).getCellInventory(stack, null, kind.getStackType());
    }

    static long size(IAEStack<?> stack) { return stack == null ? 0 : stack.getStackSize(); }

    static long insert(IMEInventory inv, IAEStack<?> kind, long amount, Actionable mode) {
        return amount - size(inv.injectItems(kind.copy().setStackSize(amount), mode, US));
    }

    static long extract(IMEInventory inv, IAEStack<?> kind, long amount, Actionable mode) {
        return size(inv.extractItems(kind.copy().setStackSize(amount), mode, US));
    }

    static ItemStack filled(ItemStack stack, IAEStack<?> kind, long amount) {
        long accepted = insert(open(stack, kind), kind, amount, Actionable.MODULATE);
        if (accepted != amount) throw new AssertionError("Cell accepted " + accepted + " of " + amount);
        return stack;
    }

    /** Read a detached stack, not the drive's working copy. */
    static long stored(ItemStack stack, IAEStack<?> kind) {
        return extract(open(stack.copy(), kind), kind, Long.MAX_VALUE, Actionable.SIMULATE);
    }

    static long mounted(TileDrive drive, int slot, IAEStack<?> kind) {
        var way = drive.getCellInvBySlot(slot);
        return way == null ? -1 : extract(way, kind, Long.MAX_VALUE, Actionable.SIMULATE);
    }
}
