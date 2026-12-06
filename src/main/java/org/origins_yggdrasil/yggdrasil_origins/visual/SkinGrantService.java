package org.origins_yggdrasil.yggdrasil_origins.visual;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One way to give what a {@link SkinGrantData} names, shared by the Wardrobe Scroll, the
 * {@code set_skin_grant} loot function and {@code /ygg skin}: pool, filters, {@code only_missing}
 * and {@code fallback} work the same wherever the grant comes from. Every use is written to the
 * skin audit log ({@code yggdrasil_skins/skins.log}).
 * <p>
 * A grant is first turned into a plan - plain grants for single skins ("elf_03", "elf_03 head") -
 * and the plan is then given through {@link SkinGrant#apply}, so the player hears about each
 * unlock exactly as with the command.
 */
public final class SkinGrantService {

    private SkinGrantService() {
    }

    /**
     * How a grant picks: every skin it names ({@code all}, {@code origin elf}, {@code legendary}),
     * one whole skin at random, one piece at random, or the one skin it names.
     */
    public enum Unit { EVERY, ONE_SET, ONE_PIECE, EXACT }

    private record Selection(List<SkinCatalog.Entry> entries, Unit unit, String mode) {
    }

    /**
     * What one grant can give, worked out like {@link #plan} but without a server, for the scroll's
     * tooltip. {@code skins}: what it picks from once the filters are applied (for {@code EXACT} the
     * named skin, or nothing); {@code named}: how many skins the grant names before the filters;
     * {@code slots}: for {@code EXACT}, the pieces it may give; {@code choices}: how many different
     * things can come out (skins, or pieces for {@code ONE_PIECE} and piece modes); {@code fresh}: how
     * many of those the reader does not own yet, -1 when that is not known.
     */
    public record Preview(Unit unit, String mode, List<SkinCatalog.Entry> skins, int named,
                          List<CosmeticSlot> slots, int choices, int fresh) {
    }

    /**
     * Gives the player what the data names. {@code via} says where it came from (scroll, loot,
     * command) for the log. Nothing new and no fallback: {@code unlocked} is 0 and nothing changes.
     */
    public static SkinGrant.Result use(ServerPlayer player, SkinGrantData data, String via) {
        if (data.boundTo().isPresent() && !data.boundTo().get().equals(player.getUUID())) {
            return new SkinGrant.Result(0, Component.translatable("message.yggdrasil_origins.skin_scroll.bound_other",
                data.boundName().orElse("?")));
        }
        List<String> plan = plan(player, data, player.getRandom());
        int unlocked = 0;
        Component problem = null;
        List<String> applied = new ArrayList<>();
        if (plan == null) {
            // only "current" grants cannot be planned for a player: SkinGrant says why
            plan = data.grant().map(List::of).orElse(List.of());
        }
        for (String grant : plan) {
            SkinGrant.Result result = SkinGrant.apply(player, grant);
            applied.add(grant);
            unlocked += result.unlocked();
            if (result.problem() != null && problem == null) problem = result.problem();
        }
        if (unlocked == 0 && data.fallback().isPresent()) {
            SkinGrant.Result result = SkinGrant.apply(player, data.fallback().get());
            applied.add("fallback " + data.fallback().get());
            unlocked = result.unlocked();
            problem = result.problem();
        }
        SkinStorage.logEvent("GRANT_" + via.toUpperCase(java.util.Locale.ROOT),
            player.getGameProfile().getName() + " (" + player.getUUID() + ") " + data.summary()
                + " -> " + (applied.isEmpty() ? "nothing to pick" : String.join(" + ", applied))
                + " unlocked=" + unlocked + (problem == null ? "" : " problem=" + problem.getString()),
            false);
        return unlocked > 0 ? new SkinGrant.Result(unlocked, null) : new SkinGrant.Result(0, problem);
    }

    /**
     * Fixes the random parts at the moment loot is rolled ({@code resolve: on_drop}): the scroll then
     * names one skin, and its tooltip says which. {@code player} may be null (a chest nobody opened
     * yet); then ownership is not looked at. A grant that cannot be fixed yet ("current" with
     * nobody to ask) or that names several skins stays as it is.
     */
    public static SkinGrantData resolveNow(SkinGrantData data, ServerPlayer player, RandomSource random) {
        if (data.isPlain() && SkinGrant.kind(data.grant().get()) != SkinGrant.Kind.RANDOM_PIECE
            && SkinGrant.kind(data.grant().get()) != SkinGrant.Kind.RANDOM_SET) {
            return data;
        }
        List<String> plan = plan(player, data, random);
        if (plan == null || plan.size() > 1) return data;
        if (plan.isEmpty()) return data.fallback().map(data::withGrant).orElse(data);
        return data.withGrant(plan.get(0));
    }

    /**
     * The plain grants to give, in order. null when the grant needs a player it does not have
     * ("current" without one, or without an origin); empty when nothing passes the filters or
     * everything that does is already owned.
     */
    public static List<String> plan(ServerPlayer player, SkinGrantData data, RandomSource random) {
        Set<String> owned = player == null ? null : StyleManager.unlockedSkins(player);
        String origin = player == null ? null : StyleManager.currentOriginPath(player);
        boolean onlyMissing = data.onlyMissing();
        if (data.grant().isPresent()) {
            // a plain grant is given as it is: SkinGrant already picks only what is missing
            if (data.filter().isEmpty() && onlyMissing) return List.of(data.grant().get());
            return concrete(origin, owned, data.grant().get(), data.filter(), onlyMissing, random);
        }
        List<List<String>> options = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        int total = 0;
        boolean unresolved = false;
        for (SkinGrantData.Weighted choice : data.pool()) {
            List<String> sub = concrete(origin, owned, choice.grant(), data.filter(), onlyMissing, random);
            if (sub == null) {
                unresolved = true;
                continue;
            }
            if (sub.isEmpty()) continue;
            options.add(sub);
            weights.add(choice.weight());
            total += choice.weight();
        }
        if (options.isEmpty()) return unresolved ? null : List.of();
        int roll = random.nextInt(total);
        for (int i = 0; i < options.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) return options.get(i);
        }
        return options.get(options.size() - 1);
    }

    /**
     * What opening a random scroll turns it into: like {@link #plan}, but a plain random grant
     * ("random_set", "lisovyk random_piece", ...) is rolled here too, so every result names one
     * skin or one piece of it. null and empty mean what they mean for {@link #plan}.
     */
    public static List<String> reveal(ServerPlayer player, SkinGrantData data, RandomSource random) {
        if (data.grant().isEmpty()) return plan(player, data, random);
        Set<String> owned = player == null ? null : StyleManager.unlockedSkins(player);
        String origin = player == null ? null : StyleManager.currentOriginPath(player);
        return concrete(origin, owned, data.grant().get(), data.filter(), data.onlyMissing(), random);
    }

    private static List<String> concrete(String origin, Set<String> owned, String grant,
                                         SkinGrantData.Filter filter, boolean onlyMissing, RandomSource random) {
        Selection selection = select(origin, grant);
        if (selection == null) return null;
        List<SkinCatalog.Entry> entries = new ArrayList<>();
        for (SkinCatalog.Entry entry : selection.entries()) {
            if (filter.accepts(entry)) entries.add(entry);
        }
        boolean checkOwned = onlyMissing && owned != null;
        switch (selection.unit()) {
            case EVERY: {
                List<String> out = new ArrayList<>();
                for (SkinCatalog.Entry entry : entries) {
                    if (!checkOwned || !SkinUnlocks.hasFullSet(owned, entry.id())) out.add(entry.id());
                }
                return out;
            }
            case ONE_SET: {
                List<SkinCatalog.Entry> open = new ArrayList<>();
                for (SkinCatalog.Entry entry : entries) {
                    if (!checkOwned || !SkinUnlocks.hasFullSet(owned, entry.id())) open.add(entry);
                }
                return open.isEmpty() ? List.of() : List.of(open.get(random.nextInt(open.size())).id());
            }
            case ONE_PIECE: {
                List<String> open = new ArrayList<>();
                for (SkinCatalog.Entry entry : entries) {
                    if (SkinCatalog.isWholeSetOnly(entry.id())) continue;
                    for (CosmeticSlot slot : openSlots(entry, filter, owned, checkOwned)) {
                        open.add(entry.id() + " " + slot.key());
                    }
                }
                return open.isEmpty() ? List.of() : List.of(open.get(random.nextInt(open.size())));
            }
            case EXACT:
            default: {
                if (entries.isEmpty()) return List.of();
                SkinCatalog.Entry entry = entries.get(0);
                String mode = selection.mode();
                if ("full".equals(mode) || "set".equals(mode)) {
                    return checkOwned && SkinUnlocks.hasFullSet(owned, entry.id()) ? List.of() : List.of(entry.id());
                }
                // a skin sold only whole: SkinGrant says so in its own words
                if (SkinCatalog.isWholeSetOnly(entry.id())) return List.of(entry.id() + " " + mode);
                if ("next".equals(mode) || "piece".equals(mode) || "random".equals(mode)) {
                    List<CosmeticSlot> open = openSlots(entry, filter, owned, checkOwned);
                    if (open.isEmpty()) return List.of();
                    CosmeticSlot slot = "random".equals(mode) ? open.get(random.nextInt(open.size())) : open.get(0);
                    return List.of(entry.id() + " " + slot.key());
                }
                CosmeticSlot slot = CosmeticSlot.parse(mode);
                if (slot == null || !filter.pieceSlots(entry).contains(slot)) return List.of();
                if (checkOwned && SkinUnlocks.hasSlot(owned, entry.id(), slot)) return List.of();
                return List.of(entry.id() + " " + slot.key());
            }
        }
    }

    private static List<CosmeticSlot> openSlots(SkinCatalog.Entry entry, SkinGrantData.Filter filter,
                                                Set<String> owned, boolean checkOwned) {
        List<CosmeticSlot> slots = filter.pieceSlots(entry);
        if (!checkOwned) return slots;
        EnumSet<CosmeticSlot> missing = SkinUnlocks.missingSlots(owned, entry.id());
        slots.removeIf(slot -> !missing.contains(slot));
        return slots;
    }

    /**
     * What one grant of a scroll can give, for its tooltip (works on the client with the synced
     * catalog). {@code currentOrigin}: the reader's origin path, {@code ""} or null when there is
     * none or it is not known; {@code owned}: the reader's unlocked skins, or null when not known.
     * null for a "current" grant without an origin to work with.
     */
    public static Preview preview(String grant, SkinGrantData.Filter filter, String currentOrigin, Set<String> owned) {
        Selection selection = select(currentOrigin, grant);
        if (selection == null) return null;
        List<SkinCatalog.Entry> entries = new ArrayList<>();
        for (SkinCatalog.Entry entry : selection.entries()) {
            if (filter.accepts(entry)) entries.add(entry);
        }
        int named = selection.entries().size();
        boolean known = owned != null;
        switch (selection.unit()) {
            case EVERY:
            case ONE_SET: {
                int fresh = 0;
                for (SkinCatalog.Entry entry : entries) {
                    if (known && !SkinUnlocks.hasFullSet(owned, entry.id())) fresh++;
                }
                return new Preview(selection.unit(), "full", entries, named, List.of(), entries.size(),
                    known ? fresh : -1);
            }
            case ONE_PIECE: {
                List<SkinCatalog.Entry> split = new ArrayList<>();
                int choices = 0;
                int fresh = 0;
                for (SkinCatalog.Entry entry : entries) {
                    if (SkinCatalog.isWholeSetOnly(entry.id())) continue;
                    List<CosmeticSlot> slots = filter.pieceSlots(entry);
                    if (slots.isEmpty()) continue;
                    split.add(entry);
                    choices += slots.size();
                    if (known) fresh += openSlots(entry, filter, owned, true).size();
                }
                return new Preview(Unit.ONE_PIECE, "random", split, named, List.of(), choices, known ? fresh : -1);
            }
            case EXACT:
            default: {
                String mode = selection.mode();
                if (entries.isEmpty()) return new Preview(Unit.EXACT, mode, List.of(), named, List.of(), 0, -1);
                SkinCatalog.Entry entry = entries.get(0);
                List<SkinCatalog.Entry> one = List.of(entry);
                if ("full".equals(mode) || "set".equals(mode)) {
                    return new Preview(Unit.EXACT, "full", one, named, filter.pieceSlots(entry), 1,
                        known ? (SkinUnlocks.hasFullSet(owned, entry.id()) ? 0 : 1) : -1);
                }
                if (SkinCatalog.isWholeSetOnly(entry.id())) {
                    return new Preview(Unit.EXACT, mode, one, named, List.of(), 0, -1);
                }
                List<CosmeticSlot> slots;
                if ("next".equals(mode) || "piece".equals(mode) || "random".equals(mode)) {
                    slots = filter.pieceSlots(entry);
                } else {
                    CosmeticSlot slot = CosmeticSlot.parse(mode);
                    slots = slot != null && filter.pieceSlots(entry).contains(slot) ? List.of(slot) : List.of();
                }
                int fresh = 0;
                if (known) {
                    for (CosmeticSlot slot : slots) {
                        if (!SkinUnlocks.hasSlot(owned, entry.id(), slot)) fresh++;
                    }
                }
                return new Preview(Unit.EXACT, mode, one, named, slots, slots.size(), known ? fresh : -1);
            }
        }
    }

    /**
     * What a plain grant picks from: the same reading as {@link SkinGrant#apply}. {@code origin} is
     * the reader's origin path for "current" grants; null or empty: those cannot be read (null back).
     */
    private static Selection select(String origin, String raw) {
        if (SkinGrant.shapeProblem(raw) != null) return new Selection(List.of(), Unit.EVERY, "full");
        List<String> t = SkinGrant.tokens(raw);
        String head = t.get(0);
        switch (head) {
            case "all":
                return new Selection(SkinCatalog.all(), Unit.EVERY, "full");
            case SkinGrant.RANDOM_PIECE:
                return new Selection(SkinCatalog.all(), Unit.ONE_PIECE, "random");
            case SkinGrant.RANDOM_SET:
                return new Selection(SkinCatalog.all(), Unit.ONE_SET, "full");
            case "legendary":
                return ofTier(SkinCatalog.Rarity.LEGENDARY, t.size() == 2 ? t.get(1) : null);
            case "rarity": {
                SkinCatalog.Rarity rarity = SkinGrant.rarity(t.get(1));
                if (rarity == null) return new Selection(List.of(), Unit.EVERY, "full");
                return ofTier(rarity, t.size() == 3 ? t.get(2) : null);
            }
            case "origin":
                return new Selection(SkinCatalog.forOrigin(SkinCatalog.originPathOf(t.get(1))), Unit.EVERY, "full");
            case "current": {
                if (origin == null || origin.isEmpty()) return null;
                return inOrigin(origin, t.get(1), t.size() > 2 ? t.get(2) : "full");
            }
            default: {
                Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(head);
                if (direct.isPresent()) {
                    return new Selection(List.of(direct.get()), Unit.EXACT, t.size() > 1 ? t.get(1) : "full");
                }
                // one skin the catalog does not know: nothing to give, and the tooltip can say so
                if (t.size() < 2) return new Selection(List.of(), Unit.EXACT, "full");
                return inOrigin(SkinCatalog.originPathOf(head), t.get(1), t.size() > 2 ? t.get(2) : "full");
            }
        }
    }

    private static Selection ofTier(SkinCatalog.Rarity rarity, String random) {
        List<SkinCatalog.Entry> pool = SkinCatalog.byRarity(rarity);
        if (SkinGrant.RANDOM_PIECE.equals(random)) return new Selection(pool, Unit.ONE_PIECE, "random");
        if (SkinGrant.RANDOM_SET.equals(random)) return new Selection(pool, Unit.ONE_SET, "full");
        return new Selection(pool, Unit.EVERY, "full");
    }

    private static Selection inOrigin(String origin, String selector, String mode) {
        List<SkinCatalog.Entry> pool = SkinCatalog.forOrigin(origin);
        if (SkinGrant.RANDOM_PIECE.equals(selector)) return new Selection(pool, Unit.ONE_PIECE, "random");
        if (SkinGrant.RANDOM_SET.equals(selector)) return new Selection(pool, Unit.ONE_SET, "full");
        return SkinGrant.byOriginSelector(origin, selector)
            .map(entry -> new Selection(List.of(entry), Unit.EXACT, mode))
            .orElse(new Selection(List.of(), Unit.EXACT, mode));
    }
}
