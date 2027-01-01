package dev.ae2defrag.mixin;

import dev.ae2defrag.SaveTogether;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkMap.class)
abstract class ChunkMapMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "save", at = @At("RETURN"))
    private void ae2defrag$afterSave(ChunkAccess chunk, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) SaveTogether.saved(level, chunk.getPos());
    }
}
