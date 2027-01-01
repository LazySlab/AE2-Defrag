package dev.ae2defrag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.logging.LogUtils;
import dev.ae2defrag.mixin.ChunkMapInvoker;
import dev.ae2defrag.mixin.DimensionDataStorageAccessor;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

/**
 * Vanilla saves every chunk at a time of its own, up to ten seconds or minutes apart. Crash in between, and what went from
 * a drive in one chunk to a drive in another is in both of them afterwards, or in neither. So chunks that have traded
 * are saved in the same tick, whenever the first of them is.
 * What is on the DISKs of AE2 Things is in no chunk at all, but in files of their own, which vanilla saves every five
 * minutes. They are one more place that is saved along with the others.
 */
public final class SaveTogether {
    private static final String AE2_THINGS = "io.github.projectet.ae2things.";
    /** All DISKs may be in one big file. So in the long run it is written no more than once in this many ticks, though a first tidying up may go on for a while without a break. */
    private static final int BETWEEN_WRITES = 1200, WRITES_AHEAD = 20;

    /** Without a chunk it is where the DISKs are. */
    private record Place(ServerLevel level, @Nullable ChunkPos chunk) {}

    /** All that have traded since they were last saved, directly or by way of others. They share one set. */
    private static final Map<Place, Set<Place>> PARTNERS = new HashMap<>();
    private static final List<Place> DUE = new ArrayList<>();
    private static boolean disksDue;
    /** In ticks, and for when all writes up to now would have been due had they come evenly. */
    private static long now;
    static long writtenUntil;

    private SaveTogether() {}

    static void register() {
        var afterAE2 = AE2Defrag.id("save");
        var end = ServerTickEvents.END_SERVER_TICK;
        end.addPhaseOrdering(Event.DEFAULT_PHASE, afterAE2);
        end.register(afterAE2, server -> {
            now++;
            saveDue(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PARTNERS.clear();
            DUE.clear();
            disksDue = false;
            now = writtenUntil = 0;
        });
    }

    /** Every trade with a DISK leads to a write sooner or later. */
    static boolean mayTradeWithDisks() { return writtenUntil - now < BETWEEN_WRITES * WRITES_AHEAD; }

    static void traded(BlockEntity a, BlockEntity b, boolean withDisk) {
        if (!(a.getLevel() instanceof ServerLevel levelA) || !(b.getLevel() instanceof ServerLevel levelB)) return;
        Place one = new Place(levelA, new ChunkPos(a.getBlockPos())), other = new Place(levelB, new ChunkPos(b.getBlockPos()));
        join(one, other);
        if (withDisk) join(one, new Place(levelA.getServer().overworld(), null));
    }

    private static void join(Place one, Place other) {
        if (one.equals(other)) return;
        var all = PARTNERS.computeIfAbsent(one, place -> new HashSet<>(Set.of(place)));
        var more = PARTNERS.getOrDefault(other, Set.of(other));
        if (all == more) return;
        all.addAll(more);
        more.forEach(place -> PARTNERS.put(place, all));
    }

    public static void saved(ServerLevel level, ChunkPos chunk) {
        if (!level.getServer().isSameThread() || PARTNERS.isEmpty()) return;
        saved(new Place(level, chunk));
    }

    /** The files of a level come before its chunks, and only then does AE2 Things hear what is on the DISKs. No tick may follow: it could be a pause, or the end. */
    public static void saved(ServerLevel level) {
        if (!level.getServer().isSameThread()) return;
        if (level == level.getServer().overworld()) saved(new Place(level, null));
        saveDue(level.getServer());
    }

    private static void saved(Place place) {
        var all = PARTNERS.get(place);
        if (all == null) return;
        all.forEach(PARTNERS::remove);
        for (var partner : all) {
            if (partner.chunk == null) disksDue = true;
            else if (!partner.equals(place)) DUE.add(partner);
        }
    }

    /** Not inside ChunkMap.save: vanilla is going through its chunks right then. */
    private static void saveDue(MinecraftServer server) {
        // AE2 has its turn just before this, so they may have traded again since the first of them was saved. Then that one is
        // out of date already. Saving its partner puts it on the list once more, while we are going through it.
        for (int i = 0; i < DUE.size(); i++) {
            var place = DUE.get(i);
            var chunk = place.level.getChunkSource().getChunkNow(place.chunk.x, place.chunk.z);
            if (chunk == null) continue; // It was saved when it was unloaded.
            try {
                var chunks = (ChunkMapInvoker) place.level.getChunkSource().chunkMap;
                // As vanilla does it, or they would all come up again one after the other.
                if (chunks.ae2defrag$save(chunk)) chunks.ae2defrag$chunkSaveCooldowns().put(place.chunk.toLong(), System.currentTimeMillis() + 10_000);
            } catch (RuntimeException ex) {
                LogUtils.getLogger().error("Cannot save {} together with the chunks it has traded with", place, ex);
            }
        }
        DUE.clear();
        // Last, because a drive tells its DISKs to hand over what is on them when its chunk is saved.
        if (disksDue) saveDisks(server);
        disksDue = false;
    }

    private static void saveDisks(MinecraftServer server) {
        writtenUntil = Math.max(writtenUntil, now) + BETWEEN_WRITES;
        var folder = server.getWorldPath(LevelResource.ROOT).resolve("data");
        var files = ((DimensionDataStorageAccessor) server.overworld().getDataStorage()).ae2defrag$cache();
        files.forEach((name, file) -> {
            if (file == null || !file.isDirty() || !file.getClass().getName().startsWith(AE2_THINGS)) return;
            // SavedData.save overwrites the only copy in this version. Never leave half a file if the game crashes.
            try {
                var tag = new CompoundTag();
                tag.put("data", file.save(new CompoundTag()));
                NbtUtils.addCurrentDataVersion(tag);
                var target = folder.resolve(name + ".dat");
                var temp = folder.resolve(name + ".ae2defrag-tmp"); // Not by createTempFile, that would leave a file only its owner may read.
                try {
                    NbtIo.writeCompressed(tag, temp.toFile());
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    file.setDirty(false);
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException | RuntimeException ex) {
                LogUtils.getLogger().error("Cannot save {} together with the chunks the DISKs have traded with", name, ex);
            }
        });
    }
}
