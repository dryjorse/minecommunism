package io.github.dryjorse.minecommunism.mixin;

import io.github.dryjorse.minecommunism.MapBorders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MineColonies draws borders only where the player has been, and stops halfway at a colony the player is not in. Where the server tells about all colonies, ours are drawn instead. */
@Pseudo
@Mixin(targets = "com.minecolonies.core.compatibility.journeymap.v6.ColonyBorderMapping", remap = false)
abstract class BordersMixin {
    @Inject(method = {"updateChunk", "updateChunksAroundPlayer", "updatePending"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void minecommunism$ours(CallbackInfo c) { if (MapBorders.told()) c.cancel(); }
}
