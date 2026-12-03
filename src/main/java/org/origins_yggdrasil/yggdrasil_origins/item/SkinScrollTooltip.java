package org.origins_yggdrasil.yggdrasil_origins.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCommands;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The Wardrobe Scroll's tooltip: first whether it is random or always gives the same, then what it
 * gives in detail - the skin's name, origin, rarity and pieces for a named skin, or how many skins
 * or pieces a random grant picks from (and which ones), and how much of that the reader still lacks.
 * The counts come from {@link SkinGrantService#preview}, the same reading the server uses when the
 * scroll is read.
 * <p>
 * What the reader owns and which origin they have is known only on the client; the client sets
 * {@link #reader} when it starts. Without it (or before the first sync) those lines are left out.
 */
public final class SkinScrollTooltip {

    /** What the tooltip may ask about the player reading it. Set by the client. */
    public interface Reader {
        /** The reader's origin path ({@code "elf"}), {@code ""} when none is chosen. */
        String originPath();

        /** The reader's unlocked skins and pieces, or null before the first sync. */
        Set<String> owned();

        /** Whether the full lists should be shown (Shift held). */
        boolean showAll();
    }

    public static volatile Reader reader;

    private static final String KEY = "item.yggdrasil_origins.skin_scroll.";
    private static final String INDENT = "   ";
    /** Skins named without Shift: under a plain grant, and under each choice of a pool. */
    private static final int LISTED = 5;
    private static final int LISTED_IN_POOL = 3;

    private SkinScrollTooltip() {
    }

    public static void append(SkinGrantData data, List<Component> tooltip) {
        Reader who = reader;
        String origin = who == null ? null : who.originPath();
        Set<String> owned = who == null ? null : who.owned();
        boolean showAll = who != null && who.showAll();
        boolean[] cut = {false};

        tooltip.add(Component.translatable(KEY + (data.isRandom() ? "random" : "fixed"))
            .withStyle(data.isRandom() ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GREEN));
        tooltip.add(Component.translatable(KEY + "use").withStyle(ChatFormatting.GRAY));
        if (data.grant().isPresent()) {
            String grant = data.grant().get();
            tooltip.add(Component.literal(" ").append(SkinGrant.describe(grant)).withStyle(ChatFormatting.YELLOW));
            details(grant, data, origin, owned, showAll ? Integer.MAX_VALUE : LISTED, tooltip, cut);
        } else {
            tooltip.add(Component.translatable(KEY + "one_of").withStyle(ChatFormatting.GRAY));
            int total = data.pool().stream().mapToInt(SkinGrantData.Weighted::weight).sum();
            for (SkinGrantData.Weighted choice : data.pool()) {
                MutableComponent line = Component.literal(" • ").append(SkinGrant.describe(choice.grant()));
                if (data.pool().size() > 1) {
                    line.append(Component.literal(" (" + Math.round(100.0 * choice.weight() / total) + "%)"));
                }
                tooltip.add(line.withStyle(ChatFormatting.YELLOW));
                SkinGrantService.Preview preview =
                    details(choice.grant(), data, origin, owned, showAll ? Integer.MAX_VALUE : LISTED_IN_POOL, tooltip, cut);
                // a choice with nothing to give is passed over when the scroll is read (a skin sold only
                // whole asked for as a piece is not: it is picked and then refuses, as its red line says)
                boolean refuses = preview != null && preview.unit() == SkinGrantService.Unit.EXACT
                    && !preview.skins().isEmpty() && !"full".equals(preview.mode())
                    && preview.skins().get(0).isWholeSetOnly();
                boolean empty = preview != null && !refuses
                    && (preview.choices() == 0 || data.onlyMissing() && preview.fresh() == 0);
                if (empty && data.pool().size() > 1) tooltip.add(line("detail.skipped", ChatFormatting.DARK_GRAY));
            }
        }
        filters(data, tooltip);
        data.fallback().ifPresent(fallback -> tooltip.add(Component.translatable(KEY + "fallback",
            SkinGrant.describe(fallback)).withStyle(ChatFormatting.GRAY)));
        data.boundName().ifPresent(name -> tooltip.add(Component.translatable(KEY + "bound", name)
            .withStyle(ChatFormatting.DARK_AQUA)));
        if (cut[0]) tooltip.add(Component.translatable(KEY + "detail.shift").withStyle(ChatFormatting.DARK_GRAY));
    }

    // ---------------------------------------------------------------- one grant

    /** The lines under one grant; gives back what {@link SkinGrantService#preview} saw, or null. */
    private static SkinGrantService.Preview details(String grant, SkinGrantData data, String origin, Set<String> owned,
                                                    int listed, List<Component> out, boolean[] cut) {
        boolean current = "current".equals(firstWord(grant));
        if (current) {
            if (origin == null) return null;
            if (origin.isEmpty()) {
                out.add(line("detail.no_origin", ChatFormatting.RED));
                return null;
            }
            out.add(line("detail.current", ChatFormatting.GRAY, SkinCommands.originName(origin)));
        }
        SkinGrantService.Preview preview = SkinGrantService.preview(grant, data.filter(), origin, owned);
        if (preview == null) return null;
        switch (preview.unit()) {
            case EXACT -> exact(preview, data, owned, out);
            case EVERY -> {
                if (preview.skins().isEmpty()) {
                    out.add(line("detail.none", ChatFormatting.RED));
                    return preview;
                }
                out.add(line("detail.collection", ChatFormatting.GRAY, preview.choices()));
                list(preview.skins(), owned, listed, out, cut);
                fresh(preview, data, out);
            }
            case ONE_SET -> {
                if (preview.skins().isEmpty()) {
                    out.add(line("detail.none", ChatFormatting.RED));
                    return preview;
                }
                out.add(line("detail.sets", ChatFormatting.GRAY, preview.choices()));
                list(preview.skins(), owned, listed, out, cut);
                fresh(preview, data, out);
            }
            case ONE_PIECE -> {
                if (preview.choices() == 0) {
                    out.add(line("detail.none", ChatFormatting.RED));
                    return preview;
                }
                out.add(line("detail.pieces_pool", ChatFormatting.GRAY, preview.choices(), preview.skins().size()));
                list(preview.skins(), owned, listed, out, cut);
                fresh(preview, data, out);
            }
        }
        return preview;
    }

    /** A grant that names one skin: what it is, which of its pieces, and what the reader has of it. */
    private static void exact(SkinGrantService.Preview preview, SkinGrantData data, Set<String> owned,
                              List<Component> out) {
        if (preview.skins().isEmpty()) {
            out.add(line(preview.named() == 0 ? "detail.missing" : "detail.filtered", ChatFormatting.RED));
            return;
        }
        SkinCatalog.Entry entry = preview.skins().get(0);
        out.add(line("detail.skin", ChatFormatting.GRAY, SkinCommands.originName(entry.origin()), rarityName(entry.rarity())));
        String mode = preview.mode();
        boolean whole = "full".equals(mode);
        if (whole) {
            List<CosmeticSlot> all = new ArrayList<>(entry.slots());
            out.add(line("detail.pieces", ChatFormatting.GRAY, all.size(), slotList(all)));
            if (entry.isWholeSetOnly()) out.add(line("detail.whole_only", ChatFormatting.GRAY));
            if (owned != null) {
                int have = SkinUnlocks.ownedSlots(owned, entry.id()).size();
                if (SkinUnlocks.hasFullSet(owned, entry.id())) {
                    out.add(line("detail.owned_all", ChatFormatting.GOLD));
                } else if (have > 0) {
                    out.add(line("detail.owned_some", ChatFormatting.GRAY, have, entry.slotCount()));
                }
            }
            return;
        }
        if (entry.isWholeSetOnly()) {
            out.add(line("detail.whole_only_piece", ChatFormatting.RED));
            return;
        }
        if (preview.slots().isEmpty()) {
            out.add(line("detail.no_slot", ChatFormatting.RED));
            return;
        }
        boolean inOrder = "next".equals(mode) || "piece".equals(mode);
        if (inOrder) {
            List<CosmeticSlot> open = owned == null ? List.of() : preview.slots().stream()
                .filter(slot -> !SkinUnlocks.hasSlot(owned, entry.id(), slot)).toList();
            if (owned != null && !open.isEmpty()) {
                out.add(line("detail.next", ChatFormatting.GRAY, slotName(open.get(0)), slotList(preview.slots())));
            } else {
                out.add(line("detail.order", ChatFormatting.GRAY, slotList(preview.slots())));
            }
        } else if ("random".equals(mode)) {
            out.add(line("detail.piece_of", ChatFormatting.GRAY, slotList(preview.slots())));
        }
        if (preview.fresh() == 0) {
            out.add(line(preview.choices() == 1 ? "detail.owned_piece" : "detail.owned_all",
                data.onlyMissing() ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        } else if (preview.fresh() > 0 && preview.choices() > 1) {
            out.add(line("detail.fresh_pieces", ChatFormatting.GRAY, preview.fresh(), preview.choices()));
        }
    }

    /** "New for you: 3 of 5", or that nothing new is left. Only when the reader's skins are known. */
    private static void fresh(SkinGrantService.Preview preview, SkinGrantData data, List<Component> out) {
        if (preview.fresh() < 0) return;
        if (preview.fresh() == 0) {
            out.add(line("detail.all_owned", data.onlyMissing() ? ChatFormatting.GOLD : ChatFormatting.GRAY));
            return;
        }
        String key = preview.unit() == SkinGrantService.Unit.ONE_PIECE ? "detail.fresh_pieces" : "detail.fresh";
        out.add(line(key, ChatFormatting.GRAY, preview.fresh(), preview.choices()));
    }

    /** The skins by name, in their rarity colour, with origin and rarity; owned ones are ticked. */
    private static void list(List<SkinCatalog.Entry> skins, Set<String> owned, int listed, List<Component> out,
                             boolean[] cut) {
        int shown = Math.min(listed, skins.size());
        for (int i = 0; i < shown; i++) {
            SkinCatalog.Entry entry = skins.get(i);
            MutableComponent name = Component.translatable(entry.translationKey()).withStyle(entry.rarity().chatColor());
            MutableComponent row = Component.literal(INDENT + "• ").withStyle(ChatFormatting.GRAY)
                .append(Component.translatable(KEY + "detail.entry", name,
                    SkinCommands.originName(entry.origin()), rarityName(entry.rarity())).withStyle(ChatFormatting.GRAY));
            if (owned != null && SkinUnlocks.hasFullSet(owned, entry.id())) {
                row.append(Component.literal(" ✔").withStyle(ChatFormatting.GREEN));
            } else if (owned != null && SkinUnlocks.hasAnyPiece(owned, entry.id())) {
                row.append(Component.literal(" ◐").withStyle(ChatFormatting.DARK_GREEN));
            }
            out.add(row);
        }
        if (skins.size() > shown) {
            out.add(line("detail.more", ChatFormatting.DARK_GRAY, skins.size() - shown));
            cut[0] = true;
        }
    }

    // ---------------------------------------------------------------- filters

    private static void filters(SkinGrantData data, List<Component> tooltip) {
        SkinGrantData.Filter filter = data.filter();
        if (filter.rarity().isPresent()) {
            tooltip.add(filterLine("rarity", rarityName(filter.rarity().get())));
        } else if (filter.minRarity().isPresent() || filter.maxRarity().isPresent()) {
            Component low = rarityName(filter.minRarity().orElse(SkinCatalog.Rarity.COMMON));
            Component high = rarityName(filter.maxRarity().orElse(SkinCatalog.Rarity.LEGENDARY));
            tooltip.add(filterLine("rarity_range", low, high));
        }
        if (!filter.origins().isEmpty()) {
            tooltip.add(filterLine("origins", join(filter.origins().stream()
                .map(o -> (Component) SkinCommands.originName(o)).toList())));
        }
        if (!filter.slots().isEmpty()) tooltip.add(filterLine("slots", slotList(filter.slots())));
        if (!filter.exclude().isEmpty()) {
            tooltip.add(filterLine("exclude", join(filter.exclude().stream().map(SkinScrollTooltip::skinOrOrigin).toList())));
        }
        filter.wholeOnly().ifPresent(whole -> tooltip.add(filterLine(whole ? "whole_only" : "pieces_only")));
        if (!data.onlyMissing()) tooltip.add(filterLine("may_repeat"));
    }

    /** An {@code exclude} word: a skin's name when the catalog knows it, else an origin's. */
    private static Component skinOrOrigin(String word) {
        Optional<SkinCatalog.Entry> skin = SkinCatalog.byId(word);
        if (skin.isPresent()) {
            return Component.translatable(skin.get().translationKey()).withStyle(skin.get().rarity().chatColor());
        }
        return SkinCommands.originName(word);
    }

    // ---------------------------------------------------------------- pieces of text

    private static String firstWord(String grant) {
        String trimmed = grant.trim();
        int space = trimmed.indexOf(' ');
        return space < 0 ? trimmed : trimmed.substring(0, space);
    }

    private static Component line(String key, ChatFormatting colour, Object... args) {
        return Component.literal(INDENT).append(Component.translatable(KEY + key, args)).withStyle(colour);
    }

    private static Component filterLine(String key, Object... args) {
        return Component.translatable(KEY + "filter." + key, args).withStyle(ChatFormatting.GRAY);
    }

    private static Component rarityName(SkinCatalog.Rarity rarity) {
        return Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor());
    }

    private static Component slotName(CosmeticSlot slot) {
        return Component.translatable("gui.yggdrasil_origins.customise.zone." + slot.key());
    }

    private static Component slotList(List<CosmeticSlot> slots) {
        return join(slots.stream().map(SkinScrollTooltip::slotName).toList());
    }

    private static Component join(List<Component> parts) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(parts.get(i));
        }
        return out;
    }
}
