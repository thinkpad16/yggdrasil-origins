package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persistent server-authoritative storage for each player's visual customisation AND unlocked skins.
 * <p>
 * Backed by both Fabric player attachments (fast in-world access) and external multi-season JSON
 * files in {@code <server_root>/yggdrasil_skins/players/<uuid>.json} via {@link SkinStorage}.
 * When a server wipes {@code world/} for a new season, all unlocked skins and per-origin loadouts
 * restore automatically on player join.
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

    /**
     * Synchronises external server-root storage ({@code yggdrasil_skins/players/<uuid>.json})
     * with the current world's attachments when a player joins.
     * <ul>
     *   <li>New season / wiped {@code world/}: restores unlocks (and saved origin loadout) from file.</li>
     *   <li>First upgrade from legacy world-only saves: migrates existing unlocks/style to file.</li>
     * </ul>
     */
    public static void onJoin(ServerPlayer player) {
        String name = player.getGameProfile().getName();
        String origin = currentOriginPath(player);
        Set<String> worldUnlocks = unlockedSkins(player);
        VisualStyle worldStyle = VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of()));
        Optional<SkinStorage.PlayerRecord> external = SkinStorage.load(player.getUUID());

        if (external.isPresent()) {
            SkinStorage.PlayerRecord rec = external.get();
            Set<String> savedUnlocks = rec.unlockedSkins();
            if (!savedUnlocks.equals(worldUnlocks)) {
                setAttachmentUnlocks(player, savedUnlocks);
                if (worldUnlocks.isEmpty() && !savedUnlocks.isEmpty()) {
                    SkinStorage.logEvent("RESTORE",
                        name + " (" + player.getUUID() + ") unlocked=" + savedUnlocks.size(), true);
                }
            }

            VisualStyle targetStyle = worldStyle;
            if (targetStyle.isEmpty() && !origin.isEmpty()) {
                VisualStyle fromOrigin = rec.stylesByOrigin().get(origin);
                if (fromOrigin != null && !fromOrigin.isEmpty()) {
                    targetStyle = fromOrigin;
                } else if (!rec.activeStyle().isEmpty()) {
                    targetStyle = rec.activeStyle();
                }
            }
            VisualStyle clean = sanitizeForPlayer(player, targetStyle);
            if (!clean.equals(worldStyle)) {
                setAttachmentStyle(player, clean);
            }
            if (!name.equals(rec.playerName())) {
                SkinStorage.save(player.getUUID(), name, savedUnlocks, origin, clean);
            }
        } else if (!worldUnlocks.isEmpty() || !worldStyle.isEmpty()) {
            VisualStyle clean = sanitizeForPlayer(player, worldStyle);
            if (!clean.equals(worldStyle)) {
                setAttachmentStyle(player, clean);
            }
            SkinStorage.save(player.getUUID(), name, worldUnlocks, origin, clean);
            SkinStorage.logEvent("MIGRATE",
                name + " (" + player.getUUID() + ") unlocked=" + worldUnlocks.size(), true);
        }
    }

    /**
     * Called after the player picks or switches origin: validates equipped slots against the new
     * origin, and restores any previously saved loadout for that origin if currently empty.
     */
    public static void onOriginChanged(ServerPlayer player) {
        VisualStyle raw = VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of()));
        VisualStyle clean = sanitizeForPlayer(player, raw);
        String origin = currentOriginPath(player);
        if (clean.isEmpty() && !origin.isEmpty()) {
            Optional<SkinStorage.PlayerRecord> rec = SkinStorage.load(player.getUUID());
            if (rec.isPresent()) {
                VisualStyle savedForOrigin = rec.get().stylesByOrigin().get(origin);
                if (savedForOrigin != null && !savedForOrigin.isEmpty()) {
                    clean = sanitizeForPlayer(player, savedForOrigin);
                }
            }
        }
        if (!clean.equals(raw)) {
            setAttachmentStyle(player, clean);
            Visuals.setStyle(player, clean);
        }
    }

    public static VisualStyle read(ServerPlayer player) {
        return sanitizeForPlayer(player, VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of())));
    }

    public static void write(ServerPlayer player, VisualStyle style) {
        VisualStyle previous = VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of()));
        VisualStyle clean = sanitizeForPlayer(player, style == null ? VisualStyle.EMPTY : style);
        setAttachmentStyle(player, clean);
        Visuals.setStyle(player, clean);

        Set<String> unlocks = unlockedSkins(player);
        String origin = currentOriginPath(player);
        if (!unlocks.isEmpty() || !clean.isEmpty() || SkinStorage.load(player.getUUID()).isPresent()) {
            SkinStorage.save(player.getUUID(), player.getGameProfile().getName(), unlocks, origin, clean);
        }

        boolean slotsChanged = !previous.headSkin().equals(clean.headSkin())
            || !previous.torsoSkin().equals(clean.torsoSkin())
            || !previous.backSkin().equals(clean.backSkin())
            || !previous.rightArmSkin().equals(clean.rightArmSkin())
            || !previous.leftArmSkin().equals(clean.leftArmSkin());
        if (slotsChanged) {
            SkinStorage.logEvent("EQUIP",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") origin="
                    + (origin.isEmpty() ? "-" : origin)
                    + " head=" + slotTag(clean.headSkin())
                    + " torso=" + slotTag(clean.torsoSkin())
                    + " back=" + slotTag(clean.backSkin())
                    + " r_arm=" + slotTag(clean.rightArmSkin())
                    + " l_arm=" + slotTag(clean.leftArmSkin()),
                false);
        }
    }

    private static String slotTag(String id) {
        return (id == null || id.isEmpty()) ? "standard" : id;
    }

    /** Ensures every equipped skin slot is still valid for the player's origin and unlocked. */
    public static void revalidateEquipped(ServerPlayer player) {
        VisualStyle raw = VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of()));
        VisualStyle clean = sanitizeForPlayer(player, raw);
        if (!clean.equals(raw)) {
            write(player, clean);
        }
    }

    /** Server-side authority guard: strips any locked, unknown, or wrong-origin slot back to Standard. */
    public static VisualStyle sanitizeForPlayer(ServerPlayer player, VisualStyle style) {
        if (style == null || style.isEmpty()) return VisualStyle.EMPTY;
        String origin = currentOriginPath(player);
        Set<String> unlocked = unlockedSkins(player);

        String head = sanitizeSlot(style.headSkin(), origin, unlocked);
        String torso = sanitizeSlot(style.torsoSkin(), origin, unlocked);
        String back = sanitizeSlot(style.backSkin(), origin, unlocked);
        String rightArm = sanitizeSlot(style.rightArmSkin(), origin, unlocked);
        String leftArm = sanitizeSlot(style.leftArmSkin(), origin, unlocked);

        Map<VisualPart, VisualStyle.Trim> cleanTrims = new LinkedHashMap<>();
        style.trims().forEach((part, trim) -> {
            VisualStyle.Trim clamped = trim.clamped(part);
            if (!clamped.isDefault()) cleanTrims.put(part, clamped);
        });

        if (cleanTrims.isEmpty() && head.isEmpty() && torso.isEmpty() && back.isEmpty()
            && rightArm.isEmpty() && leftArm.isEmpty()) {
            return VisualStyle.EMPTY;
        }
        return new VisualStyle(cleanTrims, head, torso, back, rightArm, leftArm);
    }

    private static String sanitizeSlot(String skinId, String origin, Set<String> unlocked) {
        if (skinId == null || skinId.isEmpty()) return "";
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return "";
        if (!unlocked.contains(entry.get().id())) return "";
        if (!origin.isEmpty() && !entry.get().origin().equals(origin)) return "";
        return entry.get().id();
    }

    public static String currentOriginPath(ServerPlayer player) {
        String raw = ClassManager.chosen(player).get(ORIGIN_LAYER_KEY);
        return SkinCatalog.originPathOf(raw);
    }

    /** Has this player been through the customisation step at all? */
    public static boolean touched(ServerPlayer player) {
        return player.hasAttached(STYLE);
    }

    private static void setAttachmentStyle(ServerPlayer player, VisualStyle clean) {
        if (clean.isEmpty()) player.removeAttached(STYLE);
        else player.setAttached(STYLE, Map.copyOf(clean.toStorage()));
    }

    private static void setAttachmentUnlocks(ServerPlayer player, Set<String> set) {
        if (set == null || set.isEmpty()) player.removeAttached(UNLOCKED_SKINS);
        else player.setAttached(UNLOCKED_SKINS, List.copyOf(new ArrayList<>(set)));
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

    private static void persistUnlocks(ServerPlayer player, Set<String> set) {
        setAttachmentUnlocks(player, set);
        VisualStyle currentStyle = sanitizeForPlayer(player,
            VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of())));
        SkinStorage.save(player.getUUID(), player.getGameProfile().getName(),
            set, currentOriginPath(player), currentStyle);
        ClassManager.syncNow(player);
    }

    /** @return true if this skin was newly unlocked (false if invalid or already owned). */
    public static boolean unlockSkin(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return false;
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        if (!owned.add(entry.get().id())) return false;
        persistUnlocks(player, owned);
        SkinStorage.logEvent("UNLOCK",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") +1 ["
                + entry.get().id() + "] total=" + owned.size(), true);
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
        if (added > 0) {
            persistUnlocks(player, owned);
            SkinStorage.logEvent("UNLOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") +" + added
                    + " [origin:" + SkinCatalog.originPathOf(originKey) + "] total=" + owned.size(), true);
        }
        return added;
    }

    /** Unlocks every skin in the catalog. @return number newly unlocked. */
    public static int unlockAllSkins(ServerPlayer player) {
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        int added = 0;
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            if (owned.add(entry.id())) added++;
        }
        if (added > 0) {
            persistUnlocks(player, owned);
            SkinStorage.logEvent("UNLOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") +" + added
                    + " [all] total=" + owned.size(), true);
        }
        return added;
    }

    /** Re-locks a specific skin and unequips it back to Standard if currently worn. */
    public static boolean lockSkin(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return false;
        Set<String> owned = new LinkedHashSet<>(unlockedSkins(player));
        if (!owned.remove(entry.get().id())) return false;
        persistUnlocks(player, owned);
        revalidateEquipped(player);
        SkinStorage.logEvent("LOCK",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") -1 ["
                + entry.get().id() + "] total=" + owned.size(), true);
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
            persistUnlocks(player, owned);
            revalidateEquipped(player);
            SkinStorage.logEvent("LOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") -" + removed
                    + " [origin:" + SkinCatalog.originPathOf(originKey) + "] total=" + owned.size(), true);
        }
        return removed;
    }

    /** Re-locks all skins (back to Standard only) and unequips any active custom skin. */
    public static int lockAllSkins(ServerPlayer player) {
        int count = unlockedSkins(player).size();
        if (count > 0) {
            persistUnlocks(player, Set.of());
            SkinStorage.logEvent("LOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") -" + count
                    + " [all] total=0", true);
        }
        revalidateEquipped(player);
        return count;
    }
}
