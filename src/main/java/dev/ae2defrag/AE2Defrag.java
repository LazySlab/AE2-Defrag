package dev.ae2defrag;

import java.util.List;

import appeng.api.ids.AECreativeTabIds;
import appeng.api.networking.GridServices;
import appeng.api.client.StorageCellModels;
import appeng.api.storage.StorageCells;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.fml.ModList;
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
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, ID);
    static final RegistryObject<UpgradeRecipe.Serializer> UPGRADE = RECIPES.register("upgrade", UpgradeRecipe.Serializer::new);

    /** As fast as an ME IO Port. */
    public static final RegistryObject<DefragCell.Main> CELL = ITEMS.register("defrag_cell", () -> new DefragCell.Main(new Item.Properties(), 1, 3));
    /** As fast as the fastest port there is: that of Expanded AE moves 4194303 items per tick, that of ExtendedAE 2048. */
    public static final RegistryObject<DefragCell.Main> EXTENDED_CELL = ITEMS.register("extended_defrag_cell",
            () -> new DefragCell.Main(new Item.Properties(), ModList.get().isLoaded("expandedae") ? 16384 : 8, 5));
    /** For every other drive. Does nothing by itself. */
    public static final RegistryObject<DefragCell> SECONDARY_CELL = ITEMS.register("secondary_defrag_cell", () -> new DefragCell(new Item.Properties()));

    private static final ForgeConfigSpec.Builder CONFIG = new ForgeConfigSpec.Builder();
    static final ForgeConfigSpec.IntValue SPEED = CONFIG
            .comment("Items a Defrag Cell moves per tick, at 1 AE each, for all drives together. Every Acceleration Card doubles it. An ME IO Port does 256.",
                    "An Extended Defrag Cell does 8 times as many, or 16384 times with Expanded AE, like the IO ports of these mods.")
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
        RECIPES.register(bus);
        bus.addListener(AE2Defrag::setUp);
        bus.addListener(AE2Defrag::fillTab);
        SaveTogether.register();
        GridServices.register(DefragService.class, DefragService.class);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, CONFIG.build());
    }

    private static ResourceLocation id(String path) { return new ResourceLocation(ID, path); }

    private static void setUp(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            StorageCells.addCellHandler(DefragCell.HANDLER);
            DefragCell.greaterCard = BuiltInRegistries.ITEM.getOptional(new ResourceLocation("expandedae", "greater_accel_card")).orElse(null);
            for (var cell : List.of(CELL, EXTENDED_CELL, SECONDARY_CELL)) StorageCellModels.registerModel(cell.get(), id("block/drive/" + cell.getId().getPath()));
            for (var cell : List.of(CELL, EXTENDED_CELL)) {
                Upgrades.add(AEItems.SPEED_CARD, cell.get(), cell.get().slots);
                if (DefragCell.greaterCard != null) Upgrades.add(DefragCell.greaterCard, cell.get(), cell.get().slots);
            }
        });
    }

    private static void fillTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() != AECreativeTabIds.MAIN) return;
        event.accept(CELL);
        event.accept(SECONDARY_CELL);
        if (ModList.get().isLoaded("expandedae") || ModList.get().isLoaded("expatternprovider")) event.accept(EXTENDED_CELL); // There is no recipe without one of them.
    }
}
