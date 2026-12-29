package io.github.dryjorse.minecommunism.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.dryjorse.minecommunism.Cape;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Under a cloak the shoulders of the armour are left out, and under a hood the helmet: the cloth lies as close as without them. */
@Mixin(HumanoidArmorLayer.class)
abstract class ArmourMixin {
    /** the piece being drawn now is worn under a cloak */
    @Unique private static boolean minecommunism$cloaked;

    // the methods' names in the game players run, and in development
    @Inject(method = {"m_117118_(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;)V",
            "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;)V"},
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void minecommunism$who(PoseStack pose, MultiBufferSource buffers, LivingEntity e, EquipmentSlot slot, int light, HumanoidModel<?> model, CallbackInfo ci) {
        minecommunism$cloaked = Cape.cloaked(e);
        if (slot == EquipmentSlot.HEAD && Cape.hooded(e)) ci.cancel();
    }

    // by now the model stands as the player does, and this is done anew for every piece
    @Inject(method = {"m_117125_(Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/world/entity/EquipmentSlot;)V", "setPartVisibility(Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/world/entity/EquipmentSlot;)V"},
            at = @At("TAIL"), remap = false, require = 0)
    private void minecommunism$parts(HumanoidModel<?> model, EquipmentSlot slot, CallbackInfo ci) {
        if (slot != EquipmentSlot.CHEST || !minecommunism$cloaked) return;
        model.rightArm.visible = model.leftArm.visible = false;
        model.body.y += 0.7f; // its upper edge goes under the collar
    }
}
