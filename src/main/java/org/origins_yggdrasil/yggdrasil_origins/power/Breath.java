package org.origins_yggdrasil.yggdrasil_origins.power;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * {@code yggdrasil_origins:breath} - a cone of fire breathed from the owner's eyes.
 * <p>
 * Every living thing whose body lies within {@code range} blocks and within {@code angle} degrees
 * of where the owner looks, and that the owner can see (walls stop it), takes {@code damage} of
 * {@code damage_type} dealt by the owner (so kill credit, PvP rules, fire immunity and Fire
 * Protection all work as for any fire) and burns for {@code fire_seconds}. The owner, their pets
 * and mounts, teammates and armour stands are never touched. Blocks catch fire only with
 * {@code ignite_blocks: true} <i>and</i> the {@code mobGriefing} game rule on, and only where the
 * owner may build. {@code exhaustion} is the hunger it costs.
 * <p>
 * {@code modifiers} add to those numbers while their entity condition holds for the owner, e.g. a
 * path that breathes hotter or a cold that chokes the flame:
 * <pre>{"condition": {"type": "apoli:in_snow"}, "damage": -2, "range": -1.5}</pre>
 * <p>
 * {@code target_action}, if given, runs on every creature the cone reaches, after its damage: a
 * frost breath that slows, a plague breath that poisons.
 */
final class Breath {

    private Breath() {
    }

    /** What modifiers may change. */
    private record Numbers(float range, float angle, float damage, float fireSeconds, float exhaustion) {

        Numbers plus(Numbers other) {
            return new Numbers(range + other.range, angle + other.angle, damage + other.damage,
                fireSeconds + other.fireSeconds, exhaustion + other.exhaustion);
        }
    }

    private record Modifier(Predicate<ServerPlayer> when, Numbers add) {
    }

    static Actions.Action parse(JsonObject json) {
        Numbers base = new Numbers(
            num(json, "range", 5.5F), num(json, "angle", 40.0F), num(json, "damage", 4.0F),
            num(json, "fire_seconds", 4.0F), num(json, "exhaustion", 0.0F));
        ResourceLocation damageType = ResourceLocation.parse(json.has("damage_type")
            ? json.get("damage_type").getAsString() : YggdrasilOrigins.MOD_ID + ":dragon_fire");
        boolean igniteBlocks = json.has("ignite_blocks") && json.get("ignite_blocks").getAsBoolean();
        ParticleOptions flame = particle(json, "particle", ParticleTypes.FLAME);
        ParticleOptions breath = particle(json, "secondary_particle", ParticleTypes.DRAGON_BREATH);
        if (flame == null || breath == null) return null;
        SoundEvent sound = json.has("sound")
            ? BuiltInRegistries.SOUND_EVENT.get(ResourceLocation.parse(json.get("sound").getAsString()))
            : null;
        Actions.Action onTarget = json.has("target_action") ? Actions.parse(json.get("target_action")) : null;
        if (json.has("target_action") && onTarget == null) return null;
        List<Modifier> modifiers = new ArrayList<>();
        if (json.has("modifiers")) {
            for (JsonElement element : json.getAsJsonArray("modifiers")) {
                JsonObject mod = element.getAsJsonObject();
                Predicate<ServerPlayer> when = mod.has("condition")
                    ? Conditions.entity(mod.get("condition")) : player -> true;
                if (when == null) return null;
                modifiers.add(new Modifier(when, new Numbers(num(mod, "range", 0), num(mod, "angle", 0),
                    num(mod, "damage", 0), num(mod, "fire_seconds", 0), num(mod, "exhaustion", 0))));
            }
        }
        return (owner, ignored) -> {
            if (!(owner.level() instanceof ServerLevel level) || !owner.isAlive() || owner.isSpectator()) return;
            Numbers n = base;
            for (Modifier modifier : modifiers) {
                if (modifier.when().test(owner)) n = n.plus(modifier.add());
            }
            breathe(level, owner, n, damageType, igniteBlocks, flame, breath, sound, onTarget);
        };
    }

    private static void breathe(ServerLevel level, ServerPlayer owner, Numbers n, ResourceLocation damageType,
                                boolean igniteBlocks, ParticleOptions flame, ParticleOptions breath,
                                SoundEvent sound, Actions.Action onTarget) {
        float range = Mth.clamp(n.range(), 1.0F, 16.0F);
        float halfAngle = Mth.clamp(n.angle(), 5.0F, 170.0F) * 0.5F * Mth.DEG_TO_RAD;
        float damage = Math.max(0.0F, n.damage());
        float fireSeconds = Math.max(0.0F, n.fireSeconds());
        Vec3 eye = owner.getEyePosition();
        Vec3 look = owner.getLookAngle();
        double cosHalf = Math.cos(halfAngle);

        DamageSource source = damageSource(level, damageType, owner);
        AABB area = new AABB(eye, eye).inflate(range);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> mayBurn(owner, entity))) {
            AABB box = target.getBoundingBox();
            Vec3 nearest = new Vec3(Mth.clamp(eye.x, box.minX, box.maxX),
                Mth.clamp(eye.y, box.minY, box.maxY), Mth.clamp(eye.z, box.minZ, box.maxZ));
            if (nearest.distanceToSqr(eye) > range * range) continue;
            if (!inCone(eye, look, cosHalf, range, box)) continue;
            if (!visible(level, owner, eye, target, box)) continue;
            if (damage > 0.0F) target.hurt(source, damage);
            if (fireSeconds > 0.0F && target.isAlive() && !target.fireImmune()) {
                target.igniteForSeconds(fireSeconds);
            }
            if (onTarget != null && target.isAlive()) onTarget.accept(owner, target);
        }

        if (igniteBlocks && level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING) && owner.mayBuild()) {
            igniteAhead(level, owner, eye, look, range);
        }
        if (n.exhaustion() > 0.0F) owner.causeFoodExhaustion(n.exhaustion());
        spray(level, owner.getRandom(), eye, look, halfAngle, range, flame, breath);
        if (sound != null) {
            level.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(), sound, SoundSource.PLAYERS, 1.0F, 0.9F);
        } else {
            level.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(), SoundEvents.BLAZE_SHOOT,
                SoundSource.PLAYERS, 1.0F, 0.75F);
            level.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(), SoundEvents.ENDER_DRAGON_SHOOT,
                SoundSource.PLAYERS, 0.45F, 1.2F);
        }
    }

    /** Never the owner, a spectator, an armour stand, the owner's pets or mounts, or their team. */
    static boolean mayBurn(ServerPlayer owner, Entity entity) {
        if (!(entity instanceof LivingEntity living) || entity == owner) return false;
        if (!living.isAlive() || living.isSpectator() || living instanceof ArmorStand) return false;
        if (living.isInvulnerable() || owner.isPassengerOfSameVehicle(living)) return false;
        if (owner.isAlliedTo(living) || living.isAlliedTo(owner)) return false;
        if (living instanceof OwnableEntity pet && owner.getUUID().equals(pet.getOwnerUUID())) return false;
        if (living instanceof Player other) {
            if (other.isCreative() || !owner.canHarmPlayer(other)) return false;
        }
        return true;
    }

    /** The look ray passes through the body, or the body's centre lies inside the cone. */
    private static boolean inCone(Vec3 eye, Vec3 look, double cosHalf, float range, AABB box) {
        if (box.contains(eye) || box.inflate(0.2).clip(eye, eye.add(look.scale(range))).isPresent()) return true;
        Vec3 toCentre = box.getCenter().subtract(eye);
        double length = toCentre.length();
        return length < 1.0E-4 || toCentre.dot(look) / length >= cosHalf;
    }

    /** Something solid between the mouth and both the body's centre and its eyes stops the flame. */
    private static boolean visible(ServerLevel level, ServerPlayer owner, Vec3 eye, LivingEntity target, AABB box) {
        if (owner.hasLineOfSight(target)) return true;
        return level.clip(new ClipContext(eye, box.getCenter(), ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, owner)).getType() == HitResult.Type.MISS;
    }

    private static void igniteAhead(ServerLevel level, ServerPlayer owner, Vec3 eye, Vec3 look, float range) {
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(range)),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, owner));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        if (!level.getFluidState(hit.getBlockPos()).isEmpty()) return;
        BlockPos pos = hit.getBlockPos().relative(hit.getDirection());
        if (!level.mayInteract(owner, pos) || !level.isEmptyBlock(pos)) return;
        if (!BaseFireBlock.canBePlacedAt(level, pos, hit.getDirection())) return;
        level.setBlockAndUpdate(pos, BaseFireBlock.getState(level, pos));
    }

    /** Flame and dragon's breath thrown along the cone, a puff of smoke where it dies out. */
    private static void spray(ServerLevel level, RandomSource random, Vec3 eye, Vec3 look, float halfAngle,
                              float range, ParticleOptions flame, ParticleOptions breath) {
        Vec3 mouth = eye.add(look.scale(0.4)).add(0, -0.15, 0);
        double speed = range * 0.075;
        double spread = Math.tan(halfAngle);
        for (int i = 0; i < 34; i++) {
            Vec3 dir = coneDirection(random, look, spread);
            level.sendParticles(flame, mouth.x, mouth.y, mouth.z, 0, dir.x, dir.y, dir.z,
                speed * (0.6 + random.nextDouble() * 0.5));
        }
        for (int i = 0; i < 10; i++) {
            Vec3 dir = coneDirection(random, look, spread * 0.7);
            level.sendParticles(breath, mouth.x, mouth.y, mouth.z, 0, dir.x, dir.y, dir.z, speed * 0.55);
        }
        Vec3 end = eye.add(look.scale(range * 0.85));
        level.sendParticles(ParticleTypes.SMOKE, end.x, end.y, end.z, 8, 0.4, 0.3, 0.4, 0.01);
    }

    private static Vec3 coneDirection(RandomSource random, Vec3 look, double spread) {
        Vec3 random3 = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
        Vec3 perpendicular = random3.subtract(look.scale(random3.dot(look)));
        double length = perpendicular.length();
        if (length < 1.0E-4) return look;
        double off = spread * Math.sqrt(random.nextDouble());
        return look.add(perpendicular.scale(off / length)).normalize();
    }

    /** The owner deals the damage: kill credit, team and PvP rules and death messages follow from it. */
    private static DamageSource damageSource(ServerLevel level, ResourceLocation typeId, ServerPlayer owner) {
        var holder = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
            .getHolder(ResourceKey.create(Registries.DAMAGE_TYPE, typeId));
        if (holder.isPresent()) return new DamageSource(holder.get(), owner);
        return level.damageSources().playerAttack(owner);
    }

    private static ParticleOptions particle(JsonObject json, String key, ParticleOptions fallback) {
        if (!json.has(key)) return fallback;
        var type = BuiltInRegistries.PARTICLE_TYPE.get(ResourceLocation.parse(json.get(key).getAsString()));
        return type instanceof SimpleParticleType simple ? simple : null;
    }

    private static float num(JsonObject json, String key, float fallback) {
        return json.has(key) ? json.get(key).getAsFloat() : fallback;
    }
}
