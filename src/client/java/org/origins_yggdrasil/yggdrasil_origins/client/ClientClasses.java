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

    /** One ability as the picker shows it: the id plus whether it is a gain, a cost or neither. */
    public record PowerInfo(ResourceLocation id, int sense) {

        public Component name() {
            return Component.translatable("power." + id.getNamespace() + "." + id.getPath() + ".name");
        }

        public Component description() {
            return Component.translatable("power." + id.getNamespace() + "." + id.getPath() + ".description");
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
    private static final Map<String, String> CHOSEN = new LinkedHashMap<>();
    private static final Map<ResourceLocation, Integer> POWER_SENSE = new LinkedHashMap<>();
    private static final java.util.Set<String> UNLOCKED_SKINS = new java.util.LinkedHashSet<>();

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
        JsonObject root = GSON.fromJson(json, JsonObject.class);
        for (var layerElement : root.getAsJsonArray("layers")) {
            JsonObject layerJson = layerElement.getAsJsonObject();
            ResourceLocation layerId = ResourceLocation.parse(layerJson.get("id").getAsString());
            boolean required = layerJson.get("required").getAsBoolean();
            List<ClassInfo> classes = new ArrayList<>();
            for (var classElement : layerJson.getAsJsonArray("origins")) {
                JsonObject classJson = classElement.getAsJsonObject();
                ResourceLocation classId = ResourceLocation.parse(classJson.get("id").getAsString());
                ResourceLocation iconId = ResourceLocation.parse(classJson.get("icon").getAsString());
                ItemStack icon = new ItemStack(BuiltInRegistries.ITEM.get(iconId));
                List<PowerInfo> powers = new ArrayList<>();
                for (var powerElement : classJson.getAsJsonArray("powers")) {
                    JsonObject powerJson = powerElement.getAsJsonObject();
                    powers.add(new PowerInfo(
                        ResourceLocation.parse(powerJson.get("id").getAsString()),
                        powerJson.has("sense") ? powerJson.get("sense").getAsInt() : 0));
                }
                var visual = classJson.has("visual")
                    ? org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile.fromJson(
                        classJson.getAsJsonObject("visual"))
                    : org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile.NONE;
                classes.add(new ClassInfo(classId, icon, classJson.get("impact").getAsInt(),
                    List.copyOf(powers), visual));
            }
            layers.put(layerId, new LayerInfo(layerId, required, List.copyOf(classes)));
        }
        if (root.has("flags")) {
            JsonObject flags = root.getAsJsonObject("flags");
            JsonObject numbers = root.has("numbers") ? root.getAsJsonObject("numbers") : new JsonObject();
            org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.set(
                flags.has("walk_on_lava") && flags.get("walk_on_lava").getAsBoolean(),
                flags.has("walk_on_water") && flags.get("walk_on_water").getAsBoolean(),
                flags.has("glow_wounded") && flags.get("glow_wounded").getAsBoolean(),
                numbers.has("night_vision_strength")
                    ? numbers.get("night_vision_strength").getAsFloat() : 1f,
                numbers.has("swim_speed") ? numbers.get("swim_speed").getAsFloat() : 1f,
                flags.has("lava_swim") && flags.get("lava_swim").getAsBoolean(),
                flags.has("lava_sight") && flags.get("lava_sight").getAsBoolean());
        }
        if (root.has("chosen")) {
            root.getAsJsonObject("chosen").entrySet()
                .forEach(entry -> chosen.put(entry.getKey(), entry.getValue().getAsString()));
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

        LAYERS.clear();
        LAYERS.putAll(layers);
        CHOSEN.clear();
        CHOSEN.putAll(chosen);
        UNLOCKED_SKINS.clear();
        UNLOCKED_SKINS.addAll(unlocked);
        POWER_SENSE.clear();
        for (LayerInfo layer : layers.values()) {
            for (ClassInfo info : layer.classes()) {
                for (PowerInfo power : info.powers()) {
                    POWER_SENSE.put(power.id(), power.sense());
                }
            }
        }
    }

    /** Unlocked Blockbench skin IDs synced from the server (empty by default). */
    public static java.util.Set<String> unlockedSkins() {
        return java.util.Collections.unmodifiableSet(UNLOCKED_SKINS);
    }

    /** True for Standard ({@code ""}) or any skin unlocked for this player by the server. */
    public static boolean hasSkinUnlocked(String skinId) {
        if (skinId == null || skinId.isBlank()) return true;
        return UNLOCKED_SKINS.contains(skinId.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Short path of the local player's chosen base origin (e.g. {@code "elf"}), or {@code ""}. */
    public static String currentOriginPath() {
        String raw = CHOSEN.get(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.MOD_ID + ":origin");
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.originPathOf(raw);
    }

    public static void clear() {
        LAYERS.clear();
        CHOSEN.clear();
        POWER_SENSE.clear();
        UNLOCKED_SKINS.clear();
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

    public static Optional<ResourceLocation> chosen(ResourceLocation layer) {
        String value = CHOSEN.get(layer.toString());
        return value == null ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(value));
    }
}
