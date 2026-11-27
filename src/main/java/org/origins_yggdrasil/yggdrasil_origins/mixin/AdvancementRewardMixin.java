package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinProgression;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Triggers optional survival cosmetic skin progression ({@code survival_skin_rewards})
 * when a player completes a visible vanilla advancement.
 */
@Mixin(PlayerAdvancements.class)
public abstract class AdvancementRewardMixin {

    @Shadow
    private ServerPlayer player;

    @Shadow
    public abstract AdvancementProgress getOrStartProgress(AdvancementHolder advancement);

    @Inject(method = "award", at = @At("RETURN"))
    private void yggdrasil$onAdvancementAwarded(AdvancementHolder advancement, String criterionKey,
                                                CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() || player == null) return;
        AdvancementProgress prog = getOrStartProgress(advancement);
        if (prog != null && prog.isDone()) {
            SkinProgression.onAdvancementCompleted(player, advancement);
        }
    }
}
