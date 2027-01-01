package dev.ae2defrag.testmixin;

import dev.ae2defrag.CellTests;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
abstract class ChunkSerializerMixin {
    @Inject(method = "write", at = @At("RETURN"))
    private static void ae2defrag$observe(ServerLevel level, ChunkAccess chunk, CallbackInfoReturnable<CompoundTag> result) {
        CellTests.written.accept(level, result.getReturnValue());
    }
}
