package org.origins_yggdrasil.yggdrasil_origins.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.LivingEntity;
import org.origins_yggdrasil.yggdrasil_origins.client.render.ArmorVisibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Leaves out a player's armour when this client chose to hide it (the button in the inventory).
 * The whole layer is skipped, so every armour model drawn inside it goes with vanilla's: Fabric's
 * armour renderers, GeckoLib, AzureLib Armor and the armour model API of the RPG series all draw
 * there, and Smooth Player Animations swaps in a layer of this same class. Everything else on the
 * player is drawn.
 */
@Mixin(HumanoidArmorLayer.class)
public abstract class HideArmorMixin {

    @Inject(
        method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void yggdrasil$hideArmour(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity,
                                      float limbSwing, float limbSwingAmount, float partialTick,
                                      float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (ArmorVisibility.hides(entity)) ci.cancel();
    }
}
