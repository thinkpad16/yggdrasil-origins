package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.origins_yggdrasil.yggdrasil_origins.power.AttributeGuard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Map;

/** Opens an attribute's modifier maps to {@link AttributeGuard}, which rebuilds them when damaged. */
@Mixin(AttributeInstance.class)
public abstract class AttributeInstanceMixin implements AttributeGuard.Maps {

    @Shadow
    @Final
    private Map<AttributeModifier.Operation, Map<ResourceLocation, AttributeModifier>> modifiersByOperation;

    @Shadow
    @Final
    private Map<ResourceLocation, AttributeModifier> modifierById;

    @Shadow
    @Final
    private Map<ResourceLocation, AttributeModifier> permanentModifiers;

    @Override
    public Map<AttributeModifier.Operation, Map<ResourceLocation, AttributeModifier>> yggdrasil$byOperation() {
        return modifiersByOperation;
    }

    @Override
    public Map<ResourceLocation, AttributeModifier> yggdrasil$byId() {
        return modifierById;
    }

    @Override
    public Map<ResourceLocation, AttributeModifier> yggdrasil$permanent() {
        return permanentModifiers;
    }
}
