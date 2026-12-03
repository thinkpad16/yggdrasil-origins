package org.origins_yggdrasil.yggdrasil_origins.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.network.chat.Component;
import org.origins_yggdrasil.yggdrasil_origins.client.render.NameplateOriginBadge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the player's origin crest icon right before their overhead nickname whenever Minecraft
 * renders the player's nameplate. Injected right before {@code poseStack.popPose()} so it
 * automatically inherits any {@code BELOW_NAME} scoreboard vertical offset without ever attaching
 * to the scoreboard line itself.
 */
@Mixin(PlayerRenderer.class)
public abstract class PlayerNameplateMixin
        extends LivingEntityRenderer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {

    protected PlayerNameplateMixin(EntityRendererProvider.Context context,
                                   PlayerModel<AbstractClientPlayer> model, float shadowRadius) {
        super(context, model, shadowRadius);
    }

    @Inject(
        method = "renderNameTag(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"),
        require = 0
    )
    private void yggdrasil$renderOriginNameplateIcon(AbstractClientPlayer player, Component displayName,
                                                     PoseStack poseStack, MultiBufferSource buffer,
                                                     int packedLight, float partialTick, CallbackInfo ci) {
        NameplateOriginBadge.render(
            player, displayName, poseStack, buffer, packedLight, partialTick,
            this.entityRenderDispatcher, this.getFont());
    }
}
