package org.origins_yggdrasil.yggdrasil_origins.scroll;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@code /ygg scrolls ...}: what the scroll guard knows, for admins.
 * <ul>
 *   <li>{@code info <serial>} - a batch: what it gives, who made it, who read it, what it became;</li>
 *   <li>{@code check [player]} - every scroll a player has (inventory and ender chest) and its state;</li>
 *   <li>{@code alerts [count]}, {@code suspects}, {@code scan}, {@code stats};</li>
 *   <li>{@code void <serial> [reason]}, {@code freeze <serial>}, {@code unfreeze <serial>};</li>
 *   <li>{@code template} - the scroll stack in hand loses its seal (its units are retired): give it
 *   to a quest, kit or shop mod, and every copy it hands out is sealed as a new batch.</li>
 * </ul>
 * A serial may be written in full (16 hex digits) or as the code on the scroll ({@code A1B2-C3D4}).
 */
public final class ScrollCommands {

    private static final String KEY = "command.yggdrasil_origins.scrolls.";

    private ScrollCommands() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        SuggestionProvider<CommandSourceStack> serials = (context, builder) -> {
            Set<String> recent = new LinkedHashSet<>();
            for (ScrollGuard.Alert alert : ScrollGuard.alerts()) {
                if (alert.serial() != null && !alert.serial().isEmpty()) recent.add(alert.serial());
            }
            return SharedSuggestionProvider.suggest(recent, builder);
        };
        return Commands.literal("scrolls")
            .requires(source -> source.hasPermission(YggdrasilOrigins.config().adminPermissionLevel))
            .executes(context -> stats(context.getSource()))
            .then(Commands.literal("info")
                .then(Commands.argument("serial", StringArgumentType.word()).suggests(serials)
                    .executes(context -> info(context.getSource(), StringArgumentType.getString(context, "serial")))))
            .then(Commands.literal("check")
                .executes(context -> check(context.getSource(), context.getSource().getPlayerOrException()))
                .then(Commands.argument("player", EntityArgument.player())
                    .executes(context -> check(context.getSource(), EntityArgument.getPlayer(context, "player")))))
            .then(Commands.literal("alerts")
                .executes(context -> alerts(context.getSource(), 10))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 200))
                    .executes(context -> alerts(context.getSource(), IntegerArgumentType.getInteger(context, "count")))))
            .then(Commands.literal("suspects").executes(context -> suspects(context.getSource())))
            .then(Commands.literal("scan").executes(context -> scan(context.getSource())))
            .then(Commands.literal("stats").executes(context -> stats(context.getSource())))
            .then(Commands.literal("void")
                .then(Commands.argument("serial", StringArgumentType.word()).suggests(serials)
                    .executes(context -> setVoid(context.getSource(), StringArgumentType.getString(context, "serial"), ""))
                    .then(Commands.argument("reason", StringArgumentType.greedyString())
                        .executes(context -> setVoid(context.getSource(), StringArgumentType.getString(context, "serial"),
                            StringArgumentType.getString(context, "reason"))))))
            .then(Commands.literal("freeze")
                .then(Commands.argument("serial", StringArgumentType.word()).suggests(serials)
                    .executes(context -> freeze(context.getSource(), StringArgumentType.getString(context, "serial"), true))))
            .then(Commands.literal("unfreeze")
                .then(Commands.argument("serial", StringArgumentType.word()).suggests(serials)
                    .executes(context -> freeze(context.getSource(), StringArgumentType.getString(context, "serial"), false))))
            .then(Commands.literal("template").executes(context -> template(context.getSource())));
    }

    // ---------------------------------------------------------------- finding a serial

    /** A full serial, or the code on the scroll ("A1B2-C3D4", or its 8 digits): the one batch it names. */
    private static Optional<ScrollLedger.Entry> find(CommandSourceStack source, String raw) {
        if (!ScrollGuard.active()) {
            source.sendFailure(Component.translatable(KEY + "off"));
            return Optional.empty();
        }
        String clean = raw.trim().toLowerCase(Locale.ROOT).replace("-", "");
        if (ScrollSeal.validSerial(clean)) {
            Optional<ScrollLedger.Entry> exact = ScrollLedger.get(clean);
            if (exact.isPresent()) return exact;
        }
        List<ScrollLedger.Entry> matches = new ArrayList<>();
        if (clean.length() >= 4) {
            for (ScrollLedger.Entry entry : ScrollLedger.entries()) {
                if (entry.serial.startsWith(clean)) matches.add(entry);
            }
        }
        if (matches.size() == 1) return Optional.of(matches.get(0));
        source.sendFailure(Component.translatable(matches.isEmpty() ? KEY + "unknown" : KEY + "ambiguous", raw));
        return Optional.empty();
    }

    // ---------------------------------------------------------------- info

    private static int info(CommandSourceStack source, String raw) {
        Optional<ScrollLedger.Entry> found = find(source, raw);
        if (found.isEmpty()) return 0;
        ScrollLedger.Entry entry = found.get();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(KEY + "info.head", ScrollSeal.shortCode(entry.serial), entry.serial)
            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        lines.add(line("info.gives", plainGrant(entry.grant)));
        lines.add(line("info.made", entry.bundle ? "merged" : entry.source, entry.madeBy, time(entry.made)));
        if (entry.author != null) lines.add(line("info.author", entry.authorName, String.join(", ", entry.tokens)));
        if (entry.parent != null) lines.add(line("info.parent", entry.parent));
        if (entry.bundle) {
            List<String> parts = new ArrayList<>();
            for (ScrollLedger.Part part : entry.parts()) {
                parts.add(ScrollSeal.shortCode(part.serial) + " " + part.taken + "/" + part.units);
            }
            lines.add(line("info.parts", String.join(", ", parts)));
        }
        lines.add(line("info.units", entry.size, entry.bundle ? "-" : entry.used(), ScrollLedger.available(entry),
            entry.bundle ? "-" : entry.held(), ScrollLedger.ghosts(entry)));
        if (entry.voided() != null) lines.add(line("info.void", entry.voided()).copy().withStyle(ChatFormatting.RED));
        if (entry.frozen()) lines.add(line("info.frozen").copy().withStyle(ChatFormatting.AQUA));
        if (entry.crashRefunded()) lines.add(line("info.refunded").copy().withStyle(ChatFormatting.GOLD));
        for (String serial : ScrollLedger.originals(entry)) {
            ScrollLedger.get(serial).ifPresent(original -> {
                for (ScrollLedger.Use use : original.uses()) {
                    MutableComponent row = line("info.use", ScrollSeal.shortCode(original.serial) + "#" + use.index(),
                        use.name().isEmpty() ? "-" : use.name(), use.how(), time(use.time())).copy();
                    if (!use.children().isEmpty()) {
                        row.append(Component.literal(" -> "));
                        for (String child : use.children()) row.append(serialLink(child)).append(" ");
                    }
                    lines.add(row);
                }
            });
        }
        for (ScrollGuard.Alert alert : ScrollGuard.alerts()) {
            if (entry.serial.equals(alert.serial())) {
                lines.add(Component.literal("! [" + alert.code() + "] " + time(alert.time()) + " " + alert.text())
                    .withStyle(ChatFormatting.RED));
            }
        }
        for (Component one : lines) source.sendSuccess(() -> one, false);
        return 1;
    }

    // ---------------------------------------------------------------- check a player

    private static int check(CommandSourceStack source, ServerPlayer player) {
        if (!ScrollGuard.active()) {
            source.sendFailure(Component.translatable(KEY + "off"));
            return 0;
        }
        List<ItemStack> stacks = new ArrayList<>();
        List<String> where = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            stacks.add(player.getInventory().getItem(i));
            where.add("inv " + i);
        }
        for (int i = 0; i < player.getEnderChestInventory().getContainerSize(); i++) {
            stacks.add(player.getEnderChestInventory().getItem(i));
            where.add("ender " + i);
        }
        int found = 0;
        source.sendSuccess(() -> Component.translatable(KEY + "check.head", player.getGameProfile().getName())
            .withStyle(ChatFormatting.GOLD), false);
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (!stack.is(YggItems.SKIN_SCROLL)) continue;
            found++;
            ScrollSeal seal = stack.get(YggItems.SCROLL_SEAL);
            MutableComponent row = Component.literal(where.get(i) + ": " + stack.getCount() + "x ")
                .append(stack.getHoverName()).append(" ");
            if (seal == null) {
                row.append(Component.translatable(KEY + "check.unsealed").withStyle(ChatFormatting.GRAY));
            } else {
                row.append(serialLink(seal.serial()));
                ScrollLedger.get(seal.serial()).ifPresentOrElse(entry -> row.append(Component.literal(
                        " " + ScrollLedger.available(entry) + "/" + entry.size
                            + (entry.voided() != null ? " VOID" : "") + (entry.frozen() ? " FROZEN" : ""))
                        .withStyle(ScrollLedger.available(entry) >= stack.getCount() ? ChatFormatting.GREEN : ChatFormatting.RED)),
                    () -> row.append(Component.literal(" ?").withStyle(ChatFormatting.RED)));
            }
            source.sendSuccess(() -> row, false);
        }
        if (found == 0) source.sendSuccess(() -> Component.translatable(KEY + "check.none"), false);
        return found;
    }

    // ---------------------------------------------------------------- lists

    private static int alerts(CommandSourceStack source, int count) {
        List<ScrollGuard.Alert> alerts = ScrollGuard.alerts();
        if (alerts.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(KEY + "alerts.none").withStyle(ChatFormatting.GREEN), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(KEY + "alerts.head", Math.min(count, alerts.size()), alerts.size())
            .withStyle(ChatFormatting.GOLD), false);
        for (int i = 0; i < Math.min(count, alerts.size()); i++) {
            ScrollGuard.Alert alert = alerts.get(i);
            ChatFormatting colour = switch (alert.severity()) {
                case ALERT -> ChatFormatting.RED;
                case WARN -> ChatFormatting.GOLD;
                default -> ChatFormatting.GRAY;
            };
            MutableComponent row = Component.literal(time(alert.time()) + " [" + alert.code() + "] ").withStyle(colour);
            if (alert.serial() != null && !alert.serial().isEmpty()) row.append(serialLink(alert.serial())).append(" ");
            row.append(Component.literal(alert.text()).withStyle(ChatFormatting.WHITE));
            source.sendSuccess(() -> row, false);
        }
        return alerts.size();
    }

    private static int suspects(CommandSourceStack source) {
        List<Map.Entry<String, Double>> list = ScrollGuard.suspects();
        if (list.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(KEY + "suspects.none").withStyle(ChatFormatting.GREEN), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(KEY + "suspects.head").withStyle(ChatFormatting.GOLD), false);
        for (Map.Entry<String, Double> one : list) {
            String score = String.format(Locale.ROOT, "%.1f", one.getValue());
            source.sendSuccess(() -> Component.literal(" " + one.getKey() + ": " + score)
                .withStyle(one.getValue() >= 3.0 ? ChatFormatting.RED : ChatFormatting.YELLOW), false);
        }
        return list.size();
    }

    private static int scan(CommandSourceStack source) {
        if (!ScrollGuard.active()) {
            source.sendFailure(Component.translatable(KEY + "off"));
            return 0;
        }
        ScrollGuard.ScanResult result = ScrollGuard.scan(source.getServer(), true);
        source.sendSuccess(() -> Component.translatable(KEY + "scan.done", result.stacks(), result.serials(), result.duplicates())
            .withStyle(result.duplicates() > 0 ? ChatFormatting.RED : ChatFormatting.GREEN), false);
        return result.duplicates();
    }

    private static int stats(CommandSourceStack source) {
        if (!ScrollGuard.active()) {
            source.sendFailure(Component.translatable(KEY + "off"));
            return 0;
        }
        int batches = 0;
        int bundles = 0;
        long minted = 0;
        long read = 0;
        int voided = 0;
        int frozen = 0;
        int written = 0;
        for (ScrollLedger.Entry entry : ScrollLedger.entries()) {
            if (entry.bundle) {
                bundles++;
                continue;
            }
            batches++;
            minted += entry.size;
            read += entry.used();
            if (entry.voided() != null) voided++;
            if (entry.frozen()) frozen++;
            if (entry.author != null) written++;
        }
        int alerts = 0;
        for (ScrollGuard.Alert alert : ScrollGuard.alerts()) {
            if (alert.severity() == ScrollGuard.Severity.ALERT) alerts++;
        }
        long sinceScan = ScrollGuard.lastScanMs() == 0 ? -1 : (System.currentTimeMillis() - ScrollGuard.lastScanMs()) / 1000L;
        List<Component> lines = List.of(
            Component.translatable(KEY + "stats.head").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
            line("stats.batches", batches, minted, read, bundles),
            line("stats.written", written, ScrollGuard.adoptedCount()),
            line("stats.flags", voided, frozen, alerts),
            line("stats.scan", sinceScan < 0 ? "-" : sinceScan + "s", ScrollGuard.lastScanStacks(),
                YggdrasilOrigins.config().scrollGuardScanSeconds),
            line("stats.dir", String.valueOf(ScrollLedger.dir())));
        for (Component one : lines) source.sendSuccess(() -> one, false);
        for (String note : ScrollLedger.recoveryNotes()) {
            source.sendSuccess(() -> Component.literal(" ! " + note).withStyle(ChatFormatting.GOLD), false);
        }
        return batches;
    }

    // ---------------------------------------------------------------- changing a serial

    private static int setVoid(CommandSourceStack source, String raw, String reason) {
        Optional<ScrollLedger.Entry> found = find(source, raw);
        if (found.isEmpty()) return 0;
        String why = (reason == null || reason.isBlank() ? "voided" : reason) + " (by " + source.getTextName() + ")";
        ScrollLedger.voidSerial(found.get(), why);
        ScrollGuard.logAlertLine("VOID", found.get().serial + ": " + why);
        source.sendSuccess(() -> Component.translatable(KEY + "voided", ScrollSeal.shortCode(found.get().serial)), true);
        return 1;
    }

    private static int freeze(CommandSourceStack source, String raw, boolean frozen) {
        Optional<ScrollLedger.Entry> found = find(source, raw);
        if (found.isEmpty()) return 0;
        ScrollLedger.setFrozen(found.get(), frozen);
        ScrollGuard.logAlertLine(frozen ? "FREEZE" : "UNFREEZE", found.get().serial + " by " + source.getTextName());
        source.sendSuccess(() -> Component.translatable(KEY + (frozen ? "frozen" : "unfrozen"),
            ScrollSeal.shortCode(found.get().serial)), true);
        return 1;
    }

    /** The stack in hand loses its seal: its units are retired, and copies handed out later get new seals. */
    private static int template(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!stack.is(YggItems.SKIN_SCROLL) || !stack.has(YggItems.SKIN_GRANT)) {
            source.sendFailure(Component.translatable(KEY + "template.no_scroll"));
            return 0;
        }
        ScrollSeal seal = stack.get(YggItems.SCROLL_SEAL);
        int retired = 0;
        if (seal != null && ScrollGuard.active()) {
            Optional<ScrollLedger.Entry> entry = ScrollLedger.get(seal.serial());
            if (entry.isPresent()) retired = ScrollLedger.retire(entry.get(), stack.getCount(), source.getTextName());
        }
        stack.remove(YggItems.SCROLL_SEAL);
        ScrollGuard.logAlertLine("TEMPLATE", source.getTextName() + " made a template of " + stack.getCount() + " scroll(s) "
            + (seal == null ? "(unsealed)" : seal.serial() + ", retired " + retired));
        int count = retired;
        source.sendSuccess(() -> Component.translatable(KEY + "template.done", stack.getHoverName(), count), true);
        return 1;
    }

    // ---------------------------------------------------------------- bits

    private static Component line(String key, Object... args) {
        return Component.translatable(KEY + key, args).withStyle(ChatFormatting.GRAY);
    }

    private static MutableComponent serialLink(String serial) {
        return Component.literal(ScrollSeal.shortCode(serial)).withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ygg scrolls info " + serial))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(serial))));
    }

    private static String plainGrant(String canonical) {
        if (canonical == null) return "?";
        if (!canonical.startsWith("g=")) return canonical;
        int end = canonical.indexOf('|');
        String grant = canonical.substring(2, end < 0 ? canonical.length() : end);
        return grant.equals("-") ? canonical : grant + (canonical.contains("|p=|") ? "" : " " + canonical.substring(end));
    }

    private static String time(long millis) {
        return millis <= 0 ? "-" : ScrollLedger.TIME.format(Instant.ofEpochMilli(millis)) + " UTC";
    }
}
