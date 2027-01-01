package dev.ae2defrag;

import java.util.ArrayList;

import appeng.api.AEApi;
import appeng.api.config.Upgrades;
import appeng.api.definitions.IItemDefinition;
import appeng.core.CreativeTab;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.config.Configuration;

@Mod(modid = AE2Defrag.ID, name = "AE2 Defrag", version = Tags.VERSION, acceptedMinecraftVersions = "[1.7.10]", dependencies = "required-after:appliedenergistics2@[rv3-beta-1104,)")
public final class AE2Defrag {
    public static final String ID = "ae2defrag";

    /** As fast as an ME IO Port, with the cards that go into that. */
    public static final DefragCell.Main CELL = new DefragCell.Main("defrag_cell");
    /** For every other drive. Does nothing by itself. */
    public static final DefragCell SECONDARY_CELL = new DefragCell("secondary_defrag_cell");

    /** Items per tick, and idle power as a multiple of that of the disk. */
    static int speed;
    static double idle;

    /** What only a client has. */
    public static class Proxy { void preInit() {} }
    @SidedProxy(clientSide = "dev.ae2defrag.Client", serverSide = "dev.ae2defrag.AE2Defrag$Proxy")
    public static Proxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        var config = new Configuration(event.getSuggestedConfigurationFile());
        speed = config.getInt("itemsPerTick", Configuration.CATEGORY_GENERAL, 256, 1, 1 << 24,
                "Items a Defrag Cell moves per tick, at 1 AE each, for all drives together. Acceleration Cards multiply it as they do in an ME IO Port, which does 256.");
        idle = config.get(Configuration.CATEGORY_GENERAL, "idlePowerFactor", 10.0,
                "What it takes to look after a storage cell all the time, as a multiple of the idle power of that cell.", 0, 10000).getDouble();
        if (config.hasChanged()) config.save();
        for (var cell : new Item[] {CELL, SECONDARY_CELL}) GameRegistry.registerItem(cell.setCreativeTab(CreativeTab.instance), cell.getUnlocalizedName().substring(("item." + ID + ".").length()));
        AEApi.instance().registries().cell().addCellHandler(DefragCell.HANDLER);
        AEApi.instance().registries().gridCache().registerGridCache(DefragService.class, DefragService.class);
        SaveTogether.register();
        proxy.preInit();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        for (var card : new Upgrades[] {Upgrades.SPEED, Upgrades.SUPERSPEED, Upgrades.SUPERLUMINALSPEED}) card.registerItem(new ItemStack(CELL), DefragCell.Main.CARDS);
        var materials = AEApi.instance().definitions().materials();
        craft(CELL, AEApi.instance().definitions().blocks().iOPort(), materials.emptyStorageCell(), materials.engProcessor(), materials.cell1kPart());
        craft(SECONDARY_CELL, materials.emptyStorageCell(), materials.engProcessor());
    }

    private static void craft(Item result, IItemDefinition... parts) {
        var stacks = new ArrayList<Object>();
        for (var part : parts) {
            var stack = part.maybeStack(1).orNull();
            if (stack == null) return; // Turned off in the config of AE2.
            stacks.add(stack);
        }
        GameRegistry.addShapelessRecipe(new ItemStack(result), stacks.toArray());
    }

    @Mod.EventHandler
    public void stopped(FMLServerStoppedEvent event) { SaveTogether.clear(); }
}
