package dev.ae2defrag;

import java.util.List;

import appeng.api.ids.AECreativeTabIds;
import appeng.api.networking.GridServices;
import appeng.api.client.StorageCellModels;
import appeng.api.storage.StorageCells;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(AE2Defrag.ID)
public final class AE2Defrag {
    public static final String ID = "ae2defrag";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, ID);
    static final DeferredHolder<RecipeSerializer<?>, UpgradeRecipe.Serializer> UPGRADE = RECIPES.register("upgrade", UpgradeRecipe.Serializer::new);

    /** As fast as an ME IO Port. */
    public static final DeferredItem<DefragCell.Main> CELL = ITEMS.registerItem("defrag_cell", properties -> new DefragCell.Main(properties, 1, 3));
    /** As fast as the fastest port there is: that of Expanded AE moves 4194304 items per tick, that of ExtendedAE 2048. */
    public static final DeferredItem<DefragCell.Main> EXTENDED_CELL = ITEMS.registerItem("extended_defrag_cell",
            properties -> new DefragCell.Main(properties, ModList.get().isLoaded("expandedae") ? 16384 : 8, 5));
    /** For every other drive. Does nothing by itself. */
    public static final DeferredItem<DefragCell> SECONDARY_CELL = ITEMS.registerItem("secondary_defrag_cell", DefragCell::new);
    static final DeferredHolder<DataComponentType<?>, DataComponentType<DefragCell.Status>> STATUS = COMPONENTS.registerComponentType("status",
            builder -> builder.persistent(DefragCell.Status.CODEC).networkSynchronized(DefragCell.Status.STREAM_CODEC));

    private static final ModConfigSpec.Builder CONFIG = new ModConfigSpec.Builder();
    static final ModConfigSpec.IntValue SPEED = CONFIG
            .comment("Items a Defrag Cell moves per tick, at 1 AE each, for all drives together. Every Acceleration Card doubles it. An ME IO Port does 256.",
                    "An Extended Defrag Cell does 8 times as many, or 16384 times with Expanded AE, like the IO ports of these mods.")
            .defineInRange("itemsPerTick", 256, 1, 1 << 24);
    static final ModConfigSpec.DoubleValue IDLE = CONFIG
            .comment("What it takes to look after a storage cell all the time, as a multiple of the idle power of that cell.")
            .defineInRange("idlePowerFactor", 10.0, 0, 10000);
    static final ModConfigSpec.BooleanValue PARTITION = CONFIG
            .comment("Whether an empty bulk cell without a partition, next to a defrag cell, gets one for whatever there is most of.")
            .define("partitionBulkCells", true);

    public AE2Defrag(IEventBus bus, ModContainer container) {
        ITEMS.addAlias(id("defrag_card"), id("defrag_cell")); // Its first name. There are worlds with one in a drive.
        ITEMS.register(bus);
        COMPONENTS.register(bus);
        RECIPES.register(bus);
        bus.addListener(AE2Defrag::setUp);
        bus.addListener(AE2Defrag::fillTab);
        if (FMLEnvironment.dist.isClient()) bus.addListener(Client::color);
        SaveTogether.register();
        GridServices.register(DefragService.class, DefragService.class);
        container.registerConfig(ModConfig.Type.SERVER, CONFIG.build());
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }

    private static void setUp(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            StorageCells.addCellHandler(DefragCell.HANDLER);
            DefragCell.greaterCard = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("expandedae", "greater_accel_card")).orElse(null);
            for (var cell : List.of(CELL, EXTENDED_CELL, SECONDARY_CELL)) StorageCellModels.registerModel(cell, id("block/drive/" + cell.getId().getPath()));
            for (var cell : List.of(CELL, EXTENDED_CELL)) {
                Upgrades.add(AEItems.SPEED_CARD, cell, cell.get().slots);
                if (DefragCell.greaterCard != null) Upgrades.add(DefragCell.greaterCard, cell, cell.get().slots);
            }
        });
    }

    private static void fillTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() != AECreativeTabIds.MAIN) return;
        event.accept(CELL);
        event.accept(SECONDARY_CELL);
        if (ModList.get().isLoaded("expandedae") || ModList.get().isLoaded("extendedae")) event.accept(EXTENDED_CELL); // There is no recipe without one of them.
    }
}
