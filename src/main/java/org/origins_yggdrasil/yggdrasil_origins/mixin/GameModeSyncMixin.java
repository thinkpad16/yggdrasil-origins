package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.GameType;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Immediately refreshes effective cosmetic unlocks and equipped slots when a player switches
 * between Creative and Survival while {@code unlock_skins_in_creative} is enabled.
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class GameModeSyncMixin {

    @Shadow
    @Final
    protected ServerPlayer player;

    @Inject(method = "changeGameModeForPlayer", at = @At("RETURN"))
    private void yggdrasil$onGameModeChanged(GameType gameMode, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() || player == null) return;
        if (!YggdrasilOrigins.config().unlockSkinsInCreative) return;
        StyleManager.revalidateEquipped(player);
        ClassManager.syncNow(player);
    }
}
