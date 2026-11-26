package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Shared registry of all unlockable Blockbench customization skins across all 25 origins.
 * <p>
 * Loaded from the mod's bundled {@code data/yggdrasil_origins/skins_catalog.json} on both server
 * and client so unlock commands, server validation, and the Customise GUI always agree.
 * Every player starts with only the standard origin look ({@code ""}); skins listed here begin
 * locked until unlocked via command.
 */
public final class SkinCatalog {

    public record Entry(String id, String origin, int index, String slug, boolean glow) {

        /** Translation key for the skin's localized display name. */
        public String translationKey() {
            return "skin." + YggdrasilOrigins.MOD_ID + "." + id;
        }
    }

    private static final String RESOURCE_PATH = "/data/" + YggdrasilOrigins.MOD_ID + "/skins_catalog.json";
    private static final Gson GSON = new Gson();

    private static final Map<String, Entry> BY_ID = new LinkedHashMap<>();
    private static final Map<String, List<Entry>> BY_ORIGIN = new LinkedHashMap<>();

    static {
        load();
    }

    private SkinCatalog() { }

    private static void load() {
        try (InputStream in = SkinCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                YggdrasilOrigins.LOGGER.warn("Skins catalog not found on classpath: {}", RESOURCE_PATH);
                return;
            }
            JsonObject root = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
            if (root == null || !root.has("skins")) return;
            JsonArray arr = root.getAsJsonArray("skins");
            Map<String, List<Entry>> grouped = new LinkedHashMap<>();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                String id = obj.get("id").getAsString().trim().toLowerCase(Locale.ROOT);
                String origin = obj.get("origin").getAsString().trim().toLowerCase(Locale.ROOT);
                int index = obj.get("index").getAsInt();
                String slug = obj.has("slug") ? obj.get("slug").getAsString() : "";
                boolean glow = obj.has("glow") && obj.get("glow").getAsBoolean();
                Entry entry = new Entry(id, origin, index, slug, glow);
                BY_ID.put(id, entry);
                grouped.computeIfAbsent(origin, k -> new ArrayList<>()).add(entry);
            }
            grouped.forEach((origin, list) -> BY_ORIGIN.put(origin, List.copyOf(list)));
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error("Failed to load skins catalog: {}", e.toString());
        }
    }

    public static Optional<Entry> byId(String skinId) {
        if (skinId == null || skinId.isBlank()) return Optional.empty();
        return Optional.ofNullable(BY_ID.get(skinId.trim().toLowerCase(Locale.ROOT)));
    }

    public static boolean isValid(String skinId) {
        return byId(skinId).isPresent();
    }

    public static List<Entry> forOrigin(String originKey) {
        String key = originPathOf(originKey);
        if (key.isEmpty()) return List.of();
        return BY_ORIGIN.getOrDefault(key, List.of());
    }

    public static Optional<Entry> byOriginAndIndex(String originKey, int index) {
        for (Entry entry : forOrigin(originKey)) {
            if (entry.index() == index) return Optional.of(entry);
        }
        return Optional.empty();
    }

    public static List<Entry> all() {
        return List.copyOf(BY_ID.values());
    }

    public static Set<String> allIds() {
        return Collections.unmodifiableSet(BY_ID.keySet());
    }

    public static Set<String> origins() {
        return Collections.unmodifiableSet(BY_ORIGIN.keySet());
    }

    /** Highest variant index present in the catalog (e.g. {@code 10}). */
    public static int maxIndex() {
        int max = 1;
        for (Entry e : BY_ID.values()) {
            if (e.index() > max) max = e.index();
        }
        return max;
    }

    /** Extracts the short origin path (e.g. {@code "elf"}) from {@code "yggdrasil_origins:elf"} or {@code "elf"}. */
    public static String originPathOf(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        int colon = trimmed.indexOf(':');
        return colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
    }
}
