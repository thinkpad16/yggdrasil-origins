package org.origins_yggdrasil.yggdrasil_origins.power;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Our own entity actions. Returns {@code null} for an action type we do not implement,
 * which marks the whole power unsupported rather than half-running it.
 * <p>
 * An action gets the "actor" (the player owning the power) and the "target":
 * for hit reactions those differ, for periodic powers the target is the actor.
 */
public final class Actions {

    /** (power owner, action target) */
    public interface Action extends BiConsumer<ServerPlayer, LivingEntity> { }

    private Actions() { }

    /**
     * How much damage the hit currently being reacted to actually dealt. Set by the engine around
     * a hit reaction (taken or dealt) and zero outside one, so {@code fraction_of_damage_taken} and
     * {@code fraction_of_damage} have a value to use.
     */
    static float hitDamage = 0.0F;

    private static float fraction(JsonObject json, String key) {
        return json.has(key) ? json.get(key).getAsFloat() : 0.0F;
    }

    public static Action parse(JsonElement element) {
        if (element == null) return null;
        if (element.isJsonArray()) {
            List<Action> list = new ArrayList<>();
            for (JsonElement child : element.getAsJsonArray()) {
                Action action = parse(child);
                if (action == null) return null;
                list.add(action);
            }
            return (owner, target) -> list.forEach(action -> action.accept(owner, target));
        }
        if (!element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        String rawType = json.has("type") ? json.get("type").getAsString() : "";
        String type = Conditions.strip(rawType);
        switch (type) {
            case "nothing":
                return (owner, target) -> { };
            case "sequence", "and": {
                Action action = parse(json.get("actions"));
                return action;
            }
            case "random_chance": {
                float chance = json.get("chance").getAsFloat();
                Action action = parse(json.get("action"));
                if (action == null) return null;
                return (owner, target) -> {
                    if (owner.getRandom().nextFloat() < chance) action.accept(owner, target);
                };
            }
            case "if_else": {
                // one of two actions, by a condition on the one the action runs on (the owner
                // when that is not a player): a counter that either grows or fires, in one step
                java.util.function.Predicate<ServerPlayer> condition = Conditions.entity(json.get("condition"));
                if (condition == null) return null;
                Action yes = parse(json.get("if_action"));
                if (yes == null) return null;
                Action no = json.has("else_action") ? parse(json.get("else_action")) : (owner, target) -> { };
                if (no == null) return null;
                return (owner, target) -> {
                    ServerPlayer asked = target instanceof ServerPlayer player ? player : owner;
                    if (condition.test(asked)) yes.accept(owner, target);
                    else no.accept(owner, target);
                };
            }
            case "area_of_effect": {
                // the action on everyone around the target the owner may hurt (never the owner,
                // their pets, their team or a player out of PvP); "hostile_only" spares the farm
                double radius = json.has("radius") ? Math.max(0.5D, Math.min(16.0D, json.get("radius").getAsDouble())) : 3.0D;
                boolean hostileOnly = !json.has("hostile_only") || json.get("hostile_only").getAsBoolean();
                Action each = parse(json.has("bientity_action") ? json.get("bientity_action") : json.get("action"));
                if (each == null) return null;
                return (owner, target) -> {
                    if (!(target.level() instanceof ServerLevel level)) return;
                    net.minecraft.world.phys.AABB box = target.getBoundingBox().inflate(radius);
                    double reach = radius * radius;
                    for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class, box)) {
                        if (other.distanceToSqr(target) > reach) continue;
                        if (!Breath.mayBurn(owner, other)) continue;
                        if (hostileOnly && !hostileTo(owner, other)) continue;
                        each.accept(owner, other);
                    }
                };
            }
            case "raise_minion": {
                // a creature with a share of the owner's health and damage; see Minions
                return Minions.parse(json);
            }
            case "target_action", "actor_action": {
                // in our code the action already arrives with the right target
                Action action = parse(json.get("action"));
                return action;
            }
            case "heal": {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 0.0F;
                // a share of the damage the hit just dealt, for lifesteal that only some hits get
                float ofDamage = fraction(json, "fraction_of_damage");
                // a share of the healed one's own max health, so regeneration scales with the body
                float ofMaxHealth = fraction(json, "fraction_of_max_health");
                return (owner, target) -> {
                    float heal = amount + ofDamage * hitDamage + ofMaxHealth * target.getMaxHealth();
                    if (heal > 0.0F && target.isAlive()) target.heal(heal);
                };
            }
            case "damage": {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 0.0F;
                float ofMaxHealth = fraction(json, "fraction_of_max_health");
                float ofHit = fraction(json, "fraction_of_damage_taken");
                // a share of the power owner's own max health, for thorns that scale with toughness
                float ofOwnerMax = fraction(json, "fraction_of_owner_max_health");
                // optional mob max-HP cap (players are always affected regardless of max HP)
                float maxMobHealth = json.has("max_mob_health") ? json.get("max_mob_health").getAsFloat() : 0.0F;
                ResourceLocation typeId = json.has("damage_type")
                    ? ResourceLocation.parse(json.get("damage_type").getAsString())
                    : ResourceLocation.withDefaultNamespace("generic");
                // a reaction to a hit runs in the same tick as that hit, while the target is still
                // invulnerable from it: without this, extra damage smaller than the hit is dropped
                boolean ignoreHurtCooldown = json.has("ignore_hurt_cooldown")
                    && json.get("ignore_hurt_cooldown").getAsBoolean();
                return (owner, target) -> {
                    if (!(target.level() instanceof ServerLevel level)) return;
                    if (maxMobHealth > 0.0F
                        && !(target instanceof net.minecraft.world.entity.player.Player)
                        && target.getMaxHealth() > maxMobHealth) {
                        return;
                    }
                    float total = amount
                        + ofMaxHealth * target.getMaxHealth()
                        + ofHit * hitDamage
                        + ofOwnerMax * owner.getMaxHealth();
                    if (total <= 0.0F) return;
                    if (ignoreHurtCooldown) target.invulnerableTime = 0;
                    target.hurt(damageSource(level, typeId), total);
                };
            }
            case "set_on_fire": {
                float seconds = json.has("duration") ? json.get("duration").getAsFloat() : 3.0F;
                if (seconds <= 0.0F) return (owner, target) -> { };
                return (owner, target) -> {
                    if (target.isAlive() && !target.fireImmune()) target.igniteForSeconds(seconds);
                };
            }
            case "spawn_particles": {
                ResourceLocation particleId = ResourceLocation.parse(json.get("particle").getAsString());
                var particleType = BuiltInRegistries.PARTICLE_TYPE.get(particleId);
                if (!(particleType instanceof net.minecraft.core.particles.SimpleParticleType particle)) {
                    YggdrasilOrigins.LOGGER.warn("Particle {} is not a plain particle - action skipped", particleId);
                    return (owner, target) -> { };
                }
                int count = json.has("count") ? Math.max(1, Math.min(64, json.get("count").getAsInt())) : 8;
                double speed = json.has("speed") ? json.get("speed").getAsDouble() : 0.02;
                double spread = json.has("spread") ? json.get("spread").getAsDouble() : 0.25;
                // a stream from the owner's mouth to the target, for breath and beams
                boolean fromActor = json.has("line_from_actor") && json.get("line_from_actor").getAsBoolean();
                return (owner, target) -> {
                    if (!(target.level() instanceof ServerLevel level)) return;
                    double tx = target.getX();
                    double ty = target.getY() + target.getBbHeight() * 0.6;
                    double tz = target.getZ();
                    if (!fromActor || owner == target) {
                        level.sendParticles(particle, tx, ty, tz, count, spread, spread, spread, speed);
                        return;
                    }
                    var mouth = owner.getEyePosition().add(owner.getLookAngle().scale(0.4)).subtract(0, 0.15, 0);
                    for (int i = 0; i < count; i++) {
                        double t = (i + 0.5) / count;
                        level.sendParticles(particle,
                            mouth.x + (tx - mouth.x) * t,
                            mouth.y + (ty - mouth.y) * t,
                            mouth.z + (tz - mouth.z) * t,
                            1, spread * t, spread * t, spread * t, speed);
                    }
                };
            }
            case "absorb": {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 0.0F;
                float ofMaxHealth = fraction(json, "fraction_of_max_health");
                return (owner, target) -> {
                    // never stacks with a shield already standing - the larger one wins; the
                    // shield makes room for itself in Max Absorption (see Shields)
                    Shields.grant(target, amount + ofMaxHealth * target.getMaxHealth());
                };
            }
            case "apply_effect": {
                List<MobEffectInstance> effects = effects(json);
                if (effects == null) return null;
                return (owner, target) -> effects.forEach(effect -> target.addEffect(new MobEffectInstance(effect)));
            }
            case "clear_effect": {
                if (!json.has("effect") && !json.has("effects")) {
                    return (owner, target) -> target.removeAllEffects();
                }
                List<Holder<MobEffect>> list = effectHolders(json);
                if (list == null) return null;
                return (owner, target) -> list.forEach(target::removeEffect);
            }
            case "play_sound": {
                ResourceLocation soundId = ResourceLocation.parse(json.get("sound").getAsString());
                Optional<Holder.Reference<SoundEvent>> sound = BuiltInRegistries.SOUND_EVENT.getHolder(soundId);
                if (sound.isEmpty()) {
                    YggdrasilOrigins.LOGGER.warn("Sound {} not found - action skipped", soundId);
                    return (owner, target) -> { };
                }
                float volume = json.has("volume") ? json.get("volume").getAsFloat() : 1.0F;
                float pitch = json.has("pitch") ? json.get("pitch").getAsFloat() : 1.0F;
                return (owner, target) -> target.level().playSound(null, target.blockPosition(),
                    sound.get().value(), SoundSource.PLAYERS, volume, pitch);
            }
            case "gain_air": {
                int value = json.get("value").getAsInt();
                return (owner, target) -> target.setAirSupply(
                    Math.min(target.getMaxAirSupply(), target.getAirSupply() + value));
            }
            case "give": {
                JsonObject stackJson = json.getAsJsonObject("stack");
                ResourceLocation itemId = ResourceLocation.parse(
                    stackJson.has("id") ? stackJson.get("id").getAsString() : stackJson.get("item").getAsString());
                Optional<Item> item = BuiltInRegistries.ITEM.getOptional(itemId);
                if (item.isEmpty()) return null;
                int count = stackJson.has("count") ? stackJson.get("count").getAsInt() : 1;
                return (owner, target) -> {
                    if (target instanceof ServerPlayer player) {
                        player.getInventory().placeItemBackInInventory(new ItemStack(item.get(), count));
                    }
                };
            }
            case "random_teleport": {
                int width = json.has("area_width") ? json.get("area_width").getAsInt() : 8;
                int height = json.has("area_height") ? json.get("area_height").getAsInt() : 8;
                int attempts = json.has("attempts") ? json.get("attempts").getAsInt() : 16;
                return (owner, target) -> {
                    ServerLevel level = (ServerLevel) target.level();
                    for (int i = 0; i < attempts; i++) {
                        double x = target.getX() + (target.getRandom().nextDouble() - 0.5) * width;
                        double z = target.getZ() + (target.getRandom().nextDouble() - 0.5) * width;
                        double y = target.getY() + (target.getRandom().nextDouble() - 0.5) * height;
                        BlockPos pos = BlockPos.containing(x, y, z);
                        if (!level.isLoaded(pos)) continue;
                        if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) continue;
                        if (level.getBlockState(pos.below()).isAir()) continue;
                        target.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                        return;
                    }
                };
            }
            case "spawn_entity": {
                ResourceLocation typeId = ResourceLocation.parse(json.get("entity_type").getAsString());
                Optional<net.minecraft.world.entity.EntityType<?>> entityType =
                    BuiltInRegistries.ENTITY_TYPE.getOptional(typeId);
                if (entityType.isEmpty()) return null;
                Action spawned = json.has("entity_action") ? parse(json.get("entity_action")) : null;
                if (json.has("entity_action") && spawned == null) return null;
                List<JsonObject> attributes = new ArrayList<>();
                if (json.has("attributes")) {
                    json.getAsJsonArray("attributes").forEach(e -> attributes.add(e.getAsJsonObject()));
                }
                return (owner, target) -> {
                    if (!(target.level() instanceof ServerLevel level)) return;
                    net.minecraft.world.entity.Entity entity = entityType.get().spawn(
                        level, target.blockPosition(), net.minecraft.world.entity.MobSpawnType.MOB_SUMMONED);
                    if (entity == null) return;
                    if (entity instanceof LivingEntity living) {
                        for (JsonObject attributeJson : attributes) {
                            ResourceLocation attributeId =
                                ResourceLocation.parse(attributeJson.get("attribute").getAsString());
                            BuiltInRegistries.ATTRIBUTE.getHolder(attributeId).ifPresent(holder -> {
                                var instance = living.getAttribute(holder);
                                if (instance == null) return;
                                instance.addOrUpdateTransientModifier(new net.minecraft.world.entity.ai.attributes
                                    .AttributeModifier(
                                    ResourceLocation.fromNamespaceAndPath("yggdrasil_origins",
                                        "spawned_" + attributeId.getPath().replace('.', '_')),
                                    attributeJson.get("amount").getAsDouble(),
                                    switch (attributeJson.get("operation").getAsString()) {
                                        case "add_multiplied_base" -> net.minecraft.world.entity.ai.attributes
                                            .AttributeModifier.Operation.ADD_MULTIPLIED_BASE;
                                        case "add_multiplied_total" -> net.minecraft.world.entity.ai.attributes
                                            .AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                                        default -> net.minecraft.world.entity.ai.attributes
                                            .AttributeModifier.Operation.ADD_VALUE;
                                    }));
                            });
                        }
                        living.setHealth(living.getMaxHealth());
                        // the minion goes for the same target, not for its master
                        if (living instanceof net.minecraft.world.entity.Mob mob && target != owner
                            && target instanceof LivingEntity victim) {
                            mob.setTarget(victim);
                        }
                        if (spawned != null) spawned.accept(owner, living);
                    }
                };
            }
            case "breath": {
                // a cone of fire from the owner's mouth (Dragonborn); see Breath
                return Breath.parse(json);
            }
            case "exhaust": {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 0.0F;
                return (owner, target) -> {
                    if (target instanceof net.minecraft.world.entity.player.Player player && amount > 0.0F) {
                        player.causeFoodExhaustion(amount);
                    }
                };
            }
            case "trigger_cooldown": {
                ResourceLocation power = ResourceLocation.parse(json.get("power").getAsString());
                return (owner, target) -> PowerState.triggerCooldown(owner, power);
            }
            case "change_resource": {
                ResourceLocation power = ResourceLocation.parse(json.get("resource").getAsString());
                int change = json.get("change").getAsInt();
                boolean set = json.has("operation") && json.get("operation").getAsString().equals("set");
                return (owner, target) -> {
                    if (set) PowerState.setResource(owner, power, change);
                    else PowerState.changeResource(owner, power, change);
                };
            }
            case "set_resource": {
                ResourceLocation power = ResourceLocation.parse(json.get("resource").getAsString());
                int value = json.get("value").getAsInt();
                return (owner, target) -> PowerState.setResource(owner, power, value);
            }
            default: {
                var custom = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                    .parseEntityAction(rawType, json);
                return custom == null ? null : custom::accept;
            }
        }
    }

    /** An enemy of the owner: a monster, a player, or a creature that is after the owner. */
    private static boolean hostileTo(ServerPlayer owner, LivingEntity other) {
        if (other instanceof net.minecraft.world.entity.monster.Enemy) return true;
        if (other instanceof net.minecraft.world.entity.player.Player) return true;
        if (other == owner.getLastHurtByMob() || other == owner.getLastHurtMob()) return true;
        return other instanceof net.minecraft.world.entity.Mob mob && mob.getTarget() == owner;
    }

    /** Damage types found missing, said once each rather than on every hit. */
    private static final java.util.Set<ResourceLocation> MISSING_DAMAGE_TYPES =
        java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * The damage source of a type, or plain damage when no installed mod registers that type -
     * the same fallback {@code damage_over_time} has. Origins' own types leave with Origins, and a
     * missing one used to throw on every use, which switched the whole power off.
     */
    private static DamageSource damageSource(ServerLevel level, ResourceLocation typeId) {
        var key = net.minecraft.resources.ResourceKey.create(
            net.minecraft.core.registries.Registries.DAMAGE_TYPE, typeId);
        var holder = level.registryAccess()
            .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getHolder(key);
        if (holder.isPresent()) return new DamageSource(holder.get());
        if (MISSING_DAMAGE_TYPES.add(typeId)) {
            YggdrasilOrigins.LOGGER.warn("Damage type {} is not registered - plain damage is dealt instead", typeId);
        }
        return level.damageSources().generic();
    }

    private static List<MobEffectInstance> effects(JsonObject json) {
        List<MobEffectInstance> out = new ArrayList<>();
        List<JsonObject> raw = new ArrayList<>();
        if (json.has("effect") && json.get("effect").isJsonObject()) raw.add(json.getAsJsonObject("effect"));
        if (json.has("effects")) {
            json.getAsJsonArray("effects").forEach(element -> raw.add(element.getAsJsonObject()));
        }
        for (JsonObject effectJson : raw) {
            String idString = effectJson.has("id")
                ? effectJson.get("id").getAsString()
                : effectJson.get("effect").getAsString();
            Optional<Holder.Reference<MobEffect>> effect =
                BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse(idString));
            if (effect.isEmpty()) return null;
            int duration = effectJson.has("duration") ? effectJson.get("duration").getAsInt() : 100;
            int amplifier = effectJson.has("amplifier") ? effectJson.get("amplifier").getAsInt() : 0;
            out.add(new MobEffectInstance(effect.get(), duration, amplifier, false, false, true));
        }
        return out.isEmpty() ? null : out;
    }

    private static List<Holder<MobEffect>> effectHolders(JsonObject json) {
        List<String> ids = new ArrayList<>();
        if (json.has("effect")) ids.add(json.get("effect").getAsString());
        if (json.has("effects")) json.getAsJsonArray("effects").forEach(e -> ids.add(e.getAsString()));
        List<Holder<MobEffect>> out = new ArrayList<>();
        for (String id : ids) {
            Optional<Holder.Reference<MobEffect>> effect =
                BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse(id));
            if (effect.isEmpty()) return null;
            out.add(effect.get());
        }
        return out;
    }
}
