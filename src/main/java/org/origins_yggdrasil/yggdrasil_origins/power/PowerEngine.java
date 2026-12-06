package org.origins_yggdrasil.yggdrasil_origins.power;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Our own power engine. A type it does not know is reported by {@code /ygg doctor}
 * and its power simply does not run, instead of breaking the rest of the class.
 * <p>
 * RPG-stack attributes are a soft dependency: a missing attribute means the modifier is
 * skipped with a warning, while the power and the mod keep working.
 */
public final class PowerEngine {

    public static final PowerEngine INSTANCE = new PowerEngine();

    private record Mod(Holder<Attribute> attribute, ResourceLocation id, double amount,
                       AttributeModifier.Operation operation) { }

    private sealed interface B { }

    private record Attr(List<Mod> mods, Predicate<ServerPlayer> cond, int tickRate) implements B { }
    private record Eff(Holder<MobEffect> effect, int amplifier, Predicate<ServerPlayer> cond) implements B { }
    private record Immune(List<Holder<MobEffect>> effects) implements B { }
    private record FireImmune() implements B { }
    private record Burn(int interval, int seconds, Predicate<ServerPlayer> cond) implements B { }
    private record Over(int interval, Actions.Action action, Predicate<ServerPlayer> cond) implements B { }
    private record Armor(Map<EquipmentSlot, Predicate<ItemStack>> slots) implements B { }
    private record NoUse(Predicate<ItemStack> item) implements B { }
    private record Cool(int ticks) implements B { }
    private record Res(int min, int max, int start) implements B { }
    /** The "hud_render" flag from the data: such a bar is shown to the player. */
    private record Hud() implements B { }

    /** How noticeable the player is: <1 means noticed later, >1 means sooner. */
    private record Notice(double multiplier) implements B { }

    /**
     * Reaction to a hit taken: an action on self or on the attacker. With {@code shown} the
     * cooldown lives with the active ones ({@link PowerState}), so the HUD shows when it is ready;
     * otherwise it is a quiet rate limit.
     */
    private record WhenHit(Predicate<DamageSource> damage, Predicate<ServerPlayer> self,
                           Predicate<LivingEntity> target, int cooldown,
                           Actions.Action action, boolean toAttacker, boolean shown) implements B { }

    /** Reaction to a hit dealt: an action on the target. */
    /** {@code chance} is rolled before the cooldown, so a miss does not use the cooldown up. */
    private record OnHit(Predicate<LivingEntity> target, int cooldown, float chance, Actions.Action action) implements B { }
    /**
     * An action on the player when they hit something ({@code apoli:self_action_on_hit}), e.g. a
     * breath set off by an attack. The cooldown lives with the active ones, so it shows on the HUD.
     */
    private record SelfOnHit(Predicate<DamageSource> damage, Predicate<LivingEntity> target,
                             Predicate<ServerPlayer> cond, Actions.Action action) implements B { }
    /** An ability the player sets off with the active-ability key ({@code apoli:active_self}). */
    private record Active(Actions.Action action, Predicate<ServerPlayer> cond) implements B { }

    private record NoDeath(Predicate<DamageSource> damage, Predicate<ServerPlayer> self,
                           Actions.Action action) implements B { }

    private enum DmgKind { TAKEN, DEALT, PROJECTILE }

    private record VMod(String operation, double amount) { }

    private record Food(Predicate<ItemStack> item, List<VMod> nutrition, List<VMod> saturation,
                        boolean preventEffects, Actions.Action action) implements B { }
    private record EffectTime(List<Holder<MobEffect>> effects, List<VMod> mods, boolean amplifier) implements B { }
    private record Exhaust(List<VMod> mods) implements B { }
    private record Harvest(Predicate<BlockState> block, boolean allow) implements B { }
    private record NoRegen() implements B { }
    private record Fluid(boolean lava, Predicate<ServerPlayer> cond) implements B { }
    /** Damage of a kind that simply does not land on this player. */
    private record Invuln(Predicate<DamageSource> damage) implements B { }
    /**
     * Damage every {@code interval} ticks while the condition holds, starting once it has held
     * for {@code onset} ticks. {@code type} is null when the pack's damage type is not
     * registered (Origins' own types leave with Origins) - plain damage is dealt instead.
     */
    private record Dot(int interval, int onset, float damage, float damageEasy,
                       ResourceLocation type, Predicate<ServerPlayer> cond) implements B { }
    private record Glow(Predicate<LivingEntity> target) implements B { }
    private record NoWaterPush(Predicate<ServerPlayer> cond) implements B { }
    /** Moves through lava as if it were water, sees through it, and optionally resists lava itself. */
    private record LavaBorn(boolean swim, boolean sight, boolean lavaImmune, double speed) implements B { }

    /** Night vision strength 0..1 - vanilla has none, a client mixin scales the light. */
    private record Vision(float strength) implements B { }

    /**
     * Swim speed. Deliberately NOT a real attribute: the player attribute supplier is built
     * once at startup, and if another mod touches it before our registration runs, the
     * attribute simply would not exist. We compute it ourselves (including conditional modifiers
     * such as water weaknesses suppressed by Water Breathing or Warded), so load order cannot bite.
     */
    private record Swim(double amount, boolean multiplied, Predicate<ServerPlayer> cond) implements B { }
    private record OnBlockBreak(Predicate<BlockState> block, boolean onlyHarvested,
                                Actions.Action action) implements B { }

    private record ModDmg(DmgKind kind, Predicate<DamageSource> damage, Predicate<LivingEntity> target,
                          Predicate<ServerPlayer> self, List<VMod> mods,
                          Actions.Action selfAction, Actions.Action targetAction) implements B { }
    /** Custom third-party power behaviour registered through {@code YggdrasilPowerRegistry}. */
    private record Custom(org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry.CustomPower power,
                          Predicate<ServerPlayer> cond) implements B { }

    /**
     * A prepared layout of the player powers. Walking every power each tick and each hit
     * and running instanceof on it is expensive; this is sorted once, when powers are granted.
     */
    private static final class Cache {

        /** What has to tick, with its interval ready (0 - every tick). */
        private record Timed(ResourceLocation power, B behaviour, int interval) { }

        /** A conditional attribute remembers whether it is applied, to avoid pointless map work. */
        private static final class CondAttr {
            private final Attr attr;
            /** Which power it belongs to, so the client can be told what is in force. */
            private final ResourceLocation power;
            private boolean applied;

            private CondAttr(ResourceLocation power, Attr attr) {
                this.power = power;
                this.attr = attr;
            }
        }

        private final List<Timed> timed = new ArrayList<>();
        private final List<CondAttr> condAttrs = new ArrayList<>();
        private final List<Immune> immunes = new ArrayList<>();
        private final List<Invuln> invulns = new ArrayList<>();
        /** Effects the powers keep on the player - kept through milk and "clear everything". */
        private final List<Holder<MobEffect>> powerEffects = new ArrayList<>();
        private final List<NoUse> noUse = new ArrayList<>();
        private final List<Food> foods = new ArrayList<>();
        private final List<EffectTime> effectTimes = new ArrayList<>();
        private final List<Exhaust> exhausts = new ArrayList<>();
        private final List<Harvest> harvests = new ArrayList<>();
        private final List<Fluid> fluids = new ArrayList<>();
        private final List<ModDmg> taken = new ArrayList<>();
        private final List<ModDmg> dealt = new ArrayList<>();
        private boolean lavaSwim;
        private boolean lavaSight;
        private boolean lavaImmune;
        private double lavaSwimSpeed = 1.0D;
        private final List<Map.Entry<ResourceLocation, WhenHit>> whenHit = new ArrayList<>();
        private final List<Map.Entry<ResourceLocation, OnHit>> onHit = new ArrayList<>();
        private final List<Map.Entry<ResourceLocation, SelfOnHit>> selfOnHit = new ArrayList<>();
        private final List<Map.Entry<ResourceLocation, Active>> actives = new ArrayList<>();
        private final List<NoDeath> noDeath = new ArrayList<>();
        private final List<Map.Entry<ResourceLocation, OnBlockBreak>> onBreak = new ArrayList<>();
        private final List<ResourceLocation> hudPowers = new ArrayList<>();

        private boolean fireImmune;
        private boolean noRegen;
        private boolean noWaterPush;
        /** The same, but only while a condition holds - a ward can switch it off. */
        private final List<Predicate<ServerPlayer>> conditionalWaterPush = new ArrayList<>();
        private boolean glow;
        private boolean lavaWalk;
        private boolean waterWalk;
        private boolean healthMod;
        private float nightVision = 1f;
        private double swim = 1.0D;
        /** Conditional swim speed modifiers (e.g. water weaknesses suppressed by potions/wards). */
        private final List<Swim> conditionalSwims = new ArrayList<>();
        private double lastSyncedSwim = Double.NaN;
        private Boolean lastSyncedWaterPush = null;
        private double notice = 1.0D;
        private boolean empty = true;
    }

    private volatile Map<ResourceLocation, List<B>> supported = Map.of();
    private final Map<UUID, Set<ResourceLocation>> granted = new HashMap<>();
    private final Map<UUID, Cache> caches = new HashMap<>();
    /**
     * Exactly which modifiers we applied to this player, so they come off without a registry walk.
     * A set: a conditional attribute switching on again must not add itself a second time, or a
     * player walking along a forest edge grows this for the whole session.
     */
    private final Map<UUID, Set<Mod>> appliedMods = new HashMap<>();
    /** Who was already swept fully this session (leftovers from older versions). */
    private final Set<UUID> deepSwept = new HashSet<>();
    private final Set<ResourceLocation> missingAttributes = new HashSet<>();
    /** An attribute no installed mod provides -> the powers that refer to it. */
    private final Map<ResourceLocation, Set<ResourceLocation>> missingUsers = new LinkedHashMap<>();
    /** Power -> the type the engine did not recognise. */
    private final Map<ResourceLocation, String> unsupportedPowers = new LinkedHashMap<>();
    /**
     * Powers that parsed fine but ended up empty because every attribute they touch belongs to
     * a mod that is not installed. Telling these apart from a genuinely unknown type matters:
     * the first is "install the mod", the second is "the data or the engine is wrong".
     */
    private final Map<ResourceLocation, Integer> attributeStarvedPowers = new LinkedHashMap<>();
    private int skippedForCurrentPower;
    /** How many modifiers of the current power were given an id of our own. */
    private int generatedIds;
    private ResourceLocation parsing;
    private record HitKey(UUID player, ResourceLocation power) { }

    private final Map<HitKey, Long> hitCooldowns = new HashMap<>();
    /** When a damage-over-time condition started holding, per player and power. */
    private final Map<HitKey, Long> dotSince = new HashMap<>();
    private volatile Set<ResourceLocation> knownPowers = Set.of();
    private int unsupported;
    private long ticks;

    /** Load counters for /ygg perf. */
    private long tickNanos;
    private long tickSamples;
    private long peakNanos;
    private long actionsRun;

    private PowerEngine() { }

    // ------------------------------------------------------------------ loading

    public void load(Map<ResourceLocation, JsonObject> powers) {
        Map<ResourceLocation, List<B>> parsed = new LinkedHashMap<>();
        // before parsing, not after: parsing is what records how far each scan has to count,
        // and wiping that afterwards left every scan counting to the end
        Scans.forgetAll();
        missingAttributes.clear();
        missingUsers.clear();
        unsupportedPowers.clear();
        attributeStarvedPowers.clear();
        unsupported = 0;
        Set<String> disabledPowers = Set.copyOf(YggdrasilOrigins.config().disabledPowers);
        for (Map.Entry<ResourceLocation, JsonObject> entry : powers.entrySet()) {
            if (!disabledPowers.isEmpty() && disabledPowers.contains(entry.getKey().toString())) {
                if (YggdrasilOrigins.config().debugLogging) {
                    YggdrasilOrigins.LOGGER.info("Skipping disabled power from config: {}", entry.getKey());
                }
                continue;
            }
            List<B> behaviours;
            parsing = entry.getKey();
            skippedForCurrentPower = 0;
            generatedIds = 0;
            try {
                behaviours = parse(entry.getValue());
            } catch (Exception e) {
                behaviours = null;  // foreign datapacks take liberties - such a power is skipped
            }
            if (behaviours == null || behaviours.isEmpty()) {
                unsupported++;
                if (skippedForCurrentPower > 0) {
                    attributeStarvedPowers.put(entry.getKey(), skippedForCurrentPower);
                } else {
                    JsonElement type = entry.getValue().get("type");
                    unsupportedPowers.put(entry.getKey(), type == null ? "no type" : type.getAsString());
                }
                continue;
            }
            parsed.put(entry.getKey(), List.copyOf(behaviours));
        }
        supported = Map.copyOf(parsed);
        knownPowers = Set.copyOf(powers.keySet());
        granted.clear();
        caches.clear();
        // a reload is a fresh start for anything that broke, and for the answers kept about
        // ground and neighbours: the questions themselves may have changed
        broken.clear();
        dotSince.clear();
        complained.clear();
        // appliedMods is deliberately kept: it records the modifiers physically written onto
        // players, and a reload does not undo those. Dropping it here would leave the old
        // numbers on everyone who is online - an edit would appear to do nothing.
        deepSwept.clear();
        if (unsupported > 0 || !missingAttributes.isEmpty()) {
            YggdrasilOrigins.LOGGER.warn("Engine: {} powers unrecognised{}", unsupported,
                missingAttributes.isEmpty() ? "" : (", attributes skipped: " + missingAttributes));
        }
    }

    private List<B> parse(JsonObject json) {
        String rawType = json.has("type") ? json.get("type").getAsString() : "";
        String type = Conditions.strip(rawType);
        Predicate<ServerPlayer> cond = null;
        if (json.has("condition")) {
            cond = Conditions.entity(json.get("condition"));
            if (cond == null) return null;
        }
        int tickRate = json.has("tick_rate") ? Math.max(1, json.get("tick_rate").getAsInt()) : 10;

        switch (type) {
            case "attribute", "conditioned_attribute": {
                List<B> out = new ArrayList<>();
                List<Mod> mods = mods(json);
                if (!mods.isEmpty()) out.add(new Attr(mods, cond, tickRate));
                for (Swim swim : swims(json, cond)) out.add(swim);
                return out;
            }
            case "multiple": {
                List<B> all = new ArrayList<>();
                for (Map.Entry<String, JsonElement> child : json.entrySet()) {
                    if (!child.getValue().isJsonObject()) continue;
                    if (child.getKey().equals("condition")) continue;
                    List<B> parts = parse(child.getValue().getAsJsonObject());
                    if (parts == null) return null;
                    all.addAll(parts);
                }
                return all;
            }
            case "night_vision": {
                Holder<MobEffect> effect = effect("minecraft:night_vision");
                if (effect == null) return null;
                float strength = json.has("strength")
                    ? Math.max(0f, Math.min(1f, json.get("strength").getAsFloat()))
                    : 1f;
                return strength >= 1f
                    ? List.of(new Eff(effect, 0, cond))
                    : List.of(new Eff(effect, 0, cond), new Vision(strength));
            }
            case "invisibility": {
                Holder<MobEffect> effect = effect("minecraft:invisibility");
                return effect == null ? null : List.of(new Eff(effect, 0, cond));
            }
            case "status_effect": {
                // "effect" is what we want, "fallback" is what we settle for: the RPG Series
                // effects are richer than the vanilla ones, but the mod must still work without
                // them, so a power names both and the first one actually registered wins.
                Holder<MobEffect> effect = json.has("effect")
                    ? effect(json.get("effect").getAsString()) : null;
                if (effect == null && json.has("fallback")) {
                    effect = effect(json.get("fallback").getAsString());
                }
                if (effect == null) return null;
                if (YggdrasilOrigins.LOGGER.isDebugEnabled()) {
                    YggdrasilOrigins.LOGGER.debug("status_effect uses {}",
                        effect.unwrapKey().map(key -> key.location().toString()).orElse("?"));
                }
                int amplifier = json.has("amplifier") ? json.get("amplifier").getAsInt() : 0;
                return List.of(new Eff(effect, amplifier, cond));
            }
            case "effect_immunity": {
                List<Holder<MobEffect>> list = new ArrayList<>();
                if (json.has("effect")) {
                    Holder<MobEffect> one = effect(json.get("effect").getAsString());
                    if (one == null) return null;
                    list.add(one);
                }
                if (json.has("effects")) {
                    for (JsonElement element : json.getAsJsonArray("effects")) {
                        Holder<MobEffect> one = effect(element.getAsString());
                        if (one == null) return null;
                        list.add(one);
                    }
                }
                return list.isEmpty() ? null : List.of(new Immune(list));
            }
            case "fire_immunity":
                return List.of(new FireImmune());
            case "burn": {
                int interval = json.has("interval") ? json.get("interval").getAsInt() : 20;
                int seconds = json.has("burn_duration") ? json.get("burn_duration").getAsInt() : 1;
                return List.of(new Burn(Math.max(1, interval), seconds, cond));
            }
            case "action_over_time": {
                int interval = json.has("interval") ? Math.max(1, json.get("interval").getAsInt()) : 20;
                Actions.Action action = Actions.parse(json.get("entity_action"));
                if (action == null) return null;
                return List.of(new Over(interval, action, cond));
            }
            case "restrict_armor": {
                Map<EquipmentSlot, Predicate<ItemStack>> slots = new EnumMap<>(EquipmentSlot.class);
                for (Map.Entry<String, EquipmentSlot> pair : Map.of(
                        "head", EquipmentSlot.HEAD, "chest", EquipmentSlot.CHEST,
                        "legs", EquipmentSlot.LEGS, "feet", EquipmentSlot.FEET).entrySet()) {
                    if (!json.has(pair.getKey())) continue;
                    Predicate<ItemStack> item = Conditions.item(json.get(pair.getKey()));
                    if (item == null) return null;
                    slots.put(pair.getValue(), item);
                }
                return slots.isEmpty() ? null : List.of(new Armor(slots));
            }
            case "prevent_item_use": {
                Predicate<ItemStack> item = Conditions.item(json.get("item_condition"));
                return item == null ? null : List.of(new NoUse(item));
            }
            case "action_when_hit", "attacker_action_when_hit": {
                boolean toAttacker = type.equals("attacker_action_when_hit");
                Predicate<DamageSource> damage = DamageConditions.parse(json.get("damage_condition"));
                if (damage == null) return null;
                Predicate<LivingEntity> target = json.has("target_condition")
                    ? Conditions.living(json.get("target_condition")) : null;
                if (json.has("target_condition") && target == null) return null;
                Actions.Action action = Actions.parse(
                    json.has("entity_action") ? json.get("entity_action") : json.get("bientity_action"));
                if (action == null) return null;
                int cooldown = json.has("cooldown") ? json.get("cooldown").getAsInt() : 0;
                if (rendersHud(json) && cooldown > 0) {
                    // a passive that fires when hit, with its readiness on the HUD like an active one
                    return List.of(new WhenHit(damage, cond, target, cooldown, action, toAttacker, true),
                        new Cool(cooldown), new Hud());
                }
                return List.of(new WhenHit(damage, cond, target, cooldown, action, toAttacker, false));
            }
            case "target_action_on_hit": {
                Predicate<LivingEntity> target = Conditions.living(json.get("target_condition"));
                if (target == null) return null;
                Actions.Action action = Actions.parse(json.get("entity_action"));
                if (action == null) return null;
                int cooldown = json.has("cooldown") ? json.get("cooldown").getAsInt() : 0;
                float chance = json.has("chance") ? json.get("chance").getAsFloat() : 1.0F;
                return List.of(new OnHit(target, cooldown, chance, action));
            }
            case "self_action_on_hit": {
                // fires on the attacker when their hit lands; the cooldown starts when it fires
                Predicate<DamageSource> damage = DamageConditions.parse(json.get("damage_condition"));
                if (damage == null) return null;
                Predicate<LivingEntity> target = json.has("target_condition")
                    ? Conditions.living(json.get("target_condition")) : null;
                if (json.has("target_condition") && target == null) return null;
                Actions.Action action = Actions.parse(json.get("entity_action"));
                if (action == null) return null;
                int cooldown = json.has("cooldown") ? Math.max(0, json.get("cooldown").getAsInt()) : 1;
                List<B> out = new ArrayList<>();
                out.add(new SelfOnHit(damage, target, cond, action));
                if (cooldown > 0) out.add(new Cool(cooldown));
                if (rendersHud(json)) out.add(new Hud());
                return out;
            }
            case "active_self": {
                // set off with the active-ability key; the cooldown starts when it fires
                Actions.Action action = Actions.parse(json.get("entity_action"));
                if (action == null) return null;
                int cooldown = json.has("cooldown") ? Math.max(0, json.get("cooldown").getAsInt()) : 1;
                List<B> out = new ArrayList<>();
                out.add(new Active(action, cond));
                if (cooldown > 0) out.add(new Cool(cooldown));
                if (rendersHud(json)) out.add(new Hud());
                return out;
            }
            case "prevent_death": {
                Predicate<DamageSource> damage = DamageConditions.parse(json.get("damage_condition"));
                if (damage == null) return null;
                Actions.Action action = json.has("entity_action")
                    ? Actions.parse(json.get("entity_action"))
                    : (owner, victim) -> { };
                if (action == null) return null;
                return List.of(new NoDeath(damage, cond, action));
            }
            case "modify_damage_taken", "modify_damage_dealt", "modify_projectile_damage": {
                DmgKind kind = switch (type) {
                    case "modify_damage_taken" -> DmgKind.TAKEN;
                    case "modify_projectile_damage" -> DmgKind.PROJECTILE;
                    default -> DmgKind.DEALT;
                };
                List<VMod> mods = new ArrayList<>();
                if (json.has("modifier")) mods.add(vmod(json.getAsJsonObject("modifier")));
                if (json.has("modifiers")) {
                    json.getAsJsonArray("modifiers").forEach(e -> mods.add(vmod(e.getAsJsonObject())));
                }
                Predicate<DamageSource> damage = DamageConditions.parse(json.get("damage_condition"));
                if (damage == null) return null;
                Predicate<LivingEntity> target = Conditions.living(json.get("target_condition"));
                if (target == null) return null;
                Actions.Action selfAction = json.has("self_action") ? Actions.parse(json.get("self_action")) : null;
                if (json.has("self_action") && selfAction == null) return null;
                Actions.Action targetAction = json.has("target_action") ? Actions.parse(json.get("target_action")) : null;
                if (json.has("target_action") && targetAction == null) return null;
                return List.of(new ModDmg(kind, damage, target, cond, List.copyOf(mods), selfAction, targetAction));
            }
            case "modify_food": {
                Predicate<ItemStack> item = json.has("item_condition")
                    ? Conditions.item(json.get("item_condition"))
                    : stack -> true;
                if (item == null) return null;
                List<VMod> nutrition = vmods(json, "food_modifier", "food_modifiers");
                List<VMod> saturation = vmods(json, "saturation_modifier", "saturation_modifiers");
                boolean prevent = json.has("prevent_effects") && json.get("prevent_effects").getAsBoolean();
                Actions.Action action = json.has("entity_action") ? Actions.parse(json.get("entity_action")) : null;
                if (json.has("entity_action") && action == null) return null;
                return List.of(new Food(item, nutrition, saturation, prevent, action));
            }
            case "modify_status_effect_duration", "modify_status_effect_amplifier": {
                List<Holder<MobEffect>> effects = new ArrayList<>();
                if (json.has("status_effect")) {
                    Holder<MobEffect> one = effect(json.get("status_effect").getAsString());
                    if (one == null) return null;
                    effects.add(one);
                }
                if (json.has("status_effects")) {
                    for (JsonElement element : json.getAsJsonArray("status_effects")) {
                        Holder<MobEffect> one = effect(element.getAsString());
                        if (one != null) effects.add(one);
                    }
                }
                if (effects.isEmpty()) return null;
                return List.of(new EffectTime(effects, vmods(json, "modifier", "modifiers"),
                    type.endsWith("amplifier")));
            }
            case "modify_exhaustion":
                return List.of(new Exhaust(vmods(json, "modifier", "modifiers")));
            case "modify_harvest": {
                Predicate<BlockState> block = Conditions.block(json.get("block_condition"));
                if (block == null) return null;
                boolean allow = !json.has("allow") || json.get("allow").getAsBoolean();
                return List.of(new Harvest(block, allow));
            }
            case "disable_regen":
                return List.of(new NoRegen());
            case "invulnerability": {
                Predicate<DamageSource> damage = DamageConditions.parse(json.get("damage_condition"));
                return damage == null ? null : List.of(new Invuln(damage));
            }
            case "damage_over_time": {
                int interval = json.has("interval") ? Math.max(1, json.get("interval").getAsInt()) : 20;
                int onset = json.has("onset_delay") ? Math.max(0, json.get("onset_delay").getAsInt()) : interval;
                float damage = json.get("damage").getAsFloat();
                float easy = json.has("damage_easy") ? json.get("damage_easy").getAsFloat() : damage;
                ResourceLocation damageType = json.has("damage_type")
                    ? ResourceLocation.tryParse(json.get("damage_type").getAsString()) : null;
                // "protection_enchantment" is not read: the one the packs name is Origins' own
                // and is gone without it
                return List.of(new Dot(interval, onset, damage, easy, damageType, cond));
            }
            case "ignore_water":
                return List.of(new NoWaterPush(cond));
            case "action_on_block_break": {
                Predicate<BlockState> block = json.has("block_condition")
                    ? Conditions.block(json.get("block_condition"))
                    : state -> true;
                if (block == null) return null;
                Actions.Action action = Actions.parse(json.get("entity_action"));
                if (action == null) return null;
                boolean onlyHarvested = json.has("only_when_harvested")
                    && json.get("only_when_harvested").getAsBoolean();
                return List.of(new OnBlockBreak(block, onlyHarvested, action));
            }
            case "walk_on_fluid": {
                ResourceLocation fluid = ResourceLocation.parse(json.get("fluid").getAsString());
                return List.of(new Fluid(fluid.getPath().contains("lava"), cond));
            }
            case "lava_born": {
                boolean swim = !json.has("swim") || json.get("swim").getAsBoolean();
                boolean sight = !json.has("sight") || json.get("sight").getAsBoolean();
                boolean lavaImmune = json.has("lava_immune") && json.get("lava_immune").getAsBoolean();
                double speed = json.has("speed") ? Math.max(0.1D, json.get("speed").getAsDouble()) : 1.0D;
                return swim || sight || lavaImmune ? List.of(new LavaBorn(swim, sight, lavaImmune, speed)) : null;
            }
            case "entity_glow": {
                Predicate<LivingEntity> target = Conditions.living(json.get("entity_condition"));
                return target == null ? null : List.of(new Glow(target));
            }
            case "nature": {
                List<B> out = new ArrayList<>();
                if (json.has("notice")) out.add(new Notice(json.get("notice").getAsDouble()));
                return out.isEmpty() ? null : out;
            }
            case "cooldown": {
                int length = json.has("cooldown") ? json.get("cooldown").getAsInt() : 20;
                return rendersHud(json)
                    ? List.of(new Cool(length), new Hud())
                    : List.of(new Cool(length));
            }
            case "resource": {
                int min = json.has("min") ? json.get("min").getAsInt() : 0;
                int max = json.has("max") ? json.get("max").getAsInt() : 1;
                int start = json.has("start_value") ? json.get("start_value").getAsInt() : min;
                return json.has("hud_render")
                    ? List.of(new Res(min, max, start), new Hud())
                    : List.of(new Res(min, max, start));
            }
            default: {
                var custom = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                    .parsePowerType(rawType, json);
                return custom == null ? null : List.of(new Custom(custom, cond));
            }
        }
    }

    /** Apoli's {@code hud_render}: present, and not {@code "should_render": false}. */
    private static boolean rendersHud(JsonObject json) {
        if (!json.has("hud_render")) return false;
        JsonElement hud = json.get("hud_render");
        if (hud.isJsonPrimitive()) return hud.getAsBoolean();
        return !hud.isJsonObject() || !hud.getAsJsonObject().has("should_render")
            || hud.getAsJsonObject().get("should_render").getAsBoolean();
    }

    private static List<VMod> vmods(JsonObject json, String single, String plural) {
        List<VMod> mods = new ArrayList<>();
        if (json.has(single)) mods.add(vmod(json.getAsJsonObject(single)));
        if (json.has(plural)) json.getAsJsonArray(plural).forEach(e -> mods.add(vmod(e.getAsJsonObject())));
        return List.copyOf(mods);
    }

    private static VMod vmod(JsonObject json) {
        return new VMod(json.has("operation") ? json.get("operation").getAsString() : "multiply_base_additive",
            json.get("amount").getAsDouble());
    }

    private Holder<MobEffect> effect(String id) {
        Optional<Holder.Reference<MobEffect>> effect =
            BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse(id));
        return effect.orElse(null);
    }

    /** Name of the "attribute" we compute ourselves. */
    private static final ResourceLocation SWIM_SPEED =
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "swim_speed");

    private List<Swim> swims(JsonObject json, Predicate<ServerPlayer> cond) {
        List<Swim> out = new ArrayList<>();
        List<JsonObject> raw = new ArrayList<>();
        if (json.has("modifier")) raw.add(json.getAsJsonObject("modifier"));
        if (json.has("modifiers")) {
            json.getAsJsonArray("modifiers").forEach(element -> raw.add(element.getAsJsonObject()));
        }
        for (JsonObject modifier : raw) {
            if (!modifier.has("attribute")) continue;
            if (!SWIM_SPEED.equals(ResourceLocation.parse(modifier.get("attribute").getAsString()))) continue;
            String operation = modifier.has("operation") ? modifier.get("operation").getAsString() : "add_value";
            out.add(new Swim(modifier.get("amount").getAsDouble(), !operation.equals("add_value"), cond));
        }
        return out;
    }

    private List<Mod> mods(JsonObject json) {
        List<Mod> mods = new ArrayList<>();
        if (json.has("modifier")) add(mods, json.getAsJsonObject("modifier"));
        if (json.has("modifiers")) {
            json.getAsJsonArray("modifiers").forEach(element -> add(mods, element.getAsJsonObject()));
        }
        return mods;
    }

    private void add(List<Mod> mods, JsonObject json) {
        if (!json.has("attribute")) return;
        ResourceLocation attributeId = ResourceLocation.parse(json.get("attribute").getAsString());
        if (SWIM_SPEED.equals(attributeId)) return;
        Optional<Holder.Reference<Attribute>> attribute = BuiltInRegistries.ATTRIBUTE.getHolder(attributeId);
        if (attribute.isEmpty()) {
            if (missingAttributes.add(attributeId)) {
                YggdrasilOrigins.LOGGER.warn("Attribute {} is absent in this pack - modifier skipped", attributeId);
            }
            skippedForCurrentPower++;
            if (parsing != null) {
                missingUsers.computeIfAbsent(attributeId, id -> new LinkedHashSet<>()).add(parsing);
            }
            return;
        }
        mods.add(new Mod(attribute.get(),
            modifierId(json),
            json.get("amount").getAsDouble(),
            switch (json.has("operation") ? json.get("operation").getAsString() : "add_value") {
                case "add_multiplied_base" -> AttributeModifier.Operation.ADD_MULTIPLIED_BASE;
                case "add_multiplied_total" -> AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                default -> AttributeModifier.Operation.ADD_VALUE;
            }));
    }

    /**
     * The modifier id. Apoli lets a pack leave it out or write a wildcard ({@code "*:*"}) and
     * makes one up from the power; such an id is not even a valid location, so reading it
     * threw and the whole power was reported as an unknown type. We make one up too, in our
     * own namespace, so the leftovers sweep still recognises it.
     */
    private ResourceLocation modifierId(JsonObject json) {
        String raw = json.has("id") ? json.get("id").getAsString() : "";
        if (!raw.isEmpty() && raw.indexOf('*') < 0) {
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id != null) return id;
        }
        String owner = parsing == null ? "unknown" : parsing.getNamespace() + "/" + parsing.getPath();
        return ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID,
            "power/" + owner + "/" + generatedIds++);
    }

    // ------------------------------------------------------------------ reports

    /** How many power types the engine recognised - for the single log line. */
    public int grantedTypes() {
        return supported.size();
    }

    public boolean supports(ResourceLocation powerId) {
        return supported.containsKey(powerId);
    }

    public int cooldownLength(ResourceLocation power) {
        for (B behaviour : supported.getOrDefault(power, List.of())) {
            if (behaviour instanceof Cool cool) return cool.ticks();
        }
        return 0;
    }

    public int resourceStart(ResourceLocation power) {
        for (B behaviour : supported.getOrDefault(power, List.of())) {
            if (behaviour instanceof Res res) return res.start();
        }
        return 0;
    }

    public int resourceMin(ResourceLocation power) {
        for (B behaviour : supported.getOrDefault(power, List.of())) {
            if (behaviour instanceof Res res) return res.min();
        }
        return 0;
    }

    public int resourceMax(ResourceLocation power) {
        for (B behaviour : supported.getOrDefault(power, List.of())) {
            if (behaviour instanceof Res res) return res.max();
        }
        return 1;
    }

    /** Player powers that ask for a HUD bar. */
    public List<ResourceLocation> hudPowers(ServerPlayer player) {
        return cache(player).hudPowers;
    }

    public int clampResource(ResourceLocation power, int value) {
        for (B behaviour : supported.getOrDefault(power, List.of())) {
            if (behaviour instanceof Res res) return Math.max(res.min(), Math.min(res.max(), value));
        }
        return value;
    }

    /**
     * The conditional powers that are in force for this player at this moment. The screen
     * shows them, so that a path which only works in the forest says when it is working.
     */
    public List<ResourceLocation> activeConditions(ServerPlayer player) {
        Cache cache = caches.get(player.getUUID());
        if (cache == null || cache.condAttrs.isEmpty()) return List.of();
        List<ResourceLocation> on = new ArrayList<>(2);
        for (int i = 0; i < cache.condAttrs.size(); i++) {
            Cache.CondAttr state = cache.condAttrs.get(i);
            if (state.applied && !on.contains(state.power)) on.add(state.power);
        }
        return on;
    }

    private static final Cache EMPTY = new Cache();

    /** The "is applied" memory of a conditional attribute for this player. */
    private Cache.CondAttr state(ServerPlayer player, Attr attr) {
        Cache cache = caches.get(player.getUUID());
        if (cache == null) return null;
        for (int i = 0; i < cache.condAttrs.size(); i++) {
            if (cache.condAttrs.get(i).attr == attr) return cache.condAttrs.get(i);
        }
        return null;
    }

    /** The player layout; built once whenever the power set changes. */
    private Cache cache(ServerPlayer player) {
        Cache cache = caches.get(player.getUUID());
        return cache == null ? EMPTY : cache;
    }

    private void rebuild(ServerPlayer player) {
        Set<ResourceLocation> ids = granted.get(player.getUUID());
        if (ids == null || ids.isEmpty()) {
            caches.remove(player.getUUID());
            return;
        }
        Cache cache = new Cache();
        for (ResourceLocation id : ids) {
            for (B behaviour : supported.getOrDefault(id, List.of())) {
                cache.empty = false;
                sort(cache, id, behaviour);
            }
        }
        cache.hudPowers.sort(java.util.Comparator.comparing(ResourceLocation::toString));
        caches.put(player.getUUID(), cache);
    }

    /** Files a single behaviour onto the right cache shelf. */
    private void sort(Cache cache, ResourceLocation id, B behaviour) {
        if (behaviour instanceof Attr attr) {
            if (attr.cond() != null) {
                cache.condAttrs.add(new Cache.CondAttr(id, attr));
                cache.timed.add(new Cache.Timed(id, attr, attr.tickRate()));
            }
            for (Mod mod : attr.mods()) {
                if (mod.attribute().value() == net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH.value()) {
                    cache.healthMod = true;
                }
            }
            return;
        }
        if (behaviour instanceof Eff eff) {
            // a permanent effect is re-checked too, more slowly. Milk and "clear everything"
            // pass it by (EffectClearMixin); this catches anything that removes it by name,
            // which would otherwise take it away until the next respawn
            cache.timed.add(new Cache.Timed(id, eff, eff.cond() != null ? 5 : 20));
            if (!cache.powerEffects.contains(eff.effect())) cache.powerEffects.add(eff.effect());
            return;
        }
        if (behaviour instanceof Immune immune) {
            cache.immunes.add(immune);
            // safety net: another mod could apply the effect bypassing canBeAffected
            cache.timed.add(new Cache.Timed(id, immune, 20));
            return;
        }
        if (behaviour instanceof FireImmune) {
            cache.fireImmune = true;
            cache.timed.add(new Cache.Timed(id, behaviour, 5));
            return;
        }
        if (behaviour instanceof Burn burn) {
            cache.timed.add(new Cache.Timed(id, burn, burn.interval()));
            return;
        }
        if (behaviour instanceof Over over) {
            cache.timed.add(new Cache.Timed(id, over, over.interval()));
            return;
        }
        if (behaviour instanceof Armor) {
            cache.timed.add(new Cache.Timed(id, behaviour, 10));
            return;
        }
        if (behaviour instanceof NoUse noUse) {
            cache.noUse.add(noUse);
            return;
        }
        if (behaviour instanceof Food food) {
            cache.foods.add(food);
            return;
        }
        if (behaviour instanceof EffectTime time) {
            cache.effectTimes.add(time);
            return;
        }
        if (behaviour instanceof Exhaust exhaust) {
            cache.exhausts.add(exhaust);
            return;
        }
        if (behaviour instanceof Harvest harvest) {
            cache.harvests.add(harvest);
            return;
        }
        if (behaviour instanceof Fluid fluid) {
            cache.fluids.add(fluid);
            if (fluid.lava()) cache.lavaWalk = true;
            else cache.waterWalk = true;
            return;
        }
        if (behaviour instanceof NoRegen) {
            cache.noRegen = true;
            return;
        }
        if (behaviour instanceof Invuln invuln) {
            cache.invulns.add(invuln);
            return;
        }
        if (behaviour instanceof Dot dot) {
            cache.timed.add(new Cache.Timed(id, dot, dot.interval()));
            return;
        }
        if (behaviour instanceof LavaBorn lava) {
            if (lava.swim()) {
                cache.lavaSwim = true;
                cache.lavaSwimSpeed = Math.max(cache.lavaSwimSpeed, lava.speed());
            }
            if (lava.sight()) cache.lavaSight = true;
            if (lava.lavaImmune()) {
                cache.lavaImmune = true;
                cache.timed.add(new Cache.Timed(id, lava, 5));
            }
            return;
        }
        if (behaviour instanceof NoWaterPush push) {
            if (push.cond() == null) cache.noWaterPush = true;
            else cache.conditionalWaterPush.add(push.cond());
            return;
        }
        if (behaviour instanceof Glow) {
            cache.glow = true;
            return;
        }
        if (behaviour instanceof Vision vision) {
            cache.nightVision = Math.min(cache.nightVision, vision.strength());
            return;
        }
        if (behaviour instanceof Swim swim) {
            if (swim.cond() == null) {
                cache.swim = swim.multiplied() ? cache.swim * (1.0D + swim.amount()) : cache.swim + swim.amount();
                if (cache.swim < 0.0D) cache.swim = 0.0D;
            } else {
                cache.conditionalSwims.add(swim);
            }
            return;
        }
        if (behaviour instanceof ModDmg mod) {
            if (mod.kind() == DmgKind.TAKEN) cache.taken.add(mod);
            else cache.dealt.add(mod);
            return;
        }
        if (behaviour instanceof WhenHit hit) {
            cache.whenHit.add(Map.entry(id, hit));
            return;
        }
        if (behaviour instanceof OnHit hit) {
            cache.onHit.add(Map.entry(id, hit));
            return;
        }
        if (behaviour instanceof SelfOnHit hit) {
            cache.selfOnHit.add(Map.entry(id, hit));
            return;
        }
        if (behaviour instanceof Active active) {
            cache.actives.add(Map.entry(id, active));
            return;
        }
        if (behaviour instanceof NoDeath death) {
            cache.noDeath.add(death);
            return;
        }
        if (behaviour instanceof OnBlockBreak onBreak) {
            cache.onBreak.add(Map.entry(id, onBreak));
            return;
        }
        if (behaviour instanceof Notice notice) {
            cache.notice *= notice.multiplier();
            return;
        }
        if (behaviour instanceof Hud) {
            cache.hudPowers.add(id);
            return;
        }
        if (behaviour instanceof Custom custom && custom.power().tickInterval() > 0) {
            cache.timed.add(new Cache.Timed(id, custom, Math.max(1, custom.power().tickInterval())));
        }
    }

    /** Noticeability multiplier for {@code LivingEntity#getVisibilityPercent}. */
    public double noticeMultiplier(ServerPlayer player) {
        Cache cache = caches.get(player.getUUID());
        return cache == null ? 1.0D : cache.notice;
    }

    public int grantedCount(ServerPlayer player) {
        Set<ResourceLocation> ids = granted.get(player.getUUID());
        return ids == null ? 0 : ids.size();
    }

    /** Returns {@code true} if the player currently has {@code powerId} active in the engine. */
    public boolean hasGrantedPower(ServerPlayer player, ResourceLocation powerId) {
        if (player == null || powerId == null) return false;
        Set<ResourceLocation> ids = granted.get(player.getUUID());
        return ids != null && ids.contains(powerId);
    }

    /** true - the effect cannot be applied at all (immunity), not "we will remove it next tick". */
    public boolean immuneTo(ServerPlayer player, Holder<MobEffect> effect) {
        List<Immune> immunes = cache(player).immunes;
        for (int i = 0; i < immunes.size(); i++) {
            List<Holder<MobEffect>> effects = immunes.get(i).effects();
            for (int j = 0; j < effects.size(); j++) {
                if (effects.get(j).value() == effect.value()) return true;
            }
        }
        return false;
    }

    /**
     * Takes the effects this player's powers keep out of the effect map, so a "clear
     * everything" (milk, {@code /effect clear}, a clear_effect action) passes them by; the
     * caller puts them back afterwards. Only the endless ones are ours - a potion of the same
     * effect is fair game for milk.
     * <p>
     * Taken out of the map directly, not removed: nothing is told they left, so the client
     * sees no flicker and the effect's own attribute modifiers stay where they are.
     */
    public List<MobEffectInstance> liftPowerEffects(ServerPlayer player,
                                                    Map<Holder<MobEffect>, MobEffectInstance> active) {
        List<Holder<MobEffect>> effects = cache(player).powerEffects;
        if (effects.isEmpty() || active.isEmpty()) return List.of();
        List<MobEffectInstance> lifted = null;
        for (int i = 0; i < effects.size(); i++) {
            MobEffectInstance instance = active.get(effects.get(i));
            if (instance == null || !instance.isInfiniteDuration()) continue;
            active.remove(effects.get(i));
            if (lifted == null) lifted = new ArrayList<>(effects.size());
            lifted.add(instance);
        }
        return lifted == null ? List.of() : lifted;
    }

    /** true - a power makes this damage not land at all. */
    public boolean invulnerableTo(ServerPlayer player, DamageSource source) {
        List<Invuln> list = cache(player).invulns;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).damage().test(source)) return true;
        }
        return false;
    }

    public boolean fireImmune(ServerPlayer player) {
        return cache(player).fireImmune;
    }

    public boolean preventsUse(ServerPlayer player, ItemStack stack) {
        List<NoUse> list = cache(player).noUse;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).item().test(stack)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ granting

    public void grant(ServerPlayer player, ResourceLocation powerId) {
        grantAll(player, List.of(powerId));
    }

    /** Grants several powers and rebuilds the player layout once, not once per power. */
    public void grantAll(ServerPlayer player, java.util.Collection<ResourceLocation> powerIds) {
        boolean any = false;
        for (ResourceLocation powerId : powerIds) {
            List<B> behaviours = supported.get(powerId);
            if (behaviours == null) continue;
            granted.computeIfAbsent(player.getUUID(), uuid -> new HashSet<>()).add(powerId);
            for (B behaviour : behaviours) {
                if (behaviour instanceof Attr attr && attr.cond() == null) apply(player, attr.mods(), true);
                if (behaviour instanceof Eff eff && eff.cond() == null) addEffect(player, eff);
                if (behaviour instanceof Custom custom) {
                    try {
                        custom.power().onGrant(player);
                    } catch (Exception | LinkageError failed) {
                        breakPower(powerId, failed);
                    }
                }
            }
            any = true;
        }
        if (!any) return;
        rebuild(player);
        clampHealth(player);
    }

    public void revokeAll(ServerPlayer player) {
        Set<ResourceLocation> ids = granted.get(player.getUUID());
        if (ids != null) {
            for (ResourceLocation id : ids) {
                for (B behaviour : supported.getOrDefault(id, List.of())) {
                    if (behaviour instanceof Eff eff) removeEffect(player, eff);
                    if (behaviour instanceof Custom custom) {
                        try {
                            custom.power().onRevoke(player);
                        } catch (Exception | LinkageError failed) {
                            complain("custom revoke (" + id + ")", failed);
                        }
                    }
                }
            }
        }
        granted.remove(player.getUUID());
        caches.remove(player.getUUID());

        // remove exactly what we applied ourselves
        Set<Mod> mine = appliedMods.remove(player.getUUID());
        if (mine != null) {
            for (Mod mod : mine) {
                AttributeInstance instance = player.getAttribute(mod.attribute());
                if (instance != null) instance.removeModifier(mod.id());
            }
        }

        // once per session we walk the registry fully, in case an older version of the mod
        // left modifiers written into the player data
        if (deepSwept.add(player.getUUID())) {
            for (Holder.Reference<Attribute> attribute : allAttributes()) {
                if (!player.getAttributes().hasAttribute(attribute)) continue;
                AttributeInstance instance = player.getAttribute(attribute);
                if (instance == null) continue;
                List<ResourceLocation> stale = AttributeGuard.modifiers(player, instance).stream()
                    .map(AttributeModifier::id)
                    .filter(id -> id.getNamespace().equals(YggdrasilOrigins.MOD_ID))
                    .toList();
                stale.forEach(instance::removeModifier);
            }
        }
        clampHealth(player);
    }

    /** The full attribute list is cached: the registry does not change during a game. */
    private static List<Holder.Reference<Attribute>> attributeList;

    private static List<Holder.Reference<Attribute>> allAttributes() {
        if (attributeList == null) {
            attributeList = BuiltInRegistries.ATTRIBUTE.holders().toList();
        }
        return attributeList;
    }

    public void forget(UUID uuid) {
        granted.remove(uuid);
        caches.remove(uuid);
        appliedMods.remove(uuid);
        deepSwept.remove(uuid);
        hitCooldowns.keySet().removeIf(key -> key.player().equals(uuid));
        dotSince.keySet().removeIf(key -> key.player().equals(uuid));
        LAST_COMBAT.remove(uuid);
        Conditions.forget(uuid);
        PowerState.forget(uuid);
    }

    /** Clears all per-server runtime state on server shutdown (prevents leaks across restarts/worlds). */
    public void clearRuntimeState() {
        granted.clear();
        caches.clear();
        appliedMods.clear();
        deepSwept.clear();
        hitCooldowns.clear();
        dotSince.clear();
        LAST_COMBAT.clear();
        broken.clear();
        complained.clear();
        AttributeGuard.forgetReports();
        ticks = 0L;
        resetPerformance();
        Scans.forgetAll();
        Conditions.clearRuntimeState();
    }

    private void apply(ServerPlayer player, List<Mod> mods, boolean on) {
        for (Mod mod : mods) {
            AttributeInstance instance = player.getAttribute(mod.attribute());
            if (instance == null) continue;
            if (on) {
                AttributeModifier existing = instance.getModifier(mod.id());
                // the operation counts too: a flat bonus that became a percentage keeps its id
                if (existing == null || existing.amount() != mod.amount()
                        || existing.operation() != mod.operation()) {
                    instance.addOrUpdateTransientModifier(
                        new AttributeModifier(mod.id(), mod.amount(), mod.operation()));
                }
                appliedMods.computeIfAbsent(player.getUUID(), uuid -> new LinkedHashSet<>()).add(mod);
            } else {
                instance.removeModifier(mod.id());
            }
        }
    }

    private void addEffect(ServerPlayer player, Eff eff) {
        MobEffectInstance current = player.getEffect(eff.effect());
        if (current != null && current.isInfiniteDuration()) return;
        player.addEffect(new MobEffectInstance(eff.effect(), -1, eff.amplifier(), true, false, false));
    }

    private void removeEffect(ServerPlayer player, Eff eff) {
        MobEffectInstance current = player.getEffect(eff.effect());
        // foreign potions are left alone: our effects are infinite
        if (current != null && current.isInfiniteDuration()) player.removeEffect(eff.effect());
    }

    /**
     * Health back under max health. Max health is read through {@link AttributeGuard}: if another
     * mod damaged its modifier maps (by changing them off the server thread) the read used to throw
     * here and stop the server tick; now the attribute is rebuilt, or the check waits a tick.
     */
    private void clampHealth(ServerPlayer player) {
        float max = AttributeGuard.maxHealth(player);
        if (Float.isNaN(max)) return;
        if (player.getHealth() > max) player.setHealth(max);
    }

    // ------------------------------------------------------------------ hit reactions

    private boolean rateLimited(ServerPlayer player, ResourceLocation power, int cooldown) {
        if (cooldown <= 0) return false;
        HitKey key = new HitKey(player.getUUID(), power);
        long now = player.level().getGameTime();
        Long until = hitCooldowns.get(key);
        if (until != null && now < until) return true;
        hitCooldowns.put(key, now + cooldown);
        return false;
    }

    /** Game time of each player's last hit, given or taken, for the {@code combat_recently} condition. */
    private static final Map<java.util.UUID, Long> LAST_COMBAT = new java.util.concurrent.ConcurrentHashMap<>();

    /** Whether the player hit or was hit within the last {@code ticks} ticks. */
    public static boolean combatWithin(ServerPlayer player, long ticks) {
        Long last = LAST_COMBAT.get(player.getUUID());
        return last != null && player.level().getGameTime() - last < ticks;
    }

    private static void markCombat(ServerPlayer player) {
        LAST_COMBAT.put(player.getUUID(), player.level().getGameTime());
    }

    /** The player was hit. {@code taken} is the damage that actually went through. */
    public void onDamaged(ServerPlayer player, DamageSource source, float taken) {
        if (source.getEntity() instanceof LivingEntity) markCombat(player);
        List<Map.Entry<ResourceLocation, WhenHit>> list = cache(player).whenHit;
        if (list.isEmpty()) return;
        LivingEntity attacker = source.getEntity() instanceof LivingEntity living ? living : null;
        // a reflected hit can land on another player mid-loop, so the context nests
        float outerDamage = Actions.hitDamage;
        Actions.hitDamage = taken;
        try {
            for (int i = 0; i < list.size(); i++) {
                ResourceLocation id = list.get(i).getKey();
                WhenHit hit = list.get(i).getValue();
                if (!hit.damage().test(source)) continue;
                if (hit.self() != null && !hit.self().test(player)) continue;
                if (hit.toAttacker() && attacker == null) continue;
                LivingEntity recipient = hit.toAttacker() ? attacker : player;
                if (hit.target() != null && !hit.target().test(recipient)) continue;
                if (hit.shown()) {
                    if (broken.contains(id) || !PowerState.ready(player, id)) continue;
                    // the cooldown starts first: damage the action deals itself cannot set it off again
                    PowerState.triggerCooldown(player, id);
                } else if (rateLimited(player, id, hit.cooldown())) {
                    continue;
                }
                actionsRun++;
                try {
                    hit.action().accept(player, recipient);
                } catch (Exception | LinkageError failed) {
                    breakPower(id, failed);
                }
            }
        } finally {
            Actions.hitDamage = outerDamage;
        }
    }

    /** The player dealt damage to a target. */
    public void onDealt(ServerPlayer player, LivingEntity target, DamageSource source) {
        List<Map.Entry<ResourceLocation, SelfOnHit>> selves = cache(player).selfOnHit;
        for (int i = 0; i < selves.size(); i++) {
            ResourceLocation id = selves.get(i).getKey();
            SelfOnHit hit = selves.get(i).getValue();
            if (broken.contains(id) || !PowerState.ready(player, id)) continue;
            if (!hit.damage().test(source)) continue;
            if (hit.target() != null && !hit.target().test(target)) continue;
            if (hit.cond() != null && !hit.cond().test(player)) continue;
            // the cooldown starts first: damage the action deals itself cannot set it off again
            PowerState.triggerCooldown(player, id);
            actionsRun++;
            try {
                hit.action().accept(player, player);
            } catch (Exception | LinkageError failed) {
                breakPower(id, failed);
            }
        }
        List<Map.Entry<ResourceLocation, OnHit>> list = cache(player).onHit;
        for (int i = 0; i < list.size(); i++) {
            ResourceLocation id = list.get(i).getKey();
            OnHit hit = list.get(i).getValue();
            if (!hit.target().test(target)) continue;
            if (hit.chance() < 1.0F && player.getRandom().nextFloat() >= hit.chance()) continue;
            if (rateLimited(player, id, hit.cooldown())) continue;
            actionsRun++;
            try {
                hit.action().accept(player, target);
            } catch (Exception | LinkageError failed) {
                breakPower(id, failed);
            }
        }
    }

    /** What pressing the active-ability key did. */
    public enum Activation { FIRED, COOLING_DOWN, BLOCKED, NONE }

    /** The outcome of a key press, with the power it is about and the ticks left on a cooldown. */
    public record ActivationResult(Activation outcome, ResourceLocation power, long ticksLeft) { }

    /**
     * The active-ability key was pressed: every active power of the player that is ready and
     * whose condition holds fires, and its cooldown starts. The server decides; the client only
     * says that the key went down.
     */
    public ActivationResult activate(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return new ActivationResult(Activation.NONE, null, 0L);
        List<Map.Entry<ResourceLocation, Active>> list = cache(player).actives;
        ResourceLocation firedId = null;
        ResourceLocation coolingId = null;
        long coolingLeft = Long.MAX_VALUE;
        ResourceLocation blockedId = null;
        for (int i = 0; i < list.size(); i++) {
            ResourceLocation id = list.get(i).getKey();
            Active active = list.get(i).getValue();
            if (broken.contains(id)) continue;
            if (!PowerState.ready(player, id)) {
                long left = PowerState.cooldownUntil(player, id) - player.level().getGameTime();
                if (left < coolingLeft) {
                    coolingLeft = left;
                    coolingId = id;
                }
                continue;
            }
            if (active.cond() != null && !active.cond().test(player)) {
                if (blockedId == null) blockedId = id;
                continue;
            }
            actionsRun++;
            try {
                active.action().accept(player, player);
            } catch (Exception | LinkageError failed) {
                breakPower(id, failed);
                continue;
            }
            PowerState.triggerCooldown(player, id);
            if (firedId == null) firedId = id;
        }
        if (firedId != null) return new ActivationResult(Activation.FIRED, firedId, 0L);
        if (blockedId != null) return new ActivationResult(Activation.BLOCKED, blockedId, 0L);
        if (coolingId != null) return new ActivationResult(Activation.COOLING_DOWN, coolingId, coolingLeft);
        return new ActivationResult(Activation.NONE, null, 0L);
    }

    /** true - death was cancelled (the player stays at 1 HP, a power action fired). */
    public boolean preventDeath(ServerPlayer player, DamageSource source) {
        List<NoDeath> list = cache(player).noDeath;
        for (int i = 0; i < list.size(); i++) {
            NoDeath noDeath = list.get(i);
            if (!noDeath.damage().test(source)) continue;
            if (noDeath.self() != null && !noDeath.self().test(player)) continue;
            player.setHealth(1.0F);
            try {
                noDeath.action().accept(player, player);
            } catch (Exception | LinkageError failed) {
                // the player is saved either way: the action is the part that failed
                complain("prevent_death", failed);
            }
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ damage modifiers

    private float applyMods(List<VMod> mods, float amount) {
        double addEarly = 0, additive = 0, multiplicative = 1, addLate = 0;
        for (VMod mod : mods) {
            switch (mod.operation()) {
                case "add_base_early" -> addEarly += mod.amount();
                case "multiply_base_multiplicative" -> multiplicative *= (1 + mod.amount());
                case "add_base_late" -> addLate += mod.amount();
                default -> additive += mod.amount();
            }
        }
        double value = (amount + addEarly) * (1 + additive) * multiplicative + addLate;
        return (float) Math.max(0, value);
    }

    /** Damage the player takes. */
    public float modifyIncoming(ServerPlayer player, DamageSource source, float amount) {
        List<ModDmg> list = cache(player).taken;
        if (list.isEmpty()) return amount;
        List<VMod> mods = null;
        for (int i = 0; i < list.size(); i++) {
            ModDmg mod = list.get(i);
            if (!mod.damage().test(source)) continue;
            if (mod.self() != null && !mod.self().test(player)) continue;
            if (mods == null) mods = new ArrayList<>(4);
            mods.addAll(mod.mods());
        }
        return mods == null ? amount : applyMods(mods, amount);
    }

    /** Damage the player deals to a target (arrows included). */
    public float modifyOutgoing(ServerPlayer player, LivingEntity target, DamageSource source,
                                float amount, boolean projectile) {
        List<ModDmg> list = cache(player).dealt;
        if (list.isEmpty()) return amount;
        List<VMod> mods = null;
        for (int i = 0; i < list.size(); i++) {
            ModDmg mod = list.get(i);
            if (!matches(mod, player, target, source, projectile)) continue;
            if (mods == null) mods = new ArrayList<>(4);
            mods.addAll(mod.mods());
        }
        return mods == null ? amount : applyMods(mods, amount);
    }

    private boolean matches(ModDmg mod, ServerPlayer player, LivingEntity target,
                            DamageSource source, boolean projectile) {
        boolean matchesKind = mod.kind() == DmgKind.DEALT
            || (mod.kind() == DmgKind.PROJECTILE && projectile);
        if (!matchesKind) return false;
        if (!mod.damage().test(source)) return false;
        if (!mod.target().test(target)) return false;
        return mod.self() == null || mod.self().test(player);
    }

    /**
     * Side actions from {@code modify_damage_dealt} fire only when the hit actually landed.
     * They used to run before the game decided whether there would be damage at all:
     * a hit into invulnerability frames or a shield still poisoned the target.
     */
    public void onDamageLanded(ServerPlayer player, LivingEntity target, DamageSource source, boolean projectile,
                               float dealt) {
        markCombat(player);
        List<ModDmg> list = cache(player).dealt;
        for (int i = 0; i < list.size(); i++) {
            ModDmg mod = list.get(i);
            if (mod.selfAction() == null && mod.targetAction() == null) continue;
            if (!matches(mod, player, target, source, projectile)) continue;
            float outerDamage = Actions.hitDamage;
            Actions.hitDamage = dealt;
            try {
                if (mod.selfAction() != null) mod.selfAction().accept(player, player);
                if (mod.targetAction() != null) mod.targetAction().accept(player, target);
            } catch (Exception | LinkageError failed) {
                complain("damage actions", failed);
            } finally {
                Actions.hitDamage = outerDamage;
            }
        }
    }

    // ------------------------------------------------------------------ food, effects, blocks

    /** Changes nutrition and, if asked, strips the side effects of food. */
    public FoodProperties modifyFood(ServerPlayer player, ItemStack stack, FoodProperties props) {
        List<Food> list = cache(player).foods;
        if (list.isEmpty()) return props;
        List<VMod> nutrition = null;
        List<VMod> saturation = null;
        boolean prevent = false;
        for (int i = 0; i < list.size(); i++) {
            Food food = list.get(i);
            if (!food.item().test(stack)) continue;
            if (!food.nutrition().isEmpty()) {
                if (nutrition == null) nutrition = new ArrayList<>(2);
                nutrition.addAll(food.nutrition());
            }
            if (!food.saturation().isEmpty()) {
                if (saturation == null) saturation = new ArrayList<>(2);
                saturation.addAll(food.saturation());
            }
            prevent |= food.preventEffects();
            if (food.action() != null) {
                try {
                    food.action().accept(player, player);
                } catch (Exception | LinkageError failed) {
                    complain("food actions", failed);
                }
            }
        }
        if (nutrition == null && saturation == null && !prevent) return props;
        // the record itself, not the builder: the builder would turn saturation into a
        // "modifier" and drop the eating time and the bowl a stew leaves behind
        int newNutrition = nutrition == null ? props.nutrition()
            : Math.round(applyMods(nutrition, props.nutrition()));
        float newSaturation = saturation == null ? props.saturation()
            : applyMods(saturation, props.saturation());
        return new FoodProperties(newNutrition, newSaturation, props.canAlwaysEat(), props.eatSeconds(),
            props.usingConvertsTo(), prevent ? List.of() : props.effects());
    }

    /** Changes the duration or amplifier of an effect applied to the player. */
    public MobEffectInstance modifyEffect(ServerPlayer player, MobEffectInstance instance) {
        List<EffectTime> times = cache(player).effectTimes;
        if (times.isEmpty()) return instance;
        List<VMod> duration = new ArrayList<>();
        List<VMod> amplifier = new ArrayList<>();
        for (EffectTime time : times) {
            boolean matches = false;
            List<Holder<MobEffect>> effects = time.effects();
            for (int i = 0; i < effects.size() && !matches; i++) {
                matches = effects.get(i).value() == instance.getEffect().value();
            }
            if (!matches) continue;
            (time.amplifier() ? amplifier : duration).addAll(time.mods());
        }
        if (duration.isEmpty() && amplifier.isEmpty()) return instance;
        int newDuration = instance.isInfiniteDuration()
            ? instance.getDuration()
            : Math.max(1, Math.round(applyMods(duration, instance.getDuration())));
        int newAmplifier = Math.max(0, Math.round(applyMods(amplifier, instance.getAmplifier())));
        return new MobEffectInstance(instance.getEffect(), newDuration, newAmplifier,
            instance.isAmbient(), instance.isVisible(), instance.showIcon());
    }

    public float modifyExhaustion(ServerPlayer player, float amount) {
        List<Exhaust> list = cache(player).exhausts;
        if (list.isEmpty()) return amount;
        List<VMod> mods = new ArrayList<>(list.size());
        for (Exhaust exhaust : list) mods.addAll(exhaust.mods());
        return applyMods(mods, amount);
    }

    /**
     * What the powers say about harvesting this block: 1 - allowed, -1 - forbidden, 0 - no say.
     * A power that forbids wins over one that allows.
     */
    public int harvestVerdict(ServerPlayer player, BlockState state) {
        List<Harvest> list = cache(player).harvests;
        int verdict = 0;
        for (int i = 0; i < list.size(); i++) {
            Harvest harvest = list.get(i);
            if (!harvest.block().test(state)) continue;
            if (!harvest.allow()) return -1;
            verdict = 1;
        }
        return verdict;
    }

    public boolean regenDisabled(ServerPlayer player) {
        return cache(player).noRegen;
    }

    public boolean walksOnFluid(ServerPlayer player, boolean lava) {
        Cache cache = cache(player);
        if (!(lava ? cache.lavaWalk : cache.waterWalk)) return false;
        List<Fluid> list = cache.fluids;
        for (int i = 0; i < list.size(); i++) {
            Fluid fluid = list.get(i);
            if (fluid.lava() == lava && (fluid.cond() == null || fluid.cond().test(player))) return true;
        }
        return false;
    }

    /** Whether such a power exists at all (no condition check) - for the client flags. */
    public boolean hasFluidWalk(ServerPlayer player, boolean lava) {
        Cache cache = cache(player);
        return lava ? cache.lavaWalk : cache.waterWalk;
    }

    /** Whether a power with this id exists in the data (regardless of engine support). */
    public boolean hasData(ResourceLocation id) {
        return knownPowers.contains(id);
    }

    /** The weakest night vision present; 1.0 means full (or none at all). */
    public float nightVisionStrength(ServerPlayer player) {
        return cache(player).nightVision;
    }

    /** Horizontal speed multiplier in water: 1.0 is normal (respects conditional swim modifiers). */
    public double swimMultiplier(ServerPlayer player) {
        Cache cache = cache(player);
        double value = cache.swim;
        List<Swim> conds = cache.conditionalSwims;
        for (int i = 0; i < conds.size(); i++) {
            Swim swim = conds.get(i);
            if (swim.cond().test(player)) {
                value = swim.multiplied() ? value * (1.0D + swim.amount()) : value + swim.amount();
                if (value < 0.0D) value = 0.0D;
            }
        }
        return value;
    }

    /** Whether lava carries the player the way water does. */
    public boolean swimsInLava(ServerPlayer player) {
        return cache(player).lavaSwim;
    }

    /** Lava swim speed multiplier from {@code apoli:lava_born.speed} (1.0 = normal water-like speed). */
    public double lavaSwimSpeed(ServerPlayer player) {
        return cache(player).lavaSwimSpeed;
    }

    /** Whether the player takes no lava damage or lava ignition. */
    public boolean lavaImmune(ServerPlayer player) {
        return cache(player).lavaImmune;
    }

    /** Whether the player sees through lava instead of drowning in orange. */
    public boolean seesInLava(ServerPlayer player) {
        return cache(player).lavaSight;
    }

    public boolean ignoresWaterPush(ServerPlayer player) {
        Cache cache = cache(player);
        if (cache.noWaterPush) return true;
        for (int i = 0; i < cache.conditionalWaterPush.size(); i++) {
            if (cache.conditionalWaterPush.get(i).test(player)) return true;
        }
        return false;
    }

    /** The player broke a block - for {@code action_on_block_break}. */
    public void onBlockBroken(ServerPlayer player, BlockState state) {
        List<Map.Entry<ResourceLocation, OnBlockBreak>> list = cache(player).onBreak;
        for (int i = 0; i < list.size(); i++) {
            OnBlockBreak hit = list.get(i).getValue();
            if (!hit.block().test(state)) continue;
            if (hit.onlyHarvested() && !player.hasCorrectToolForDrops(state)) continue;
            try {
                hit.action().accept(player, player);
            } catch (Exception | LinkageError failed) {
                breakPower(list.get(i).getKey(), failed);
            }
        }
    }

    public boolean glowsWounded(ServerPlayer player) {
        return cache(player).glow;
    }

    // ------------------------------------------------------------------ tick

    public void tick(MinecraftServer server) {
        ticks++;
        if (caches.isEmpty()) {
            HudSync.flush(server);
            return;
        }
        long started = System.nanoTime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            try {
                tickPlayer(player);
            } catch (Exception | LinkageError failed) {
                // whatever goes wrong with one player's powers, the server keeps its tick
                complain("the power tick of " + player.getGameProfile().getName(), failed);
            }
        }
        HudSync.flush(server);
        long spent = System.nanoTime() - started;
        tickNanos += spent;
        tickSamples++;
        if (spent > peakNanos) peakNanos = spent;
    }

    /** Engine work for a single player this tick. */
    public void tickPlayer(ServerPlayer player) {
        Cache cache = caches.get(player.getUUID());
        if (cache == null) return;
        // a max health damaged by another mod is rebuilt before any power reads it (a power that
        // threw on it would be switched off for everyone); when nothing changed this is a cached read
        AttributeGuard.maxHealth(player);

        // each player runs on their own phase: with one shared clock every player's
        // once-a-second work (scans included) landed on the same tick
        long clock = ticks + player.getId();
        List<Cache.Timed> timed = cache.timed;
        for (int i = 0; i < timed.size(); i++) {
            Cache.Timed entry = timed.get(i);
            if (entry.interval() > 1 && clock % entry.interval() != 0) continue;
            if (!broken.isEmpty() && broken.contains(entry.power())) continue;
            try {
                tickBehaviour(player, entry.power(), entry.behaviour());
            } catch (Exception | LinkageError failed) {
                // one power must never cost the server its tick: it is put aside, loudly,
                // and everything else keeps running
                breakPower(entry.power(), failed);
            }
        }

        // Keep client-predicted swim_speed and ignore_water in sync when conditional wards/potions flip
        if ((!cache.conditionalSwims.isEmpty() || !cache.conditionalWaterPush.isEmpty()) && clock % 10 == 0) {
            double curSwim = swimMultiplier(player);
            boolean curNoPush = ignoresWaterPush(player);
            boolean swimChanged = Double.isNaN(cache.lastSyncedSwim)
                || Math.abs(curSwim - cache.lastSyncedSwim) > 1.0E-4D;
            boolean pushChanged = cache.lastSyncedWaterPush == null || cache.lastSyncedWaterPush != curNoPush;
            if (swimChanged || pushChanged) {
                cache.lastSyncedSwim = curSwim;
                cache.lastSyncedWaterPush = curNoPush;
                org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager.sync(player);
            }
        }

        // clamping health only matters for someone whose powers change it
        if (cache.healthMod) clampHealth(player);
    }

    /** Powers that threw while ticking: they are skipped until the data is reloaded. */
    private final Set<ResourceLocation> broken = new java.util.HashSet<>();

    /** Failures with no power behind them, said once rather than every hit. */
    private final Set<String> complained = new java.util.HashSet<>();

    private void complain(String what, Throwable failed) {
        if (!complained.add(what)) return;
        org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.LOGGER.error(
            "a power threw while running {} - it is reported once, the rest are swallowed",
            what, failed);
    }

    private void breakPower(ResourceLocation power, Throwable failed) {
        if (!broken.add(power)) return;
        org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.LOGGER.error(
            "{} threw while ticking and was switched off until the next reload", power, failed);
    }

    /** What {@code /ygg doctor} should say about powers that broke at runtime. */
    public Set<ResourceLocation> brokenPowers() {
        return Set.copyOf(broken);
    }

    /** How many powers the engine can actually execute. */
    public int supportedCount() {
        return supported.size();
    }

    /** Attributes absent from this pack and the powers that counted on them. */
    public Map<ResourceLocation, Set<ResourceLocation>> missingAttributeUsers() {
        return Map.copyOf(missingUsers);
    }

    /** Powers whose type the engine did not recognise: they simply do not work. */
    public Map<ResourceLocation, String> unsupportedPowers() {
        return Map.copyOf(unsupportedPowers);
    }

    /** Powers left empty because the mods providing their attributes are not installed. */
    public Map<ResourceLocation, Integer> attributeStarvedPowers() {
        return Map.copyOf(attributeStarvedPowers);
    }

    /** The /ygg perf line: what the engine actually costs the server. */
    public String performance(MinecraftServer server) {
        double avgMicros = tickSamples == 0 ? 0 : tickNanos / (double) tickSamples / 1000.0;
        int players = server.getPlayerList().getPlayerCount();
        int timed = 0;
        for (Cache cache : caches.values()) timed += cache.timed.size();
        return String.format(
            "engine tick: average %.1f us, peak %.1f us over %d ticks (50000 us = a whole server tick)"
                + " | players %d, caches %d, ticking entries %d, actions fired %d"
                + " | hit cooldowns %d, modifier traces %d, powers switched off %d%n%s",
            avgMicros, peakNanos / 1000.0, tickSamples, players, caches.size(), timed, actionsRun,
            hitCooldowns.size(), appliedMods.size(), broken.size(), Scans.report());
    }

    public void resetPerformance() {
        Scans.reset();
        tickNanos = 0;
        tickSamples = 0;
        peakNanos = 0;
        actionsRun = 0;
    }

    private void tickBehaviour(ServerPlayer player, ResourceLocation power, B behaviour) {
        if (behaviour instanceof Dot dot) {
            tickDot(player, power, dot);
            return;
        }
        if (behaviour instanceof Attr attr) {
            if (attr.cond() == null) return;
            boolean on = attr.cond().test(player);
            Cache.CondAttr state = state(player, attr);
            // nothing changed - leave it alone
            if (state != null && state.applied == on) return;
            apply(player, attr.mods(), on);
            if (state != null) {
                state.applied = on;
                // the screen says which conditional powers are in force, so it has to hear
                // about it the moment one turns on or off - once per tick, however many
                // of them moved together
                HudSync.mark(player);
            }
            return;
        }
        if (behaviour instanceof Eff eff) {
            if (eff.cond() == null || eff.cond().test(player)) addEffect(player, eff);
            else removeEffect(player, eff);
            return;
        }
        if (behaviour instanceof Immune immune) {
            immune.effects().forEach(effect -> {
                if (player.hasEffect(effect)) player.removeEffect(effect);
            });
            return;
        }
        if (behaviour instanceof FireImmune) {
            if (player.getRemainingFireTicks() > 0) player.clearFire();
            return;
        }
        if (behaviour instanceof LavaBorn lava) {
            if (lava.lavaImmune() && YggdrasilOrigins.config().enableLavaSwimming
                    && player.isInLava() && player.getRemainingFireTicks() > 0) {
                player.clearFire();
            }
            return;
        }
        if (behaviour instanceof Burn burn) {
            if (burn.cond() == null || burn.cond().test(player)) player.igniteForSeconds(burn.seconds());
            return;
        }
        if (behaviour instanceof Over over) {
            if (over.cond() == null || over.cond().test(player)) over.action().accept(player, player);
            return;
        }
        if (behaviour instanceof Armor armor) {
            armor.slots().forEach((slot, forbidden) -> {
                ItemStack stack = player.getItemBySlot(slot);
                if (stack.isEmpty() || !forbidden.test(stack)) return;
                player.setItemSlot(slot, ItemStack.EMPTY);
                player.getInventory().placeItemBackInInventory(stack);
            });
            return;
        }
        if (behaviour instanceof Custom custom) {
            if (custom.cond() == null || custom.cond().test(player)) {
                custom.power().onTick(player);
            }
        }
    }

    private void tickDot(ServerPlayer player, ResourceLocation power, Dot dot) {
        HitKey key = new HitKey(player.getUUID(), power);
        if (dot.cond() != null && !dot.cond().test(player)) {
            dotSince.remove(key);
            return;
        }
        long now = player.level().getGameTime();
        // checked once per interval, so the condition is taken to have held since the last
        // check: an onset shorter than the interval does not cost a whole extra interval
        long since = dotSince.computeIfAbsent(key, k -> now - dot.interval());
        if (now - since < dot.onset()) return;
        float amount = player.level().getDifficulty() == net.minecraft.world.Difficulty.EASY
            ? dot.damageEasy() : dot.damage();
        if (amount <= 0.0F) return;
        player.hurt(damageSource(player, dot.type()), amount);
    }

    private static DamageSource damageSource(ServerPlayer player, ResourceLocation type) {
        if (type != null) {
            var registry = player.level().registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE);
            var holder = registry.getHolder(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DAMAGE_TYPE, type));
            if (holder.isPresent()) return new DamageSource(holder.get());
        }
        return player.damageSources().generic();
    }
}
