package org.origins_yggdrasil.yggdrasil_origins.power;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Our own conditions. Returns {@code null} when a condition type is unsupported, which makes
 * the whole power unsupported - {@code /ygg doctor} then reports it instead of failing silently.
 */
public final class Conditions {

    private Conditions() { }

    // ------------------------------------------------------------------ entity

    public static Predicate<ServerPlayer> entity(JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        String type = json.has("type") ? json.get("type").getAsString() : "";
        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        Predicate<ServerPlayer> base = entityBase(type, json);
        if (base == null) return null;
        return inverted ? base.negate() : base;
    }

    private static Predicate<ServerPlayer> entityBase(String type, JsonObject json) {
        String path = strip(type);
        switch (path) {
            case "constant": {
                boolean value = json.get("value").getAsBoolean();
                return player -> value;
            }
            case "all_of": {
                List<Predicate<ServerPlayer>> parts = list(json.getAsJsonArray("conditions"));
                if (parts == null) return null;
                return player -> {
                    for (int i = 0; i < parts.size(); i++) {
                        if (!parts.get(i).test(player)) return false;
                    }
                    return true;
                };
            }
            case "any_of": {
                List<Predicate<ServerPlayer>> parts = list(json.getAsJsonArray("conditions"));
                if (parts == null) return null;
                return player -> {
                    for (int i = 0; i < parts.size(); i++) {
                        if (parts.get(i).test(player)) return true;
                    }
                    return false;
                };
            }
            case "brightness": {
                Compare compare = Compare.of(json);
                // getMaxLocalRawBrightness, not getRawBrightness: the raw value ignores the time
                // of day, so standing under an open sky at midnight still reads a full 15 and
                // nothing that waits for darkness would ever fire outdoors.
                return player -> compare.test(player.level()
                    .getMaxLocalRawBrightness(player.blockPosition()) / 15.0D);
            }
            case "relative_health": {
                Compare compare = Compare.of(json);
                return player -> compare.test(player.getHealth() / Math.max(1.0F, player.getMaxHealth()));
            }
            case "health": {
                Compare compare = Compare.of(json);
                return player -> compare.test(player.getHealth());
            }
            case "max_health": {
                Compare compare = Compare.of(json);
                return player -> compare.test(player.getMaxHealth());
            }
            case "fall_distance": {
                Compare compare = Compare.of(json);
                return player -> compare.test(player.fallDistance);
            }
            case "time_of_day", "day_time": {
                Compare compare = Compare.of(json);
                return player -> compare.test(player.level().getDayTime() % 24000L);
            }
            case "daytime":
                // the world's own day, wherever the player stands; fixed-time dimensions never have one
                return player -> player.level().isDay();
            case "exposed_to_sun":
                return player -> {
                    Level level = player.level();
                    return level.isDay() && !level.isRaining() && level.canSeeSky(player.blockPosition());
                };
            case "exposed_to_sky":
                return player -> player.level().canSeeSky(player.blockPosition());
            case "on_fire":
                return ServerPlayer::isOnFire;
            case "in_rain":
                return player -> player.level().isRainingAt(player.blockPosition());
            case "in_thunderstorm":
                return player -> player.level().isThundering()
                    && player.level().isRainingAt(player.blockPosition());
            case "in_snow":
                return player -> {
                    BlockPos pos = player.blockPosition();
                    Level level = player.level();
                    return (level.isRaining() && level.getBiome(pos).value().coldEnoughToSnow(pos))
                        || level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.SNOW)
                        || level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK);
                };
            case "submerged_in": {
                ResourceLocation fluid = ResourceLocation.parse(json.get("fluid").getAsString());
                boolean lava = fluid.getPath().contains("lava");
                return player -> player.isEyeInFluid(lava ? FluidTags.LAVA : FluidTags.WATER);
            }
            case "fluid_height": {
                // how deep the player stands in the fluid: 0 is dry, above 0 is wet
                ResourceLocation fluid = ResourceLocation.parse(json.get("fluid").getAsString());
                TagKey<net.minecraft.world.level.material.Fluid> tag =
                    fluid.getPath().contains("lava") ? FluidTags.LAVA : FluidTags.WATER;
                Compare compare = Compare.of(json);
                return player -> compare.test(player.getFluidHeight(tag));
            }
            case "dimension": {
                ResourceLocation dimension = ResourceLocation.parse(json.get("dimension").getAsString());
                return player -> player.level().dimension().location().equals(dimension);
            }
            case "moving":
                // a server-side player's delta movement stays near zero (the client moves it by
                // packets), so compare against where it stood the last time a tick looked
                return Conditions::movedSinceLastLook;
            case "combat_recently": {
                // hit something or was hit by something living within the last N seconds
                long ticks = Math.round((json.has("seconds") ? json.get("seconds").getAsDouble() : 5.0D) * 20.0D);
                return player -> PowerEngine.combatWithin(player, ticks);
            }
            case "sneaking":
                return ServerPlayer::isShiftKeyDown;
            case "sprinting":
                return ServerPlayer::isSprinting;
            case "swimming":
                return ServerPlayer::isSwimming;
            case "invisible":
                return ServerPlayer::isInvisible;
            case "status_effect": {
                ResourceLocation id = ResourceLocation.parse(json.get("effect").getAsString());
                Optional<net.minecraft.core.Holder.Reference<MobEffect>> effect =
                    BuiltInRegistries.MOB_EFFECT.getHolder(id);
                if (effect.isEmpty()) return null;
                return player -> player.hasEffect(effect.get());
            }
            case "power": {
                // the player holds this power (a path's power, say), whatever its state
                ResourceLocation power = ResourceLocation.parse(json.get("power").getAsString());
                return player -> PowerEngine.INSTANCE.hasGrantedPower(player, power);
            }
            case "food_level": {
                Compare compare = Compare.of(json);
                return player -> compare.test(player.getFoodData().getFoodLevel());
            }
            case "power_active": {
                ResourceLocation power = ResourceLocation.parse(json.get("power").getAsString());
                return player -> PowerState.ready(player, power);
            }
            case "resource": {
                ResourceLocation power = ResourceLocation.parse(json.get("resource").getAsString());
                Compare compare = Compare.of(json);
                return player -> compare.test(PowerState.resource(player, power));
            }
            case "equipped_item": {
                EquipmentSlot slot = slot(json.get("equipment_slot").getAsString());
                if (slot == null) return null;
                Predicate<ItemStack> item = item(json.get("item_condition"));
                if (item == null) return null;
                return player -> item.test(player.getItemBySlot(slot));
            }
            case "on_block": {
                Predicate<BlockState> block = json.has("block_condition")
                    ? block(json.get("block_condition"))
                    : state -> !state.isAir();
                if (block == null) return null;
                return player -> block.test(player.level().getBlockState(player.blockPosition().below()));
            }
            case "entity_in_radius": {
                double radius = json.get("radius").getAsDouble();
                Compare compare = Compare.of(json, ">=", 1);
                Predicate<LivingEntity> target = bientityTarget(json.get("bientity_condition"));
                if (target == null) return null;
                boolean sphere = isSphere(json);
                // a scent in the air is somebody else's: a power may ask not to smell itself
                boolean countSelf = !json.has("count_self") || json.get("count_self").getAsBoolean();
                // powers that look for the same thing at the same distance share one look
                String question = "entities|" + radius + "|" + sphere + "|" + countSelf + "|"
                    + json.get("bientity_condition");
                return player -> compare.test(
                    Scans.entities(player, question, radius, sphere, countSelf, target));
            }
            case "inventory_item": {
                // anywhere the player can reach without opening a chest: hotbar, backpack,
                // armour slots and the off hand
                Predicate<ItemStack> item = item(json.get("item_condition"));
                if (item == null) return null;
                return player -> {
                    var inventory = player.getInventory();
                    for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                        ItemStack stack = inventory.getItem(slot);
                        if (!stack.isEmpty() && item.test(stack)) return true;
                    }
                    return false;
                };
            }
            case "class_in_radius": {
                // counts players nearby who carry a given origin - the pack needs to know
                // who else is running with it, and an entity type cannot answer that
                ResourceLocation wanted = ResourceLocation.parse(json.get("class").getAsString());
                double radius = json.get("radius").getAsDouble();
                Compare compare = Compare.of(json, ">=", 1);
                boolean countSelf = !json.has("count_self") || json.get("count_self").getAsBoolean();
                String question = "classmates|" + radius + "|" + countSelf + "|" + wanted;
                Scans.expect(question, compare.value());
                String id = wanted.toString();
                return player -> compare.test(
                    Scans.classmates(player, question, radius, countSelf, id));
            }
            case "block_in_radius": {
                double radius = json.get("radius").getAsDouble();
                Compare compare = Compare.of(json, ">=", 1);
                Predicate<BlockState> block = block(json.get("block_condition"));
                if (block == null) return null;
                int r = (int) Math.ceil(radius);
                boolean sphere = isSphere(json);
                // the tiers of one path ask about the same ground: "six blocks of it",
                // "eighteen", "thirty-six". One look answers all three.
                String question = "blocks|" + r + "|" + sphere + "|" + json.get("block_condition");
                Scans.expect(question, compare.value());
                return player -> compare.test(Scans.blocks(player, question, r, sphere, block));
            }
            default:
                return org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                    .parseEntityCondition(type, json);
        }
    }

    private static List<Predicate<ServerPlayer>> list(JsonArray array) {
        if (array == null) return null;
        List<Predicate<ServerPlayer>> parts = new ArrayList<>();
        for (JsonElement element : array) {
            Predicate<ServerPlayer> part = entity(element);
            if (part == null) return null;
            parts.add(part);
        }
        return parts;
    }

    /** We only use {@code apoli:target_condition} with an entity type check. */
    private static Predicate<LivingEntity> bientityTarget(JsonElement element) {
        if (element == null || !element.isJsonObject()) return entity -> true;
        JsonObject json = element.getAsJsonObject();
        String path = strip(json.has("type") ? json.get("type").getAsString() : "");
        if (!path.equals("target_condition")) return null;
        JsonObject inner = json.getAsJsonObject("condition");
        String innerPath = strip(inner.has("type") ? inner.get("type").getAsString() : "");
        switch (innerPath) {
            case "relative_health", "health", "on_fire", "invisible", "status_effect",
                 "entity_tag", "in_entity_tag", "all_of", "any_of":
                // everything the plain living test already answers: how hurt a creature is,
                // what it is, what is on it. No reason for a radius to know less.
                return living(inner);
            case "entity_type": {
                ResourceLocation id = ResourceLocation.parse(inner.get("entity_type").getAsString());
                Optional<EntityType<?>> entityType = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
                return entityType.<Predicate<LivingEntity>>map(t -> entity -> entity.getType() == t).orElse(null);
            }
            case "living":
                return entity -> true;
            default:
                return living(inner);
        }
    }

    // ------------------------------------------------------------------ any living entity

    /** The subset of conditions that works for any living entity (for hit targets). */
    public static Predicate<LivingEntity> living(JsonElement element) {
        if (element == null) return entity -> true;
        if (!element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        String rawType = json.has("type") ? json.get("type").getAsString() : "";
        Predicate<LivingEntity> base = livingBase(rawType, strip(rawType), json);
        if (base == null) return null;
        return inverted ? base.negate() : base;
    }

    private static Predicate<LivingEntity> livingBase(String rawType, String path, JsonObject json) {
        switch (path) {
            case "constant": {
                boolean value = json.get("value").getAsBoolean();
                return entity -> value;
            }
            case "living":
                return entity -> true;
            case "all_of", "any_of": {
                List<Predicate<LivingEntity>> parts = new ArrayList<>();
                for (JsonElement child : json.getAsJsonArray("conditions")) {
                    Predicate<LivingEntity> part = living(child);
                    if (part == null) return null;
                    parts.add(part);
                }
                boolean all = path.equals("all_of");
                return entity -> {
                    for (int i = 0; i < parts.size(); i++) {
                        if (parts.get(i).test(entity) != all) return !all;
                    }
                    return all;
                };
            }
            case "relative_health": {
                Compare compare = Compare.of(json);
                return entity -> compare.test(entity.getHealth() / Math.max(1.0F, entity.getMaxHealth()));
            }
            case "health": {
                Compare compare = Compare.of(json);
                return entity -> compare.test(entity.getHealth());
            }
            case "max_health": {
                Compare compare = Compare.of(json);
                return entity -> compare.test(entity.getMaxHealth());
            }
            case "on_fire":
                return LivingEntity::isOnFire;
            case "invisible":
                return LivingEntity::isInvisible;
            case "status_effect": {
                ResourceLocation id = ResourceLocation.parse(json.get("effect").getAsString());
                Optional<net.minecraft.core.Holder.Reference<MobEffect>> effect =
                    BuiltInRegistries.MOB_EFFECT.getHolder(id);
                if (effect.isEmpty()) return null;
                return entity -> entity.hasEffect(effect.get());
            }
            case "entity_type": {
                ResourceLocation id = ResourceLocation.parse(json.get("entity_type").getAsString());
                Optional<EntityType<?>> entityType = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
                return entityType.<Predicate<LivingEntity>>map(t -> entity -> entity.getType() == t).orElse(null);
            }
            case "entity_tag", "in_entity_tag": {
                // {"tag": "minecraft:undead"} - vanilla mob families: undead, arthropod, aquatic, illager
                TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE,
                    ResourceLocation.parse(json.get("tag").getAsString()));
                return entity -> entity.getType().is(tag);
            }
            default:
                return org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                    .parseLivingCondition(rawType, json);
        }
    }

    // ------------------------------------------------------------------ item

    public static Predicate<ItemStack> item(JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        String rawType = json.has("type") ? json.get("type").getAsString() : "";
        Predicate<ItemStack> base = itemBase(rawType, strip(rawType), json);
        if (base == null) return null;
        return inverted ? base.negate() : base;
    }

    private static Predicate<ItemStack> itemBase(String rawType, String path, JsonObject json) {
        switch (path) {
            case "empty":
                return ItemStack::isEmpty;
            case "all_of", "any_of": {
                List<Predicate<ItemStack>> parts = new ArrayList<>();
                for (JsonElement element : json.getAsJsonArray("conditions")) {
                    Predicate<ItemStack> part = item(element);
                    if (part == null) return null;
                    parts.add(part);
                }
                boolean all = path.equals("all_of");
                return stack -> {
                    for (int i = 0; i < parts.size(); i++) {
                        if (parts.get(i).test(stack) != all) return !all;
                    }
                    return all;
                };
            }
            case "armor_value": {
                Compare compare = Compare.of(json);
                return stack -> stack.getItem() instanceof ArmorItem armor && compare.test(armor.getDefense());
            }
            case "ingredient": {
                JsonObject ingredient = json.getAsJsonObject("ingredient");
                if (ingredient.has("tag")) {
                    TagKey<Item> tag = TagKey.create(Registries.ITEM,
                        ResourceLocation.parse(ingredient.get("tag").getAsString()));
                    return stack -> stack.is(tag);
                }
                if (ingredient.has("item")) {
                    ResourceLocation id = ResourceLocation.parse(ingredient.get("item").getAsString());
                    return BuiltInRegistries.ITEM.getOptional(id)
                        .<Predicate<ItemStack>>map(item -> stack -> stack.is(item))
                        .orElse(null);
                }
                return null;
            }
            default:
                return org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                    .parseItemCondition(rawType, json);
        }
    }

    // ------------------------------------------------------------------ movement

    /** Where each player stood on the last tick something asked, and on the tick before that. */
    private static final class Steps {
        long time = Long.MIN_VALUE;
        double x, z, prevX, prevZ;
    }

    private static final java.util.Map<java.util.UUID, Steps> STEPS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void forget(java.util.UUID uuid) {
        if (uuid != null) STEPS.remove(uuid);
    }

    public static void clearRuntimeState() {
        STEPS.clear();
    }

    private static boolean movedSinceLastLook(ServerPlayer player) {
        Steps steps = STEPS.computeIfAbsent(player.getUUID(), id -> new Steps());
        long now = player.level().getGameTime();
        if (steps.time != now) {
            // first look this tick: the old "now" becomes "before"; a long gap means no baseline
            boolean fresh = steps.time == Long.MIN_VALUE || now - steps.time > 40;
            steps.prevX = fresh ? player.getX() : steps.x;
            steps.prevZ = fresh ? player.getZ() : steps.z;
            steps.x = player.getX();
            steps.z = player.getZ();
            steps.time = now;
        }
        double dx = steps.x - steps.prevX;
        double dz = steps.z - steps.prevZ;
        return dx * dx + dz * dz > 1.0E-4D;
    }

    // ------------------------------------------------------------------ block

    public static Predicate<BlockState> block(JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        String rawType = json.has("type") ? json.get("type").getAsString() : "";
        String path = strip(rawType);
        Predicate<BlockState> base;
        switch (path) {
            case "in_tag": {
                TagKey<net.minecraft.world.level.block.Block> tag = TagKey.create(Registries.BLOCK,
                    ResourceLocation.parse(json.get("tag").getAsString()));
                base = state -> state.is(tag);
                break;
            }
            case "any_of", "all_of": {
                List<Predicate<BlockState>> parts = new ArrayList<>();
                for (JsonElement child : json.getAsJsonArray("conditions")) {
                    Predicate<BlockState> part = block(child);
                    if (part == null) return null;
                    parts.add(part);
                }
                boolean all = path.equals("all_of");
                base = state -> {
                    for (int i = 0; i < parts.size(); i++) {
                        if (parts.get(i).test(state) != all) return !all;
                    }
                    return all;
                };
                break;
            }
            default: {
                base = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                    .parseBlockCondition(rawType, json);
                if (base == null) return null;
                break;
            }
        }
        return inverted ? base.negate() : base;
    }

    // ------------------------------------------------------------------ small helpers

    private static EquipmentSlot slot(String name) {
        return switch (name) {
            case "mainhand" -> EquipmentSlot.MAINHAND;
            case "offhand" -> EquipmentSlot.OFFHAND;
            case "head" -> EquipmentSlot.HEAD;
            case "chest" -> EquipmentSlot.CHEST;
            case "legs" -> EquipmentSlot.LEGS;
            case "feet" -> EquipmentSlot.FEET;
            default -> null;
        };
    }

    /** Apoli knows "cube" (default) and "sphere" - the radius is measured differently. */
    private static boolean isSphere(JsonObject json) {
        return json.has("shape")
            && json.get("shape").getAsString().toLowerCase(java.util.Locale.ROOT).contains("sphere");
    }

    static String strip(String type) {
        int colon = type.indexOf(':');
        return colon < 0 ? type : type.substring(colon + 1);
    }

    /** Comparison from JSON: {"comparison": ">=", "compare_to": 0.3}. */
    private record Compare(Op op, double value) {

        /** Read once, so a check that runs every few ticks does not compare strings. */
        enum Op { LT, LE, GT, GE, NE, EQ }

        static Compare of(JsonObject json) {
            return of(json, "==", 0);
        }

        static Compare of(JsonObject json, String defaultOp, double defaultValue) {
            String op = json.has("comparison") ? json.get("comparison").getAsString() : defaultOp;
            double value = json.has("compare_to") ? json.get("compare_to").getAsDouble() : defaultValue;
            return new Compare(switch (op) {
                case "<" -> Op.LT;
                case "<=" -> Op.LE;
                case ">" -> Op.GT;
                case ">=" -> Op.GE;
                case "!=" -> Op.NE;
                default -> Op.EQ;
            }, value);
        }

        boolean test(double actual) {
            return switch (op) {
                case LT -> actual < value;
                case LE -> actual <= value;
                case GT -> actual > value;
                case GE -> actual >= value;
                case NE -> actual != value;
                case EQ -> actual == value;
            };
        }
    }
}
