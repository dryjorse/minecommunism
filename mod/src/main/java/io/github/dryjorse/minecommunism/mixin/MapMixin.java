package io.github.dryjorse.minecommunism.mixin;

import io.github.dryjorse.minecommunism.Cape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** JourneyMap, when it is there: players in hoods are left out of both of its maps, near ones and those the server tells about. */
@Pseudo
@Mixin(targets = "journeymap.client.model.entity.EntityHelper", remap = false)
abstract class MapMixin {
    @Inject(method = "getPlayersNearby()Ljava/util/List;", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void minecommunism$hoods(CallbackInfoReturnable<List<?>> r) {
        List<?> all = r.getReturnValue();
        if (all != null) r.setReturnValue(Cape.unmasked(all));
    }
}
