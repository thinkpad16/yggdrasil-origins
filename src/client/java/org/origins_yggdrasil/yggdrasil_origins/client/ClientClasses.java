package org.origins_yggdrasil.yggdrasil_origins.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Client snapshot of the class registry: sent by the server, lives until the next sync. */
public final class ClientClasses {

    private static final Gson GSON = new Gson();

    /** One ability as the picker shows it: id, gain/cost sense, and optional trigger condition badge key. */
    public record PowerInfo(ResourceLocation id, int sense, String conditionTag) {

        public PowerInfo {
            conditionTag = conditionTag == null ? "" : conditionTag;
        }

        public Component name() {
            return Component.translatable("power." + id.getNamespace() + "." + id.getPath() + ".name");
        }

        public Component description() {
            return Component.translatable("power." + id.getNamespace() + "." + id.getPath() + ".description");
        }

        public boolean conditional() {
            return !conditionTag.isEmpty();
        }

        public Component conditionBadge() {
            return Component.translatable("gui.yggdrasil_origins.cond." + conditionTag);
        }
    }

    public record ClassInfo(ResourceLocation id, ItemStack icon, int impact, List<PowerInfo> powers,
                            org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile visual) {

        public Component name() {
            return Component.translatable("origin." + id.getNamespace() + "." + id.getPath() + ".name");
        }

        /** The translation key of one of this origin's texts, e.g. "name". */
        public String key(String suffix) {
            return "origin." + id.getNamespace() + "." + id.getPath() + "." + suffix;
        }

        public Component description() {
            return Component.translatable(key("description"));
        }

        /** What the origin hands the player, shown in green. */
        public Component gives() {
            return Component.translatable(key("gives"));
        }

        /** What it takes in return, shown in red. */
        public Component pays() {
            return Component.translatable(key("pays"));
        }
    }

    public record LayerInfo(ResourceLocation id, boolean required, List<ClassInfo> classes) {

        public Component title() {
            return Component.translatable("layer." + id.getNamespace() + "." + id.getPath() + ".name");
        }
    }

    private static final Map<ResourceLocation, LayerInfo> LAYERS = new LinkedHashMap<>();
    private static final Map<ResourceLocation, ClassInfo> BY_ID = new LinkedHashMap<>();
    /** Per layer, the classes not pickable now (paths of other origins): encyclopedia only. */
    private static final Map<ResourceLocation, List<ClassInfo>> OTHERS = new LinkedHashMap<>();
    /** Class -> the origin it needs (a path's origin). */
    private static final Map<ResourceLocation, ResourceLocation> REQUIRES = new LinkedHashMap<>();
    /** Class -> the layer it is in. */
    private static final Map<ResourceLocation, ResourceLocation> LAYER_OF = new LinkedHashMap<>();
    private static final Map<String, String> CHOSEN = new LinkedHashMap<>();
    private static final Map<ResourceLocation, Integer> POWER_SENSE = new LinkedHashMap<>();
    private static final java.util.Set<String> UNLOCKED_SKINS = new java.util.LinkedHashSet<>();
    /** The server's admin permission level (its {@code admin_permission_level}). */
    private static volatile int adminLevel = 2;

    private ClientClasses() { }

    public static void accept(String json) {
        try {
            parse(json);
        } catch (Exception e) {
            org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.LOGGER.error(
                "Broken packet from server, keeping previous data: {}", e.toString());
        }
    }

    private static void parse(String json) {
        // build into temporary maps: a broken packet must not leave the screen half empty
        Map<ResourceLocation, LayerInfo> layers = new LinkedHashMap<>();
        Map<String, String> chosen = new LinkedHashMap<>();
        Map<ResourceLocation, List<ClassInfo>> others = new LinkedHashMap<>();
        Map<ResourceLocation, ResourceLocation> requires = new LinkedHashMap<>();
        Map<ResourceLocation, ResourceLocation> layerOf = new LinkedHashMap<>();
        JsonObject root = GSON.fromJson(json, JsonObject.class);
        if (root == null || !root.has("layers") || !root.get("layers").isJsonArray()) return;
        for (var layerElement : root.getAsJsonArray("layers")) {
            if (!layerElement.isJsonObject()) continue;
            JsonObject layerJson = layerElement.getAsJsonObject();
            if (!layerJson.has("id") || !layerJson.get("id").isJsonPrimitive()) continue;
            ResourceLocation layerId = ResourceLocation.tryParse(layerJson.get("id").getAsString());
            if (layerId == null) continue;
            boolean required = layerJson.has("required") && layerJson.get("required").isJsonPrimitive()
                && layerJson.get("required").getAsBoolean();
            List<ClassInfo> classes = readClasses(layerJson, "origins", layerId, requires, layerOf);
            List<ClassInfo> rest = readClasses(layerJson, "others", layerId, requires, layerOf);
            if (!rest.isEmpty()) others.put(layerId, rest);
            layers.put(layerId, new LayerInfo(layerId, required, classes));
        }
        acceptRest(root, layers, chosen, others, requires, layerOf);
    }

    /** One layer's class list ({@code "origins"}: pickable now, {@code "others"}: encyclopedia only). */
    private static List<ClassInfo> readClasses(JsonObject layerJson, String key, ResourceLocation layerId,
                                               Map<ResourceLocation, ResourceLocation> requires,
                                               Map<ResourceLocation, ResourceLocation> layerOf) {
        List<ClassInfo> classes = new ArrayList<>();
        if (layerJson.has(key) && layerJson.get(key).isJsonArray()) {
                for (var classElement : layerJson.getAsJsonArray(key)) {
                    if (!classElement.isJsonObject()) continue;
                    JsonObject classJson = classElement.getAsJsonObject();
                    if (!classJson.has("id") || !classJson.get("id").isJsonPrimitive()) continue;
                    ResourceLocation classId = ResourceLocation.tryParse(classJson.get("id").getAsString());
                    if (classId == null) continue;
                    layerOf.put(classId, layerId);
                    if (classJson.has("requires") && classJson.get("requires").isJsonPrimitive()) {
                        ResourceLocation origin = ResourceLocation.tryParse(classJson.get("requires").getAsString());
                        if (origin != null) requires.put(classId, origin);
                    }
                    ResourceLocation iconId = (classJson.has("icon") && classJson.get("icon").isJsonPrimitive())
                        ? ResourceLocation.tryParse(classJson.get("icon").getAsString()) : null;
                    var resolvedItem = iconId == null
                        ? net.minecraft.world.item.Items.PLAYER_HEAD
                        : BuiltInRegistries.ITEM.get(iconId);
                    if (resolvedItem == net.minecraft.world.item.Items.AIR) {
                        resolvedItem = net.minecraft.world.item.Items.PLAYER_HEAD;
                    }
                    ItemStack icon = new ItemStack(resolvedItem);
                    List<PowerInfo> powers = new ArrayList<>();
                    if (classJson.has("powers") && classJson.get("powers").isJsonArray()) {
                        for (var powerElement : classJson.getAsJsonArray("powers")) {
                            if (!powerElement.isJsonObject()) continue;
                            JsonObject powerJson = powerElement.getAsJsonObject();
                            if (!powerJson.has("id") || !powerJson.get("id").isJsonPrimitive()) continue;
                            ResourceLocation powerId = ResourceLocation.tryParse(powerJson.get("id").getAsString());
                            if (powerId == null) continue;
                            powers.add(new PowerInfo(
                                powerId,
                                powerJson.has("sense") && powerJson.get("sense").isJsonPrimitive()
                                    ? powerJson.get("sense").getAsInt() : 0,
                                powerJson.has("cond") && powerJson.get("cond").isJsonPrimitive()
                                    ? powerJson.get("cond").getAsString() : ""));
                        }
                    }
                    var visual = (classJson.has("visual") && classJson.get("visual").isJsonObject())
                        ? org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile.fromJson(
                            classJson.getAsJsonObject("visual"))
                        : org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile.NONE;
                    int impact = (classJson.has("impact") && classJson.get("impact").isJsonPrimitive())
                        ? classJson.get("impact").getAsInt() : 0;
                    classes.add(new ClassInfo(classId, icon, impact, List.copyOf(powers), visual));
                }
        }
        return List.copyOf(classes);
    }

    /** Everything in the snapshot after the layers; swaps the client state in at the very end. */
    private static void acceptRest(JsonObject root, Map<ResourceLocation, LayerInfo> layers,
                                   Map<String, String> chosen, Map<ResourceLocation, List<ClassInfo>> others,
                                   Map<ResourceLocation, ResourceLocation> requires,
                                   Map<ResourceLocation, ResourceLocation> layerOf) {
        if (root.has("flags") && root.get("flags").isJsonObject()) {
            JsonObject flags = root.getAsJsonObject("flags");
            JsonObject numbers = (root.has("numbers") && root.get("numbers").isJsonObject())
                ? root.getAsJsonObject("numbers") : new JsonObject();
            boolean prevBodyScaling = org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.bodyScaling;
            org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.set(
                flags.has("walk_on_lava") && flags.get("walk_on_lava").getAsBoolean(),
                flags.has("walk_on_water") && flags.get("walk_on_water").getAsBoolean(),
                flags.has("glow_wounded") && flags.get("glow_wounded").getAsBoolean(),
                numbers.has("night_vision_strength")
                    ? numbers.get("night_vision_strength").getAsFloat() : 1f,
                numbers.has("swim_speed") ? numbers.get("swim_speed").getAsFloat() : 1f,
                flags.has("lava_swim") && flags.get("lava_swim").getAsBoolean(),
                flags.has("lava_sight") && flags.get("lava_sight").getAsBoolean(),
                flags.has("lava_immune") && flags.get("lava_immune").getAsBoolean(),
                numbers.has("lava_swim_speed") ? numbers.get("lava_swim_speed").getAsFloat() : 1f,
                flags.has("ignore_water") && flags.get("ignore_water").getAsBoolean());
            org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.setFeatures(
                !flags.has("wardrobe_enabled") || flags.get("wardrobe_enabled").getAsBoolean(),
                !flags.has("skins_enabled") || flags.get("skins_enabled").getAsBoolean(),
                !flags.has("piece_unlocks") || flags.get("piece_unlocks").getAsBoolean(),
                !flags.has("whole_only_sets") || flags.get("whole_only_sets").getAsBoolean(),
                !flags.has("body_scaling") || flags.get("body_scaling").getAsBoolean(),
                !flags.has("visual_parts") || flags.get("visual_parts").getAsBoolean(),
                !flags.has("first_person_parts") || flags.get("first_person_parts").getAsBoolean(),
                !flags.has("particles_server") || flags.get("particles_server").getAsBoolean(),
                !flags.has("skin_particles") || flags.get("skin_particles").getAsBoolean(),
                !flags.has("nameplate_icons") || flags.get("nameplate_icons").getAsBoolean());
            adminLevel = numbers.has("admin_level")
                ? Math.max(0, Math.min(4, Math.round(numbers.get("admin_level").getAsFloat()))) : 2;
            if (prevBodyScaling != org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.bodyScaling) {
                var level = net.minecraft.client.Minecraft.getInstance().level;
                if (level != null) {
                    level.players().forEach(player -> player.refreshDimensions());
                }
            }
        }
        if (root.has("chosen") && root.get("chosen").isJsonObject()) {
            root.getAsJsonObject("chosen").entrySet().forEach(entry -> {
                if (entry.getValue().isJsonPrimitive()) {
                    chosen.put(entry.getKey(), entry.getValue().getAsString());
                }
            });
        }
        java.util.Set<String> wholeOnly = null;
        if (root.has("whole_only_skins") && root.get("whole_only_skins").isJsonArray()) {
            wholeOnly = new java.util.LinkedHashSet<>();
            for (var el : root.getAsJsonArray("whole_only_skins")) {
                if (el.isJsonPrimitive()) {
                    String sid = el.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                    if (!sid.isEmpty()) wholeOnly.add(sid);
                }
            }
        }
        java.util.Set<String> unlocked = new java.util.LinkedHashSet<>();
        if (root.has("unlocked_skins") && root.get("unlocked_skins").isJsonArray()) {
            for (var el : root.getAsJsonArray("unlocked_skins")) {
                if (el.isJsonPrimitive()) {
                    String sid = el.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                    if (!sid.isEmpty()) unlocked.add(sid);
                }
            }
        }

        if (wholeOnly != null) {
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.applySyncedClientWholeOnly(wholeOnly);
        }
        LAYERS.clear();
        LAYERS.putAll(layers);
        OTHERS.clear();
        OTHERS.putAll(others);
        REQUIRES.clear();
        REQUIRES.putAll(requires);
        LAYER_OF.clear();
        LAYER_OF.putAll(layerOf);
        BY_ID.clear();
        CHOSEN.clear();
        CHOSEN.putAll(chosen);
        UNLOCKED_SKINS.clear();
        UNLOCKED_SKINS.addAll(org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.normalize(unlocked));
        POWER_SENSE.clear();
        for (LayerInfo layer : layers.values()) {
            for (ClassInfo info : layer.classes()) {
                BY_ID.put(info.id(), info);
                for (PowerInfo power : info.powers()) {
                    POWER_SENSE.put(power.id(), power.sense());
                }
            }
        }
    }

    /** Unlocked Blockbench skin tokens (full sets and {@code skin@slot} pieces) synced from server. */
    public static java.util.Set<String> unlockedSkins() {
        return java.util.Collections.unmodifiableSet(UNLOCKED_SKINS);
    }

    /** True for Standard ({@code ""}) or when the player owns the complete Full Set of {@code skinId}. */
    public static boolean hasSkinUnlocked(String skinId) {
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.hasFullSet(UNLOCKED_SKINS, skinId);
    }

    /** True for Standard ({@code ""}) or when the player owns {@code slot} of {@code skinId} (piece or full set). */
    public static boolean hasSkinSlotUnlocked(String skinId,
                                              org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot slot) {
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.hasSlot(UNLOCKED_SKINS, skinId, slot);
    }

    /** Returns the slots currently unlocked for {@code skinId}. */
    public static java.util.EnumSet<org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot> ownedSlotsForSkin(
            String skinId) {
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.ownedSlots(UNLOCKED_SKINS, skinId);
    }

    /** True if the player owns at least one piece (or the complete set) of {@code skinId}. */
    public static boolean hasAnyPieceUnlocked(String skinId) {
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.hasAnyPiece(UNLOCKED_SKINS, skinId);
    }

    /** True if {@code skinId} is an indivisible Whole-Only set (from server sync, catalog, or model JSON). */
    public static boolean isWholeSetOnly(String skinId) {
        if (skinId == null || skinId.isBlank()) return false;
        if (org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.isWholeSetOnly(skinId)) return true;
        var part = org.origins_yggdrasil.yggdrasil_origins.client.render.CustomVisualModels.INSTANCE.get(skinId);
        return part != null && part.wholeSetOnly();
    }

    /** Short path of the local player's chosen base origin (e.g. {@code "elf"}), or {@code ""}. */
    public static String currentOriginPath() {
        String raw = CHOSEN.get(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.MOD_ID + ":origin");
        if ((raw == null || raw.isBlank()) && !LAYERS.isEmpty()) {
            ResourceLocation firstLayer = LAYERS.keySet().iterator().next();
            raw = CHOSEN.get(firstLayer.toString());
        }
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.originPathOf(raw);
    }

    public static Optional<ClassInfo> findById(ResourceLocation id) {
        return id == null ? Optional.empty() : Optional.ofNullable(BY_ID.get(id));
    }

    /** Whether this player is an admin of the server they play on, as its commands see it. */
    public static boolean isAdmin() {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        return player != null && player.hasPermissions(adminLevel);
    }

    public static void clear() {
        LAYERS.clear();
        OTHERS.clear();
        REQUIRES.clear();
        LAYER_OF.clear();
        BY_ID.clear();
        CHOSEN.clear();
        POWER_SENSE.clear();
        UNLOCKED_SKINS.clear();
        org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.clearSyncedClientCatalog();
    }

    /** Whether a power helps (+1), costs (-1) or is mixed (0), from the last server sync. */
    public static int powerSense(ResourceLocation powerId) {
        return POWER_SENSE.getOrDefault(powerId, 0);
    }

    /** The first required layer with something to choose and nothing chosen yet. */
    public static Optional<LayerInfo> pending() {
        for (LayerInfo info : layers()) {
            if (info.required() && chosen(info.id()).isEmpty() && !info.classes().isEmpty()) {
                return Optional.of(info);
            }
        }
        return Optional.empty();
    }

    public static Optional<LayerInfo> layer(ResourceLocation id) {
        return Optional.ofNullable(LAYERS.get(id));
    }

    public static List<LayerInfo> layers() {
        return List.copyOf(LAYERS.values());
    }

    /**
     * Every class of a layer for the encyclopedia: the pickable ones and the rest (paths of other
     * origins), those for every origin first, then grouped by the origin they need in origin order.
     */
    public static List<ClassInfo> catalog(ResourceLocation layerId) {
        LayerInfo layer = LAYERS.get(layerId);
        List<ClassInfo> all = new ArrayList<>(layer == null ? List.of() : layer.classes());
        all.addAll(OTHERS.getOrDefault(layerId, List.of()));
        Map<ResourceLocation, Integer> originOrder = new java.util.HashMap<>();
        if (!LAYERS.isEmpty()) {
            List<ClassInfo> origins = LAYERS.values().iterator().next().classes();
            for (int i = 0; i < origins.size(); i++) originOrder.put(origins.get(i).id(), i);
        }
        List<ClassInfo> sorted = new ArrayList<>(all);
        sorted.sort(java.util.Comparator.comparingInt((ClassInfo info) -> {
            ResourceLocation needs = REQUIRES.get(info.id());
            return needs == null ? -1 : originOrder.getOrDefault(needs, Integer.MAX_VALUE);
        }).thenComparingInt(all::indexOf));
        return List.copyOf(sorted);
    }

    /** The origin a class (a path) needs, if any. */
    public static Optional<ResourceLocation> requires(ResourceLocation classId) {
        return Optional.ofNullable(REQUIRES.get(classId));
    }

    /** The layer a class is in. */
    public static Optional<LayerInfo> layerOf(ResourceLocation classId) {
        ResourceLocation id = LAYER_OF.get(classId);
        return id == null ? Optional.empty() : Optional.ofNullable(LAYERS.get(id));
    }

    public static Optional<ResourceLocation> chosen(ResourceLocation layer) {
        String value = CHOSEN.get(layer.toString());
        return value == null ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(value));
    }
}
