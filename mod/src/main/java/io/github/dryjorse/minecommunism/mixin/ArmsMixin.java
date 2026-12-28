package io.github.dryjorse.minecommunism.mixin;

import io.github.dryjorse.minecommunism.Cape;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The arms are placed inside the game's own code, and what is held, the sleeves and the armour follow them: there is no event to do it later. */
@Mixin(HumanoidModel.class)
abstract class ArmsMixin {
    // the method's name in the game players run, and in development
    @Inject(method = {"m_6973_(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V"}, at = @At("TAIL"), remap = false, require = 0)
    private void minecommunism$underCloak(LivingEntity e, float limb, float amount, float age, float yaw, float pitch, CallbackInfo ci) {
        if ((Object) this instanceof PlayerModel<?> m && e instanceof AbstractClientPlayer p) Cape.calm(m, p, limb, amount);
    }
}
