package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared datapack-driven registry of all unlockable Blockbench customization skins across all
 * built-in and datapack origins — including Dota-inspired cosmetic rarity tiers ({@link Rarity}),
 * exact occupied {@link CosmeticSlot} zones for piece-by-piece unlocking, indivisible Whole-Only
 * set flags, custom particle IDs, and namespace-aware translation keys.
 * <p>
 * Datapacks can add, patch, replace, or remove skins via:
 * <ul>
 *   <li>{@code data/<namespace>/skins_catalog.json} (batch catalog with optional {@code "replace"},
 *       {@code "skins": [...]}, and {@code "remove": [...]})</li>
 *   <li>{@code data/<namespace>/skins/<id>.json} (individual skin definition or patch with optional
 *       {@code "id"}, {@code "origin"}, {@code "index"}, {@code "rarity"}, {@code "glow"},
 *       {@code "slots"}, {@code "whole_set_only"}, {@code "particle"}, {@code "name_key"}, or
 *       {@code "remove": true})</li>
 * </ul>
 * Reloaded automatically on server start and {@code /reload}, then synced live to every connected
 * client via {@code YggPackets.Skins}. Runtime Whole-Only overrides can also be toggled via
 * {@code /ygg skin mode <skin> whole|parts}, persisted in {@code yggdrasil_skins/skin_modes.json}.
 */
public final class SkinCatalog {

    /** Cosmetic rarity tiers with dedicated UI colours, backdrop tints, and chat formatting. */
    public enum Rarity {
        COMMON("common", 0xB0C3D9, 0x1A202B, ChatFormatting.GRAY, 0),
        UNCOMMON("uncommon", 0x5E98D9, 0x142236, ChatFormatting.AQUA, 1),
        RARE("rare", 0x8B6FF0, 0x1F1838, ChatFormatting.BLUE, 2),
        EPIC("epic", 0xD95BFF, 0x2A1538, ChatFormatting.LIGHT_PURPLE, 3),
        LEGENDARY("legendary", 0xFFB32C, 0x36230D, ChatFormatting.GOLD, 4);

        private final String key;
        private final int rgb;
        private final int bgRgb;
        private final ChatFormatting chatColor;
        private final int tier;

        Rarity(String key, int rgb, int bgRgb, ChatFormatting chatColor, int tier) {
            this.key = key;
            this.rgb = rgb;
            this.bgRgb = bgRgb;
            this.chatColor = chatColor;
            this.tier = tier;
        }

        public String key() { return key; }
        public int rgb() { return rgb; }
        public int bgRgb() { return bgRgb; }
        public ChatFormatting chatColor() { return chatColor; }
        public int tier() { return tier; }
        public boolean isLegendary() { return this == LEGENDARY; }

        public String translationKey() {
            return "rarity." + YggdrasilOrigins.MOD_ID + "." + key;
        }

        public static Rarity parse(String raw, int fallbackIndex, boolean glow) {
            if (raw != null && !raw.isBlank()) {
                return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                    case "common" -> COMMON;
                    case "uncommon" -> UNCOMMON;
                    case "rare" -> RARE;
                    case "epic" -> EPIC;
                    case "legendary" -> LEGENDARY;
                    default -> infer(fallbackIndex, glow);
                };
            }
            return infer(fallbackIndex, glow);
        }

        private static Rarity infer(int index, boolean glow) {
            if (index >= 11) return LEGENDARY;
            if (index >= 9) return EPIC;
            if (index >= 6) return RARE;
            if (index >= 3 || glow) return UNCOMMON;
            return COMMON;
        }
    }

    public record Entry(String id, String origin, int index, String slug, boolean glow, Rarity rarity,
                        Set<CosmeticSlot> slots, boolean defaultWholeSetOnly,
                        String particle, String nameKey) {

        public Entry(String id, String origin, int index, String slug, boolean glow, Rarity rarity,
                     Set<CosmeticSlot> slots, boolean defaultWholeSetOnly) {
            this(id, origin, index, slug, glow, rarity, slots, defaultWholeSetOnly,
                "", "skin." + YggdrasilOrigins.MOD_ID + "." + id);
        }

        public Entry {
            EnumSet<CosmeticSlot> ordered = EnumSet.noneOf(CosmeticSlot.class);
            if (slots != null) ordered.addAll(slots);
            if (ordered.isEmpty()) ordered.add(CosmeticSlot.HEAD);
            slots = Collections.unmodifiableSet(ordered);
            slug = slug == null ? "" : slug;
            particle = particle == null ? "" : particle.trim().toLowerCase(Locale.ROOT);
            nameKey = (nameKey == null || nameKey.isBlank())
                ? ("skin." + YggdrasilOrigins.MOD_ID + "." + id)
                : nameKey.trim();
        }

        /** Translation key for the skin's localized display name. */
        public String translationKey() {
            return nameKey;
        }

        public boolean isLegendary() {
            return rarity == Rarity.LEGENDARY;
        }

        public boolean hasSlot(CosmeticSlot slot) {
            return slot != null && slots.contains(slot);
        }

        public int slotCount() {
            return slots.size();
        }

        /** True when this skin is an indivisible Whole-Only set (cannot be split or mixed by parts). */
        public boolean isWholeSetOnly() {
            return SkinCatalog.isWholeSetOnly(id);
        }
    }

    private record CatalogData(Map<String, Entry> byId, Map<String, List<Entry>> byOrigin,
                               int maxIndex, String syncJson) {
        static final CatalogData EMPTY = new CatalogData(Map.of(), Map.of(), 1, "{\"skins\":[]}");
    }

    private static final String RESOURCE_PATH = "/data/" + YggdrasilOrigins.MOD_ID + "/skins_catalog.json";
    private static final Gson GSON = new Gson();

    private static final CatalogData BUNDLED = loadBundled();
    /** Server-side (or offline default) catalog loaded from active datapacks. */
    private static volatile CatalogData active = BUNDLED;
    /** Client-side live datapack catalog synced from the connected server (null when offline/server). */
    private static volatile CatalogData syncedClient = null;
    /** Server-side runtime whole-only overrides (skinId -> true/false), persisted in yggdrasil_skins/skin_modes.json. */
    private static final Map<String, Boolean> WHOLE_OVERRIDES = new ConcurrentHashMap<>();
    /** Client-side effective set of whole-only skin IDs synced from server (null when using local/server state). */
    private static volatile Set<String> SYNCED_CLIENT_WHOLE_ONLY = null;
    /** Bound on the client so the integrated server thread in singleplayer/LAN never reads client-synced state. */
    private static volatile java.util.function.BooleanSupplier onClientThread = () -> false;

    private SkinCatalog() { }

    /** Called once on client initialization to isolate client-synced views from the integrated server thread. */
    public static void bindClientThread(java.util.function.BooleanSupplier check) {
        onClientThread = check == null ? () -> false : check;
    }

    private static boolean useSyncedClientView() {
        return onClientThread.getAsBoolean();
    }

    private static CatalogData current() {
        if (useSyncedClientView()) {
            CatalogData synced = syncedClient;
            if (synced != null) return synced;
        }
        return active;
    }

    // ---------------------------------------------------------------- bundled & datapack loading

    private static CatalogData loadBundled() {
        Map<String, Entry> map = new LinkedHashMap<>();
        try (InputStream in = SkinCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                YggdrasilOrigins.LOGGER.warn("Skins catalog not found on classpath: {}", RESOURCE_PATH);
                return CatalogData.EMPTY;
            }
            JsonObject root = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
            if (root != null) {
                applyCatalogJson(map, YggdrasilOrigins.MOD_ID, root);
            }
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error("Failed to load bundled skins catalog: {}", e.toString());
        }
        return buildData(map);
    }

    /**
     * Reloads the skin catalog from all active server datapacks:
     * <ol>
     *   <li>{@code data/<ns>/skins_catalog.json} (in resource-stack order; built-in mod namespace first)</li>
     *   <li>{@code data/<ns>/skins/*.json} (individual skin definitions or patches; built-in first)</li>
     * </ol>
     */
    public static void reload(ResourceManager manager) {
        if (manager == null) {
            active = BUNDLED;
            return;
        }
        Map<String, Entry> map = new LinkedHashMap<>();

        var cfg = YggdrasilOrigins.config();

        // 1. Batch catalogs: data/<ns>/skins_catalog.json (yggdrasil_origins first, then alphabetically)
        List<String> namespaces = new ArrayList<>(manager.getNamespaces());
        namespaces.sort((a, b) -> {
            boolean aOwn = YggdrasilOrigins.MOD_ID.equals(a);
            boolean bOwn = YggdrasilOrigins.MOD_ID.equals(b);
            if (aOwn != bOwn) return aOwn ? -1 : 1;
            return a.compareTo(b);
        });
        for (String ns : namespaces) {
            boolean isOwn = YggdrasilOrigins.MOD_ID.equals(ns);
            if (isOwn && cfg.disableBuiltInSkins) continue;
            if (!isOwn && !cfg.enableDatapackSkins) continue;
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(ns, "skins_catalog.json");
            List<Resource> stack = manager.getResourceStack(loc);
            for (Resource res : stack) {
                try (InputStreamReader reader = new InputStreamReader(res.open(), StandardCharsets.UTF_8)) {
                    JsonObject root = GSON.fromJson(reader, JsonObject.class);
                    if (root != null) applyCatalogJson(map, ns, root);
                } catch (Exception e) {
                    YggdrasilOrigins.LOGGER.error("Could not read skins catalog {}: {}", loc, e.toString());
                }
            }
        }

        // 2. Individual datapack skin files: data/<ns>/skins/*.json (supports adding, patching, removing)
        if (cfg.enableDatapackSkins) {
            Map<ResourceLocation, List<Resource>> individual =
                manager.listResourceStacks("skins", id -> id.getPath().endsWith(".json"));
            List<Map.Entry<ResourceLocation, List<Resource>>> sortedIndividual = new ArrayList<>(individual.entrySet());
            sortedIndividual.sort((a, b) -> {
                boolean aOwn = YggdrasilOrigins.MOD_ID.equals(a.getKey().getNamespace());
                boolean bOwn = YggdrasilOrigins.MOD_ID.equals(b.getKey().getNamespace());
                if (aOwn != bOwn) return aOwn ? -1 : 1;
                return a.getKey().toString().compareTo(b.getKey().toString());
            });
            for (Map.Entry<ResourceLocation, List<Resource>> fileEntry : sortedIndividual) {
                ResourceLocation file = fileEntry.getKey();
                if (cfg.disableBuiltInSkins && YggdrasilOrigins.MOD_ID.equals(file.getNamespace())) continue;
                String path = file.getPath();
                String defaultId = path.substring("skins/".length(), path.length() - ".json".length())
                    .trim().toLowerCase(Locale.ROOT);
                for (Resource res : fileEntry.getValue()) {
                    try (InputStreamReader reader = new InputStreamReader(res.open(), StandardCharsets.UTF_8)) {
                        JsonObject obj = GSON.fromJson(reader, JsonObject.class);
                        if (obj == null) continue;
                        if (obj.has("remove") && obj.get("remove").isJsonPrimitive() && obj.get("remove").getAsBoolean()) {
                            String remId = (obj.has("id") && obj.get("id").isJsonPrimitive())
                                ? obj.get("id").getAsString().trim().toLowerCase(Locale.ROOT)
                                : defaultId;
                            if (!remId.isEmpty()) map.remove(remId);
                            continue;
                        }
                        applySkinObject(map, file.getNamespace(), defaultId, obj);
                    } catch (Exception e) {
                        YggdrasilOrigins.LOGGER.error("Could not read datapack skin {}: {}", file, e.toString());
                    }
                }
            }
        }

        if (!cfg.disabledSkins.isEmpty()) {
            for (String disabledId : cfg.disabledSkins) {
                if (disabledId != null) map.remove(disabledId.trim().toLowerCase(Locale.ROOT));
            }
        }

        if (map.isEmpty() && !cfg.disableBuiltInSkins && BUNDLED.byId().size() > 0) {
            // Only keep empty if a datapack explicitly cleared everything; otherwise recover bundled defaults.
            boolean hadCatalogFile = false;
            for (String ns : namespaces) {
                if (!manager.getResourceStack(ResourceLocation.fromNamespaceAndPath(ns, "skins_catalog.json")).isEmpty()) {
                    hadCatalogFile = true;
                    break;
                }
            }
            active = hadCatalogFile ? CatalogData.EMPTY : BUNDLED;
        } else {
            active = buildData(map);
        }

        // Drop runtime overrides referencing skins that no longer exist after reload
        WHOLE_OVERRIDES.keySet().removeIf(id -> !active.byId().containsKey(id));
        YggdrasilOrigins.LOGGER.info("Loaded {} skins across {} origins",
            active.byId().size(), active.byOrigin().size());
    }

    private static void applyCatalogJson(Map<String, Entry> map, String namespace, JsonObject root) {
        if (root.has("replace") && root.get("replace").isJsonPrimitive() && root.get("replace").getAsBoolean()) {
            map.clear();
        }
        if (root.has("skins") && root.get("skins").isJsonArray()) {
            for (JsonElement el : root.getAsJsonArray("skins")) {
                if (!el.isJsonObject()) continue;
                applySkinObject(map, namespace, null, el.getAsJsonObject());
            }
        }
        if (root.has("remove") && root.get("remove").isJsonArray()) {
            for (JsonElement el : root.getAsJsonArray("remove")) {
                if (!el.isJsonPrimitive()) continue;
                String remId = el.getAsString().trim().toLowerCase(Locale.ROOT);
                if (!remId.isEmpty()) map.remove(remId);
            }
        }
    }

    private static void applySkinObject(Map<String, Entry> map, String namespace,
                                        String defaultId, JsonObject obj) {
        String id = (obj.has("id") && obj.get("id").isJsonPrimitive())
            ? obj.get("id").getAsString().trim().toLowerCase(Locale.ROOT)
            : (defaultId == null ? "" : defaultId);
        if (id.isEmpty()) return;

        Entry existing = map.get(id);
        String origin;
        if (obj.has("origin") && obj.get("origin").isJsonPrimitive()) {
            origin = originPathOf(obj.get("origin").getAsString());
        } else if (existing != null) {
            origin = existing.origin();
        } else {
            YggdrasilOrigins.LOGGER.warn("Skipping datapack skin '{}': missing required \"origin\" field", id);
            return;
        }
        if (origin.isEmpty()) return;

        int index;
        if (obj.has("index") && obj.get("index").isJsonPrimitive()) {
            index = Math.max(1, obj.get("index").getAsInt());
        } else if (existing != null) {
            index = existing.index();
        } else {
            index = nextFreeIndex(map, origin);
        }

        String slug = (obj.has("slug") && obj.get("slug").isJsonPrimitive())
            ? obj.get("slug").getAsString()
            : (existing != null ? existing.slug() : id);

        boolean glow = (obj.has("glow") && obj.get("glow").isJsonPrimitive())
            ? obj.get("glow").getAsBoolean()
            : (existing != null && existing.glow());

        Rarity rarity;
        if (obj.has("rarity") && obj.get("rarity").isJsonPrimitive()) {
            rarity = Rarity.parse(obj.get("rarity").getAsString(), index, glow);
        } else if (existing != null) {
            rarity = existing.rarity();
        } else {
            rarity = Rarity.parse(null, index, glow);
        }

        Set<CosmeticSlot> slots;
        if (obj.has("slots") && obj.get("slots").isJsonArray()) {
            EnumSet<CosmeticSlot> parsedSlots = EnumSet.noneOf(CosmeticSlot.class);
            for (JsonElement sEl : obj.getAsJsonArray("slots")) {
                if (!sEl.isJsonPrimitive()) continue;
                CosmeticSlot parsed = CosmeticSlot.parse(sEl.getAsString());
                if (parsed != null) parsedSlots.add(parsed);
            }
            if (parsedSlots.isEmpty()) parsedSlots.add(CosmeticSlot.HEAD);
            slots = parsedSlots;
        } else if (existing != null) {
            slots = existing.slots();
        } else {
            slots = EnumSet.of(CosmeticSlot.HEAD);
        }

        boolean wholeOnly;
        if (obj.has("whole_set_only") && obj.get("whole_set_only").isJsonPrimitive()) {
            wholeOnly = obj.get("whole_set_only").getAsBoolean();
        } else if (obj.has("indivisible") && obj.get("indivisible").isJsonPrimitive()) {
            wholeOnly = obj.get("indivisible").getAsBoolean();
        } else {
            wholeOnly = existing != null && existing.defaultWholeSetOnly();
        }

        String particle = (obj.has("particle") && obj.get("particle").isJsonPrimitive())
            ? obj.get("particle").getAsString().trim().toLowerCase(Locale.ROOT)
            : (existing != null ? existing.particle() : "");

        String nameKey;
        if (obj.has("name_key") && obj.get("name_key").isJsonPrimitive()) {
            nameKey = obj.get("name_key").getAsString().trim();
        } else if (existing != null) {
            nameKey = existing.nameKey();
        } else {
            String ns = (namespace == null || namespace.isBlank()) ? YggdrasilOrigins.MOD_ID : namespace;
            nameKey = "skin." + ns + "." + id;
        }

        map.put(id, new Entry(id, origin, index, slug, glow, rarity, slots, wholeOnly, particle, nameKey));
    }

    private static int nextFreeIndex(Map<String, Entry> map, String origin) {
        int max = 0;
        for (Entry e : map.values()) {
            if (origin.equals(e.origin()) && e.index() > max) max = e.index();
        }
        return max + 1;
    }

    private static CatalogData buildData(Map<String, Entry> map) {
        if (map.isEmpty()) return CatalogData.EMPTY;
        Map<String, List<Entry>> grouped = new LinkedHashMap<>();
        int maxIdx = 1;
        for (Entry e : map.values()) {
            grouped.computeIfAbsent(e.origin(), k -> new ArrayList<>()).add(e);
            if (e.index() > maxIdx) maxIdx = e.index();
        }
        Map<String, List<Entry>> immutableByOrigin = new LinkedHashMap<>();
        Comparator<Entry> order = Comparator.comparingInt(Entry::index).thenComparing(Entry::id);
        grouped.forEach((origin, list) -> {
            list.sort(order);
            immutableByOrigin.put(origin, List.copyOf(list));
        });
        Map<String, Entry> immutableById = Collections.unmodifiableMap(new LinkedHashMap<>(map));
        return new CatalogData(immutableById,
            Collections.unmodifiableMap(immutableByOrigin), maxIdx, encodeSyncJson(immutableById.values()));
    }

    private static String encodeSyncJson(Collection<Entry> entries) {
        JsonArray arr = new JsonArray();
        for (Entry e : entries) {
            JsonObject obj = new JsonObject();
            obj.addProperty("i", e.id());
            obj.addProperty("o", e.origin());
            obj.addProperty("n", e.index());
            if (!e.slug().isEmpty()) obj.addProperty("s", e.slug());
            if (e.glow()) obj.addProperty("g", true);
            obj.addProperty("r", e.rarity().key());
            JsonArray sl = new JsonArray();
            for (CosmeticSlot slot : e.slots()) sl.add(slot.key());
            obj.add("z", sl);
            if (e.defaultWholeSetOnly()) obj.addProperty("w", true);
            if (!e.particle().isEmpty()) obj.addProperty("p", e.particle());
            String defaultKey = "skin." + YggdrasilOrigins.MOD_ID + "." + e.id();
            if (!defaultKey.equals(e.nameKey())) obj.addProperty("k", e.nameKey());
            arr.add(obj);
        }
        JsonObject root = new JsonObject();
        root.add("skins", arr);
        return GSON.toJson(root);
    }

    // ---------------------------------------------------------------- Server -> Client live sync

    /** Cached compact JSON snapshot of the active server datapack catalog for {@code YggPackets.Skins}. */
    public static String toSyncJson() {
        return active.syncJson();
    }

    /** Called on the client when receiving {@code YggPackets.Skins}. */
    public static void acceptSyncedCatalog(String json) {
        if (json == null || json.isBlank()) return;
        try {
            JsonObject root = GSON.fromJson(json, JsonObject.class);
            if (root == null || !root.has("skins") || !root.get("skins").isJsonArray()) return;
            Map<String, Entry> map = new LinkedHashMap<>();
            for (JsonElement el : root.getAsJsonArray("skins")) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                String id = obj.has("i") ? obj.get("i").getAsString().trim().toLowerCase(Locale.ROOT) : "";
                String origin = obj.has("o") ? originPathOf(obj.get("o").getAsString()) : "";
                if (id.isEmpty() || origin.isEmpty()) continue;
                int index = obj.has("n") ? obj.get("n").getAsInt() : nextFreeIndex(map, origin);
                String slug = obj.has("s") ? obj.get("s").getAsString() : "";
                boolean glow = obj.has("g") && obj.get("g").getAsBoolean();
                Rarity rarity = Rarity.parse(obj.has("r") ? obj.get("r").getAsString() : null, index, glow);
                EnumSet<CosmeticSlot> slots = EnumSet.noneOf(CosmeticSlot.class);
                if (obj.has("z") && obj.get("z").isJsonArray()) {
                    for (JsonElement sEl : obj.getAsJsonArray("z")) {
                        if (!sEl.isJsonPrimitive()) continue;
                        CosmeticSlot parsed = CosmeticSlot.parse(sEl.getAsString());
                        if (parsed != null) slots.add(parsed);
                    }
                }
                if (slots.isEmpty()) slots.add(CosmeticSlot.HEAD);
                boolean wholeOnly = obj.has("w") && obj.get("w").getAsBoolean();
                String particle = obj.has("p") ? obj.get("p").getAsString() : "";
                String nameKey = obj.has("k")
                    ? obj.get("k").getAsString()
                    : ("skin." + YggdrasilOrigins.MOD_ID + "." + id);
                map.put(id, new Entry(id, origin, index, slug, glow, rarity, slots, wholeOnly, particle, nameKey));
            }
            syncedClient = buildData(map);
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error("Broken skins catalog packet from server: {}", e.toString());
        }
    }

    /** Clears client-only synced datapack catalog and mode overrides on disconnect. */
    public static void clearSyncedClientCatalog() {
        syncedClient = null;
        SYNCED_CLIENT_WHOLE_ONLY = null;
    }

    // ---------------------------------------------------------------- queries & mode overrides

    public static Optional<Entry> byId(String skinId) {
        if (skinId == null || skinId.isBlank()) return Optional.empty();
        return Optional.ofNullable(current().byId().get(skinId.trim().toLowerCase(Locale.ROOT)));
    }

    public static boolean isValid(String skinId) {
        return byId(skinId).isPresent();
    }

    /** True if this skin is currently enforced as an indivisible Whole-Only set. */
    public static boolean isWholeSetOnly(String skinId) {
        if (skinId == null || skinId.isBlank()) return false;
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        if (useSyncedClientView()) {
            Set<String> synced = SYNCED_CLIENT_WHOLE_ONLY;
            if (synced != null) {
                return org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.wholeOnlySets
                    && synced.contains(clean);
            }
        }
        if (!YggdrasilOrigins.config().enableWholeOnlySets) return false;
        Boolean override = WHOLE_OVERRIDES.get(clean);
        if (override != null) return override;
        Entry e = current().byId().get(clean);
        return e != null && e.defaultWholeSetOnly();
    }

    /** Updates a server-side runtime override (pass {@code null} to revert to catalog default). */
    public static void setWholeSetOnlyOverride(String skinId, Boolean wholeOnly) {
        if (skinId == null || skinId.isBlank()) return;
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        Entry e = active.byId().get(clean);
        if (e == null) return;
        if (wholeOnly == null || wholeOnly == e.defaultWholeSetOnly()) {
            WHOLE_OVERRIDES.remove(clean);
        } else {
            WHOLE_OVERRIDES.put(clean, wholeOnly);
        }
    }

    /** Replaces server-side overrides loaded from {@code yggdrasil_skins/skin_modes.json}. */
    public static void loadWholeSetOnlyOverrides(Map<String, Boolean> loaded) {
        WHOLE_OVERRIDES.clear();
        if (loaded == null) return;
        loaded.forEach(SkinCatalog::setWholeSetOnlyOverride);
    }

    public static Map<String, Boolean> wholeSetOnlyOverrides() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(WHOLE_OVERRIDES));
    }

    /** Returns every skin ID that is currently Whole-Only on the server (defaults + overrides). */
    public static Set<String> effectiveWholeSetOnlyIds() {
        if (!YggdrasilOrigins.config().enableWholeOnlySets) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        for (Entry e : active.byId().values()) {
            Boolean override = WHOLE_OVERRIDES.get(e.id());
            boolean whole = override != null ? override : e.defaultWholeSetOnly();
            if (whole) out.add(e.id());
        }
        return Collections.unmodifiableSet(out);
    }

    /** Called on the client when receiving {@code YggPackets.Sync}. */
    public static void applySyncedClientWholeOnly(Collection<String> ids) {
        if (ids == null) {
            SYNCED_CLIENT_WHOLE_ONLY = null;
            return;
        }
        Map<String, Entry> known = current().byId();
        Set<String> clean = new LinkedHashSet<>();
        for (String id : ids) {
            if (id == null) continue;
            String low = id.trim().toLowerCase(Locale.ROOT);
            if (known.containsKey(low)) clean.add(low);
        }
        SYNCED_CLIENT_WHOLE_ONLY = Collections.unmodifiableSet(clean);
    }

    /** Clears server-side runtime overrides on server shutdown (prevents cross-world leakage). */
    public static void clearRuntimeOverrides() {
        WHOLE_OVERRIDES.clear();
    }

    /** Clears client-only synced mode overrides on disconnect. */
    public static void clearSyncedClientWholeOnly() {
        SYNCED_CLIENT_WHOLE_ONLY = null;
    }

    public static List<Entry> forOrigin(String originKey) {
        String key = originPathOf(originKey);
        if (key.isEmpty()) return List.of();
        return current().byOrigin().getOrDefault(key, List.of());
    }

    public static Optional<Entry> byOriginAndIndex(String originKey, int index) {
        for (Entry entry : forOrigin(originKey)) {
            if (entry.index() == index) return Optional.of(entry);
        }
        return Optional.empty();
    }

    /** Returns the Legendary set for {@code originKey} (if any). */
    public static Optional<Entry> legendaryForOrigin(String originKey) {
        for (Entry entry : forOrigin(originKey)) {
            if (entry.isLegendary()) return Optional.of(entry);
        }
        return Optional.empty();
    }

    public static List<Entry> all() {
        return List.copyOf(current().byId().values());
    }

    public static List<Entry> byRarity(Rarity rarity) {
        List<Entry> out = new ArrayList<>();
        for (Entry entry : current().byId().values()) {
            if (entry.rarity() == rarity) out.add(entry);
        }
        return List.copyOf(out);
    }

    public static Set<String> allIds() {
        return Collections.unmodifiableSet(current().byId().keySet());
    }

    public static Set<String> origins() {
        return Collections.unmodifiableSet(current().byOrigin().keySet());
    }

    /** Highest variant index present in the catalog (e.g. {@code 11}). */
    public static int maxIndex() {
        return current().maxIndex();
    }

    /** Extracts the short origin path (e.g. {@code "elf"}) from {@code "yggdrasil_origins:elf"} or {@code "elf"}. */
    public static String originPathOf(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        int colon = trimmed.indexOf(':');
        return colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
    }
}
