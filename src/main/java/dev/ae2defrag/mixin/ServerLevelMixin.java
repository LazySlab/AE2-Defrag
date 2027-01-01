package dev.ae2defrag.mixin;

import dev.ae2defrag.SaveTogether;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Inject(method = "save", at = @At("TAIL"))
    private void ae2defrag$afterSave(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo info) {
        if (!skipSave) SaveTogether.saved((ServerLevel) (Object) this);
    }
}
