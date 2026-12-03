package org.origins_yggdrasil.yggdrasil_origins.mixin.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.FluidTags;
import org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps sprint-swimming controls (double-tap W, Ctrl+W, Shift dive, continuous swim sprint)
 * working seamlessly inside lava for players with {@code apoli:lava_born} ({@code swim: true}).
 */
@Mixin(LocalPlayer.class)
public abstract class ClientLavaSwimMixin {

    @Redirect(
        method = "aiStep",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isInWater()Z"),
        require = 0
    )
    private boolean yggdrasil$isInWaterOrLava(LocalPlayer self) {
        return self.isInWater() || (ClientFlags.lavaSwim && self.isInLava());
    }

    @Redirect(
        method = "aiStep",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isUnderWater()Z"),
        require = 0
    )
    private boolean yggdrasil$isUnderWaterOrLava(LocalPlayer self) {
        if (self.isUnderWater()) return true;
        if (!ClientFlags.lavaSwim || !self.isInLava()) return false;
        return self.isEyeInFluid(FluidTags.LAVA)
            || self.getFluidHeight(FluidTags.LAVA) > self.getFluidJumpThreshold();
    }
}
