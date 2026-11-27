package org.origins_yggdrasil.yggdrasil_origins.visual;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Shared token codec and ownership rules for Dota-style piece-by-piece skin unlocks and
 * indivisible Whole-Only sets.
 * <p>
 * Two backwards-compatible token shapes live inside {@code unlocked_skins}:
 * <ul>
 *   <li>{@code "<skin_id>"} — complete Full Set unlocked (all slots of that set).</li>
 *   <li>{@code "<skin_id>@<slot_key>"} — a single piece (e.g. {@code serpentfolk_10_basilisk_monarch@head}).</li>
 * </ul>
 * When a player collects every slot that a mixable set occupies, {@link #normalize(Collection)}
 * automatically promotes those pieces into the compact Full Set token {@code "<skin_id>"}.
 * Whole-Only sets ({@link SkinCatalog.Entry#isWholeSetOnly()}) can only be unlocked, owned,
 * and equipped as a complete unit.
 */
public final class SkinUnlocks {

    public static final char PIECE_SEP = '@';

    private SkinUnlocks() { }

    /** Canonical storage token for a single slot piece of a set. */
    public static String pieceToken(String skinId, CosmeticSlot slot) {
        return skinId.trim().toLowerCase(Locale.ROOT) + PIECE_SEP + slot.key();
    }

    /** Extracts the skin ID portion of either a full-set token or a piece token. */
    public static String baseSkinId(String token) {
        if (token == null) return "";
        String clean = token.trim().toLowerCase(Locale.ROOT);
        int sep = clean.indexOf(PIECE_SEP);
        return sep < 0 ? clean : clean.substring(0, sep);
    }

    /** Returns the slot if {@code token} is a piece token ({@code id@slot}), or {@code null} for full-set tokens. */
    public static CosmeticSlot pieceSlot(String token) {
        if (token == null) return null;
        int sep = token.indexOf(PIECE_SEP);
        if (sep < 0) return null;
        return CosmeticSlot.parse(token.substring(sep + 1));
    }

    /** True if {@code token} names either a known Full Set or a valid slot piece of a known set. */
    public static boolean isValidToken(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String clean = raw.trim().toLowerCase(Locale.ROOT);
        int sep = clean.indexOf(PIECE_SEP);
        if (sep < 0) {
            return SkinCatalog.isValid(clean);
        }
        String skinId = clean.substring(0, sep);
        CosmeticSlot slot = CosmeticSlot.parse(clean.substring(sep + 1));
        if (slot == null) return false;
        return SkinCatalog.byId(skinId).map(e -> e.hasSlot(slot)).orElse(false);
    }

    /**
     * Normalizes raw unlock tokens: drops unknown entries, collapses redundant piece tokens when
     * the full set is owned, and auto-promotes mixable sets whose every slot has been collected.
     */
    public static Set<String> normalize(Collection<String> rawTokens) {
        if (rawTokens == null || rawTokens.isEmpty()) return Set.of();
        Set<String> fullSets = new LinkedHashSet<>();
        Map<String, EnumSet<CosmeticSlot>> pieces = new LinkedHashMap<>();

        for (String raw : rawTokens) {
            if (raw == null || raw.isBlank()) continue;
            String clean = raw.trim().toLowerCase(Locale.ROOT);
            int sep = clean.indexOf(PIECE_SEP);
            if (sep < 0) {
                if (SkinCatalog.isValid(clean)) fullSets.add(clean);
                continue;
            }
            String skinId = clean.substring(0, sep);
            CosmeticSlot slot = CosmeticSlot.parse(clean.substring(sep + 1));
            Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
            if (slot != null && entryOpt.isPresent() && entryOpt.get().hasSlot(slot)) {
                pieces.computeIfAbsent(skinId, k -> EnumSet.noneOf(CosmeticSlot.class)).add(slot);
            }
        }

        // Auto-promote any mixable set where the player now owns every slot of that set
        for (var it = pieces.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            String id = entry.getKey();
            if (fullSets.contains(id)) {
                it.remove();
                continue;
            }
            Optional<SkinCatalog.Entry> catOpt = SkinCatalog.byId(id);
            if (catOpt.isEmpty()) {
                it.remove();
                continue;
            }
            SkinCatalog.Entry cat = catOpt.get();
            if (!cat.isWholeSetOnly() && entry.getValue().containsAll(cat.slots())) {
                fullSets.add(id);
                it.remove();
            }
        }

        Set<String> out = new LinkedHashSet<>(fullSets);
        for (var entry : pieces.entrySet()) {
            String id = entry.getKey();
            for (CosmeticSlot slot : entry.getValue()) {
                out.add(pieceToken(id, slot));
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /** True if the player owns the complete Full Set of {@code skinId} (or empty string = Standard). */
    public static boolean hasFullSet(Set<String> tokens, String skinId) {
        if (skinId == null || skinId.isBlank()) return true;
        if (tokens == null || tokens.isEmpty()) return false;
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(clean);
        if (entryOpt.isEmpty()) return false;
        if (tokens.contains(clean)) return true;
        SkinCatalog.Entry entry = entryOpt.get();
        if (entry.isWholeSetOnly()) return false;
        for (CosmeticSlot slot : entry.slots()) {
            if (!tokens.contains(pieceToken(clean, slot))) return false;
        }
        return true;
    }

    /**
     * True if the player owns {@code slot} of {@code skinId}.
     * For Whole-Only sets, this is true only when the complete Full Set is owned.
     */
    public static boolean hasSlot(Set<String> tokens, String skinId, CosmeticSlot slot) {
        if (skinId == null || skinId.isBlank()) return true;
        if (slot == null || tokens == null || tokens.isEmpty()) return false;
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(clean);
        if (entryOpt.isEmpty()) return false;
        SkinCatalog.Entry entry = entryOpt.get();
        if (!entry.hasSlot(slot)) return false;
        if (tokens.contains(clean)) return true;
        if (entry.isWholeSetOnly()) return false;
        return tokens.contains(pieceToken(clean, slot));
    }

    /** Returns the canonical ordered set of slots currently owned for {@code skinId}. */
    public static EnumSet<CosmeticSlot> ownedSlots(Set<String> tokens, String skinId) {
        EnumSet<CosmeticSlot> owned = EnumSet.noneOf(CosmeticSlot.class);
        if (skinId == null || skinId.isBlank() || tokens == null || tokens.isEmpty()) return owned;
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return owned;
        SkinCatalog.Entry entry = entryOpt.get();
        if (tokens.contains(entry.id())) {
            owned.addAll(entry.slots());
            return owned;
        }
        if (entry.isWholeSetOnly()) return owned;
        for (CosmeticSlot slot : entry.slots()) {
            if (tokens.contains(pieceToken(entry.id(), slot))) owned.add(slot);
        }
        return owned;
    }

    /** Returns slots of {@code skinId} that are not yet unlocked. */
    public static EnumSet<CosmeticSlot> missingSlots(Set<String> tokens, String skinId) {
        EnumSet<CosmeticSlot> missing = EnumSet.noneOf(CosmeticSlot.class);
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return missing;
        missing.addAll(entryOpt.get().slots());
        missing.removeAll(ownedSlots(tokens, skinId));
        return missing;
    }

    /** True if the player owns at least one slot piece (or the complete set) of {@code skinId}. */
    public static boolean hasAnyPiece(Set<String> tokens, String skinId) {
        return !ownedSlots(tokens, skinId).isEmpty();
    }

    /** Next missing slot in canonical order (Head -> Torso -> Back -> Right Arm -> Left Arm). */
    public static Optional<CosmeticSlot> nextMissingSlot(Set<String> tokens, String skinId) {
        EnumSet<CosmeticSlot> missing = missingSlots(tokens, skinId);
        return missing.isEmpty() ? Optional.empty() : Optional.of(missing.iterator().next());
    }

    /** Random missing slot from {@code skinId}, or empty if already complete. */
    public static Optional<CosmeticSlot> randomMissingSlot(Set<String> tokens, String skinId, Random rng) {
        EnumSet<CosmeticSlot> missing = missingSlots(tokens, skinId);
        if (missing.isEmpty()) return Optional.empty();
        List<CosmeticSlot> list = new ArrayList<>(missing);
        return Optional.of(list.get(rng.nextInt(list.size())));
    }

    /** Adds the Full Set token for {@code skinId} and normalizes redundant pieces. */
    public static Set<String> addFullSet(Set<String> current, String skinId) {
        Set<String> copy = new LinkedHashSet<>(current);
        copy.add(skinId.trim().toLowerCase(Locale.ROOT));
        return normalize(copy);
    }

    /** Adds a single piece token for {@code skinId} and auto-promotes to Full Set if complete. */
    public static Set<String> addPiece(Set<String> current, String skinId, CosmeticSlot slot) {
        Set<String> copy = new LinkedHashSet<>(current);
        copy.add(pieceToken(skinId, slot));
        return normalize(copy);
    }

    /** Removes both full-set and piece tokens belonging to {@code skinId}. */
    public static Set<String> removeFullSet(Set<String> current, String skinId) {
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        Set<String> copy = new LinkedHashSet<>();
        for (String tok : current) {
            if (!baseSkinId(tok).equals(clean)) copy.add(tok);
        }
        return normalize(copy);
    }

    /**
     * Removes a single slot piece from {@code skinId}. If the player owned the Full Set,
     * splits it cleanly into the remaining owned piece tokens (for mixable sets).
     */
    public static Set<String> removePiece(Set<String> current, String skinId, CosmeticSlot slot) {
        String clean = skinId.trim().toLowerCase(Locale.ROOT);
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(clean);
        if (entryOpt.isEmpty()) return current;
        SkinCatalog.Entry entry = entryOpt.get();
        if (entry.isWholeSetOnly()) return removeFullSet(current, clean);

        EnumSet<CosmeticSlot> remaining = ownedSlots(current, clean);
        if (!remaining.remove(slot)) return current;

        Set<String> copy = new LinkedHashSet<>();
        for (String tok : current) {
            if (!baseSkinId(tok).equals(clean)) copy.add(tok);
        }
        for (CosmeticSlot keep : remaining) {
            copy.add(pieceToken(clean, keep));
        }
        return normalize(copy);
    }

    /** Counts how many sets in {@code entries} the player owns completely. */
    public static int countCompletedSets(Set<String> tokens, Collection<SkinCatalog.Entry> entries) {
        int count = 0;
        for (SkinCatalog.Entry e : entries) {
            if (hasFullSet(tokens, e.id())) count++;
        }
        return count;
    }

    /** Counts how many sets in {@code entries} the player owns at least one piece of. */
    public static int countTouchedSets(Set<String> tokens, Collection<SkinCatalog.Entry> entries) {
        int count = 0;
        for (SkinCatalog.Entry e : entries) {
            if (hasAnyPiece(tokens, e.id())) count++;
        }
        return count;
    }

    /** Counts total individual slot pieces unlocked across {@code entries}. */
    public static int countOwnedPieces(Set<String> tokens, Collection<SkinCatalog.Entry> entries) {
        int count = 0;
        for (SkinCatalog.Entry e : entries) {
            count += ownedSlots(tokens, e.id()).size();
        }
        return count;
    }

    /** Counts total individual slot pieces across {@code entries}. */
    public static int countTotalPieces(Collection<SkinCatalog.Entry> entries) {
        int count = 0;
        for (SkinCatalog.Entry e : entries) {
            count += e.slotCount();
        }
        return count;
    }
}
