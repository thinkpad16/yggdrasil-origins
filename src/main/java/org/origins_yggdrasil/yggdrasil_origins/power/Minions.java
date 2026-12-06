package org.origins_yggdrasil.yggdrasil_origins.power;

import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import org.origins_yggdrasil.yggdrasil_origins.mixin.MobGoalsAccessor;

import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minions raised by a power ({@code yggdrasil_origins:raise_minion}): a creature with a share of
 * its owner's health that hits with a share of its owner's damage - physical or magic, whichever
 * the owner is stronger in. It only fights what its owner fights, never the owner or the owner's
 * allies, and crumbles when its time is up, its foe is gone or its owner leaves.
 * <p>
 * A minion is never saved for later: one found in a loaded chunk that this server did not raise
 * in this session (a restart, a chunk saved with it) crumbles on load, so it can never live on as
 * a plain hostile mob.
 */
public final class Minions {

    /** The tag every minion carries, so one left in a saved chunk is recognised on load. */
    public static final String TAG = "yggdrasil_origins.minion";

    private record Minion(UUID owner, long until, boolean magic, float damage) { }

    private static final Map<UUID, Minion> LIVE = new ConcurrentHashMap<>();

    /** Spell power schools that are not damage: the rest of the namespace is. */
    private static final java.util.Set<String> NOT_DAMAGE = java.util.Set.of(
        "generic", "healing", "haste", "critical_chance", "critical_damage");

    private Minions() { }

    static Actions.Action parse(JsonObject json) {
        ResourceLocation typeId = ResourceLocation.parse(json.has("entity_type")
            ? json.get("entity_type").getAsString() : "minecraft:silverfish");
        Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(typeId);
        if (type.isEmpty()) return null;
        float healthShare = num(json, "health_fraction", 0.1F);
        float damageShare = num(json, "damage_fraction", 0.5F);
        int lifetime = json.has("lifetime") ? Math.max(20, json.get("lifetime").getAsInt()) : 400;
        double speed = json.has("speed_bonus") ? json.get("speed_bonus").getAsDouble() : 0.0D;
        return (owner, victim) -> raise(owner, victim, type.get(), healthShare, damageShare, lifetime, speed);
    }

    private static float num(JsonObject json, String key, float fallback) {
        return json.has(key) ? json.get(key).getAsFloat() : fallback;
    }

    private static void raise(ServerPlayer owner, LivingEntity victim, EntityType<?> type, float healthShare,
                              float damageShare, int lifetime, double speed) {
        if (!(victim.level() instanceof ServerLevel level) || victim == owner || !victim.isAlive()) return;
        // a minion only goes for what its owner may hurt
        if (!Breath.mayBurn(owner, victim)) return;
        Entity entity = type.spawn(level, victim.blockPosition(), MobSpawnType.MOB_SUMMONED);
        if (!(entity instanceof Mob mob)) {
            if (entity != null) entity.discard();
            return;
        }
        float physical = (float) owner.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float magic = magicPower(owner);
        boolean isMagic = magic > physical;
        float damage = Math.max(0.5F, (isMagic ? magic : physical) * damageShare);
        float health = Math.max(1.0F, owner.getMaxHealth() * healthShare);

        setBase(mob, Attributes.MAX_HEALTH, health);
        setBase(mob, Attributes.ATTACK_DAMAGE, damage);
        if (speed != 0.0D) {
            AttributeInstance move = mob.getAttribute(Attributes.MOVEMENT_SPEED);
            if (move != null) move.setBaseValue(move.getBaseValue() * (1.0D + speed));
        }
        mob.setHealth(mob.getMaxHealth());
        mob.addTag(TAG);

        // its own mind is replaced: no hiding in stone, no calling its kin, no hunting players
        if (mob instanceof MobGoalsAccessor goals) {
            goals.yggdrasil$goals().removeAllGoals(goal -> true);
            goals.yggdrasil$targets().removeAllGoals(goal -> true);
            goals.yggdrasil$goals().addGoal(0, new FloatGoal(mob));
            if (mob instanceof PathfinderMob walker) {
                goals.yggdrasil$goals().addGoal(1, new MeleeAttackGoal(walker, 1.0D, false));
            }
        }
        mob.setTarget(victim);
        LIVE.put(mob.getUUID(), new Minion(owner.getUUID(), level.getGameTime() + lifetime, isMagic, damage));
        level.sendParticles(ParticleTypes.SOUL, mob.getX(), mob.getY() + 0.3, mob.getZ(), 8, 0.25, 0.2, 0.25, 0.02);
    }

    private static void setBase(LivingEntity living, Holder<Attribute> attribute, double value) {
        AttributeInstance instance = living.getAttribute(attribute);
        if (instance != null) instance.setBaseValue(value);
    }

    /**
     * The owner's strongest damage school, as Spell Power counts it: the school's value scaled by
     * the generic multiplier (100 = no change). Read by attribute id, so without Spell Power this
     * is simply 0 and the minion hits physically.
     */
    static float magicPower(ServerPlayer owner) {
        double generic = 100.0D;
        Optional<Holder.Reference<Attribute>> genericAttribute = BuiltInRegistries.ATTRIBUTE.getHolder(
            ResourceLocation.fromNamespaceAndPath("spell_power", "generic"));
        if (genericAttribute.isPresent() && owner.getAttributes().hasAttribute(genericAttribute.get())) {
            generic = owner.getAttributeValue(genericAttribute.get());
        }
        double best = 0.0D;
        for (Holder.Reference<Attribute> attribute : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            ResourceLocation id = attribute.key().location();
            if (!id.getNamespace().equals("spell_power")) continue;
            String path = id.getPath();
            if (NOT_DAMAGE.contains(path) || path.startsWith("resistance")) continue;
            if (!owner.getAttributes().hasAttribute(attribute)) continue;
            best = Math.max(best, owner.getAttributeValue(attribute));
        }
        return (float) Math.max(0.0D, best * generic / 100.0D);
    }

    /** Whether this entity is a minion raised in this session. */
    public static boolean isMinion(Entity entity) {
        return entity != null && LIVE.containsKey(entity.getUUID());
    }

    /**
     * A hit about to land. {@code false} cancels it: a minion never hurts its owner or anyone its
     * owner may not hurt. A magic minion's bite is dealt again as magic, and that one goes through.
     */
    public static boolean allowDamage(LivingEntity target, DamageSource source, float amount) {
        if (LIVE.isEmpty()) return true;
        Entity attacker = source.getDirectEntity();
        if (attacker == null) return true;
        Minion minion = LIVE.get(attacker.getUUID());
        if (minion == null || !(target.level() instanceof ServerLevel level)) return true;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(minion.owner());
        if (owner == null || !Breath.mayBurn(owner, target)) return false;
        if (minion.magic() && source.is(DamageTypes.MOB_ATTACK)) {
            target.hurt(level.damageSources().indirectMagic(attacker, attacker), amount);
            return false;
        }
        return true;
    }

    /** A minion's hit landed: its owner gets the credit for the kill, as with a tamed wolf. */
    public static void afterDamage(LivingEntity target, DamageSource source) {
        if (LIVE.isEmpty()) return;
        Entity attacker = source.getDirectEntity();
        if (attacker == null) return;
        Minion minion = LIVE.get(attacker.getUUID());
        if (minion == null || !(target.level() instanceof ServerLevel level)) return;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(minion.owner());
        if (owner != null && target != owner) target.setLastHurtByPlayer(owner);
    }

    /** A minion that was not raised in this session (saved in a chunk) crumbles as it loads. */
    public static void onLoad(Entity entity) {
        if (entity.getTags().contains(TAG) && !LIVE.containsKey(entity.getUUID())) entity.discard();
    }

    /** Twice a second: minions whose time, foe or owner is gone crumble. */
    public static void tick(MinecraftServer server) {
        if (LIVE.isEmpty() || server.getTickCount() % 10 != 0) return;
        Iterator<Map.Entry<UUID, Minion>> it = LIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Minion> entry = it.next();
            Minion minion = entry.getValue();
            ServerPlayer owner = server.getPlayerList().getPlayer(minion.owner());
            Mob mob = find(server, entry.getKey());
            if (mob == null || !mob.isAlive()) {
                it.remove();
                continue;
            }
            ServerLevel level = (ServerLevel) mob.level();
            boolean done = owner == null || !owner.isAlive() || owner.level() != level
                || level.getGameTime() >= minion.until() || owner.distanceToSqr(mob) > 48.0D * 48.0D;
            if (!done) {
                LivingEntity target = mob.getTarget();
                if (target == null || !target.isAlive() || !Breath.mayBurn(owner, target)) {
                    // on to whatever the owner fights now, if it is close
                    LivingEntity next = owner.getLastHurtMob();
                    if (next != null && next.isAlive() && next != mob && !isMinion(next)
                            && Breath.mayBurn(owner, next) && next.distanceToSqr(mob) < 16.0D * 16.0D) {
                        mob.setTarget(next);
                    } else {
                        done = true;
                    }
                }
            }
            if (done) {
                level.sendParticles(ParticleTypes.SMOKE, mob.getX(), mob.getY() + 0.2, mob.getZ(),
                    10, 0.2, 0.15, 0.2, 0.02);
                mob.discard();
                it.remove();
            }
        }
    }

    private static Mob find(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity instanceof Mob mob) return mob;
        }
        return null;
    }

    /** How many minions are alive now, for /ygg perf and the tests. */
    public static int alive() {
        return LIVE.size();
    }

    /** Server stop: minions of this session are gone with it (and crumble if their chunk loads again). */
    public static void clear() {
        LIVE.clear();
    }
}
