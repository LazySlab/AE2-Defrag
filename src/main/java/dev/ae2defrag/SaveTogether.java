package dev.ae2defrag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ChunkDataEvent;

/**
 * Vanilla saves a chunk when it is unloaded, and all of them once in a while. Crash in between, and what went from
 * a drive in one chunk to a drive in another is in both of them afterwards, or in neither. So chunks that have traded
 * are saved in the same tick, whenever the first of them is.
 */
public final class SaveTogether {
    private record Place(WorldServer world, ChunkCoordIntPair chunk) {
        static Place of(TileEntity tile) { return new Place((WorldServer) tile.getWorldObj(), new ChunkCoordIntPair(tile.xCoord >> 4, tile.zCoord >> 4)); }
    }

    /** All that have traded since they were last saved, directly or by way of others. They share one set. */
    private static final Map<Place, Set<Place>> PARTNERS = new HashMap<>();
    private static final List<Place> DUE = new ArrayList<>();

    private SaveTogether() {}

    static void register() {
        var listener = new SaveTogether();
        MinecraftForge.EVENT_BUS.register(listener);
        FMLCommonHandler.instance().bus().register(listener);
    }

    static void clear() {
        PARTNERS.clear();
        DUE.clear();
    }

    static void traded(TileEntity a, TileEntity b) {
        if (!(a.getWorldObj() instanceof WorldServer) || !(b.getWorldObj() instanceof WorldServer)) return;
        Place one = Place.of(a), other = Place.of(b);
        if (one.equals(other)) return;
        var all = PARTNERS.computeIfAbsent(one, place -> new HashSet<>(Set.of(place)));
        var more = PARTNERS.getOrDefault(other, Set.of(other));
        if (all == more) return;
        all.addAll(more);
        more.forEach(place -> PARTNERS.put(place, all));
    }

    @SubscribeEvent
    public void saved(ChunkDataEvent.Save event) {
        if (PARTNERS.isEmpty() || !(event.world instanceof WorldServer world)) return;
        var place = new Place(world, event.getChunk().getChunkCoordIntPair());
        var all = PARTNERS.get(place);
        if (all == null) return;
        all.forEach(PARTNERS::remove);
        for (var partner : all) if (!partner.equals(place)) DUE.add(partner);
    }

    /** Not from within the event: vanilla is going through its chunks right then. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void saveDue(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || DUE.isEmpty()) return;
        // AE2 has its turn just before this, so they may have traded again since the first of them was saved. Then that one is
        // out of date already. Saving its partner puts it on the list once more, while we are going through it.
        for (int i = 0; i < DUE.size(); i++) {
            var place = DUE.get(i);
            var chunks = place.world.theChunkProviderServer;
            if (!chunks.chunkExists(place.chunk.chunkXPos, place.chunk.chunkZPos)) continue; // It was saved when it was unloaded.
            try {
                chunks.currentChunkLoader.saveChunk(place.world, chunks.provideChunk(place.chunk.chunkXPos, place.chunk.chunkZPos));
            } catch (Exception ex) {
                LogManager.getLogger(AE2Defrag.ID).error("Cannot save " + place.chunk + " together with the chunks it has traded with", ex);
            }
        }
        DUE.clear();
    }
}
