package dev.ae2defrag;

import java.util.List;

import appeng.api.IAEAddonEntrypoint;
import appeng.api.client.StorageCellModels;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;

public final class Client implements IAEAddonEntrypoint {
    private static final int OFF = 0xFF083A42;

    @Override
    public void onAe2Initialized() {
        for (var cell : List.of(AE2Defrag.CELL, AE2Defrag.EXTENDED_CELL, AE2Defrag.SECONDARY_CELL)) {
            StorageCellModels.registerModel(cell, AE2Defrag.id("block/drive/" + BuiltInRegistries.ITEM.getKey(cell).getPath()));
        }
        ColorProviderRegistry.ITEM.register((stack, layer) -> {
            if (layer != 1) return -1;
            var status = DefragCell.Status.of(stack, Minecraft.getInstance().level);
            return status == null || status.color() == 0 ? OFF : 0xFF000000 | status.color();
        }, AE2Defrag.CELL, AE2Defrag.EXTENDED_CELL, AE2Defrag.SECONDARY_CELL);
    }
}
