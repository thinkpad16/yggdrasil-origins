package org.origins_yggdrasil.yggdrasil_origins.scroll;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks;
import org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * What happens when a player uses a Wardrobe Scroll, on the server:
 * <ul>
 *   <li>a <b>blank</b> scroll opens the writer, where they pick one of their own skins (or one
 *   piece of it) to write down - the skin leaves their wardrobe and lives on the scroll;</li>
 *   <li>a <b>random</b> scroll is opened: it turns into the scroll of one concrete skin or piece,
 *   which can be read, kept or traded;</li>
 *   <li>any other scroll is <b>read</b>: its skin is unlocked.</li>
 * </ul>
 * Every step goes through the {@link ScrollGuard} first and is written to the {@link ScrollLedger}.
 */
public final class ScrollService {

    private static final String MSG = "message.yggdrasil_origins.skin_scroll.";
    /** More results than this (a pool that rolled "every skin of an origin"): read at once, no pile of scrolls. */
    private static final int MAX_REVEAL_SCROLLS = 9;

    private ScrollService() {
    }

    // ---------------------------------------------------------------- using a scroll

    /** The scroll's {@code use()} on the server. Gives back what the hand holds afterwards. */
    public static InteractionResultHolder<ItemStack> use(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null) {
            openWriter(player, hand);
            return InteractionResultHolder.consume(stack);
        }
        if (data.boundTo().isPresent() && !data.boundTo().get().equals(player.getUUID())) {
            tell(player, Component.translatable(MSG + "bound_other", data.boundName().orElse("?")), ChatFormatting.RED);
            return InteractionResultHolder.fail(stack);
        }

        ScrollGuard.Verdict verdict = ScrollGuard.check(player, stack);
        switch (verdict.status()) {
            case FORGED -> {
                tell(player, Component.translatable(MSG + "forged", code(verdict)), ChatFormatting.RED);
                return InteractionResultHolder.fail(stack);
            }
            case VOID -> {
                tell(player, Component.translatable(MSG + "void", code(verdict)), ChatFormatting.RED);
                return InteractionResultHolder.fail(stack);
            }
            case FROZEN -> {
                tell(player, Component.translatable(MSG + "frozen", code(verdict)), ChatFormatting.GOLD);
                return InteractionResultHolder.fail(stack);
            }
            case SPENT -> {
                ScrollGuard.reportSpent(player, verdict.entry());
                tell(player, Component.translatable(MSG + "spent", code(verdict)), ChatFormatting.RED);
                return InteractionResultHolder.fail(stack);
            }
            case GHOST -> {
                return ghost(player, hand, stack, data, verdict.entry());
            }
            case REFUNDED -> {
                if (!reclaim(player, verdict.entry())) {
                    tell(player, Component.translatable(MSG + "crash_void",
                        verdict.entry().authorName == null ? "?" : verdict.entry().authorName), ChatFormatting.RED);
                    return InteractionResultHolder.fail(stack);
                }
            }
            default -> {
                // OK or UNCHECKED: read on
            }
        }
        return data.isRandom()
            ? reveal(player, hand, stack, data, verdict.entry())
            : read(player, stack, data, verdict.entry());
    }

    /** Reads a scroll that names its skin: unlocks it, then takes the scroll. */
    private static InteractionResultHolder<ItemStack> read(ServerPlayer player, ItemStack stack, SkinGrantData data,
                                                           ScrollLedger.Entry entry) {
        SkinGrant.Result result = SkinGrantService.use(player, data, "scroll");
        if (result.problem() != null) {
            tell(player, Component.translatable(MSG + "broken", result.problem()), ChatFormatting.RED);
            return InteractionResultHolder.fail(stack);
        }
        if (result.unlocked() <= 0) {
            tell(player, Component.translatable(MSG + "nothing_new"), ChatFormatting.GRAY);
            return InteractionResultHolder.fail(stack);
        }
        if (entry != null && ScrollGuard.active()) {
            ScrollLedger.take(entry, player.getUUID(), player.getGameProfile().getName(), "read", null);
        }
        finish(player, SoundEvents.BOOK_PAGE_TURN, 0.9F);
        stack.shrink(1);
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    /**
     * Opens a random scroll: picks what it gives now (as reading it always did) and hands over the
     * scroll of exactly that - one skin, one piece. The same unit of the same batch always turns
     * into the same scroll (its serial comes from the batch's), so a copy brought back by a crash
     * gives back that very scroll and never a second one.
     */
    private static InteractionResultHolder<ItemStack> reveal(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                                             SkinGrantData data, ScrollLedger.Entry entry) {
        List<String> plan = SkinGrantService.reveal(player, data, player.getRandom());
        if (plan == null) {
            tell(player, Component.translatable(MSG + "broken",
                Component.translatable(MSG + "no_origin")), ChatFormatting.RED);
            return InteractionResultHolder.fail(stack);
        }
        if (plan.isEmpty() && data.fallback().isPresent()) {
            List<String> fallback = SkinGrantService.reveal(player, SkinGrantData.of(data.fallback().get()), player.getRandom());
            if (fallback != null) plan = fallback;
        }
        if (plan.size() > MAX_REVEAL_SCROLLS) return read(player, stack, data, entry);
        List<String> concrete = new ArrayList<>();
        for (String grant : plan) {
            if (isConcrete(grant)) concrete.add(SkinGrant.normalize(grant));
        }
        if (concrete.isEmpty()) {
            tell(player, Component.translatable(MSG + "nothing_new"), ChatFormatting.GRAY);
            return InteractionResultHolder.fail(stack);
        }

        boolean guarded = entry != null && ScrollGuard.active();
        ScrollLedger.Taken taken = null;
        if (guarded) {
            taken = ScrollLedger.take(entry, player.getUUID(), player.getGameProfile().getName(), "reveal", null);
            if (taken == null) {
                ScrollGuard.reportSpent(player, entry);
                tell(player, Component.translatable(MSG + "spent", ScrollSeal.shortCode(entry.serial)), ChatFormatting.RED);
                return InteractionResultHolder.fail(stack);
            }
        }
        List<ItemStack> made = new ArrayList<>();
        List<String> serials = new ArrayList<>();
        for (int i = 0; i < concrete.size(); i++) {
            SkinGrantData child = data.revealed(concrete.get(i));
            ItemStack scroll = YggItems.skinScroll(child);
            if (guarded) {
                String serial = ScrollLedger.childSerial(taken.original().serial, taken.index(), i);
                scroll.set(YggItems.SCROLL_SEAL, ScrollLedger.mint(serial, 1, "reveal", child.canonical(), null, null,
                    null, player.getGameProfile().getName(), taken.original().serial + "#" + taken.index()));
                serials.add(serial);
            } else {
                ScrollGuard.sealNew(scroll, "reveal", player.getGameProfile().getName());
            }
            made.add(scroll);
        }
        if (guarded) ScrollLedger.noteChildren(taken, serials);
        SkinStorage.logEvent("SCROLL_REVEAL", player.getGameProfile().getName() + " (" + player.getUUID() + ") opened "
            + data.summary() + " -> " + String.join(" + ", concrete), false);
        return handOverReveal(player, hand, stack, made, false);
    }

    /** One skin of the catalog, whole or one piece of it, and nothing that rolls again when read. */
    static boolean isConcrete(String grant) {
        if (grant == null || SkinGrant.check(grant) != null) return false;
        String[] words = SkinGrant.normalize(grant).split(" ");
        if (words.length > 2 || SkinCatalog.byId(words[0]).isEmpty()) return false;
        if (words.length == 1 || "full".equals(words[1]) || "set".equals(words[1])) return true;
        CosmeticSlot slot = CosmeticSlot.parse(words[1]);
        return slot != null && SkinCatalog.byId(words[0]).get().hasSlot(slot);
    }

    /** Gives the scrolls a reveal made: in the hand when the opened one was the last, else to the inventory. */
    private static InteractionResultHolder<ItemStack> handOverReveal(ServerPlayer player, InteractionHand hand,
                                                                     ItemStack stack, List<ItemStack> made, boolean again) {
        // the lines first: an inventory that takes a stack leaves it empty, nameless and without its grant
        List<Component> lines = new ArrayList<>();
        for (ItemStack scroll : made) {
            MutableComponent line = Component.translatable(MSG + (again ? "revealed_again" : "revealed"),
                scroll.getHoverName()).withStyle(ChatFormatting.LIGHT_PURPLE);
            SkinGrantData child = scroll.get(YggItems.SKIN_GRANT);
            if (child != null) child.grant().ifPresent(grant -> line.append(" ").append(previewLink(grant)));
            lines.add(line);
        }
        stack.shrink(1);
        ItemStack inHand = stack;
        List<ItemStack> rest = new ArrayList<>(made);
        if (inHand.isEmpty() && !rest.isEmpty()) inHand = rest.remove(0);
        for (ItemStack scroll : rest) give(player, scroll);
        for (Component line : lines) player.sendSystemMessage(line);
        finish(player, SoundEvents.ENCHANTMENT_TABLE_USE, 1.2F);
        return InteractionResultHolder.sidedSuccess(inHand, false);
    }

    /**
     * A copy of a scroll that a crash brought back: it was read before. A random one gives back the
     * scroll it turned into (it may have been lost with the world); any other just says the skin is
     * the player's already. Either way the copy is used up.
     */
    private static InteractionResultHolder<ItemStack> ghost(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                                            SkinGrantData data, ScrollLedger.Entry entry) {
        ScrollLedger.Use use = ScrollLedger.takeGhost(entry, player.getUUID(), player.getGameProfile().getName());
        ScrollGuard.alert("GHOST", ScrollGuard.Severity.INFO, entry.serial, player.getGameProfile().getName()
            + " used a copy of scroll " + ScrollSeal.shortCode(entry.serial) + " that the last crash brought back",
            List.of(player), 0.0);
        if (data.isRandom() && use != null && !use.children().isEmpty()) {
            List<ItemStack> made = new ArrayList<>();
            for (String serial : use.children()) {
                Optional<ScrollLedger.Entry> child = ScrollLedger.get(serial);
                if (child.isEmpty()) continue;
                Optional<SkinGrantData> childData = grantOf(child.get(), data);
                if (childData.isEmpty()) continue;
                ItemStack scroll = YggItems.skinScroll(childData.get());
                scroll.set(YggItems.SCROLL_SEAL, ScrollLedger.sealOf(child.get()));
                made.add(scroll);
            }
            if (!made.isEmpty()) return handOverReveal(player, hand, stack, made, true);
        }
        tell(player, Component.translatable(MSG + "ghost"), ChatFormatting.GOLD);
        stack.shrink(1);
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    /**
     * What a reveal's result gives, read back from the ledger: the grant its canonical spelling
     * starts with, on the opened scroll's data (bound to the same player, if it was).
     */
    private static Optional<SkinGrantData> grantOf(ScrollLedger.Entry entry, SkinGrantData parent) {
        String canonical = entry.grant;
        if (!canonical.startsWith("g=")) return Optional.empty();
        int end = canonical.indexOf('|');
        String grant = canonical.substring(2, end < 0 ? canonical.length() : end);
        if (grant.equals("-")) return Optional.empty();
        SkinGrantData data = parent.revealed(grant);
        return data.canonical().equals(canonical) ? Optional.of(data) : Optional.empty();
    }

    /**
     * A player-written scroll whose skin a crash gave back to its author: it survived, so the
     * author hands it over again - if they still have it.
     */
    private static boolean reclaim(ServerPlayer reader, ScrollLedger.Entry entry) {
        if (entry.author == null || entry.tokens.isEmpty()) {
            ScrollLedger.reclaimed(entry, "nothing to take");
            return true;
        }
        ServerPlayer author = reader.getServer().getPlayerList().getPlayer(entry.author);
        Set<String> owned = author != null ? StyleManager.storedUnlocks(author)
            : SkinStorage.load(entry.author).map(SkinStorage.PlayerRecord::unlockedSkins).orElse(Set.of());
        for (String token : entry.tokens) {
            String skin = SkinUnlocks.baseSkinId(token);
            CosmeticSlot slot = SkinUnlocks.pieceSlot(token);
            boolean has = slot == null ? SkinUnlocks.hasFullSet(owned, skin) : SkinUnlocks.hasSlot(owned, skin, slot);
            if (!has) {
                ScrollLedger.voidSerial(entry, "crash: the skin went back to " + entry.authorName + ", who no longer has it");
                ScrollLedger.reclaimed(entry, "void");
                return false;
            }
        }
        for (String token : entry.tokens) {
            String skin = SkinUnlocks.baseSkinId(token);
            CosmeticSlot slot = SkinUnlocks.pieceSlot(token);
            if (author != null) {
                if (slot == null) StyleManager.lockSkin(author, skin);
                else StyleManager.lockSkinPiece(author, skin, slot);
            } else {
                SkinStorage.revokeOffline(entry.author, entry.authorName, skin, slot);
            }
        }
        ScrollLedger.reclaimed(entry, "taken from " + entry.authorName + " again");
        SkinStorage.logEvent("SCROLL_RECLAIM", "scroll " + entry.serial + " survived the crash: "
            + String.join(",", entry.tokens) + " taken from " + entry.authorName + " again for " + reader.getGameProfile().getName(), true);
        return true;
    }

    // ---------------------------------------------------------------- writing a scroll

    /** Whether players may write their skins onto blank scrolls on this server right now. */
    public static boolean writingOpen() {
        var config = YggdrasilOrigins.config();
        return config.enablePlayerScrollWriting && config.enableSkins && ScrollGuard.active();
    }

    /** A blank scroll was right-clicked: opens the writer with the skins the player owns themselves. */
    public static void openWriter(ServerPlayer player, InteractionHand hand) {
        if (!writingOpen()) {
            tell(player, Component.translatable(MSG + "empty"), ChatFormatting.GRAY);
            return;
        }
        if (player.isCreative() || player.isSpectator()) {
            tell(player, Component.translatable(MSG + "write.not_in_creative"), ChatFormatting.GOLD);
            return;
        }
        List<String> tokens = writable(player);
        if (tokens.isEmpty()) {
            tell(player, Component.translatable(MSG + "write.nothing"), ChatFormatting.GOLD);
            return;
        }
        if (player.connection == null || !ServerPlayNetworking.canSend(player, YggPackets.OpenScrollWriter.TYPE)) return;
        if (tokens.size() > YggPackets.MAX_WRITER_TOKENS) tokens = tokens.subList(0, YggPackets.MAX_WRITER_TOKENS);
        ServerPlayNetworking.send(player, new YggPackets.OpenScrollWriter(hand == InteractionHand.OFF_HAND ? 1 : 0,
            List.copyOf(tokens)));
    }

    /** The player's own unlock tokens for skins the catalog has: the only ones they can write down. */
    private static List<String> writable(ServerPlayer player) {
        List<String> out = new ArrayList<>();
        for (String token : StyleManager.storedUnlocks(player)) {
            if (SkinCatalog.byId(SkinUnlocks.baseSkinId(token)).isPresent()) out.add(token);
        }
        out.sort(null);
        return out;
    }

    /**
     * Writes {@code skinId} (whole, or the piece {@code piece}) onto the blank scroll in the
     * player's hand. Everything the writer screen showed is checked again here; the skin leaves the
     * player's wardrobe before the scroll exists, and the ledger hears about it before either.
     */
    public static void write(ServerPlayer player, int handIndex, String skinId, String piece) {
        if (!writingOpen() || player.isCreative() || player.isSpectator() || !player.isAlive()) return;
        InteractionHand hand = handIndex == 1 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack blank = player.getItemInHand(hand);
        if (!YggItems.isBlankScroll(blank) || blank.has(YggItems.SCROLL_SEAL)) {
            tell(player, Component.translatable(MSG + "write.no_blank"), ChatFormatting.RED);
            return;
        }
        Optional<SkinCatalog.Entry> found = SkinCatalog.byId(skinId == null ? "" : skinId.trim().toLowerCase(Locale.ROOT));
        if (found.isEmpty()) return;
        SkinCatalog.Entry entry = found.get();
        boolean whole = piece == null || piece.isBlank() || "full".equals(piece);
        CosmeticSlot slot = whole ? null : CosmeticSlot.parse(piece);
        if (!whole && (slot == null || !entry.hasSlot(slot) || entry.isWholeSetOnly())) return;

        Set<String> owned = StyleManager.storedUnlocks(player);
        boolean has = whole ? SkinUnlocks.hasFullSet(owned, entry.id()) : SkinUnlocks.hasSlot(owned, entry.id(), slot);
        if (!has) {
            tell(player, Component.translatable(MSG + "write.not_owned"), ChatFormatting.RED);
            return;
        }
        String grant = whole ? entry.id() : entry.id() + " " + slot.key();
        String token = whole ? entry.id() : SkinUnlocks.pieceToken(entry.id(), slot);
        SkinGrantData data = SkinGrantData.of(grant);
        String name = player.getGameProfile().getName();

        // 1. the ledger first: if the server dies right after, the skin is given back on restart
        ScrollSeal seal = ScrollLedger.mint(null, 1, "player", data.canonical(), player.getUUID(), name,
            List.of(token), name, null);
        ScrollLedger.Entry ledger = ScrollLedger.get(seal.serial()).orElse(null);
        // 2. the skin leaves the wardrobe
        boolean locked = whole ? StyleManager.lockSkin(player, entry.id()) : StyleManager.lockSkinPiece(player, entry.id(), slot);
        Set<String> after = StyleManager.storedUnlocks(player);
        boolean gone = whole ? !SkinUnlocks.hasAnyPiece(after, entry.id()) : !SkinUnlocks.hasSlot(after, entry.id(), slot);
        if (!locked || !gone) {
            if (ledger != null) ScrollLedger.voidSerial(ledger, "write failed");
            tell(player, Component.translatable(MSG + "write.failed"), ChatFormatting.RED);
            YggdrasilOrigins.LOGGER.error("Scroll writing: could not take {} from {}", token, name);
            return;
        }
        // 3. only now the scroll
        ItemStack written = YggItems.skinScroll(data);
        written.set(YggItems.SCROLL_SEAL, seal);
        // named now: an inventory that takes the stack leaves it empty ("Air")
        Component shown = written.getHoverName();
        blank.shrink(1);
        if (blank.isEmpty()) player.setItemInHand(hand, written);
        else give(player, written);
        player.containerMenu.broadcastChanges();

        SkinStorage.logEvent("SCROLL_WRITE", name + " (" + player.getUUID() + ") wrote [" + token + "] onto scroll "
            + seal.serial(), true);
        player.sendSystemMessage(Component.translatable(MSG + "write.done", shown)
            .withStyle(ChatFormatting.GREEN));
        player.level().playSound(null, player.blockPosition(), SoundEvents.BOOK_PUT, SoundSource.PLAYERS, 1.0F, 1.0F);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.6F, 1.4F);
    }

    // ---------------------------------------------------------------- joining

    /** Tells an author whose written skin a crash gave back. */
    public static void onJoin(ServerPlayer player) {
        for (String grant : ScrollLedger.takeRefundNotices(player.getUUID())) {
            String plain = grant.startsWith("g=") ? grant.substring(2, Math.max(2, grant.indexOf('|'))) : grant;
            player.sendSystemMessage(Component.translatable(MSG + "crash_refund", SkinGrant.describe(plain))
                .withStyle(ChatFormatting.GOLD));
        }
    }

    // ---------------------------------------------------------------- bits

    /** A chat link that opens the wardrobe on exactly this skin (or piece), see the client command. */
    public static MutableComponent previewLink(String grant) {
        List<String> words = List.of(SkinGrant.normalize(grant).split(" "));
        String command = "/yggpreview skin " + words.get(0) + (words.size() > 1 ? " " + words.get(1) : "");
        return Component.translatable("command.yggdrasil_origins.skin.notify_preview")
            .withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    Component.translatable("command.yggdrasil_origins.skin.notify_preview_hover"))));
    }

    /** The seal's short code, for a player to give an admin when a scroll is refused. */
    private static String code(ScrollGuard.Verdict verdict) {
        if (verdict.seal() != null) return verdict.seal().shortCode();
        return verdict.entry() == null ? "?" : ScrollSeal.shortCode(verdict.entry().serial);
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (player.getInventory().add(stack) && stack.isEmpty()) return;
        ItemEntity dropped = player.drop(stack, false);
        if (dropped != null) {
            dropped.setNoPickUpDelay();
            dropped.setTarget(player.getUUID());
        }
    }

    private static void finish(ServerPlayer player, net.minecraft.sounds.SoundEvent sound, float pitch) {
        player.awardStat(Stats.ITEM_USED.get(YggItems.SKIN_SCROLL));
        player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, 1.0F, pitch);
        player.getCooldowns().addCooldown(YggItems.SKIN_SCROLL, 10);
    }

    private static void tell(ServerPlayer player, Component message, ChatFormatting colour) {
        player.displayClientMessage(message.copy().withStyle(colour), false);
    }
}
