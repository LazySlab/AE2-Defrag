package dev.ae2defrag;

import java.util.List;

import appeng.api.config.FuzzyMode;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellHandler;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.core.definitions.AEItems;
import appeng.util.ConfigInventory;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Goes into a slot of a drive like a disk. {@link DefragService} finds it there and does the work. By itself it is a secondary one, that
 * only says that this drive belongs to the others. It takes a {@link Main} somewhere on the network.
 */
public class DefragCell extends Item {
    /** With thousandths of a bucket it still has to fit into a long. */
    private static final long FASTEST = 1L << 40;
    /** A little more than it takes until the next one. After that it is no longer in a drive that works. */
    private static final int STATUS_LASTS = 60;

    /** What it is doing, for the tooltip, the color of its light, and when that was. */
    record Status(Component text, int color, long time) {
        private static final String TAG = "ae2defrag_status";

        void writeTo(ItemStack stack) {
            var tag = new CompoundTag();
            tag.putString("text", Component.Serializer.toJson(text));
            tag.putInt("color", color);
            tag.putLong("time", time);
            stack.addTagElement(TAG, tag);
        }

        static void removeFrom(ItemStack stack) { stack.removeTagKey(TAG); }

        static @Nullable Status last(ItemStack stack) {
            var tag = stack.getTagElement(TAG);
            var text = tag == null ? null : Component.Serializer.fromJson(tag.getString("text"));
            return text == null ? null : new Status(text, tag.getInt("color"), tag.getLong("time"));
        }

        /** Nothing if it is not at work. */
        static @Nullable Status of(ItemStack stack, @Nullable Level level) {
            var status = last(stack);
            return status != null && level != null && Math.abs(level.getGameTime() - status.time) < STATUS_LASTS ? status : null;
        }
    }

    /** The one that does the work, for all drives. Only here the acceleration cards count. */
    public static final class Main extends DefragCell implements ICellWorkbenchItem {
        /** How many times the speed in the config, and how many cards go in. */
        final int times, slots;

        Main(Properties properties, int times, int slots) {
            super(properties);
            this.times = times;
            this.slots = slots;
        }

        @Override public boolean isEditable(ItemStack stack) { return true; }
        @Override public ConfigInventory getConfigInventory(ItemStack stack) { return ConfigInventory.configTypes(0, () -> {}); }
        @Override public IUpgradeInventory getUpgrades(ItemStack stack) { return UpgradeInventories.forItem(stack, slots); }
        @Override public FuzzyMode getFuzzyMode(ItemStack stack) { return FuzzyMode.IGNORE_ALL; }
        @Override public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {}
        @Override String use() { return "item.ae2defrag.defrag_cell.use"; }

        @Override
        long speed(ItemStack stack) {
            var cards = getUpgrades(stack);
            int doubled = cards.getInstalledUpgrades(AEItems.SPEED_CARD);
            return Math.min(FASTEST, (long) AE2Defrag.SPEED.get() * times << doubled);
        }
    }

    DefragCell(Properties properties) { super(properties.stacksTo(1)); }

    /** What it moves per tick. Nothing if it is a secondary one. */
    long speed(ItemStack stack) { return 0; }
    /** What it is good for. */
    String use() { return "item.ae2defrag.secondary_defrag_cell.use"; }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> lines, TooltipFlag flag) {
        var status = Status.of(stack, level);
        lines.add(status != null ? status.text : new TranslatableComponent(use()).withStyle(ChatFormatting.GRAY));
    }

    /** Out of the drive it is like any other again. */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide) Status.removeFrom(stack);
    }

    static final ICellHandler HANDLER = new ICellHandler() {
        @Override public boolean isCell(ItemStack stack) { return stack.getItem() instanceof DefragCell; }
        @Override public @Nullable StorageCell getCellInventory(ItemStack stack, @Nullable ISaveProvider host) { return stack.getItem() instanceof DefragCell cell ? new Inserted(cell, stack) : null; }
    };

    /** What the drive takes for a disk. It holds nothing and lets nothing in, but its light tells how things are. */
    static final class Inserted implements StorageCell {
        private final DefragCell cell;
        private final ItemStack stack;
        private CellState light = CellState.EMPTY;

        private Inserted(DefragCell cell, ItemStack stack) {
            this.cell = cell;
            this.stack = stack;
        }

        long speed() { return cell.speed(stack); }

        /** Returns whether the light has changed. */
        boolean show(CellState light, Component text, long time) {
            new Status(text, light.getStateColor(), time).writeTo(stack);
            boolean changed = this.light != light;
            this.light = light;
            return changed;
        }

        @Override public CellState getStatus() { return light; }
        @Override public double getIdleDrain() { return 0; } // Depends on the disks around it, so the service sees to that.
        @Override public void persist() {}
        @Override public Component getDescription() { return stack.getHoverName(); }
    }
}
