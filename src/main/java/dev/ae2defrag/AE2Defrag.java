package dev.ae2defrag;

import java.util.List;

import appeng.api.IAEAddonEntrypoint;
import appeng.api.ids.AECreativeTabIds;
import appeng.api.networking.GridServices;
import appeng.api.storage.StorageCells;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

public final class AE2Defrag implements IAEAddonEntrypoint {
    public static final String ID = "ae2defrag";
    static Config CONFIG = Config.load();
    static final UpgradeRecipe.Serializer UPGRADE = new UpgradeRecipe.Serializer();
    public static final DefragCell.Main CELL = new DefragCell.Main(new Item.Properties(), 1, 3);
    public static final DefragCell.Main EXTENDED_CELL = new DefragCell.Main(new Item.Properties(), 8, 5);
    public static final DefragCell SECONDARY_CELL = new DefragCell(new Item.Properties());

    static ResourceLocation id(String path) { return new ResourceLocation(ID, path); }

    @Override
    public void onAe2Initialized() {
        Registry.register(BuiltInRegistries.ITEM, id("defrag_cell"), CELL);
        Registry.register(BuiltInRegistries.ITEM, id("extended_defrag_cell"), EXTENDED_CELL);
        Registry.register(BuiltInRegistries.ITEM, id("secondary_defrag_cell"), SECONDARY_CELL);
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, id("upgrade"), UPGRADE);
        GridServices.register(DefragService.class, DefragService.class);
        StorageCells.addCellHandler(DefragCell.HANDLER);
        for (var cell : List.of(CELL, EXTENDED_CELL)) Upgrades.add(AEItems.SPEED_CARD, cell, cell.slots);
        ItemGroupEvents.modifyEntriesEvent(AECreativeTabIds.MAIN).register(entries -> {
            entries.accept(CELL);
            entries.accept(SECONDARY_CELL);
            if (FabricLoader.getInstance().isModLoaded("extendedae")) entries.accept(EXTENDED_CELL);
        });
        SaveTogether.register();
    }
}
