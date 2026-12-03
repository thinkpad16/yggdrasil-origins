package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import org.origins_yggdrasil.yggdrasil_origins.power.AttributeGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player's attribute map remembers its player and reports changes made off the server thread
 * (see {@link AttributeGuard#checkThread}). Every modifier change passes through
 * {@code onAttributeModified}; other entities' maps are left alone.
 */
@Mixin(AttributeMap.class)
public abstract class AttributeMapMixin implements AttributeGuard.Watched {

    @Unique
    private ServerPlayer yggdrasil$owner;

    @Override
    public void yggdrasil$watch(ServerPlayer owner) {
        this.yggdrasil$owner = owner;
    }

    @Inject(method = "onAttributeModified", at = @At("HEAD"), require = 0)
    private void yggdrasil$checkThread(AttributeInstance instance, CallbackInfo ci) {
        ServerPlayer owner = yggdrasil$owner;
        if (owner != null) AttributeGuard.checkThread(owner, instance);
    }
}
