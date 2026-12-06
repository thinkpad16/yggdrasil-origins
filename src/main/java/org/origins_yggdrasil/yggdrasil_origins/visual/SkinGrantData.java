package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.util.ExtraCodecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What a Wardrobe Scroll gives: the item component {@code yggdrasil_origins:skin_grant}, the body
 * of the {@code yggdrasil_origins:set_skin_grant} loot function and what {@code /ygg skin scroll}
 * writes. The short form is a grant written like {@code /ygg skin give}:
 * <pre>yggdrasil_origins:skin_grant="dragonborn legendary"</pre>
 * The long form adds a weighted pool, filters and a fallback:
 * <pre>
 * yggdrasil_origins:skin_grant={pool:[{grant:"random_set",weight:3},{grant:"legendary random_piece"}],
 *     min_rarity:"rare", origins:["elf","dwarf"], exclude:["elf_03"], slots:["head"],
 *     only_missing:true, fallback:"random_piece"}
 * </pre>
 * Filters narrow every random pick ({@code rarity}, {@code min_rarity}, {@code max_rarity},
 * {@code origins}, {@code exclude} - skin or origin ids, {@code slots}, {@code whole_only});
 * {@code only_missing} (on by default) picks only what the player does not own yet, and when
 * nothing is left {@code fallback} is given instead. {@code bound_to} lets one player alone use it.
 * In SNBT every entry of a list must be of one sort, so a pool written in {@code /give} uses
 * {@code {grant:"..."}} for every entry; JSON (loot tables) may mix plain strings in.
 */
public record SkinGrantData(Optional<String> grant, List<Weighted> pool, Filter filter, boolean onlyMissing,
                            Optional<String> fallback, Optional<UUID> boundTo, Optional<String> boundName) {

    /** One choice of a pool: a grant and how likely it is against the others. */
    public record Weighted(String grant, int weight) {

        private static final Codec<Weighted> FULL = RecordCodecBuilder.create(instance -> instance.group(
            SkinGrant.CODEC.fieldOf("grant").forGetter(Weighted::grant),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("weight", 1).forGetter(Weighted::weight)
        ).apply(instance, Weighted::new));

        /** {@code {grant:"...", weight:3}} or just {@code "..."} (weight 1). */
        public static final Codec<Weighted> CODEC = Codec.withAlternative(FULL,
            SkinGrant.CODEC.xmap(grant -> new Weighted(grant, 1), Weighted::grant));
    }

    /** Narrows the skins a grant may pick from. Empty lists and absent values let everything through. */
    public record Filter(Optional<SkinCatalog.Rarity> rarity, Optional<SkinCatalog.Rarity> minRarity,
                         Optional<SkinCatalog.Rarity> maxRarity, List<String> origins, List<String> exclude,
                         List<CosmeticSlot> slots, Optional<Boolean> wholeOnly) {

        public static final Filter NONE = new Filter(Optional.empty(), Optional.empty(), Optional.empty(),
            List.of(), List.of(), List.of(), Optional.empty());

        public boolean isEmpty() {
            return rarity.isEmpty() && minRarity.isEmpty() && maxRarity.isEmpty() && origins.isEmpty()
                && exclude.isEmpty() && slots.isEmpty() && wholeOnly.isEmpty();
        }

        /** Whether a skin passes every filter. */
        public boolean accepts(SkinCatalog.Entry entry) {
            int tier = entry.rarity().tier();
            if (rarity.isPresent() && rarity.get() != entry.rarity()) return false;
            if (minRarity.isPresent() && tier < minRarity.get().tier()) return false;
            if (maxRarity.isPresent() && tier > maxRarity.get().tier()) return false;
            if (!origins.isEmpty() && origins.stream().noneMatch(o -> SkinCatalog.originPathOf(o).equals(entry.origin()))) {
                return false;
            }
            for (String excluded : exclude) {
                if (excluded.equalsIgnoreCase(entry.id())
                    || SkinCatalog.originPathOf(excluded).equals(entry.origin())) return false;
            }
            if (!slots.isEmpty() && slots.stream().noneMatch(entry::hasSlot)) return false;
            return wholeOnly.isEmpty() || wholeOnly.get() == SkinCatalog.isWholeSetOnly(entry.id());
        }

        /** The filters as the scroll's data names them, for logs: {@code rarity=epic origins=elf}. */
        public String summary() {
            List<String> parts = new ArrayList<>();
            rarity.ifPresent(r -> parts.add("rarity=" + r.key()));
            minRarity.ifPresent(r -> parts.add("min_rarity=" + r.key()));
            maxRarity.ifPresent(r -> parts.add("max_rarity=" + r.key()));
            if (!origins.isEmpty()) parts.add("origins=" + String.join(",", origins));
            if (!exclude.isEmpty()) parts.add("exclude=" + String.join(",", exclude));
            if (!slots.isEmpty()) parts.add("slots=" + String.join(",", slots.stream().map(CosmeticSlot::key).toList()));
            wholeOnly.ifPresent(whole -> parts.add("whole_only=" + whole));
            return String.join(" ", parts);
        }

        /** The slots a piece may be given in: all of the skin's, or those the filter names. */
        public List<CosmeticSlot> pieceSlots(SkinCatalog.Entry entry) {
            List<CosmeticSlot> out = new ArrayList<>();
            for (CosmeticSlot slot : CosmeticSlot.values()) {
                if (entry.hasSlot(slot) && (slots.isEmpty() || slots.contains(slot))) out.add(slot);
            }
            return out;
        }
    }

    private static final Codec<SkinCatalog.Rarity> RARITY = Codec.STRING.comapFlatMap(raw -> {
        SkinCatalog.Rarity rarity = SkinGrant.rarity(raw);
        if (rarity != null) return DataResult.success(rarity);
        String message = problem("unknown rarity '" + raw + "' (common, uncommon, rare, epic, legendary)");
        return DataResult.error(() -> message);
    }, SkinCatalog.Rarity::key);

    private static final Codec<CosmeticSlot> SLOT = Codec.STRING.comapFlatMap(raw -> {
        CosmeticSlot slot = CosmeticSlot.parse(raw);
        if (slot != null) return DataResult.success(slot);
        String message = problem("unknown slot '" + raw + "' (head, torso, back, right_arm, left_arm)");
        return DataResult.error(() -> message);
    }, CosmeticSlot::key);

    private static final Codec<List<String>> WORDS = listOrOne(Codec.STRING.xmap(
        raw -> raw.trim().toLowerCase(Locale.ROOT), raw -> raw));

    private static <T> Codec<List<T>> listOrOne(Codec<T> codec) {
        return Codec.withAlternative(codec.listOf(), codec.xmap(List::of, list -> list.get(0)));
    }

    // declared here, after the codecs it uses: nested classes must not reach back into this one
    // while it is still initialising
    private static final MapCodec<Filter> FILTER_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
        RARITY.optionalFieldOf("rarity").forGetter(Filter::rarity),
        RARITY.optionalFieldOf("min_rarity").forGetter(Filter::minRarity),
        RARITY.optionalFieldOf("max_rarity").forGetter(Filter::maxRarity),
        WORDS.optionalFieldOf("origins", List.of()).forGetter(Filter::origins),
        WORDS.optionalFieldOf("exclude", List.of()).forGetter(Filter::exclude),
        listOrOne(SLOT).optionalFieldOf("slots", List.of()).forGetter(Filter::slots),
        Codec.BOOL.optionalFieldOf("whole_only").forGetter(Filter::wholeOnly)
    ).apply(instance, Filter::new));

    /** The long form, with every field inline: also the body of the loot function. */
    public static final MapCodec<SkinGrantData> MAP_CODEC = RecordCodecBuilder.<SkinGrantData>mapCodec(instance -> instance.group(
        SkinGrant.CODEC.optionalFieldOf("grant").forGetter(SkinGrantData::grant),
        Weighted.CODEC.listOf().optionalFieldOf("pool", List.of()).forGetter(SkinGrantData::pool),
        FILTER_CODEC.forGetter(SkinGrantData::filter),
        Codec.BOOL.optionalFieldOf("only_missing", true).forGetter(SkinGrantData::onlyMissing),
        SkinGrant.CODEC.optionalFieldOf("fallback").forGetter(SkinGrantData::fallback),
        UUIDUtil.CODEC.optionalFieldOf("bound_to").forGetter(SkinGrantData::boundTo),
        Codec.STRING.optionalFieldOf("bound_name").forGetter(SkinGrantData::boundName)
    ).apply(instance, SkinGrantData::new)).validate(SkinGrantData::validate);

    /** The item component: the short form (a plain grant) or the long one. */
    public static final Codec<SkinGrantData> CODEC = Codec.either(SkinGrant.CODEC, MAP_CODEC.codec()).xmap(
        either -> either.map(SkinGrantData::of, data -> data),
        data -> data.isPlain() ? Either.left(data.grant().orElseThrow()) : Either.right(data));

    public SkinGrantData {
        grant = grant.map(SkinGrant::normalize);
        pool = List.copyOf(pool);
        fallback = fallback.map(SkinGrant::normalize);
    }

    /** A scroll that gives exactly {@code grant}, like the command does. */
    public static SkinGrantData of(String grant) {
        return new SkinGrantData(Optional.of(SkinGrant.normalize(grant)), List.of(), Filter.NONE, true,
            Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Just a grant, nothing else: written back as a plain string. */
    public boolean isPlain() {
        return grant.isPresent() && pool.isEmpty() && filter.isEmpty() && onlyMissing
            && fallback.isEmpty() && boundTo.isEmpty();
    }

    public SkinGrantData withGrant(String concrete) {
        return new SkinGrantData(Optional.of(SkinGrant.normalize(concrete)), List.of(), Filter.NONE, onlyMissing,
            fallback, boundTo, boundName);
    }

    /** The same scroll for one concrete grant, with nothing random or optional left: what a reveal writes. */
    public SkinGrantData revealed(String concrete) {
        return new SkinGrantData(Optional.of(SkinGrant.normalize(concrete)), List.of(), Filter.NONE, true,
            Optional.empty(), boundTo, boundName);
    }

    public SkinGrantData boundTo(UUID player, String name) {
        return new SkinGrantData(grant, pool, filter, onlyMissing, fallback, Optional.of(player), Optional.of(name));
    }

    /** What sort of scroll this is, for its name and look. */
    public SkinGrant.Kind kind() {
        if (grant.isPresent()) return SkinGrant.kind(grant.get());
        SkinGrant.Kind shared = null;
        for (Weighted choice : pool) {
            SkinGrant.Kind kind = SkinGrant.kind(choice.grant());
            if (kind == SkinGrant.Kind.PIECE) kind = SkinGrant.Kind.RANDOM_PIECE;
            if (kind == SkinGrant.Kind.SET) kind = SkinGrant.Kind.RANDOM_SET;
            if (shared == null) shared = kind;
            else if (shared != kind) return SkinGrant.Kind.RANDOM_SET;
        }
        return shared;
    }

    /**
     * Whether what the scroll gives is picked at random when it is read: a pool with more than one
     * choice, or a grant that picks a random skin or piece ({@code random_set}, {@code random_piece},
     * {@code <skin> random}). A scroll whose random part was fixed when it dropped
     * ({@code resolve: on_drop}) names one skin and is not random any more. Needs no catalog.
     */
    public boolean isRandom() {
        if (pool.size() > 1) return true;
        List<String> grants = grant.isPresent() ? List.of(grant.get()) : pool.stream().map(Weighted::grant).toList();
        for (String one : grants) {
            SkinGrant.Kind kind = SkinGrant.kind(one);
            if (kind == SkinGrant.Kind.RANDOM_PIECE || kind == SkinGrant.Kind.RANDOM_SET) return true;
        }
        return false;
    }

    /** The rarity the scroll is about (its name takes that colour), or null. */
    public SkinCatalog.Rarity rarity() {
        if (filter.rarity().isPresent()) return filter.rarity().get();
        SkinCatalog.Rarity of = grant.map(SkinGrant::rarityOf).orElse(null);
        if (of != null) return of;
        return filter.minRarity().orElse(null);
    }

    /** One line for logs: the grant or the pool, with the filters that were set. */
    public String summary() {
        StringBuilder out = new StringBuilder();
        if (grant.isPresent()) out.append('"').append(grant.get()).append('"');
        if (!pool.isEmpty()) {
            out.append("pool[");
            for (int i = 0; i < pool.size(); i++) {
                if (i > 0) out.append(", ");
                out.append(pool.get(i).grant()).append(" x").append(pool.get(i).weight());
            }
            out.append(']');
        }
        if (!filter.isEmpty()) out.append(' ').append(filter.summary());
        if (!onlyMissing) out.append(" only_missing=false");
        fallback.ifPresent(f -> out.append(" fallback=\"").append(f).append('"'));
        boundName.ifPresent(name -> out.append(" bound_to=").append(name));
        return out.toString();
    }

    /**
     * Everything that decides what the scroll gives, in one fixed spelling: scroll seals sign it
     * ({@code ScrollLedger}). Never change this format - every seal made so far would stop
     * matching its scroll. A new field gets appended only when it is set.
     */
    public String canonical() {
        StringBuilder out = new StringBuilder();
        out.append("g=").append(grant.orElse("-"));
        out.append("|p=");
        for (int i = 0; i < pool.size(); i++) {
            if (i > 0) out.append(',');
            out.append(pool.get(i).grant()).append('*').append(pool.get(i).weight());
        }
        out.append("|r=").append(filter.rarity().map(SkinCatalog.Rarity::key).orElse("-"));
        out.append("|lo=").append(filter.minRarity().map(SkinCatalog.Rarity::key).orElse("-"));
        out.append("|hi=").append(filter.maxRarity().map(SkinCatalog.Rarity::key).orElse("-"));
        out.append("|o=").append(String.join(",", filter.origins()));
        out.append("|x=").append(String.join(",", filter.exclude()));
        out.append("|s=").append(String.join(",", filter.slots().stream().map(CosmeticSlot::key).toList()));
        out.append("|w=").append(filter.wholeOnly().map(String::valueOf).orElse("-"));
        out.append("|m=").append(onlyMissing ? '1' : '0');
        out.append("|f=").append(fallback.orElse("-"));
        out.append("|b=").append(boundTo.map(UUID::toString).orElse("-"));
        return out.toString();
    }

    private static DataResult<SkinGrantData> validate(SkinGrantData data) {
        String message = null;
        Filter filter = data.filter();
        if (data.grant().isEmpty() && data.pool().isEmpty()) {
            message = "a skin grant needs \"grant\" or \"pool\"";
        } else if (data.grant().isPresent() && !data.pool().isEmpty()) {
            message = "a skin grant takes \"grant\" or \"pool\", not both";
        } else if (filter.minRarity().isPresent() && filter.maxRarity().isPresent()
            && filter.minRarity().get().tier() > filter.maxRarity().get().tier()) {
            message = "min_rarity " + filter.minRarity().get().key()
                + " is above max_rarity " + filter.maxRarity().get().key();
        }
        if (message == null) return DataResult.success(data);
        String recorded = problem(message);
        return DataResult.error(() -> recorded);
    }

    // ---------------------------------------------------------------- problems for /ygg doctor

    private static final Set<String> PROBLEMS = Collections.synchronizedSet(new LinkedHashSet<>());
    private static final int PROBLEMS_KEPT = 20;

    /** Records a problem met while reading skin grants (loot tables, /give), for /ygg doctor. */
    static String problem(String message) {
        synchronized (PROBLEMS) {
            if (PROBLEMS.size() < PROBLEMS_KEPT) PROBLEMS.add(message);
        }
        return message;
    }

    /** Problems met while reading skin grants since the last reload. */
    public static List<String> problems() {
        synchronized (PROBLEMS) {
            return List.copyOf(PROBLEMS);
        }
    }

    public static void clearProblems() {
        PROBLEMS.clear();
    }
}
