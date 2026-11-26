package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persistent server-authoritative storage for each player's visual customisation AND unlocked skins.
 * <p>
 * Every player begins with an empty unlock list (only the standard built-in origin skin is available).
 * Admins/commands unlock additional Blockbench skins per player via {@link #unlockSkin} /
 * {@link #unlockOriginSkins} / {@link #unlockAllSkins}; the server validates every style packet
 * against this attachment before accepting or broadcasting it.
 */
public final class StyleManager {

    private static final String ORIGIN_LAYER_KEY = YggdrasilOrigins.MOD_ID + ":origin";

    public static final AttachmentType<Map<String, String>> STYLE = AttachmentRegistry.create(
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "style"),
        builder -> builder
            .persistent(Codec.unboundedMap(Codec.STRING, Codec.STRING))
            .copyOnDeath());

    /** Unlocked skin IDs owned by this player (empty by default -> only standard origin skins!). */
    public static final AttachmentType<List<String>> UNLOCKED_SKINS = AttachmentRegistry.create(
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "unlocked_skins"),
        builder -> builder
            .persistent(Codec.STRING.listOf())
            .copyOnDeath());

    private StyleManager() { }

    /** Loads the class so attachment types are registered before the first player joins. */
    public static void touch() {
        // Static initialisers above register STYLE and UNLOCKED_SKINS.
    }

    public static VisualStyle read(ServerPlayer player) {
        return sanitizeForPlayer(player, VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of())));
    }

    public static void write(ServerPlayer player, VisualStyle style) {
        VisualStyle clean = sanitizeForPlayer(player, style == null ? VisualStyle.EMPTY : style);
        if (clean.isEmpty()) player.removeAttached(STYLE);
        else player.setAttached(STYLE, Map.copyOf(clean.toStorage()));
        Visuals.setStyle(player, clean);
    }

    /** Ensures the player's currently equipped skin is still valid for their origin and unlocked. */
    public static void revalidateEquipped(ServerPlayer player) {
        VisualStyle raw = VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of()));
        VisualStyle clean = sanitizeForPlayer(player, raw);
        if (!clean.equals(raw)) {
            write(player, clean);
        }
    }

    /** Server-side authority guard: strips any locked, unknown, or wrong-origin skin back to Standard. */
    public static VisualStyle sanitizeForPlayer(ServerPlayer player, VisualStyle style) {
        if (style == null || style.isEmpty()) return VisualStyle.EMPTY;
        if (!style.hasSkin()) return style;
        String skinId = style.skin();
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return style.withSkin("");
        if (!hasSkinUnlocked(player, skinId)) return style.withSkin("");
        String origin = currentOriginPath(player);
        if (!origin.isEmpty() && !entry.get().origin().equals(origin)) {
            return style.withSkin("");
        }
        return style;
    }

    public static String currentOriginPath(ServerPlayer player) {
        String raw = ClassManager.chosen(player).get(ORIGIN_LAYER_KEY);
        return SkinCatalog.originPathOf(raw);
    }

    /** Has this player been through the customisation step at all? */
    public static boolean touched(ServerPlayer player) {
        return player.hasAttached(STYLE);
    }

    // ---------------------------------------------------------------- skin unlocks

    public static Set<String> unlockedSkins(ServerPlayer player) {
        List<String> stored = player.getAttachedOrElse(UNLOCKED_SKINS, List.of());
        if (stored.isEmpty()) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        for (String id : stored) {
            String clean = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
            if (SkinCatalog.isValid(clean)) out.add(clean);
        }
        return Set.copyOf(out);
    }

    /** Empty string {@code ""} represents the Standard skin, which is always unlocked for everyone. */
    public static boolean hasSkinUnlocked(ServerPlayer player, String skinId) {
        if (skinId == null || skinId.isBlank()) return true;
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        return unlockedSkins(player).contains(clean);
    }

    private static void saveUnlocks(ServerPlayer player, Set<String> set) {
        if (set.isEmpty()) player.removeAttached(UNLOCKED_SKINS);
        else player.setAttached(UNLOCKED_SKINS, List.copyOf(new ArrayList<>(set)));
        ClassManager.syncNow(player);
    }

    /** @return true if this skin was newly unlocked (false if invalid or already owned). */
    public static boolean unlockSkin(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return false;
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        if (!owned.add(entry.get().id())) return false;
        saveUnlocks(player, owned);
        return true;
    }

    /** Unlocks all skins belonging to one origin (e.g. {@code "elf"}). @return number newly unlocked. */
    public static int unlockOriginSkins(ServerPlayer player, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) return 0;
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        int added = 0;
        for (SkinCatalog.Entry entry : entries) {
            if (owned.add(entry.id())) added++;
        }
        if (added > 0) saveUnlocks(player, owned);
        return added;
    }

    /** Unlocks every skin in the catalog. @return number newly unlocked. */
    public static int unlockAllSkins(ServerPlayer player) {
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        int added = 0;
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            if (owned.add(entry.id())) added++;
        }
        if (added > 0) saveUnlocks(player, owned);
        return added;
    }

    /** Re-locks a specific skin and unequips it back to Standard if currently worn. */
    public static boolean lockSkin(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return false;
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        if (!owned.remove(entry.get().id())) return false;
        saveUnlocks(player, owned);
        revalidateEquipped(player);
        return true;
    }

    /** Re-locks all skins of one origin and unequips if currently worn. */
    public static int lockOriginSkins(ServerPlayer player, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) return 0;
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        int removed = 0;
        for (SkinCatalog.Entry entry : entries) {
            if (owned.remove(entry.id())) removed++;
        }
        if (removed > 0) {
            saveUnlocks(player, owned);
            revalidateEquipped(player);
        }
        return removed;
    }

    /** Re-locks all skins (back to Standard only) and unequips any active custom skin. */
    public static int lockAllSkins(ServerPlayer player) {
        int count = unlockedSkins(player).size();
        if (count > 0) {
            player.removeAttached(UNLOCKED_SKINS);
            ClassManager.syncNow(player);
        }
        revalidateEquipped(player);
        return count;
    }
}
