package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Enables horizontal 3D swimming posture in lava and prevents lava burn/damage for
 * players with {@code apoli:lava_born} ({@code swim} / {@code lava_immune}) or {@code apoli:fire_immunity}.
 */
@Mixin(Entity.class)
public abstract class EntityLavaMixin {

    @Inject(method = "updateSwimming", at = @At("HEAD"), cancellable = true)
    private void yggdrasil$lavaSwimmingPose(CallbackInfo info) {
        Entity self = (Entity) (Object) this;
        if (!(self instanceof Player player)) return;
        if (player.isInWater() || !player.isInLava()) return;
        if (!ClientFlags.swimsInLava(player)) return;

        if (player.getAbilities().flying || player.isPassenger()) {
            player.setSwimming(false);
        } else if (player.isSwimming()) {
            player.setSwimming(player.isSprinting());
        } else {
            boolean deepEnough = player.isEyeInFluid(FluidTags.LAVA)
                || player.getFluidHeight(FluidTags.LAVA) > player.getFluidJumpThreshold();
            player.setSwimming(player.isSprinting() && deepEnough);
        }
        info.cancel();
    }

    @Inject(method = "lavaHurt", at = @At("HEAD"), cancellable = true)
    private void yggdrasil$cancelLavaHurt(CallbackInfo info) {
        Entity self = (Entity) (Object) this;
        if (self instanceof Player player && ClientFlags.isLavaImmune(player)) {
            info.cancel();
        }
    }
}
