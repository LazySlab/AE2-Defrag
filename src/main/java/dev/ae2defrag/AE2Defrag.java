package dev.ae2defrag;

import java.util.List;

import appeng.core.CreativeTab;
import appeng.core.definitions.ItemDefinition;
import appeng.api.networking.GridServices;
import appeng.api.client.StorageCellModels;
import appeng.api.storage.StorageCells;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(AE2Defrag.ID)
public final class AE2Defrag {
    public static final String ID = "ae2defrag";
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);

    /** As fast as an ME IO Port. */
    public static final RegistryObject<DefragCell.Main> CELL = ITEMS.register("defrag_cell", () -> new DefragCell.Main(new Item.Properties().tab(CreativeTab.INSTANCE), 1, 3));
    /** Kept for compatibility. There is no extended IO port in this version. */
    public static final RegistryObject<DefragCell.Main> EXTENDED_CELL = ITEMS.register("extended_defrag_cell",
            () -> new DefragCell.Main(new Item.Properties(), 8, 5));
    /** For every other drive. Does nothing by itself. */
    public static final RegistryObject<DefragCell> SECONDARY_CELL = ITEMS.register("secondary_defrag_cell", () -> new DefragCell(new Item.Properties().tab(CreativeTab.INSTANCE)));

    private static final ForgeConfigSpec.Builder CONFIG = new ForgeConfigSpec.Builder();
    static final ForgeConfigSpec.IntValue SPEED = CONFIG
            .comment("Items a Defrag Cell moves per tick, at 1 AE each, for all drives together. Every Acceleration Card doubles it. An ME IO Port does 256.")
            .defineInRange("itemsPerTick", 256, 1, 1 << 24);
    static final ForgeConfigSpec.DoubleValue IDLE = CONFIG
            .comment("What it takes to look after a storage cell all the time, as a multiple of the idle power of that cell.")
            .defineInRange("idlePowerFactor", 10.0, 0, 10000);
    static final ForgeConfigSpec.BooleanValue PARTITION = CONFIG
            .comment("Whether an empty bulk cell without a partition, next to a defrag cell, gets one for whatever there is most of.")
            .define("partitionBulkCells", true);

    public AE2Defrag() {
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(bus);
        bus.addListener(AE2Defrag::setUp);
        SaveTogether.register();
        GridServices.register(DefragService.class, DefragService.class);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, CONFIG.build());
    }

    private static ResourceLocation id(String path) { return new ResourceLocation(ID, path); }

    private static void setUp(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            // AE2 fills its tab from its own list, not the item registry.
            CreativeTab.add(new ItemDefinition<>("Defrag Cell", CELL.getId(), CELL.get()));
            CreativeTab.add(new ItemDefinition<>("Secondary Defrag Cell", SECONDARY_CELL.getId(), SECONDARY_CELL.get()));
            StorageCells.addCellHandler(DefragCell.HANDLER);
            for (var cell : List.of(CELL, EXTENDED_CELL, SECONDARY_CELL)) StorageCellModels.registerModel(cell.get(), id("block/drive/" + cell.getId().getPath()));
            for (var cell : List.of(CELL, EXTENDED_CELL)) {
                Upgrades.add(AEItems.SPEED_CARD, cell.get(), cell.get().slots);
            }
        });
    }
}
