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
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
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
    /** Made of eight acceleration cards, and worth as much as three in a row. Only there with Expanded AE. */
    static @Nullable Item greaterCard;
    /** A little more than it takes until the next one. After that it is no longer in a drive that works. */
    private static final int STATUS_LASTS = 60;

    /** What it is doing, for the tooltip, the color of its light, and when that was. */
    record Status(Component text, int color, long time) {
        static final Codec<Status> CODEC = RecordCodecBuilder.create(all -> all.group(
                ComponentSerialization.CODEC.fieldOf("text").forGetter(Status::text),
                Codec.INT.optionalFieldOf("color", 0).forGetter(Status::color), // Not there in the first worlds.
                Codec.LONG.fieldOf("time").forGetter(Status::time)).apply(all, Status::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Status> STREAM_CODEC = StreamCodec.composite(
                ComponentSerialization.STREAM_CODEC, Status::text, ByteBufCodecs.INT, Status::color, ByteBufCodecs.VAR_LONG, Status::time, Status::new);

        /** Nothing if it is not at work. */
        static @Nullable Status of(ItemStack stack, @Nullable Level level) {
            var status = stack.get(AE2Defrag.STATUS);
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

        @Override public IUpgradeInventory getUpgrades(ItemStack stack) { return UpgradeInventories.forItem(stack, slots); }
        @Override public FuzzyMode getFuzzyMode(ItemStack stack) { return FuzzyMode.IGNORE_ALL; }
        @Override public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {}
        @Override String use() { return "item.ae2defrag.defrag_cell.use"; }

        @Override
        long speed(ItemStack stack) {
            var cards = getUpgrades(stack);
            int doubled = cards.getInstalledUpgrades(AEItems.SPEED_CARD) + (greaterCard == null ? 0 : 3 * cards.getInstalledUpgrades(greaterCard));
            return Math.min(FASTEST, (long) AE2Defrag.SPEED.get() * times << doubled);
        }
    }

    DefragCell(Properties properties) { super(properties.stacksTo(1)); }

    /** What it moves per tick. Nothing if it is a secondary one. */
    long speed(ItemStack stack) { return 0; }
    /** What it is good for. */
    String use() { return "item.ae2defrag.secondary_defrag_cell.use"; }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var status = Status.of(stack, context.level());
        lines.add(status != null ? status.text : Component.translatable(use()).withStyle(ChatFormatting.GRAY));
    }

    /** Out of the drive it is like any other again. */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide && stack.has(AE2Defrag.STATUS)) stack.remove(AE2Defrag.STATUS);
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
            stack.set(AE2Defrag.STATUS, new Status(text, light.getStateColor(), time));
            boolean changed = this.light != light;
            this.light = light;
            return changed;
        }

        @Override public CellState getStatus() { return light; }
        @Override public double getIdleDrain() { return 0; } // Depends on the disks around it, so the service sees to that.
        @Override public boolean canFitInsideCell() { return true; }
        @Override public void persist() {}
        @Override public Component getDescription() { return stack.getHoverName(); }
    }
}
