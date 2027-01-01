package dev.ae2defrag;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = AE2Defrag.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
final class Client {
    private static final int OFF = 0xFF083A42;

    /** The item has the light the drive shows, like every disk of AE2. */
    @SubscribeEvent
    static void color(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> {
            if (layer != 1) return -1;
            var status = DefragCell.Status.of(stack, Minecraft.getInstance().level);
            return status == null || status.color() == 0 ? OFF : 0xFF000000 | status.color();
        }, AE2Defrag.CELL.get(), AE2Defrag.EXTENDED_CELL.get(), AE2Defrag.SECONDARY_CELL.get());
    }
}
