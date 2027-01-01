package dev.ae2defrag;

import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.config.Upgrades;
import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.ICellHandler;
import appeng.api.storage.ICellWorkbenchItem;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.client.texture.ExtraBlockTextures;
import appeng.core.sync.GuiBridge;
import appeng.items.contents.CellUpgrades;
import appeng.tile.inventory.IAEStackInventory;
import appeng.util.Platform;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

/**
 * Goes into a slot of a drive like a disk. {@link DefragService} finds it there and does the work. By itself it is a secondary one, that
 * only says that this drive belongs to the others. It takes a {@link Main} somewhere on the network.
 */
public class DefragCell extends Item {
    /** With a thousand of them to a bucket it still has to fit into a long. */
    private static final long FASTEST = 1L << 40;
    /** A little more than it takes until the next one. After that it is no longer in a drive that works. */
    private static final int STATUS_LASTS = 60;

    /** The lights of a drive, by the numbers AE2 has for them. A drive draws a slot without a light like an empty one. */
    static final int NO_LIGHT = 0, GREEN = 1, ORANGE = 3, RED = 4;
    private static final int[] COLORS = {0x083A42, 0x00FF00, 0x00AAFF, 0xFFAA00, 0xFF0000};

    /** What it is doing, for the tooltip, its light, and when that was. The client puts it into words, only that one knows the language. */
    record Status(String text, @Nullable IAEStack<?> kind, long number, int light, long time) {
        private static final String TAG = "ae2defrag_status";

        void writeTo(ItemStack stack) {
            var tag = new NBTTagCompound();
            tag.setString("text", text);
            if (kind != null) tag.setTag("kind", kind.toNBTGeneric());
            tag.setLong("number", number);
            tag.setInteger("light", light);
            tag.setLong("time", time);
            stack.setTagInfo(TAG, tag);
        }

        static void removeFrom(ItemStack stack) {
            if (!stack.hasTagCompound() || !stack.getTagCompound().hasKey(TAG)) return;
            stack.getTagCompound().removeTag(TAG);
            if (stack.getTagCompound().hasNoTags()) stack.setTagCompound(null);
        }

        static @Nullable Status last(ItemStack stack) {
            if (!stack.hasTagCompound() || !stack.getTagCompound().hasKey(TAG)) return null;
            var tag = stack.getTagCompound().getCompoundTag(TAG);
            return new Status(tag.getString("text"), IAEStack.fromNBTGeneric(tag.getCompoundTag("kind")), tag.getLong("number"), tag.getInteger("light"), tag.getLong("time"));
        }

        /** Nothing if it is not at work. */
        static @Nullable Status of(ItemStack stack, @Nullable World world) {
            var status = last(stack);
            return status != null && world != null && Math.abs(world.getTotalWorldTime() - status.time) < STATUS_LASTS ? status : null;
        }

        @SideOnly(Side.CLIENT)
        String words() {
            return kind == null ? StatCollector.translateToLocalFormatted(text, number) : StatCollector.translateToLocalFormatted(text, kind.getLocalizedName(), number);
        }
    }

    /** The one that does the work, for all drives. Only here the acceleration cards count. */
    public static final class Main extends DefragCell implements ICellWorkbenchItem {
        static final int CARDS = 3;

        Main(String name) { super(name); }

        @Override public boolean isEditable(ItemStack stack) { return true; }
        @Override public IInventory getUpgradesInventory(ItemStack stack) { return new CellUpgrades(stack, CARDS); }
        /** The workbench wants to have one. Whatever is put there is forgotten. */
        @Override public IAEStackInventory getConfigAEInventory(ItemStack stack) { return new IAEStackInventory(null, 63); }
        @Override public FuzzyMode getFuzzyMode(ItemStack stack) { return FuzzyMode.IGNORE_ALL; }
        @Override public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {}
        @Override String use() { return "item.ae2defrag.defrag_cell.use"; }

        /** Each kind of card does what it does in an IO port. */
        @Override
        long speed(ItemStack stack) {
            var cards = new CellUpgrades(stack, CARDS);
            int fast = cards.getInstalledUpgrades(Upgrades.SUPERSPEED), fastest = cards.getInstalledUpgrades(Upgrades.SUPERLUMINALSPEED);
            int doubled = cards.getInstalledUpgrades(Upgrades.SPEED) + (fast == 0 ? 0 : 1 + 3 * fast) + (fastest == 0 ? 0 : 11 + 6 * fastest);
            return doubled >= 39 ? FASTEST : Math.min(FASTEST, (long) AE2Defrag.speed << doubled);
        }
    }

    private final String name;
    @SideOnly(Side.CLIENT) private IIcon light;

    DefragCell(String name) {
        this.name = name;
        setMaxStackSize(1);
        setUnlocalizedName(AE2Defrag.ID + "." + name);
    }

    /** What it moves per tick. Nothing if it is a secondary one. */
    long speed(ItemStack stack) { return 0; }
    /** What it is good for. */
    String use() { return "item.ae2defrag.secondary_defrag_cell.use"; }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
        var status = Status.of(stack, player == null ? null : player.worldObj);
        lines.add(status != null ? status.words() : EnumChatFormatting.GRAY + StatCollector.translateToLocal(use()));
    }

    /** Out of the drive it is like any other again. */
    @Override
    public void onUpdate(ItemStack stack, World world, Entity entity, int slot, boolean held) {
        if (!world.isRemote) Status.removeFrom(stack);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister icons) {
        itemIcon = icons.registerIcon(AE2Defrag.ID + ":" + name);
        light = icons.registerIcon(AE2Defrag.ID + ":light");
    }

    @Override @SideOnly(Side.CLIENT) public boolean requiresMultipleRenderPasses() { return true; }
    @Override @SideOnly(Side.CLIENT) public IIcon getIconFromDamageForRenderPass(int damage, int pass) { return pass == 0 ? itemIcon : light; }

    /** The item has the light the drive shows, like every disk of AE2. */
    @Override
    @SideOnly(Side.CLIENT)
    public int getColorFromItemStack(ItemStack stack, int pass) {
        if (pass == 0) return 0xFFFFFF;
        var status = Status.of(stack, Minecraft.getMinecraft().theWorld);
        return COLORS[status == null || status.light < 0 || status.light >= COLORS.length ? NO_LIGHT : status.light];
    }

    static final ICellHandler HANDLER = new ICellHandler() {
        @Override public boolean isCell(ItemStack stack) { return stack != null && stack.getItem() instanceof DefragCell; }
        @Override public IMEInventoryHandler<?> getCellInventory(ItemStack stack, ISaveProvider host, IAEStackType<?> type) {
            return type == ITEM_STACK_TYPE && isCell(stack) ? new Inserted((DefragCell) stack.getItem(), stack) : null;
        }
        @Override public int getStatusForCell(ItemStack stack, IMEInventory handler) { return handler instanceof Inserted cell ? cell.light : NO_LIGHT; }
        @Override public double cellIdleDrain(ItemStack stack, IMEInventory handler) { return 0; } // Depends on the disks around it, so the service sees to that.
        @Override @SideOnly(Side.CLIENT) public IIcon getTopTexture_Light() { return ExtraBlockTextures.BlockMEChestItems_Light.getIcon(); }
        @Override @SideOnly(Side.CLIENT) public IIcon getTopTexture_Medium() { return ExtraBlockTextures.BlockMEChestItems_Medium.getIcon(); }
        @Override @SideOnly(Side.CLIENT) public IIcon getTopTexture_Dark() { return ExtraBlockTextures.BlockMEChestItems_Dark.getIcon(); }
        @Override public void openChestGui(EntityPlayer player, IChestOrDrive chest, ICellHandler handler, IMEInventoryHandler inventory, ItemStack stack, StorageChannel channel) {
            Platform.openGUI(player, (TileEntity) chest, chest.getUp(), GuiBridge.GUI_ME);
        }
    };

    /** What the drive takes for a disk. It holds nothing and lets nothing in, but its light tells how things are. */
    static final class Inserted implements IMEInventoryHandler<IAEItemStack> {
        private final ItemStack stack;
        /** The cards stay as they are while it is in there. */
        final long speed;
        private int light = GREEN;

        private Inserted(DefragCell cell, ItemStack stack) {
            this.stack = stack;
            speed = cell.speed(stack);
        }

        void show(Status status) {
            status.writeTo(stack);
            light = status.light;
        }

        @Override public IAEItemStack injectItems(IAEItemStack input, Actionable mode, BaseActionSource source) { return input; }
        @Override public IAEItemStack extractItems(IAEItemStack request, Actionable mode, BaseActionSource source) { return null; }
        @Override public IItemList<IAEItemStack> getAvailableItems(IItemList<IAEItemStack> out, int iteration) { return out; }
        @Override public IAEItemStack getAvailableItem(IAEItemStack request, int iteration) { return null; }
        @Override public IAEStackType<?> getStackType() { return ITEM_STACK_TYPE; }
        @Override public AccessRestriction getAccess() { return AccessRestriction.NO_ACCESS; }
        @Override public boolean isPrioritized(IAEItemStack input) { return false; }
        @Override public boolean canAccept(IAEItemStack input) { return false; }
        @Override public int getPriority() { return 0; }
        @Override public int getSlot() { return 0; }
        @Override public boolean validForPass(int pass) { return false; }
    }
}
