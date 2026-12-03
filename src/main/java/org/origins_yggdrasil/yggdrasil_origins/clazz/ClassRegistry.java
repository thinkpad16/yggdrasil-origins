package org.origins_yggdrasil.yggdrasil_origins.clazz;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Our own registry of origins, selection layers, powers, and skin catalog - no Origins mod involved.
 * 100% datapack-driven across any namespace:
 * <pre>
 *   data/&lt;ns&gt;/powers/&lt;id&gt;.json           Apoli/Yggdrasil power JSON (full power engine)
 *   data/&lt;ns&gt;/origins/&lt;id&gt;.json          Origin/path definition (supports "replace": false merging &amp; "remove_powers")
 *   data/&lt;ns&gt;/selection/&lt;layer&gt;.json     Selection layer (merges across datapacks by default; supports "replace": true &amp; "remove")
 *   data/&lt;ns&gt;/skins_catalog.json         Batch skin catalog (supports "replace": true, "skins", "remove")
 *   data/&lt;ns&gt;/skins/&lt;id&gt;.json            Individual skin definition/patch (rarity, slots, whole_set_only, particle, name_key)
 * </pre>
 */
public final class ClassRegistry implements IdentifiableResourceReloadListener, ResourceManagerReloadListener {

    public static final ClassRegistry INSTANCE = new ClassRegistry();
    private static final Gson GSON = new Gson();
    private static final ResourceLocation FABRIC_ID =
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "origins");

    public record Def(ResourceLocation id, ResourceLocation icon, int impact, int order,
                      List<ResourceLocation> powers, VisualProfile visual) { }

    public record Entry(ResourceLocation id, Optional<ResourceLocation> requires) { }

    public record Layer(ResourceLocation id, int order, boolean required,
                        Optional<ResourceLocation> defaultId, List<Entry> entries) { }

    private volatile Map<ResourceLocation, Def> defs = Map.of();
    private volatile List<Layer> layers = List.of();

    private ClassRegistry() { }

    public Map<ResourceLocation, Def> defs() {
        return defs;
    }

    public List<Layer> layers() {
        var cfg = YggdrasilOrigins.config();
        if (cfg.enablePathsLayer && cfg.disabledLayers.isEmpty()) return layers;
        Set<String> disabled = Set.copyOf(cfg.disabledLayers);
        String pathLayer = YggdrasilOrigins.MOD_ID + ":path";
        List<Layer> filtered = new ArrayList<>(layers.size());
        for (Layer layer : layers) {
            String idStr = layer.id().toString();
            if (!cfg.enablePathsLayer && pathLayer.equals(idStr)) continue;
            if (disabled.contains(idStr)) continue;
            filtered.add(layer);
        }
        return List.copyOf(filtered);
    }

    /** Powers with "hidden": true - granted by the engine, hidden from the picker. */
    private volatile Set<ResourceLocation> hiddenPowers = Set.of();

    /**
     * Whether a power helps the player (+1), costs him (-1) or is neither (0), worked out from
     * the power's own data rather than from its text, so the picker can colour it and never
     * disagree with what the engine actually does.
     */
    private volatile Map<ResourceLocation, Integer> powerSense = Map.of();
    /** Compact primary condition badge key per power (e.g. {@code "night"}, {@code "sun"}), or empty. */
    private volatile Map<ResourceLocation, String> powerConditions = Map.of();

    public Optional<Def> def(ResourceLocation id) {
        return Optional.ofNullable(defs.get(id));
    }

    public Optional<Layer> layer(ResourceLocation id) {
        return layers().stream().filter(layer -> layer.id().equals(id)).findFirst();
    }

    /** Finds the full {@code namespace:path} of an origin/def matching a short path (e.g. {@code "elf"}). */
    public Optional<ResourceLocation> resolveOriginId(String originPath) {
        if (originPath == null || originPath.isBlank()) return Optional.empty();
        String clean = SkinCatalog.originPathOf(originPath);
        ResourceLocation own = ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, clean);
        if (defs.containsKey(own)) return Optional.of(own);
        for (ResourceLocation id : defs.keySet()) {
            if (id.getPath().equals(clean)) return Optional.of(id);
        }
        return Optional.empty();
    }

    /** Classes of a layer available given choices in other layers and the config. */
    public List<Def> available(Layer layer, Map<String, String> chosen) {
        return listed(layer, chosen);
    }

    /**
     * Every class of a layer the config allows, whatever is chosen in other layers: what the
     * encyclopedia shows (all paths of every origin, not only the player's).
     */
    public List<Def> browsable(Layer layer) {
        return listed(layer, null);
    }

    /** {@code chosen == null}: ignore what other layers require. */
    private List<Def> listed(Layer layer, Map<String, String> chosen) {
        var cfg = YggdrasilOrigins.config();
        Set<String> disabled = Set.copyOf(cfg.disabledOrigins);
        List<Def> out = new ArrayList<>();
        for (Entry entry : layer.entries()) {
            if (cfg.disableBuiltInOrigins && YggdrasilOrigins.MOD_ID.equals(entry.id().getNamespace())) continue;
            if (disabled.contains(entry.id().toString())) continue;
            if (chosen != null && entry.requires().isPresent()
                && !chosen.containsValue(entry.requires().get().toString())) continue;
            def(entry.id()).ifPresent(out::add);
        }
        out.sort(Comparator.comparingInt(Def::order).thenComparing(def -> def.id().toString()));
        return out;
    }

    @Override
    public ResourceLocation getFabricId() {
        return FABRIC_ID;
    }

    @Override
    public void onResourceManagerReload(ResourceManager manager) {
        // Reload config BEFORE parsing datapacks so disabled_skins / disable_built_in_* apply on the first /reload
        YggdrasilOrigins.reloadConfig();

        Map<ResourceLocation, JsonObject> powerJsons = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, Resource> found
                : manager.listResources("powers", id -> id.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = found.getKey();
            try (InputStreamReader reader = new InputStreamReader(found.getValue().open(), StandardCharsets.UTF_8)) {
                powerJsons.put(trim(file, "powers/"), GSON.fromJson(reader, JsonObject.class));
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Could not read power {}: {}", file, e.toString());
            }
        }
        PowerEngine.INSTANCE.load(powerJsons);
        layersJson.clear();

        // utility powers (timers, counters) exist for the engine only; they have
        // no place on the picker screen and no translation either
        Set<ResourceLocation> readHidden = new LinkedHashSet<>();
        powerJsons.forEach((id, json) -> {
            if (json != null && json.has("hidden") && json.get("hidden").getAsBoolean()) {
                readHidden.add(id);
            }
        });
        hiddenPowers = Set.copyOf(readHidden);

        Map<ResourceLocation, Integer> readSense = new LinkedHashMap<>();
        Map<ResourceLocation, String> readConds = new LinkedHashMap<>();
        powerJsons.forEach((id, json) -> {
            readSense.put(id, PowerSense.of(json));
            String condTag = PowerSense.conditionTag(json);
            if (!condTag.isEmpty()) readConds.put(id, condTag);
        });
        powerSense = Map.copyOf(readSense);
        powerConditions = Map.copyOf(readConds);

        Map<ResourceLocation, Def> readDefs = new LinkedHashMap<>();
        List<Layer> readLayers = new ArrayList<>();
        int brokenPowers = 0;

        // Origins & paths: stack-aware so datapacks can replace completely (default) OR patch with "replace": false
        for (Map.Entry<ResourceLocation, List<Resource>> found
                : manager.listResourceStacks("origins", id -> id.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = found.getKey();
            ResourceLocation id = trim(file, "origins/");
            ResourceLocation icon = ResourceLocation.parse("minecraft:player_head");
            int impact = 0;
            int order = 0;
            Set<ResourceLocation> powers = new LinkedHashSet<>();
            VisualProfile visual = VisualProfile.NONE;
            boolean loadedAny = false;

            for (Resource resource : found.getValue()) {
                try (InputStreamReader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
                    JsonObject json = GSON.fromJson(reader, JsonObject.class);
                    if (json == null) continue;
                    boolean replace = !loadedAny
                        || !json.has("replace")
                        || json.get("replace").getAsBoolean();
                    if (replace) {
                        icon = ResourceLocation.parse("minecraft:player_head");
                        impact = 0;
                        order = 0;
                        powers.clear();
                        visual = VisualProfile.NONE;
                    }
                    if (json.has("icon")) {
                        JsonElement iconEl = json.get("icon");
                        String rawIcon = null;
                        if (iconEl.isJsonObject() && iconEl.getAsJsonObject().has("id")) {
                            rawIcon = iconEl.getAsJsonObject().get("id").getAsString();
                        } else if (iconEl.isJsonPrimitive()) {
                            rawIcon = iconEl.getAsString();
                        }
                        ResourceLocation parsedIcon = rawIcon == null ? null : ResourceLocation.tryParse(rawIcon);
                        if (parsedIcon != null) {
                            icon = parsedIcon;
                        } else if (rawIcon != null) {
                            YggdrasilOrigins.LOGGER.warn("Origin {}: invalid icon id '{}', using default", id, rawIcon);
                        }
                    }
                    if (json.has("impact")) impact = json.get("impact").getAsInt();
                    if (json.has("order")) order = json.get("order").getAsInt();
                    if (json.has("powers") && json.get("powers").isJsonArray()) {
                        for (JsonElement element : json.getAsJsonArray("powers")) {
                            if (!element.isJsonPrimitive()) continue;
                            ResourceLocation power = ResourceLocation.tryParse(element.getAsString());
                            if (power == null || !PowerEngine.INSTANCE.hasData(power)) {
                                YggdrasilOrigins.LOGGER.error("Origin {}: power {} is missing from the data",
                                    id, element.getAsString());
                                brokenPowers++;
                                continue;
                            }
                            powers.add(power);
                        }
                    }
                    if (json.has("remove_powers") && json.get("remove_powers").isJsonArray()) {
                        for (JsonElement element : json.getAsJsonArray("remove_powers")) {
                            ResourceLocation rem = ResourceLocation.tryParse(element.getAsString());
                            if (rem != null) powers.remove(rem);
                        }
                    }
                    if (json.has("visual") && json.get("visual").isJsonObject()) {
                        VisualProfile parsedVisual = VisualProfile.parse(json.getAsJsonObject("visual"));
                        visual = replace ? parsedVisual : visual.merge(parsedVisual);
                    }
                    loadedAny = true;
                } catch (Exception e) {
                    YggdrasilOrigins.LOGGER.error("Could not read class {}: {}", file, e.toString());
                }
            }
            if (loadedAny) {
                readDefs.put(id, new Def(id, icon, impact, order, List.copyOf(powers), visual));
            }
        }

        // Selection layers: merge across datapack stacks by default ("replace": false) so any pack can
        // add/remove origins or paths without overwriting built-in entries.
        for (Map.Entry<ResourceLocation, List<Resource>> found
                : manager.listResourceStacks("selection", id -> id.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = found.getKey();
            ResourceLocation id = trim(file, "selection/");
            int order = 0;
            boolean required = true;
            Optional<ResourceLocation> defaultId = Optional.empty();
            Map<ResourceLocation, Entry> mergedEntries = new LinkedHashMap<>();
            boolean loadedAny = false;

            for (Resource resource : found.getValue()) {
                try (InputStreamReader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
                    JsonObject json = GSON.fromJson(reader, JsonObject.class);
                    if (json == null) continue;
                    boolean replace = json.has("replace") && json.get("replace").getAsBoolean();
                    if (replace) {
                        mergedEntries.clear();
                        defaultId = Optional.empty();
                    }
                    if (json.has("order")) order = json.get("order").getAsInt();
                    if (json.has("required")) required = json.get("required").getAsBoolean();
                    if (json.has("default")) {
                        JsonElement defEl = json.get("default");
                        if (defEl.isJsonNull()) {
                            defaultId = Optional.empty();
                        } else if (defEl.isJsonPrimitive() && !defEl.getAsString().isBlank()) {
                            ResourceLocation parsedDef = ResourceLocation.tryParse(defEl.getAsString());
                            if (parsedDef != null) defaultId = Optional.of(parsedDef);
                        }
                    }
                    if (json.has("entries") && json.get("entries").isJsonArray()) {
                        for (JsonElement element : json.getAsJsonArray("entries")) {
                            if (element.isJsonPrimitive()) {
                                ResourceLocation classId = ResourceLocation.tryParse(element.getAsString());
                                if (classId != null) mergedEntries.put(classId, new Entry(classId, Optional.empty()));
                            } else if (element.isJsonObject()) {
                                JsonObject row = element.getAsJsonObject();
                                if (!row.has("id") || !row.get("id").isJsonPrimitive()) continue;
                                ResourceLocation classId = ResourceLocation.tryParse(row.get("id").getAsString());
                                if (classId == null) continue;
                                Optional<ResourceLocation> requires = row.has("requires")
                                    && row.get("requires").isJsonPrimitive()
                                    && !row.get("requires").getAsString().isBlank()
                                    ? Optional.ofNullable(ResourceLocation.tryParse(row.get("requires").getAsString()))
                                    : Optional.empty();
                                mergedEntries.put(classId, new Entry(classId, requires));
                            }
                        }
                    }
                    if (json.has("remove") && json.get("remove").isJsonArray()) {
                        for (JsonElement element : json.getAsJsonArray("remove")) {
                            if (!element.isJsonPrimitive()) continue;
                            ResourceLocation rem = ResourceLocation.tryParse(element.getAsString());
                            if (rem != null) mergedEntries.remove(rem);
                        }
                    }
                    loadedAny = true;
                } catch (Exception e) {
                    YggdrasilOrigins.LOGGER.error("Could not read selection layer {}: {}", file, e.toString());
                }
            }
            if (loadedAny) {
                readLayers.add(new Layer(id, order, required, defaultId, List.copyOf(mergedEntries.values())));
            }
        }

        readLayers.sort(Comparator.comparingInt(Layer::order).thenComparing(layer -> layer.id().toString()));
        defs = Map.copyOf(readDefs);
        layers = List.copyOf(readLayers);

        // Reload datapack-driven skin catalog (data/<ns>/skins_catalog.json + data/<ns>/skins/*.json)
        SkinCatalog.reload(manager);

        org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.DATA_RELOADED.invoker()
            .onDataReloaded(defs.size(), layers.size(), PowerEngine.INSTANCE.supportedCount(),
                SkinCatalog.allIds().size());

        // one info line per load - everything else only when something is wrong
        YggdrasilOrigins.LOGGER.info("Loaded: {} origins, {} layers, {} powers",
            defs.size(), layers.size(), PowerEngine.INSTANCE.grantedTypes());
        if (brokenPowers > 0) {
            YggdrasilOrigins.LOGGER.warn("Broken power references: {}", brokenPowers);
        }
        // in a big pack foreign attributes vanish silently: one line if there is anything to fix
        int missing = PowerEngine.INSTANCE.missingAttributeUsers().size();
        int starved = PowerEngine.INSTANCE.attributeStarvedPowers().size();
        int unknown = PowerEngine.INSTANCE.unsupportedPowers().size();
        if (missing > 0) {
            YggdrasilOrigins.LOGGER.warn(
                "{} attributes come from mods that are not installed, so {} abilities stay off."
                    + " This is expected without the RPG stack. Details: /ygg doctor",
                missing, starved);
        }
        if (unknown > 0) {
            YggdrasilOrigins.LOGGER.warn(
                "{} abilities use a type this engine does not know and will not run."
                    + " Details: /ygg doctor", unknown);
        }
    }

    private static ResourceLocation trim(ResourceLocation file, String prefix) {
        String path = file.getPath();
        path = path.substring(prefix.length(), path.length() - ".json".length());
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), path);
    }

    /**
     * The "layers" part of the snapshot, already written out, per set of choices. It only
     * changes with the data, and the same few choices are shared by many players: building it
     * once instead of on every join, respawn and reload of every player saves real work.
     */
    private final Map<Map<String, String>, String> layersJson = new java.util.concurrent.ConcurrentHashMap<>();

    /** Clears cached picker layer JSON snapshots (call after live config reloads). */
    public void invalidateSnapshotCache() {
        layersJson.clear();
    }

    /** Returns all raw loaded layers unfiltered by config (used by /ygg doctor validation). */
    public List<Layer> allLoadedLayers() {
        return layers;
    }

    /** Client snapshot: everything the picker and customisation wardrobe need. */
    public String snapshot(Map<String, String> chosen, Map<String, Boolean> flags,
                           Map<String, Float> numbers) {
        return snapshot(chosen, flags, numbers, Set.of(), Set.of());
    }

    public String snapshot(Map<String, String> chosen, Map<String, Boolean> flags,
                           Map<String, Float> numbers, Set<String> unlockedSkins) {
        return snapshot(chosen, flags, numbers, unlockedSkins, Set.of());
    }

    public String snapshot(Map<String, String> chosen, Map<String, Boolean> flags,
                           Map<String, Float> numbers, Set<String> unlockedSkins,
                           Set<String> wholeOnlySkins) {
        String layersPart = layersJson.get(chosen);
        if (layersPart == null) {
            layersPart = GSON.toJson(layersArray(chosen));
            // a bound for safety: the number of choice combinations is small in practice
            if (layersJson.size() > 512) layersJson.clear();
            layersJson.put(Map.copyOf(chosen), layersPart);
        }
        JsonObject chosenJson = new JsonObject();
        chosen.forEach(chosenJson::addProperty);
        JsonObject flagsJson = new JsonObject();
        flags.forEach(flagsJson::addProperty);
        JsonObject numbersJson = new JsonObject();
        numbers.forEach(numbersJson::addProperty);
        JsonArray skinsJson = new JsonArray();
        if (unlockedSkins != null) unlockedSkins.forEach(skinsJson::add);
        JsonArray wholeJson = new JsonArray();
        if (wholeOnlySkins != null) wholeOnlySkins.forEach(wholeJson::add);
        return "{\"layers\":" + layersPart
            + ",\"chosen\":" + GSON.toJson(chosenJson)
            + ",\"flags\":" + GSON.toJson(flagsJson)
            + ",\"numbers\":" + GSON.toJson(numbersJson)
            + ",\"unlocked_skins\":" + GSON.toJson(skinsJson)
            + ",\"whole_only_skins\":" + GSON.toJson(wholeJson) + "}";
    }

    private JsonArray layersArray(Map<String, String> chosen) {
        JsonArray layerArray = new JsonArray();
        for (Layer layer : layers()) {
            JsonObject layerJson = new JsonObject();
            layerJson.addProperty("id", layer.id().toString());
            layerJson.addProperty("required", layer.required());
            Map<ResourceLocation, ResourceLocation> requires = new java.util.HashMap<>();
            for (Entry entry : layer.entries()) {
                entry.requires().ifPresent(origin -> requires.put(entry.id(), origin));
            }
            JsonArray classArray = new JsonArray();
            Set<ResourceLocation> open = new java.util.HashSet<>();
            for (Def def : available(layer, chosen)) {
                classArray.add(classJson(def, requires.get(def.id())));
                open.add(def.id());
            }
            layerJson.add("origins", classArray);
            // the rest of the layer (paths of other origins): only for the encyclopedia, never pickable
            JsonArray others = new JsonArray();
            for (Def def : browsable(layer)) {
                if (!open.contains(def.id())) others.add(classJson(def, requires.get(def.id())));
            }
            if (!others.isEmpty()) layerJson.add("others", others);
            layerArray.add(layerJson);
        }
        return layerArray;
    }

    private JsonObject classJson(Def def, ResourceLocation requires) {
        JsonObject defJson = new JsonObject();
        defJson.addProperty("id", def.id().toString());
        defJson.addProperty("icon", def.icon().toString());
        defJson.addProperty("impact", def.impact());
        if (requires != null) defJson.addProperty("requires", requires.toString());
        JsonArray powerArray = new JsonArray();
        def.powers().stream()
            .filter(power -> !hiddenPowers.contains(power))
            .forEach(power -> {
                JsonObject powerJson = new JsonObject();
                powerJson.addProperty("id", power.toString());
                powerJson.addProperty("sense", powerSense.getOrDefault(power, 0));
                String condTag = powerConditions.getOrDefault(power, "");
                if (!condTag.isEmpty()) powerJson.addProperty("cond", condTag);
                powerArray.add(powerJson);
            });
        defJson.add("powers", powerArray);
        // looks, so the picker can show a live portrait of the class
        if (!def.visual().isDefault() || def.visual().tint() != 0xFFFFFF) {
            defJson.add("visual", def.visual().toJson());
        }
        return defJson;
    }
}
