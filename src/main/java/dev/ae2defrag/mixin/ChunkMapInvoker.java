package dev.ae2defrag.mixin;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ChunkMap.class)
public interface ChunkMapInvoker {
    @Invoker("save") boolean ae2defrag$save(ChunkAccess chunk);
    @Accessor("chunkSaveCooldowns") Long2LongMap ae2defrag$chunkSaveCooldowns();
}
