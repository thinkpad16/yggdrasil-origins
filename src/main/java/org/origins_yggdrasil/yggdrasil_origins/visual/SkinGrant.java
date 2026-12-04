package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A skin grant written like the arguments of {@code /ygg skin give <players> ...}, so the Wardrobe
 * Scroll, loot tables and the command hand out the same things:
 * <ul>
 *   <li>{@code <skin> [mode]} - one skin, e.g. {@code dwarf_01_classic_bronze full} or {@code ... head}</li>
 *   <li>{@code <origin> <1..11|legendary> [mode]} - e.g. {@code elf 3 next}</li>
 *   <li>{@code <origin> random_piece|random_set} - a random piece / whole skin of that origin</li>
 *   <li>{@code current <1..11|legendary|random_piece|random_set> [mode]} - for the origin the
 *       player has when the grant is used</li>
 *   <li>{@code random_piece}, {@code random_set} - a random piece / whole skin from the whole catalog</li>
 *   <li>{@code rarity <tier> [random_piece|random_set]}, {@code legendary [random_piece|random_set]} -
 *       every skin of that rarity, or a random one of them</li>
 *   <li>{@code origin <origin>}, {@code all}</li>
 * </ul>
 * Mode: {@code full} (default), {@code next}, {@code random} or a slot ({@code head}, {@code torso},
 * {@code back}, {@code right_arm}, {@code left_arm}).
 * <p>
 * Names are resolved when the grant is used, not when it is read: a loot table is loaded before
 * the skin catalog may be, and datapacks can add skins later.
 */
public final class SkinGrant {

    public static final String RANDOM_PIECE = "random_piece";
    public static final String RANDOM_SET = "random_set";
    private static final List<String> RANDOM_WORDS = List.of(RANDOM_PIECE, RANDOM_SET);

    private static final Pattern TOKEN = Pattern.compile("[a-z0-9_.:\\-]+");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");
    private static final Random RNG = new Random();

    /** A grant string as stored on items and in loot tables, checked for shape only. */
    public static final Codec<String> CODEC = Codec.STRING.validate(raw -> {
        String problem = shapeProblem(raw);
        return problem == null ? DataResult.success(normalize(raw)) : DataResult.error(() -> problem);
    });

    private SkinGrant() { }

    /** What a grant did for a player. {@code problem} set: nothing was given and the scroll stays. */
    public record Result(int unlocked, Component problem) {
        static Result ok(int unlocked) {
            return new Result(unlocked, null);
        }

        static Result fail(Component problem) {
            return new Result(0, problem);
        }
    }

    /** What sort of thing a grant gives: names the scroll and picks its look. */
    public enum Kind {
        /** One piece of one skin. */
        PIECE("piece"),
        /** One random piece (of a chosen skin, an origin, a rarity or the whole catalog). */
        RANDOM_PIECE("random_piece"),
        /** One whole, named skin. */
        SET("set"),
        /** One random whole skin. */
        RANDOM_SET("random_set"),
        /** Many skins at once: an origin, a rarity, every Legendary, everything. */
        COLLECTION("collection");

        private final String key;

        Kind(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        /** Item-model predicate value: 0.1, 0.2, ... (0 means no grant). */
        public float modelValue() {
            return (ordinal() + 1) / 10.0F;
        }
    }

    public static String normalize(String raw) {
        return raw == null ? "" : String.join(" ", tokens(raw));
    }

    /**
     * The grant of the scroll an admin takes from the wardrobe: the whole skin, or its piece in
     * {@code slot}. A skin given only whole, or one without that piece, is given whole.
     */
    public static String forWardrobe(String skinId, CosmeticSlot slot) {
        String id = normalize(skinId);
        if (slot == null || SkinCatalog.isWholeSetOnly(id)) return id;
        return SkinCatalog.byId(id).filter(entry -> entry.hasSlot(slot))
            .map(entry -> id + " " + slot.key())
            .orElse(id);
    }

    /**
     * The grant of a random piece of {@code skinId}, or null where that would just be the skin: a
     * skin given only whole, or one with a single piece.
     */
    public static String randomPieceOf(String skinId) {
        String id = normalize(skinId);
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(id);
        if (entry.isEmpty() || entry.get().slotCount() < 2 || SkinCatalog.isWholeSetOnly(id)) return null;
        return id + " random";
    }

    /**
     * What a random scroll can be about, in the order the wardrobe and the creative tab list them:
     * {@code origin} (when given), any origin ({@code ""}), {@code "legendary"}, then each other
     * rarity by its key.
     */
    public static List<String> randomScopes(String origin) {
        List<String> out = new ArrayList<>();
        String own = SkinCatalog.originPathOf(origin);
        if (!own.isEmpty()) out.add(own);
        out.add("");
        out.add("legendary");
        for (SkinCatalog.Rarity rarity : SkinCatalog.Rarity.values()) {
            if (!rarity.isLegendary()) out.add(rarity.key());
        }
        return out;
    }

    /**
     * A random whole skin ({@code piece} false) or a random piece, within {@code scope} as
     * {@link #randomScopes} names it: an origin, any origin, Legendary or a rarity.
     */
    public static String randomGrant(String scope, boolean piece) {
        String word = piece ? RANDOM_PIECE : RANDOM_SET;
        String clean = normalize(scope);
        if (clean.isEmpty()) return word;
        if ("legendary".equals(clean)) return "legendary " + word;
        if (rarity(clean) != null) return "rarity " + clean + " " + word;
        return clean + " " + word;
    }

    /**
     * What the creative tab of Wardrobe Scrolls holds: random scrolls for the reader's own origin,
     * for any origin, for Legendary and for each rarity; then for every origin a random skin and a
     * random piece of it, and each of its skins whole and, where it comes in pieces, a random
     * piece of it.
     */
    public static List<String> creativeTabGrants() {
        Set<String> out = new LinkedHashSet<>();
        out.add("current " + RANDOM_SET);
        out.add("current " + RANDOM_PIECE);
        for (String scope : randomScopes("")) {
            out.add(randomGrant(scope, false));
            out.add(randomGrant(scope, true));
        }
        for (String origin : SkinCatalog.origins()) {
            out.add(randomGrant(origin, false));
            out.add(randomGrant(origin, true));
            for (SkinCatalog.Entry entry : SkinCatalog.forOrigin(origin)) {
                out.add(normalize(entry.id()));
                String piece = randomPieceOf(entry.id());
                if (piece != null) out.add(piece);
            }
        }
        return List.copyOf(out);
    }

    static List<String> tokens(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String token : raw.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!token.isEmpty()) out.add(token);
        }
        return out;
    }

    private static boolean isRandom(String word) {
        return RANDOM_WORDS.contains(word);
    }

    /** A set picked inside an origin: its number or {@code legendary}. */
    static boolean isSelector(String word) {
        return "legendary".equals(word) || NUMBER.matcher(word).matches();
    }

    /** null when the grant is well formed, otherwise what is wrong with it. */
    public static String shapeProblem(String raw) {
        List<String> t = tokens(raw);
        if (t.isEmpty()) return "empty skin grant";
        if (t.size() > 3) return "skin grant '" + raw + "' has more than 3 words";
        for (String token : t) {
            if (!TOKEN.matcher(token).matches()) return "skin grant '" + raw + "' has a bad word: " + token;
        }
        String head = t.get(0);
        switch (head) {
            case "all", RANDOM_PIECE, RANDOM_SET -> {
                if (t.size() != 1) return "'" + head + "' takes nothing after it";
            }
            case "legendary" -> {
                if (t.size() > 2 || (t.size() == 2 && !isRandom(t.get(1)))) {
                    return "'legendary' takes nothing after it, or random_piece / random_set";
                }
            }
            case "rarity" -> {
                if (t.size() < 2) return "'rarity' needs a tier: common, uncommon, rare, epic or legendary";
                if (rarity(t.get(1)) == null) return "unknown rarity: " + t.get(1);
                if (t.size() == 3 && !isRandom(t.get(2))) {
                    return "after 'rarity " + t.get(1) + "' only random_piece or random_set may follow";
                }
            }
            case "origin" -> {
                if (t.size() != 2) return "'origin' needs an origin, e.g. 'origin elf'";
            }
            case "current" -> {
                if (t.size() < 2) return "'current' needs a set: 1..11, legendary, random_piece or random_set";
                if (isRandom(t.get(1)) && t.size() > 2) return "'current " + t.get(1) + "' takes nothing after it";
            }
            default -> {
                if (t.size() > 1 && isRandom(t.get(1)) && t.size() > 2) {
                    return "'" + head + " " + t.get(1) + "' takes nothing after it";
                }
            }
        }
        return null;
    }

    static SkinCatalog.Rarity rarity(String key) {
        for (SkinCatalog.Rarity r : SkinCatalog.Rarity.values()) {
            if (r.key().equalsIgnoreCase(key)) return r;
        }
        return null;
    }

    // ---------------------------------------------------------------- kind (item name and look)

    /** What sort of scroll the grant makes; null for a missing or malformed grant. Needs no catalog. */
    public static Kind kind(String raw) {
        if (raw == null || shapeProblem(raw) != null) return null;
        List<String> t = tokens(raw);
        String head = t.get(0);
        String last = t.get(t.size() - 1);
        switch (head) {
            case RANDOM_PIECE:
                return Kind.RANDOM_PIECE;
            case RANDOM_SET:
                return Kind.RANDOM_SET;
            case "all":
            case "origin":
                return Kind.COLLECTION;
            case "legendary":
            case "rarity":
                if (RANDOM_PIECE.equals(last)) return Kind.RANDOM_PIECE;
                if (RANDOM_SET.equals(last)) return Kind.RANDOM_SET;
                return Kind.COLLECTION;
            default:
                break;
        }
        if (t.size() > 1 && RANDOM_PIECE.equals(t.get(1))) return Kind.RANDOM_PIECE;
        if (t.size() > 1 && RANDOM_SET.equals(t.get(1))) return Kind.RANDOM_SET;
        return switch (modeOf(t)) {
            case "full", "set" -> Kind.SET;
            case "random" -> Kind.RANDOM_PIECE;
            default -> Kind.PIECE;
        };
    }

    /**
     * The rarity a grant is about, for the colour of a scroll's name: the skin it names, or the
     * tier of a {@code legendary} / {@code rarity <tier>} grant. null when it spans several tiers
     * or names nothing the catalog knows (yet). Works with the client's copy of the catalog too.
     */
    public static SkinCatalog.Rarity rarityOf(String raw) {
        if (raw == null || shapeProblem(raw) != null) return null;
        List<String> t = tokens(raw);
        String head = t.get(0);
        switch (head) {
            case "legendary":
                return SkinCatalog.Rarity.LEGENDARY;
            case "rarity":
                return rarity(t.get(1));
            case "all", "origin", "current", RANDOM_PIECE, RANDOM_SET:
                return null;
            default:
                break;
        }
        Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
        if (direct.isPresent()) return direct.get().rarity();
        if (t.size() < 2 || !isSelector(t.get(1))) return null;
        return byOriginSelector(SkinCatalog.originPathOf(head), t.get(1)).map(SkinCatalog.Entry::rarity).orElse(null);
    }

    /**
     * The one skin a grant names by itself ({@code elf_03_sylvan_leaf_chain head}, {@code elf 3 next},
     * {@code dwarf legendary}), for the scroll's name. Empty for random grants, collections,
     * "current" grants (they depend on the reader) and skins the catalog does not know.
     */
    public static Optional<SkinCatalog.Entry> namedSkin(String raw) {
        return namedSkin(raw, null);
    }

    /**
     * {@link #namedSkin(String)}, where a "current" grant ({@code current 2 head}) is read for the
     * origin {@code currentOrigin} (the reader's, on the client); null or empty: not at all.
     */
    public static Optional<SkinCatalog.Entry> namedSkin(String raw, String currentOrigin) {
        if (raw == null || shapeProblem(raw) != null) return Optional.empty();
        List<String> t = tokens(raw);
        String head = t.get(0);
        switch (head) {
            case "current":
                if (currentOrigin == null || currentOrigin.isEmpty() || t.size() < 2 || !isSelector(t.get(1))) {
                    return Optional.empty();
                }
                return byOriginSelector(SkinCatalog.originPathOf(currentOrigin), t.get(1));
            case "all", "origin", "legendary", "rarity", RANDOM_PIECE, RANDOM_SET:
                return Optional.empty();
            default:
                break;
        }
        Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
        if (direct.isPresent()) return direct;
        if (t.size() < 2 || !isSelector(t.get(1))) return Optional.empty();
        return byOriginSelector(SkinCatalog.originPathOf(head), t.get(1));
    }

    /**
     * The origin a random grant or a collection is about, for the scroll's name: {@code elf} for
     * {@code elf random_set} or {@code origin elf}, {@code current} for {@code current random_piece};
     * null for grants across every origin and for single skins.
     */
    public static String originOf(String raw) {
        if (raw == null || shapeProblem(raw) != null) return null;
        List<String> t = tokens(raw);
        String head = t.get(0);
        switch (head) {
            case "origin":
                return SkinCatalog.originPathOf(t.get(1));
            case "current":
                return t.size() > 1 && isRandom(t.get(1)) ? "current" : null;
            case "all", "legendary", "rarity", RANDOM_PIECE, RANDOM_SET:
                return null;
            default:
                break;
        }
        if (SkinCatalog.byId(head).isPresent()) return null;
        return t.size() == 2 && isRandom(t.get(1)) ? SkinCatalog.originPathOf(head) : null;
    }

    /**
     * What a single-skin grant gives of its skin: {@code full}, {@code next}, {@code random} or a
     * slot key ({@code head}). {@code set} reads as {@code full}, {@code piece} as {@code next}.
     */
    public static String modeWord(String raw) {
        List<String> t = tokens(raw);
        if (t.isEmpty()) return "full";
        String mode = modeOf(t);
        return switch (mode) {
            case "set" -> "full";
            case "piece" -> "next";
            default -> mode;
        };
    }

    /** The mode word of a single-skin grant ({@code <skin> [mode]}, {@code <origin|current> <set> [mode]}). */
    private static String modeOf(List<String> t) {
        if (t.size() == 1) return "full";
        if ("current".equals(t.get(0)) || isSelector(t.get(1))) return t.size() > 2 ? t.get(2) : "full";
        return t.get(1);
    }

    // ---------------------------------------------------------------- checking names (server)

    /**
     * null when every name in the grant is in the catalog and every piece exists, otherwise why not.
     * "current" grants are checked only as far as they can be before someone uses them.
     */
    public static Component check(String raw) {
        String shape = shapeProblem(raw);
        if (shape != null) return Component.literal(shape);
        List<String> t = tokens(raw);
        String head = t.get(0);
        switch (head) {
            case "all", "legendary", "rarity", RANDOM_PIECE, RANDOM_SET:
                return null;
            case "origin":
                return SkinCatalog.forOrigin(t.get(1)).isEmpty() ? unknown(t.get(1)) : null;
            case "current": {
                if (isRandom(t.get(1))) return null;
                if (!isSelector(t.get(1))) return unknown(t.get(1));
                return genericModeProblem(t.size() > 2 ? t.get(2) : "full");
            }
            default: {
                Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
                if (direct.isPresent()) {
                    if (t.size() > 2) return unknown(raw);
                    return modeProblem(direct.get(), t.size() > 1 ? t.get(1) : "full");
                }
                String origin = SkinCatalog.originPathOf(head);
                if (SkinCatalog.forOrigin(origin).isEmpty()) return unknown(head);
                if (t.size() < 2) return unknown(raw);
                if (isRandom(t.get(1))) return null;
                Optional<SkinCatalog.Entry> entry = byOriginSelector(origin, t.get(1));
                if (entry.isEmpty()) return unknown(head + " " + t.get(1));
                return modeProblem(entry.get(), t.size() > 2 ? t.get(2) : "full");
            }
        }
    }

    private static Component genericModeProblem(String mode) {
        return switch (mode) {
            case "full", "set", "next", "piece", "random" -> null;
            default -> CosmeticSlot.parse(mode) == null ? unknown(mode) : null;
        };
    }

    private static Component modeProblem(SkinCatalog.Entry entry, String mode) {
        if ("full".equals(mode) || "set".equals(mode)) return null;
        if (entry.isWholeSetOnly()) {
            return Component.translatable("message.yggdrasil_origins.skin_scroll.whole_only",
                Component.translatable(entry.translationKey()));
        }
        if ("next".equals(mode) || "piece".equals(mode) || "random".equals(mode)) return null;
        CosmeticSlot slot = CosmeticSlot.parse(mode);
        if (slot == null || !entry.hasSlot(slot)) {
            return Component.translatable("message.yggdrasil_origins.skin_scroll.no_slot",
                Component.translatable(entry.translationKey()), mode);
        }
        return null;
    }

    // ---------------------------------------------------------------- tab-completion (server)

    /** The words that may come next after {@code typed} (the finished words so far). */
    public static List<String> nextWords(String typed) {
        List<String> t = tokens(typed);
        List<String> out = new ArrayList<>();
        if (t.isEmpty()) {
            out.addAll(List.of(RANDOM_SET, RANDOM_PIECE, "current", "origin", "rarity", "legendary", "all"));
            out.addAll(SkinCatalog.origins());
            out.addAll(SkinCatalog.allIds());
            return out;
        }
        String head = t.get(0);
        switch (head) {
            case "all", RANDOM_PIECE, RANDOM_SET:
                return out;
            case "legendary":
                return t.size() == 1 ? RANDOM_WORDS : out;
            case "rarity":
                if (t.size() == 1) {
                    for (SkinCatalog.Rarity r : SkinCatalog.Rarity.values()) out.add(r.key());
                    return out;
                }
                return t.size() == 2 ? RANDOM_WORDS : out;
            case "origin":
                return t.size() == 1 ? new ArrayList<>(SkinCatalog.origins()) : out;
            case "current":
                if (t.size() == 1) {
                    out.addAll(List.of("legendary", RANDOM_PIECE, RANDOM_SET));
                    int max = Math.max(11, SkinCatalog.maxIndex());
                    for (int i = 1; i <= max; i++) out.add(Integer.toString(i));
                    return out;
                }
                return t.size() == 2 && !isRandom(t.get(1)) ? SkinCommands.suggestPieceModes(null, true) : out;
            default:
                break;
        }
        Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
        if (direct.isPresent()) {
            return t.size() == 1 ? SkinCommands.suggestPieceModes(direct.get(), true) : out;
        }
        String origin = SkinCatalog.originPathOf(head);
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(origin);
        if (entries.isEmpty()) return out;
        if (t.size() == 1) {
            out.addAll(List.of("legendary", RANDOM_PIECE, RANDOM_SET));
            for (SkinCatalog.Entry e : entries) out.add(Integer.toString(e.index()));
            return out;
        }
        if (t.size() == 2 && isSelector(t.get(1))) {
            return SkinCommands.suggestPieceModes(byOriginSelector(origin, t.get(1)).orElse(null), true);
        }
        return out;
    }

    // ---------------------------------------------------------------- giving

    /** Gives the player what the grant names; tells them about every unlock the way the command does. */
    public static Result apply(ServerPlayer player, String raw) {
        List<String> t = tokens(raw);
        if (shapeProblem(raw) != null) return Result.fail(unknown(raw));
        String head = t.get(0);
        switch (head) {
            case "all": {
                int added = StyleManager.unlockAllSkins(player);
                if (added > 0) {
                    SkinCommands.sendUnlockMessage(player,
                        Component.translatable("command.yggdrasil_origins.skin.notify_all", added), false);
                }
                return Result.ok(added);
            }
            case RANDOM_PIECE:
                return giveRandom(player, SkinCatalog.all(), false);
            case RANDOM_SET:
                return giveRandom(player, SkinCatalog.all(), true);
            case "legendary":
                if (t.size() == 2) {
                    return giveRandom(player, SkinCatalog.byRarity(SkinCatalog.Rarity.LEGENDARY), RANDOM_SET.equals(t.get(1)));
                }
                return giveRarity(player, SkinCatalog.Rarity.LEGENDARY);
            case "rarity":
                if (t.size() == 3) {
                    return giveRandom(player, SkinCatalog.byRarity(rarity(t.get(1))), RANDOM_SET.equals(t.get(2)));
                }
                return giveRarity(player, rarity(t.get(1)));
            case "origin": {
                String origin = SkinCatalog.originPathOf(t.get(1));
                if (SkinCatalog.forOrigin(origin).isEmpty()) return Result.fail(unknown(t.get(1)));
                int added = StyleManager.unlockOriginSkins(player, origin);
                if (added > 0) {
                    SkinCommands.sendUnlockMessage(player, Component.translatable(
                        "command.yggdrasil_origins.skin.notify_origin", SkinCommands.originName(origin), added), false);
                }
                return Result.ok(added);
            }
            case "current": {
                String origin = StyleManager.currentOriginPath(player);
                if (origin.isEmpty()) {
                    return Result.fail(Component.translatable("message.yggdrasil_origins.skin_scroll.no_origin"));
                }
                return giveFromOrigin(player, origin, t.get(1), t.size() > 2 ? t.get(2) : "full");
            }
            default: {
                Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
                if (direct.isPresent()) {
                    if (t.size() > 2) return Result.fail(unknown(raw));
                    return giveEntry(player, direct.get(), t.size() > 1 ? t.get(1) : "full");
                }
                String origin = SkinCatalog.originPathOf(head);
                if (t.size() < 2 || SkinCatalog.forOrigin(origin).isEmpty()) return Result.fail(unknown(raw));
                return giveFromOrigin(player, origin, t.get(1), t.size() > 2 ? t.get(2) : "full");
            }
        }
    }

    private static Result giveRarity(ServerPlayer player, SkinCatalog.Rarity rarity) {
        if (rarity == null) return Result.fail(unknown("rarity"));
        int added = 0;
        for (SkinCatalog.Entry entry : SkinCatalog.byRarity(rarity)) {
            if (StyleManager.unlockSkin(player, entry.id())) added++;
        }
        if (added > 0) {
            SkinCommands.sendUnlockMessage(player, Component.translatable(
                "command.yggdrasil_origins.skin.notify_rarity",
                Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor(), ChatFormatting.BOLD),
                added), rarity.isLegendary());
        }
        return Result.ok(added);
    }

    private static Result giveFromOrigin(ServerPlayer player, String origin, String selector, String mode) {
        if (RANDOM_PIECE.equals(selector)) return giveRandom(player, SkinCatalog.forOrigin(origin), false);
        if (RANDOM_SET.equals(selector)) return giveRandom(player, SkinCatalog.forOrigin(origin), true);
        Optional<SkinCatalog.Entry> entry = byOriginSelector(origin, selector);
        if (entry.isEmpty()) return Result.fail(unknown(origin + " " + selector));
        return giveEntry(player, entry.get(), mode);
    }

    /**
     * A random whole skin ({@code wholeSet}) or a random missing piece, picked among the skins of
     * {@code pool} the player does not fully own yet. Nothing left to give: unlocks nothing.
     */
    private static Result giveRandom(ServerPlayer player, Collection<SkinCatalog.Entry> pool, boolean wholeSet) {
        Set<String> owned = StyleManager.unlockedSkins(player);
        List<SkinCatalog.Entry> candidates = new ArrayList<>();
        for (SkinCatalog.Entry entry : pool) {
            boolean open = wholeSet
                ? !SkinUnlocks.hasFullSet(owned, entry.id())
                : !entry.isWholeSetOnly() && !SkinUnlocks.missingSlots(owned, entry.id()).isEmpty();
            if (open) candidates.add(entry);
        }
        if (candidates.isEmpty()) return Result.ok(0);
        return giveEntry(player, candidates.get(RNG.nextInt(candidates.size())), wholeSet ? "full" : "random");
    }

    static Optional<SkinCatalog.Entry> byOriginSelector(String origin, String selector) {
        if ("legendary".equals(selector)) return SkinCatalog.legendaryForOrigin(origin);
        try {
            return SkinCatalog.byOriginAndIndex(origin, Integer.parseInt(selector));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }

    private static Result giveEntry(ServerPlayer player, SkinCatalog.Entry entry, String rawMode) {
        String mode = rawMode == null ? "full" : rawMode;
        if ("full".equals(mode) || "set".equals(mode)) {
            if (!StyleManager.unlockSkin(player, entry.id())) return Result.ok(0);
            SkinCommands.notifyUnlock(player, entry);
            return Result.ok(1);
        }
        if (entry.isWholeSetOnly()) {
            return Result.fail(Component.translatable("message.yggdrasil_origins.skin_scroll.whole_only",
                Component.translatable(entry.translationKey())));
        }
        StyleManager.PieceGrantResult res;
        if ("next".equals(mode) || "piece".equals(mode)) {
            res = StyleManager.unlockNextPiece(player, entry.id());
        } else if ("random".equals(mode)) {
            res = StyleManager.unlockRandomPiece(player, entry.id());
        } else {
            CosmeticSlot slot = CosmeticSlot.parse(mode);
            if (slot == null || !entry.hasSlot(slot)) {
                return Result.fail(Component.translatable("message.yggdrasil_origins.skin_scroll.no_slot",
                    Component.translatable(entry.translationKey()), mode));
            }
            res = StyleManager.unlockSkinPiece(player, entry.id(), slot);
        }
        if (!res.granted() || res.slot() == null) return Result.ok(0);
        SkinCommands.notifyPieceUnlock(player, entry, res);
        return Result.ok(1);
    }

    private static Component unknown(String what) {
        return Component.translatable("message.yggdrasil_origins.skin_scroll.unknown", what);
    }

    // ---------------------------------------------------------------- describing (tooltips)

    /** A short line saying what the grant gives, for the scroll's tooltip (works on the client). */
    public static MutableComponent describe(String raw) {
        List<String> t = tokens(raw);
        if (shapeProblem(raw) != null) return Component.translatable("skin_grant.yggdrasil_origins.unknown", raw);
        String head = t.get(0);
        switch (head) {
            case "all":
                return Component.translatable("skin_grant.yggdrasil_origins.all");
            case RANDOM_PIECE:
                return Component.translatable("skin_grant.yggdrasil_origins.random_piece");
            case RANDOM_SET:
                return Component.translatable("skin_grant.yggdrasil_origins.random_set");
            case "legendary":
                if (t.size() == 2) return describeRandomOfRarity(SkinCatalog.Rarity.LEGENDARY, t.get(1));
                return Component.translatable("skin_grant.yggdrasil_origins.legendary");
            case "rarity": {
                SkinCatalog.Rarity rarity = rarity(t.get(1));
                if (t.size() == 3) return describeRandomOfRarity(rarity, t.get(2));
                return Component.translatable("skin_grant.yggdrasil_origins.rarity",
                    Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor()));
            }
            case "origin":
                return Component.translatable("skin_grant.yggdrasil_origins.origin_all",
                    SkinCommands.originName(t.get(1)));
            case "current":
                return describeFromOrigin(null, t.get(1), t.size() > 2 ? t.get(2) : "full");
            default: {
                Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
                if (direct.isPresent()) {
                    return withMode(entryName(direct.get()), t.size() > 1 ? t.get(1) : "full");
                }
                if (t.size() < 2) return Component.translatable("skin_grant.yggdrasil_origins.unknown", raw);
                return describeFromOrigin(SkinCatalog.originPathOf(head), t.get(1), t.size() > 2 ? t.get(2) : "full");
            }
        }
    }

    private static MutableComponent describeRandomOfRarity(SkinCatalog.Rarity rarity, String which) {
        return Component.translatable("skin_grant.yggdrasil_origins.rarity." + which,
            Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor()));
    }

    /** {@code origin == null}: the player's own origin ("current"). */
    private static MutableComponent describeFromOrigin(String origin, String selector, String mode) {
        String base = origin == null ? "skin_grant.yggdrasil_origins.current." : "skin_grant.yggdrasil_origins.of.";
        Object who = origin == null ? "" : SkinCommands.originName(origin);
        if (RANDOM_PIECE.equals(selector)) return Component.translatable(base + RANDOM_PIECE, who);
        if (RANDOM_SET.equals(selector)) return Component.translatable(base + RANDOM_SET, who);
        if (origin != null) {
            Optional<SkinCatalog.Entry> entry = byOriginSelector(origin, selector);
            if (entry.isPresent()) return withMode(entryName(entry.get()), mode);
        }
        MutableComponent set = "legendary".equals(selector)
            ? Component.translatable(base + "legendary", who)
            : Component.translatable(base + "set", selector, who);
        return withMode(set, mode);
    }

    private static MutableComponent entryName(SkinCatalog.Entry entry) {
        return Component.translatable(entry.translationKey()).withStyle(entry.rarity().chatColor());
    }

    private static MutableComponent withMode(MutableComponent set, String mode) {
        return switch (mode) {
            case "full", "set" -> Component.translatable("skin_grant.yggdrasil_origins.mode.full", set);
            case "next", "piece" -> Component.translatable("skin_grant.yggdrasil_origins.mode.next", set);
            case "random" -> Component.translatable("skin_grant.yggdrasil_origins.mode.random", set);
            default -> {
                CosmeticSlot slot = CosmeticSlot.parse(mode);
                yield slot == null
                    ? Component.translatable("skin_grant.yggdrasil_origins.unknown", mode)
                    : Component.translatable("skin_grant.yggdrasil_origins.mode.slot", set,
                        Component.translatable("gui.yggdrasil_origins.customise.zone." + slot.key()));
            }
        };
    }
}
