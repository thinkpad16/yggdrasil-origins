package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A raised minion gets a mind of its own (see {@code Minions}): its goal lists are reached through this. */
@Mixin(Mob.class)
public interface MobGoalsAccessor {

    @Accessor("goalSelector")
    GoalSelector yggdrasil$goals();

    @Accessor("targetSelector")
    GoalSelector yggdrasil$targets();
}
