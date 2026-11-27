package org.origins_yggdrasil.yggdrasil_origins.api;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Public extension registry for third-party Fabric mods to register custom JSON-driven
 * power types, conditions, and entity actions into Yggdrasil Origins' built-in power engine.
 * <p>
 * Register extensions during {@code ModInitializer#onInitialize()} so they are available
 * before datapacks load on server start. Once registered, datapack authors can reference your
 * types directly in {@code data/<namespace>/powers/*.json} using their full
 * {@link ResourceLocation} (for example, {@code "type": "my_addon:moon_beam"}).
 * <p>
 * Lookups check the exact {@link ResourceLocation} first and fall back to the path segment
 * when an unnamespaced identifier is written in JSON. Built-in Yggdrasil/Apoli types always
 * take precedence over custom fallback registrations.
 */
public final class YggdrasilPowerRegistry {

    /**
     * Runtime behaviour for a custom third-party power type registered via
     * {@link #registerPowerType(ResourceLocation, Function)}.
     * <p>
     * All callbacks execute on the server thread inside the engine's fault-isolation guard:
     * an uncaught exception disables only that power until the next {@code /reload} rather
     * than crashing the server tick.
     */
    public interface CustomPower {

        /** Called once when the power is granted to a player (join, origin pick, respawn, reload). */
        default void onGrant(ServerPlayer player) { }

        /** Called once when the power is revoked from a player (origin change, clear, reload). */
        default void onRevoke(ServerPlayer player) { }

        /**
         * Called periodically while the player holds this power if {@link #tickInterval()} is
         * greater than {@code 0}.
         */
        default void onTick(ServerPlayer player) { }

        /**
         * How often {@link #onTick(ServerPlayer)} should run, in server ticks.
         * Return {@code 0} (default) to disable ticking for pure grant/revoke powers,
         * {@code 1} for every tick, or {@code 20} for once per second.
         */
        default int tickInterval() {
            return 0;
        }
    }

    private static final Map<ResourceLocation, Function<JsonObject, CustomPower>> POWER_TYPES =
        new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Function<JsonObject, Predicate<ServerPlayer>>> ENTITY_CONDITIONS =
        new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Function<JsonObject, Predicate<LivingEntity>>> LIVING_CONDITIONS =
        new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Function<JsonObject, Predicate<ItemStack>>> ITEM_CONDITIONS =
        new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Function<JsonObject, Predicate<BlockState>>> BLOCK_CONDITIONS =
        new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Function<JsonObject, Predicate<DamageSource>>> DAMAGE_CONDITIONS =
        new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Function<JsonObject, BiConsumer<ServerPlayer, LivingEntity>>> ENTITY_ACTIONS =
        new ConcurrentHashMap<>();

    private YggdrasilPowerRegistry() { }

    // ------------------------------------------------------------------ registration

    /** Registers a custom JSON power type parser (e.g. {@code my_addon:mana_aura}). */
    public static void registerPowerType(ResourceLocation id, Function<JsonObject, CustomPower> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        POWER_TYPES.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom power type: {}", id);
    }

    /** Registers a custom player/entity condition parser (usable in {@code "condition"} blocks). */
    public static void registerEntityCondition(ResourceLocation id,
                                               Function<JsonObject, Predicate<ServerPlayer>> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        ENTITY_CONDITIONS.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom entity condition: {}", id);
    }

    /** Registers a custom living-entity condition parser (usable in {@code "target_condition"} blocks). */
    public static void registerLivingCondition(ResourceLocation id,
                                               Function<JsonObject, Predicate<LivingEntity>> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        LIVING_CONDITIONS.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom living condition: {}", id);
    }

    /** Registers a custom item condition parser (usable in {@code "item_condition"} blocks). */
    public static void registerItemCondition(ResourceLocation id,
                                             Function<JsonObject, Predicate<ItemStack>> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        ITEM_CONDITIONS.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom item condition: {}", id);
    }

    /** Registers a custom block condition parser (usable in {@code "block_condition"} blocks). */
    public static void registerBlockCondition(ResourceLocation id,
                                              Function<JsonObject, Predicate<BlockState>> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        BLOCK_CONDITIONS.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom block condition: {}", id);
    }

    /** Registers a custom damage-source condition parser (usable in {@code "damage_condition"} blocks). */
    public static void registerDamageCondition(ResourceLocation id,
                                               Function<JsonObject, Predicate<DamageSource>> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        DAMAGE_CONDITIONS.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom damage condition: {}", id);
    }

    /**
     * Registers a custom entity action parser (usable in {@code "entity_action"},
     * {@code "self_action"}, {@code "target_action"}, and action sequences).
     * <p>
     * The returned consumer receives {@code (powerOwner, actionTarget)}.
     */
    public static void registerEntityAction(ResourceLocation id,
                                            Function<JsonObject, BiConsumer<ServerPlayer, LivingEntity>> parser) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parser, "parser");
        ENTITY_ACTIONS.put(id, parser);
        YggdrasilOrigins.LOGGER.debug("Registered custom entity action: {}", id);
    }

    // ------------------------------------------------------------------ engine resolution

    public static CustomPower parsePowerType(String rawType, JsonObject json) {
        return resolveAndApply(POWER_TYPES, rawType, json);
    }

    public static Predicate<ServerPlayer> parseEntityCondition(String rawType, JsonObject json) {
        return resolveAndApply(ENTITY_CONDITIONS, rawType, json);
    }

    public static Predicate<LivingEntity> parseLivingCondition(String rawType, JsonObject json) {
        return resolveAndApply(LIVING_CONDITIONS, rawType, json);
    }

    public static Predicate<ItemStack> parseItemCondition(String rawType, JsonObject json) {
        return resolveAndApply(ITEM_CONDITIONS, rawType, json);
    }

    public static Predicate<BlockState> parseBlockCondition(String rawType, JsonObject json) {
        return resolveAndApply(BLOCK_CONDITIONS, rawType, json);
    }

    public static Predicate<DamageSource> parseDamageCondition(String rawType, JsonObject json) {
        return resolveAndApply(DAMAGE_CONDITIONS, rawType, json);
    }

    public static BiConsumer<ServerPlayer, LivingEntity> parseEntityAction(String rawType, JsonObject json) {
        return resolveAndApply(ENTITY_ACTIONS, rawType, json);
    }

    private static <T> T resolveAndApply(Map<ResourceLocation, Function<JsonObject, T>> registry,
                                         String rawType, JsonObject json) {
        if (registry.isEmpty() || rawType == null || rawType.isBlank()) return null;
        String clean = rawType.trim().toLowerCase(Locale.ROOT);
        ResourceLocation exact = ResourceLocation.tryParse(clean);
        if (exact != null) {
            Function<JsonObject, T> fn = registry.get(exact);
            if (fn != null) return fn.apply(json);
        }
        // Fallback when JSON omits namespace: match unique path if present
        if (clean.indexOf(':') < 0) {
            for (Map.Entry<ResourceLocation, Function<JsonObject, T>> entry : registry.entrySet()) {
                if (entry.getKey().getPath().equals(clean)) {
                    return entry.getValue().apply(json);
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ introspection

    public static Set<ResourceLocation> registeredPowerTypes() {
        return Collections.unmodifiableSet(POWER_TYPES.keySet());
    }

    public static int registeredConditionCount() {
        return ENTITY_CONDITIONS.size() + LIVING_CONDITIONS.size()
            + ITEM_CONDITIONS.size() + BLOCK_CONDITIONS.size() + DAMAGE_CONDITIONS.size();
    }

    public static Set<ResourceLocation> registeredEntityActions() {
        return Collections.unmodifiableSet(ENTITY_ACTIONS.keySet());
    }

    public static int totalRegisteredExtensions() {
        return POWER_TYPES.size() + registeredConditionCount() + ENTITY_ACTIONS.size();
    }
}
