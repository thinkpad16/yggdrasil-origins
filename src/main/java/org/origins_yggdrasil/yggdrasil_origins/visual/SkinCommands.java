package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Server commands for unlocking, locking, listing, and equipping origin customisation skins.
 * <p>
 * Mounted under {@code /ygg skin ...}:
 * <ul>
 *   <li>{@code /ygg skin gui} — opens your own customisation wardrobe</li>
 *   <li>{@code /ygg skin list [player]} — shows unlocked skins and active skin</li>
 *   <li>{@code /ygg skin unlock <players> <skin_id>} (OP 2)</li>
 *   <li>{@code /ygg skin unlock <players> <origin> <1..10>} (OP 2)</li>
 *   <li>{@code /ygg skin unlock <players> origin <origin>} (OP 2)</li>
 *   <li>{@code /ygg skin unlock <players> all} (OP 2)</li>
 *   <li>{@code /ygg skin lock <players> <skin_id | origin <origin> | <origin> <1..10> | all>} (OP 2)</li>
 *   <li>{@code /ygg skin equip <players> <standard | skin_id | <origin> <1..10>>} (OP 2)</li>
 * </ul>
 */
public final class SkinCommands {

    private SkinCommands() { }

    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        SuggestionProvider<CommandSourceStack> originIds = (ctx, builder) ->
            SharedSuggestionProvider.suggest(SkinCatalog.origins(), builder);
        SuggestionProvider<CommandSourceStack> skinOrOriginIds = (ctx, builder) -> {
            List<String> all = new ArrayList<>(SkinCatalog.origins().size() + SkinCatalog.allIds().size());
            all.addAll(SkinCatalog.origins());
            all.addAll(SkinCatalog.allIds());
            return SharedSuggestionProvider.suggest(all, builder);
        };
        int maxVariant = Math.max(10, SkinCatalog.maxIndex());
        SuggestionProvider<CommandSourceStack> variantNumbers = (ctx, builder) -> {
            List<String> nums = new ArrayList<>(maxVariant);
            for (int i = 1; i <= maxVariant; i++) nums.add(Integer.toString(i));
            return SharedSuggestionProvider.suggest(nums, builder);
        };

        return Commands.literal("skin")
            .then(Commands.literal("gui")
                .executes(ctx -> {
                    ClassManager.promptCustomise(ctx.getSource().getPlayerOrException(), true);
                    return 1;
                }))
            .then(Commands.literal("list")
                .executes(ctx -> showList(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                .then(Commands.argument("player", EntityArgument.player())
                    .requires(source -> source.hasPermission(2))
                    .executes(ctx -> showList(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
            .then(Commands.literal("unlock")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.literal("all")
                        .executes(ctx -> unlockAll(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"))))
                    .then(Commands.literal("origin")
                        .then(Commands.argument("origin", StringArgumentType.word()).suggests(originIds)
                            .executes(ctx -> unlockOrigin(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "origin")))))
                    .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                        .executes(ctx -> unlockSingle(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "target"), null))
                        .then(Commands.argument("variant", IntegerArgumentType.integer(1, maxVariant)).suggests(variantNumbers)
                            .executes(ctx -> unlockSingle(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "target"),
                                IntegerArgumentType.getInteger(ctx, "variant")))))))
            .then(Commands.literal("lock")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.literal("all")
                        .executes(ctx -> lockAll(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"))))
                    .then(Commands.literal("origin")
                        .then(Commands.argument("origin", StringArgumentType.word()).suggests(originIds)
                            .executes(ctx -> lockOrigin(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "origin")))))
                    .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                        .executes(ctx -> lockSingle(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "target"), null))
                        .then(Commands.argument("variant", IntegerArgumentType.integer(1, maxVariant)).suggests(variantNumbers)
                            .executes(ctx -> lockSingle(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "target"),
                                IntegerArgumentType.getInteger(ctx, "variant")))))))
            .then(Commands.literal("equip")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.literal("standard")
                        .executes(ctx -> equipStandard(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"))))
                    .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                        .executes(ctx -> equipSkin(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "target"), null))
                        .then(Commands.argument("variant", IntegerArgumentType.integer(1, maxVariant)).suggests(variantNumbers)
                            .executes(ctx -> equipSkin(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "target"),
                                IntegerArgumentType.getInteger(ctx, "variant")))))));
    }

    private static Optional<SkinCatalog.Entry> resolveEntry(String target, Integer variant) {
        if (variant != null) {
            return SkinCatalog.byOriginAndIndex(target, variant);
        }
        return SkinCatalog.byId(target);
    }

    private static int unlockSingle(CommandSourceStack source, Collection<ServerPlayer> targets,
                                    String target, Integer variant) {
        Optional<SkinCatalog.Entry> entryOpt = resolveEntry(target, variant);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown",
                variant == null ? target : target + " #" + variant));
            return 0;
        }
        SkinCatalog.Entry entry = entryOpt.get();
        int newlyUnlocked = 0;
        for (ServerPlayer player : targets) {
            if (StyleManager.unlockSkin(player, entry.id())) {
                newlyUnlocked++;
                notifyUnlock(player, entry);
            }
        }
        int count = newlyUnlocked;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.unlock.one",
            Component.translatable(entry.translationKey()), entry.id(), count, targets.size()), true);
        return Math.max(1, count);
    }

    private static int unlockOrigin(CommandSourceStack source, Collection<ServerPlayer> targets, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown_origin", originKey));
            return 0;
        }
        String cleanOrigin = SkinCatalog.originPathOf(originKey);
        int totalAdded = 0;
        for (ServerPlayer player : targets) {
            int added = StyleManager.unlockOriginSkins(player, cleanOrigin);
            totalAdded += added;
            if (added > 0) {
                player.sendSystemMessage(Component.translatable(
                    "command.yggdrasil_origins.skin.notify_origin",
                    Component.translatable("origin.yggdrasil_origins." + cleanOrigin + ".name"),
                    added).withStyle(ChatFormatting.GOLD));
            }
        }
        int addedSum = totalAdded;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.unlock.origin",
            cleanOrigin, addedSum, targets.size()), true);
        return Math.max(1, addedSum);
    }

    private static int unlockAll(CommandSourceStack source, Collection<ServerPlayer> targets) {
        int totalAdded = 0;
        for (ServerPlayer player : targets) {
            int added = StyleManager.unlockAllSkins(player);
            totalAdded += added;
            if (added > 0) {
                player.sendSystemMessage(Component.translatable(
                    "command.yggdrasil_origins.skin.notify_all", added)
                    .withStyle(ChatFormatting.GOLD));
            }
        }
        int addedSum = totalAdded;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.unlock.all",
            addedSum, targets.size()), true);
        return Math.max(1, addedSum);
    }

    private static int lockSingle(CommandSourceStack source, Collection<ServerPlayer> targets,
                                  String target, Integer variant) {
        Optional<SkinCatalog.Entry> entryOpt = resolveEntry(target, variant);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown",
                variant == null ? target : target + " #" + variant));
            return 0;
        }
        SkinCatalog.Entry entry = entryOpt.get();
        int removed = 0;
        for (ServerPlayer player : targets) {
            if (StyleManager.lockSkin(player, entry.id())) removed++;
        }
        int count = removed;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.one",
            Component.translatable(entry.translationKey()), entry.id(), count, targets.size()), true);
        return Math.max(1, count);
    }

    private static int lockOrigin(CommandSourceStack source, Collection<ServerPlayer> targets, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown_origin", originKey));
            return 0;
        }
        String cleanOrigin = SkinCatalog.originPathOf(originKey);
        int totalRemoved = 0;
        for (ServerPlayer player : targets) {
            totalRemoved += StyleManager.lockOriginSkins(player, cleanOrigin);
        }
        int sum = totalRemoved;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.origin",
            cleanOrigin, sum, targets.size()), true);
        return Math.max(1, sum);
    }

    private static int lockAll(CommandSourceStack source, Collection<ServerPlayer> targets) {
        int totalRemoved = 0;
        for (ServerPlayer player : targets) {
            totalRemoved += StyleManager.lockAllSkins(player);
        }
        int sum = totalRemoved;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.all",
            sum, targets.size()), true);
        return Math.max(1, sum);
    }

    private static int equipStandard(CommandSourceStack source, Collection<ServerPlayer> targets) {
        for (ServerPlayer player : targets) {
            VisualStyle cur = StyleManager.read(player);
            StyleManager.write(player, cur.withSkin(""));
        }
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.equip.standard",
            targets.size()), true);
        return targets.size();
    }

    private static int equipSkin(CommandSourceStack source, Collection<ServerPlayer> targets,
                                 String target, Integer variant) {
        Optional<SkinCatalog.Entry> entryOpt = resolveEntry(target, variant);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown",
                variant == null ? target : target + " #" + variant));
            return 0;
        }
        SkinCatalog.Entry entry = entryOpt.get();
        int equipped = 0;
        for (ServerPlayer player : targets) {
            if (!StyleManager.hasSkinUnlocked(player, entry.id())) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.equip.locked",
                    player.getGameProfile().getName(), entry.id()));
                continue;
            }
            String curOrigin = StyleManager.currentOriginPath(player);
            if (!curOrigin.isEmpty() && !curOrigin.equals(entry.origin())) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.equip.wrong_origin",
                    player.getGameProfile().getName(), entry.id(), entry.origin()));
                continue;
            }
            VisualStyle cur = StyleManager.read(player);
            StyleManager.write(player, cur.withSkin(entry.id()));
            equipped++;
        }
        if (equipped > 0) {
            int done = equipped;
            source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.equip.done",
                Component.translatable(entry.translationKey()), done), true);
        }
        return equipped;
    }

    private static int showList(CommandSourceStack source, ServerPlayer player) {
        Set<String> unlocked = StyleManager.unlockedSkins(player);
        VisualStyle worn = StyleManager.read(player);
        String origin = StyleManager.currentOriginPath(player);
        MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.list.header",
            player.getGameProfile().getName(), unlocked.size(), SkinCatalog.all().size())
            .withStyle(ChatFormatting.GOLD);
        Component activeName = worn.hasSkin()
            ? SkinCatalog.byId(worn.skin())
                .map(e -> (Component) Component.translatable(e.translationKey()))
                .orElse(Component.literal(worn.skin()))
            : Component.translatable("gui.yggdrasil_origins.customise.skin_standard");
        msg.append(Component.literal("\n")).append(
            Component.translatable("command.yggdrasil_origins.skin.list.active", activeName)
                .withStyle(ChatFormatting.AQUA));
        if (unlocked.isEmpty()) {
            msg.append(Component.literal("\n")).append(
                Component.translatable("command.yggdrasil_origins.skin.list.none")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            List<SkinCatalog.Entry> ownOrigin = SkinCatalog.forOrigin(origin);
            if (!ownOrigin.isEmpty()) {
                msg.append(Component.literal("\n")).append(
                    Component.translatable("command.yggdrasil_origins.skin.list.for_origin",
                        Component.translatable("origin.yggdrasil_origins." + origin + ".name"))
                        .withStyle(ChatFormatting.YELLOW));
                for (SkinCatalog.Entry e : ownOrigin) {
                    boolean has = unlocked.contains(e.id());
                    msg.append(Component.literal("\n  " + (has ? "✓ " : "🔒 ") + "#" + e.index() + " "))
                        .append(Component.translatable(e.translationKey()))
                        .append(Component.literal(" (" + e.id() + ")")
                            .withStyle(ChatFormatting.DARK_GRAY))
                        .withStyle(has ? ChatFormatting.GREEN : ChatFormatting.GRAY);
                }
            }
            long others = unlocked.stream()
                .filter(id -> SkinCatalog.byId(id).map(e -> !e.origin().equals(origin)).orElse(false))
                .count();
            if (others > 0) {
                msg.append(Component.literal("\n")).append(
                    Component.translatable("command.yggdrasil_origins.skin.list.other_origins", others)
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        source.sendSuccess(() -> msg, false);
        return unlocked.size();
    }

    private static void notifyUnlock(ServerPlayer player, SkinCatalog.Entry entry) {
        player.sendSystemMessage(Component.translatable(
            "command.yggdrasil_origins.skin.notify_one",
            Component.translatable(entry.translationKey()),
            Component.translatable("origin.yggdrasil_origins." + entry.origin() + ".name"))
            .withStyle(ChatFormatting.GOLD));
    }
}
