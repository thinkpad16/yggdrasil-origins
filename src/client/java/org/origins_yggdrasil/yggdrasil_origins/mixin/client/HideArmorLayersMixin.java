package org.origins_yggdrasil.yggdrasil_origins.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.Entity;
import org.origins_yggdrasil.yggdrasil_origins.client.render.ArmorVisibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Leaves out the armour layers other mods add beside vanilla's (Create's backtank, say) when this
 * client hides a player's armour. Vanilla's own armour layer, and every armour model drawn inside
 * it, is left out by {@link HideArmorMixin}; this catches what is drawn as a layer of its own.
 * Optional: if another mod rewrites the same call, only these extra layers stay visible.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class HideArmorLayersMixin {

    @WrapWithCondition(
        method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"
        ),
        require = 0
    )
    private boolean yggdrasil$skipArmourLayers(RenderLayer<?, ?> layer, PoseStack pose, MultiBufferSource buffers,
                                               int light, Entity entity, float limbSwing, float limbSwingAmount,
                                               float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        return !ArmorVisibility.isArmourLayer(layer) || !ArmorVisibility.hides(entity);
    }
}
