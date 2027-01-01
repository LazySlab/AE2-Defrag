package dev.ae2defrag;

import net.minecraft.client.Minecraft;
import net.minecraft.util.FastColor;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Set up by hand: an EventBusSubscriber finds the right bus by itself only in newer versions of NeoForge. */
final class Client {
    private static final int OFF = 0xFF083A42;

    /** The item has the light the drive shows, like every disk of AE2. */
    static void color(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> {
            if (layer != 1) return -1;
            var status = DefragCell.Status.of(stack, Minecraft.getInstance().level);
            return status == null || status.color() == 0 ? OFF : FastColor.ARGB32.opaque(status.color());
        }, AE2Defrag.CELL, AE2Defrag.EXTENDED_CELL, AE2Defrag.SECONDARY_CELL);
    }
}
