package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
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
 * Shared registry of all unlockable Blockbench customization skins across all 25 origins,
 * including Dota-inspired cosmetic rarity tiers ({@link Rarity}).
 * <p>
 * Loaded from the mod's bundled {@code data/yggdrasil_origins/skins_catalog.json} on both server
 * and client so unlock commands, server validation, and the Customise GUI always agree.
 * Every player starts with only the standard origin look ({@code ""}); unlocking a Full Set
 * automatically unlocks every individual slot element belonging to that set.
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

    public record Entry(String id, String origin, int index, String slug, boolean glow, Rarity rarity) {

        /** Translation key for the skin's localized display name. */
        public String translationKey() {
            return "skin." + YggdrasilOrigins.MOD_ID + "." + id;
        }

        public boolean isLegendary() {
            return rarity == Rarity.LEGENDARY;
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
                String rawRarity = obj.has("rarity") ? obj.get("rarity").getAsString() : null;
                Rarity rarity = Rarity.parse(rawRarity, index, glow);
                Entry entry = new Entry(id, origin, index, slug, glow, rarity);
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

    public static List<Entry> byRarity(Rarity rarity) {
        List<Entry> out = new ArrayList<>();
        for (Entry entry : BY_ID.values()) {
            if (entry.rarity() == rarity) out.add(entry);
        }
        return List.copyOf(out);
    }

    public static Set<String> allIds() {
        return Collections.unmodifiableSet(BY_ID.keySet());
    }

    public static Set<String> origins() {
        return Collections.unmodifiableSet(BY_ORIGIN.keySet());
    }

    /** Highest variant index present in the catalog (e.g. {@code 11}). */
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
