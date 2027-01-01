package dev.ae2defrag;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ChunkDataEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Vanilla saves every chunk at a time of its own, up to ten seconds or minutes apart. Crash in between, and what went from
 * a drive in one chunk to a drive in another is in both of them afterwards, or in neither. So chunks that have traded
 * are saved in the same tick, whenever the first of them is.
 * What is on the DISKs of AE2 Things is in no chunk at all, but in files of their own, which vanilla saves every five
 * minutes. They are one more place that is saved along with the others.
 */
final class SaveTogether {
    private static final Method SAVE = ObfuscationReflectionHelper.findMethod(ChunkMap.class, "m_140258_", ChunkAccess.class);
    private static final Field NOT_BEFORE = ObfuscationReflectionHelper.findField(ChunkMap.class, "f_202981_");
    private static final Field FILES = ObfuscationReflectionHelper.findField(DimensionDataStorage.class, "f_78144_");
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
        MinecraftForge.EVENT_BUS.addListener((ChunkDataEvent.Save event) -> {
            if (!PARTNERS.isEmpty() && event.getWorld() instanceof ServerLevel level && level.getServer().isSameThread()) saved(new Place(level, event.getChunk().getPos()));
        });
        // The files of a level come before its chunks, and only then does AE2 Things hear what is on the DISKs. No tick may follow: it could be a pause, or the end.
        MinecraftForge.EVENT_BUS.addListener((WorldEvent.Save event) -> {
            if (!(event.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
            if (level == level.getServer().overworld()) saved(new Place(level, null));
            saveDue(level.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase != TickEvent.Phase.END) return;
            now++;
            saveDue(net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer());
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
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

    private static void saved(Place place) {
        var all = PARTNERS.get(place);
        if (all == null) return;
        all.forEach(PARTNERS::remove);
        for (var partner : all) {
            if (partner.chunk == null) disksDue = true;
            else if (!partner.equals(place)) DUE.add(partner);
        }
    }

    /** Not from within the event of a chunk: vanilla is going through its chunks right then. */
    private static void saveDue(MinecraftServer server) {
        // AE2 has its turn just before this, so they may have traded again since the first of them was saved. Then that one is
        // out of date already. Saving its partner puts it on the list once more, while we are going through it.
        for (int i = 0; i < DUE.size(); i++) {
            var place = DUE.get(i);
            var chunk = place.level.getChunkSource().getChunkNow(place.chunk.x, place.chunk.z);
            if (chunk == null) continue; // It was saved when it was unloaded.
            try {
                var chunks = place.level.getChunkSource().chunkMap;
                // As vanilla does it, or they would all come up again one after the other.
                if ((boolean) SAVE.invoke(chunks, chunk)) ((Long2LongMap) NOT_BEFORE.get(chunks)).put(place.chunk.toLong(), System.currentTimeMillis() + 10_000);
            } catch (ReflectiveOperationException | RuntimeException ex) {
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
        try {
            ((Map<?, ?>) FILES.get(server.overworld().getDataStorage())).forEach((name, data) -> {
                if (!(data instanceof SavedData file) || !file.isDirty() || !file.getClass().getName().startsWith(AE2_THINGS)) return;
                // SavedData.save overwrites the only copy in this version. Never leave half a file if the game crashes.
                try {
                    var tag = new CompoundTag();
                    tag.put("data", file.save(new CompoundTag()));
                    tag.putInt("DataVersion", SharedConstants.getCurrentVersion().getWorldVersion());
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
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LogUtils.getLogger().error("Cannot save the DISKs together with the chunks they have traded with", ex);
        }
    }
}
