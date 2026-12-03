package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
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
import java.util.Random;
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
        Set<String> worldUnlocks = storedUnlocks(player);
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
     * origin, and when actually switching to a different origin resets prior origin tints and
     * restores any previously saved loadout for the new origin.
     */
    public static void onOriginChanged(ServerPlayer player) {
        onOriginChanged(player, true);
    }

    public static void onOriginChanged(ServerPlayer player, boolean switchedOrigin) {
        VisualStyle raw = VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of()));
        String origin = currentOriginPath(player);
        VisualStyle clean = switchedOrigin
            ? VisualStyle.EMPTY
            : sanitizeForPlayer(player, raw);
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
        VisualStyle requested = style == null ? VisualStyle.EMPTY : style;
        VisualStyle clean = sanitizeForPlayer(player, requested);
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            String req = requested.slotSkin(slot);
            if (!req.isEmpty() && !req.equals(clean.slotSkin(slot))) {
                SkinStorage.logEvent("REJECT_EQUIP",
                    player.getGameProfile().getName() + " (" + player.getUUID() + ") slot=" + slot.key()
                        + " requested=" + req + " (locked/invalid)", false);
            }
        }
        setAttachmentStyle(player, clean);
        Visuals.setStyle(player, clean);

        if (!previous.equals(clean)) {
            org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.SKIN_EQUIPPED.invoker()
                .onSkinEquipped(player, previous, clean);
        }

        Set<String> unlocks = storedUnlocks(player);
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

    /**
     * Server-side authority guard: strips any locked, unknown, or wrong-origin slot back to Standard
     * and strictly enforces indivisible Whole-Only sets so individual slots/tints cannot be mixed into them.
     */
    public static VisualStyle sanitizeForPlayer(ServerPlayer player, VisualStyle style) {
        return sanitizeFor(player, style, currentOriginPath(player));
    }

    /** {@link #sanitizeForPlayer} against a given origin instead of the one the player has. */
    private static VisualStyle sanitizeFor(ServerPlayer player, VisualStyle style, String origin) {
        if (style == null || style.isEmpty()) return VisualStyle.EMPTY;
        boolean skinsOn = YggdrasilOrigins.config().enableSkins;
        Set<String> unlocked = skinsOn ? unlockedSkins(player) : Set.of();

        String head = skinsOn ? sanitizeSlot(style.headSkin(), CosmeticSlot.HEAD, origin, unlocked) : "";
        String torso = skinsOn ? sanitizeSlot(style.torsoSkin(), CosmeticSlot.TORSO, origin, unlocked) : "";
        String back = skinsOn ? sanitizeSlot(style.backSkin(), CosmeticSlot.BACK, origin, unlocked) : "";
        String rightArm = skinsOn ? sanitizeSlot(style.rightArmSkin(), CosmeticSlot.RIGHT_ARM, origin, unlocked) : "";
        String leftArm = skinsOn ? sanitizeSlot(style.leftArmSkin(), CosmeticSlot.LEFT_ARM, origin, unlocked) : "";

        // When piece-by-piece mixing is disabled in config, only allow equipping a single complete set.
        if (skinsOn && !YggdrasilOrigins.config().enablePieceByPieceUnlocks) {
            String first = !head.isEmpty() ? head : (!torso.isEmpty() ? torso
                : (!back.isEmpty() ? back : (!rightArm.isEmpty() ? rightArm : leftArm)));
            if (!first.isEmpty()) {
                Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(first);
                if (entryOpt.isPresent()
                        && SkinUnlocks.hasFullSet(unlocked, first)
                        && matchesExactWholeSet(entryOpt.get(), head, torso, back, rightArm, leftArm)) {
                    // Valid single complete set
                } else {
                    head = "";
                    torso = "";
                    back = "";
                    rightArm = "";
                    leftArm = "";
                }
            }
        }

        // Enforce Whole-Only (monolithic) sets: must occupy ONLY its exact slots with zero mixing or tints
        String wholeCandidate = findWholeSetCandidate(head, torso, back, rightArm, leftArm);
        if (!wholeCandidate.isEmpty()) {
            Optional<SkinCatalog.Entry> wholeOpt = SkinCatalog.byId(wholeCandidate);
            if (wholeOpt.isPresent()
                    && SkinUnlocks.hasFullSet(unlocked, wholeCandidate)
                    && matchesExactWholeSet(wholeOpt.get(), head, torso, back, rightArm, leftArm)) {
                return new VisualStyle(Map.of(), head, torso, back, rightArm, leftArm);
            }
            // Strip any illegal partial/mixed Whole-Only slots
            if (SkinCatalog.isWholeSetOnly(head)) head = "";
            if (SkinCatalog.isWholeSetOnly(torso)) torso = "";
            if (SkinCatalog.isWholeSetOnly(back)) back = "";
            if (SkinCatalog.isWholeSetOnly(rightArm)) rightArm = "";
            if (SkinCatalog.isWholeSetOnly(leftArm)) leftArm = "";
        }

        Map<VisualPart, VisualStyle.Trim> cleanTrims = new LinkedHashMap<>();
        style.trims().forEach((part, trim) -> {
            VisualStyle.Trim clamped = trim.clamped(part);
            if (!clamped.isDefault()) cleanTrims.put(part, clamped);
        });

        if (cleanTrims.isEmpty() && head.isEmpty() && torso.isEmpty() && back.isEmpty()
            && rightArm.isEmpty() && leftArm.isEmpty()) {
            return VisualStyle.EMPTY;
        }
        // a skin's colour stays with a slot that still wears a custom skin; a standard slot has none
        return new VisualStyle(cleanTrims, head, torso, back, rightArm, leftArm, style.skinTints())
            .skinTintsOnSkins();
    }

    private static String findWholeSetCandidate(String head, String torso, String back,
                                                String rightArm, String leftArm) {
        if (!head.isEmpty() && SkinCatalog.isWholeSetOnly(head)) return head;
        if (!torso.isEmpty() && SkinCatalog.isWholeSetOnly(torso)) return torso;
        if (!back.isEmpty() && SkinCatalog.isWholeSetOnly(back)) return back;
        if (!rightArm.isEmpty() && SkinCatalog.isWholeSetOnly(rightArm)) return rightArm;
        if (!leftArm.isEmpty() && SkinCatalog.isWholeSetOnly(leftArm)) return leftArm;
        return "";
    }

    private static boolean matchesExactWholeSet(SkinCatalog.Entry entry, String head, String torso,
                                                String back, String rightArm, String leftArm) {
        String id = entry.id();
        return slotMatchesWhole(entry, CosmeticSlot.HEAD, head, id)
            && slotMatchesWhole(entry, CosmeticSlot.TORSO, torso, id)
            && slotMatchesWhole(entry, CosmeticSlot.BACK, back, id)
            && slotMatchesWhole(entry, CosmeticSlot.RIGHT_ARM, rightArm, id)
            && slotMatchesWhole(entry, CosmeticSlot.LEFT_ARM, leftArm, id);
    }

    private static boolean slotMatchesWhole(SkinCatalog.Entry entry, CosmeticSlot slot,
                                            String actual, String id) {
        return entry.hasSlot(slot) ? id.equals(actual) : actual.isEmpty();
    }

    private static String sanitizeSlot(String skinId, CosmeticSlot slot, String origin, Set<String> unlocked) {
        if (skinId == null || skinId.isEmpty() || slot == null || origin == null || origin.isEmpty()) return "";
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return "";
        if (!entry.get().origin().equals(origin)) return "";
        if (!SkinUnlocks.hasSlot(unlocked, entry.get().id(), slot)) return "";
        return entry.get().id();
    }

    /** Equips a complete set onto all slots it occupies (leaving unused slots at Standard). */
    public static VisualStyle buildFullSetStyle(VisualStyle base, SkinCatalog.Entry entry) {
        VisualStyle next = entry.isWholeSetOnly() ? VisualStyle.EMPTY : (base == null ? VisualStyle.EMPTY : base);
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            next = next.withSlot(slot, entry.hasSlot(slot) ? entry.id() : "");
        }
        return next;
    }

    public static String currentOriginPath(ServerPlayer player) {
        return originPathOf(ClassManager.chosen(player));
    }

    /**
     * The look the player would wear on {@code origin}, as {@link #onOriginChanged} will set it: the
     * one they wear when it is already their origin, otherwise the look last saved for it (or none).
     * The wardrobe that ends a selection starts from this before the origin is written.
     */
    public static VisualStyle styleForOrigin(ServerPlayer player, String origin) {
        if (origin == null || origin.isEmpty()) return VisualStyle.EMPTY;
        if (origin.equals(currentOriginPath(player))) {
            return sanitizeFor(player, VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of())), origin);
        }
        Optional<SkinStorage.PlayerRecord> rec = SkinStorage.load(player.getUUID());
        if (rec.isPresent()) {
            VisualStyle saved = rec.get().stylesByOrigin().get(origin);
            if (saved != null && !saved.isEmpty()) return sanitizeFor(player, saved, origin);
        }
        return VisualStyle.EMPTY;
    }

    /** The origin path ("dwarf") a set of layer choices stands for. */
    public static String originPathOf(Map<String, String> chosen) {
        String raw = chosen.get(ORIGIN_LAYER_KEY);
        if (raw == null || raw.isBlank()) {
            var layers = org.origins_yggdrasil.yggdrasil_origins.clazz.ClassRegistry.INSTANCE.layers();
            if (!layers.isEmpty()) {
                raw = chosen.get(layers.get(0).id().toString());
            }
        }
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

    public record PieceGrantResult(boolean granted, boolean completedFullSet, CosmeticSlot slot,
                                   int ownedCount, int totalCount, boolean blockedWholeOnly) { }

    /**
     * Real persistent unlock tokens owned by this player (excluding temporary Creative or
     * {@code unlock_all_skins_by_default} overrides). Use for persistence and unlock/lock mutations.
     */
    public static Set<String> storedUnlocks(ServerPlayer player) {
        List<String> stored = player.getAttachedOrElse(UNLOCKED_SKINS, List.of());
        if (stored.isEmpty()) return Set.of();
        return SkinUnlocks.normalize(stored);
    }

    /** Effective unlock tokens currently usable by this player in the Wardrobe. */
    public static Set<String> unlockedSkins(ServerPlayer player) {
        var cfg = YggdrasilOrigins.config();
        if (cfg.unlockAllSkinsByDefault || (cfg.unlockSkinsInCreative && player.isCreative())) {
            return SkinCatalog.allIds();
        }
        return storedUnlocks(player);
    }

    /** Empty string {@code ""} represents the Standard skin, which is always unlocked for everyone. */
    public static boolean hasSkinUnlocked(ServerPlayer player, String skinId) {
        return SkinUnlocks.hasFullSet(unlockedSkins(player), skinId);
    }

    /** True if the player owns {@code slot} of {@code skinId} (or the complete set). */
    public static boolean hasSlotUnlocked(ServerPlayer player, String skinId, CosmeticSlot slot) {
        return SkinUnlocks.hasSlot(unlockedSkins(player), skinId, slot);
    }

    private static void persistUnlocks(ServerPlayer player, Set<String> set) {
        Set<String> normalized = SkinUnlocks.normalize(set);
        setAttachmentUnlocks(player, normalized);
        VisualStyle currentStyle = sanitizeForPlayer(player,
            VisualStyle.fromStorage(player.getAttachedOrElse(STYLE, Map.of())));
        SkinStorage.save(player.getUUID(), player.getGameProfile().getName(),
            normalized, currentOriginPath(player), currentStyle);
        ClassManager.syncNow(player);
    }

    /** Unlocks a complete Full Set (collapsing any previously owned partial pieces). */
    public static boolean unlockSkin(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return false;
        Set<String> owned = storedUnlocks(player);
        if (SkinUnlocks.hasFullSet(owned, entry.get().id())) return false;
        Set<String> next = SkinUnlocks.addFullSet(owned, entry.get().id());
        persistUnlocks(player, next);
        SkinStorage.logEvent("UNLOCK",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") +1 ["
                + entry.get().id() + "] tokens=" + next.size(), true);
        org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.SKIN_UNLOCKED.invoker()
            .onSkinUnlocked(player, entry.get(), null, true);
        return true;
    }

    /**
     * Unlocks one single slot piece of a mixable set. Automatically completes and promotes to
     * Full Set ownership once the player collects every slot in that set.
     */
    public static PieceGrantResult unlockSkinPiece(ServerPlayer player, String skinId, CosmeticSlot slot) {
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty() || slot == null || !entryOpt.get().hasSlot(slot)) {
            return new PieceGrantResult(false, false, slot, 0, 0, false);
        }
        SkinCatalog.Entry entry = entryOpt.get();
        Set<String> owned = storedUnlocks(player);
        int total = entry.slotCount();
        if (entry.isWholeSetOnly()) {
            int cur = SkinUnlocks.ownedSlots(owned, entry.id()).size();
            return new PieceGrantResult(false, false, slot, cur, total, true);
        }
        if (SkinUnlocks.hasSlot(owned, entry.id(), slot)) {
            int cur = SkinUnlocks.ownedSlots(owned, entry.id()).size();
            return new PieceGrantResult(false, false, slot, cur, total, false);
        }
        Set<String> next = SkinUnlocks.addPiece(owned, entry.id(), slot);
        boolean completed = SkinUnlocks.hasFullSet(next, entry.id());
        int nowOwned = SkinUnlocks.ownedSlots(next, entry.id()).size();
        persistUnlocks(player, next);
        SkinStorage.logEvent("UNLOCK_PIECE",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") +piece ["
                + entry.id() + "@" + slot.key() + "] (" + nowOwned + "/" + total
                + (completed ? " COMPLETE" : "") + ")", true);
        org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.SKIN_UNLOCKED.invoker()
            .onSkinUnlocked(player, entry, slot, completed);
        return new PieceGrantResult(true, completed, slot, nowOwned, total, false);
    }

    /** Automatically unlocks the next missing slot piece of {@code skinId} in canonical order. */
    public static PieceGrantResult unlockNextPiece(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return new PieceGrantResult(false, false, null, 0, 0, false);
        SkinCatalog.Entry entry = entryOpt.get();
        Set<String> owned = storedUnlocks(player);
        if (entry.isWholeSetOnly()) {
            int cur = SkinUnlocks.ownedSlots(owned, entry.id()).size();
            return new PieceGrantResult(false, false, null, cur, entry.slotCount(), true);
        }
        Optional<CosmeticSlot> nextSlot = SkinUnlocks.nextMissingSlot(owned, entry.id());
        if (nextSlot.isEmpty()) {
            return new PieceGrantResult(false, false, null, entry.slotCount(), entry.slotCount(), false);
        }
        return unlockSkinPiece(player, entry.id(), nextSlot.get());
    }

    /** Automatically unlocks one random missing slot piece of {@code skinId}. */
    public static PieceGrantResult unlockRandomPiece(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return new PieceGrantResult(false, false, null, 0, 0, false);
        SkinCatalog.Entry entry = entryOpt.get();
        Set<String> owned = storedUnlocks(player);
        if (entry.isWholeSetOnly()) {
            int cur = SkinUnlocks.ownedSlots(owned, entry.id()).size();
            return new PieceGrantResult(false, false, null, cur, entry.slotCount(), true);
        }
        Optional<CosmeticSlot> pick = SkinUnlocks.randomMissingSlot(owned, entry.id(), new Random());
        if (pick.isEmpty()) {
            return new PieceGrantResult(false, false, null, entry.slotCount(), entry.slotCount(), false);
        }
        return unlockSkinPiece(player, entry.id(), pick.get());
    }

    /** Unlocks all skins belonging to one origin (e.g. {@code "elf"}). @return number newly completed. */
    public static int unlockOriginSkins(ServerPlayer player, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) return 0;
        Set<String> owned = storedUnlocks(player);
        Set<String> next = new LinkedHashSet<>(owned);
        List<SkinCatalog.Entry> newlyAdded = new ArrayList<>();
        for (SkinCatalog.Entry entry : entries) {
            if (!SkinUnlocks.hasFullSet(next, entry.id())) {
                next = SkinUnlocks.addFullSet(next, entry.id());
                newlyAdded.add(entry);
            }
        }
        if (!newlyAdded.isEmpty()) {
            persistUnlocks(player, next);
            SkinStorage.logEvent("UNLOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") +" + newlyAdded.size()
                    + " [origin:" + SkinCatalog.originPathOf(originKey) + "] tokens=" + next.size(), true);
            var invoker = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.SKIN_UNLOCKED.invoker();
            for (SkinCatalog.Entry entry : newlyAdded) {
                invoker.onSkinUnlocked(player, entry, null, true);
            }
        }
        return newlyAdded.size();
    }

    /** Unlocks every skin in the catalog. @return number newly completed. */
    public static int unlockAllSkins(ServerPlayer player) {
        Set<String> next = new LinkedHashSet<>(storedUnlocks(player));
        List<SkinCatalog.Entry> newlyAdded = new ArrayList<>();
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            if (!SkinUnlocks.hasFullSet(next, entry.id())) {
                next = SkinUnlocks.addFullSet(next, entry.id());
                newlyAdded.add(entry);
            }
        }
        if (!newlyAdded.isEmpty()) {
            persistUnlocks(player, next);
            SkinStorage.logEvent("UNLOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") +" + newlyAdded.size()
                    + " [all] tokens=" + next.size(), true);
            var invoker = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.SKIN_UNLOCKED.invoker();
            for (SkinCatalog.Entry entry : newlyAdded) {
                invoker.onSkinUnlocked(player, entry, null, true);
            }
        }
        return newlyAdded.size();
    }

    /** Re-locks a specific skin (full set and all partial pieces) and unequips if currently worn. */
    public static boolean lockSkin(ServerPlayer player, String skinId) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return false;
        Set<String> owned = storedUnlocks(player);
        if (!SkinUnlocks.hasAnyPiece(owned, entry.get().id())) return false;
        Set<String> next = SkinUnlocks.removeFullSet(owned, entry.get().id());
        persistUnlocks(player, next);
        revalidateEquipped(player);
        SkinStorage.logEvent("LOCK",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") -1 ["
                + entry.get().id() + "] tokens=" + next.size(), true);
        return true;
    }

    /**
     * Re-locks a single slot piece of a mixable set (splitting a full-set unlock into the remaining
     * pieces if needed) and unequips that slot if currently worn.
     */
    public static boolean lockSkinPiece(ServerPlayer player, String skinId, CosmeticSlot slot) {
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty() || slot == null) return false;
        SkinCatalog.Entry entry = entryOpt.get();
        if (entry.isWholeSetOnly()) return false;
        Set<String> owned = storedUnlocks(player);
        if (!SkinUnlocks.hasSlot(owned, entry.id(), slot)) return false;
        Set<String> next = SkinUnlocks.removePiece(owned, entry.id(), slot);
        persistUnlocks(player, next);
        revalidateEquipped(player);
        SkinStorage.logEvent("LOCK_PIECE",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") -piece ["
                + entry.id() + "@" + slot.key() + "] tokens=" + next.size(), true);
        return true;
    }

    /** Re-locks all skins (and partial pieces) of one origin and unequips if currently worn. */
    public static int lockOriginSkins(ServerPlayer player, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) return 0;
        Set<String> owned = storedUnlocks(player);
        Set<String> next = new LinkedHashSet<>(owned);
        int removed = 0;
        for (SkinCatalog.Entry entry : entries) {
            if (SkinUnlocks.hasAnyPiece(next, entry.id())) {
                next = SkinUnlocks.removeFullSet(next, entry.id());
                removed++;
            }
        }
        if (removed > 0) {
            persistUnlocks(player, next);
            revalidateEquipped(player);
            SkinStorage.logEvent("LOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") -" + removed
                    + " [origin:" + SkinCatalog.originPathOf(originKey) + "] tokens=" + next.size(), true);
        }
        return removed;
    }

    /** Re-locks all skins and pieces (back to Standard only) and unequips any active custom skin. */
    public static int lockAllSkins(ServerPlayer player) {
        int count = storedUnlocks(player).size();
        if (count > 0) {
            persistUnlocks(player, Set.of());
            SkinStorage.logEvent("LOCK",
                player.getGameProfile().getName() + " (" + player.getUUID() + ") -" + count
                    + " [all] tokens=0", true);
        }
        revalidateEquipped(player);
        return count;
    }

    /**
     * Restores previously unlocked skin tokens (merging with any grants received since) and
     * re-applies the previous loadout if still valid — used by {@code /ygg skin undo}.
     */
    public static int restoreUnlocks(ServerPlayer player, Set<String> restoredTokens, VisualStyle previousStyle) {
        if (player == null) return 0;
        Set<String> current = storedUnlocks(player);
        Set<String> merged = new LinkedHashSet<>(current);
        if (restoredTokens != null) merged.addAll(restoredTokens);
        Set<String> normalized = SkinUnlocks.normalize(merged);
        int added = Math.max(0, normalized.size() - current.size());
        persistUnlocks(player, normalized);
        if (previousStyle != null && !previousStyle.isEmpty()) {
            write(player, previousStyle);
        } else {
            revalidateEquipped(player);
        }
        SkinStorage.logEvent("UNDO_RESTORE",
            player.getGameProfile().getName() + " (" + player.getUUID() + ") +" + added
                + " tokens=" + normalized.size(), true);
        return added;
    }

    /**
     * Switches a skin between Whole-Only (indivisible, no slot mixing) and Parts (mixable),
     * persists to {@code yggdrasil_skins/skin_modes.json}, and revalidates/syncs all online players.
     */
    public static boolean setWholeSetOnlyMode(MinecraftServer server, String skinId, boolean wholeOnly) {
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return false;
        String id = entryOpt.get().id();
        SkinCatalog.setWholeSetOnlyOverride(id, wholeOnly);
        SkinStorage.saveSkinModes(SkinCatalog.wholeSetOnlyOverrides());
        SkinStorage.logEvent("MODE", id + " -> " + (wholeOnly ? "WHOLE_ONLY" : "PARTS"), true);
        if (server != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                revalidateEquipped(player);
                ClassManager.syncNow(player);
            }
        }
        return true;
    }
}
