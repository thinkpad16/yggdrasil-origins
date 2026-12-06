package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Server commands for granting, revoking, inspecting, configuring, and equipping origin skins —
 * supporting both Dota-style piece-by-piece unlocking and indivisible Whole-Only sets.
 * <p>
 * Mounted under {@code /ygg skin ...}:
 * <ul>
 *   <li>{@code /ygg skin gui} — opens your own customisation wardrobe</li>
 *   <li>{@code /ygg skin list [player]} — shows unlocked full sets, partial piece progress, and active loadout</li>
 *   <li>{@code /ygg skin catalog [origin|all]} — interactive clickable chat catalog (OP 2; zero memorization)</li>
 *   <li>{@code /ygg skin give|unlock <players> <origin> <1..11|legendary> [full|next|random|<slot>]} (OP 2)</li>
 *   <li>{@code /ygg skin give|unlock <players> <skin_id> [full|next|random|<slot>]} (OP 2)</li>
 *   <li>{@code /ygg skin give|unlock <players> current <1..11|legendary|random_piece|random_set> [full|next|random|<slot>]} (OP 2)</li>
 *   <li>{@code /ygg skin give|unlock <players> origin <origin> | rarity <tier> | legendary | all} (OP 2)</li>
 *   <li>{@code /ygg skin take|lock <players> ...} — mirrors grant syntax for full sets or single pieces (OP 2)</li>
 *   <li>{@code /ygg skin mode <list | <origin> <1..11|legendary> <whole|parts> | <skin_id> <whole|parts>>} (OP 2)</li>
 *   <li>{@code /ygg skin equip <players> <standard | <origin> <1..11|legendary> [full|<slot>] | <skin_id> [full|<slot>]>} (OP 2)</li>
 * </ul>
 */
public final class SkinCommands {

    private static final Random RNG = new Random();
    private static final long CONFIRM_TTL_MS = 30_000L;
    private static final int MAX_UNDO_HISTORY = 5;
    private static final int MAX_PRE_WIPE_BACKUPS = 10;

    private record SavedPlayerSkins(UUID uuid, String name, Set<String> unlocks, VisualStyle style) { }
    private record UndoSnapshot(String summary, List<SavedPlayerSkins> players, long createdAtMs) { }
    private record PendingBulkRevoke(String summary, long expiresAtMs, Function<CommandSourceStack, Integer> executor) { }

    /** Zero-overhead safeguard state: populated only when an admin runs a bulk revoke command. */
    private static final Map<String, PendingBulkRevoke> PENDING_CONFIRM = new ConcurrentHashMap<>();
    private static final Deque<UndoSnapshot> UNDO_STACK = new ArrayDeque<>();

    private SkinCommands() { }

    /** Clears pending confirmations and in-memory undo history on server shutdown. */
    public static void clearRuntimeState() {
        PENDING_CONFIRM.clear();
        synchronized (UNDO_STACK) {
            UNDO_STACK.clear();
        }
    }

    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        SuggestionProvider<CommandSourceStack> originIds = (ctx, builder) ->
            SharedSuggestionProvider.suggest(SkinCatalog.origins(), builder);

        SuggestionProvider<CommandSourceStack> catalogOrigins = (ctx, builder) -> {
            List<String> list = new ArrayList<>(SkinCatalog.origins().size() + 1);
            list.add("all");
            list.addAll(SkinCatalog.origins());
            return SharedSuggestionProvider.suggest(list, builder);
        };

        SuggestionProvider<CommandSourceStack> rarityIds = (ctx, builder) -> {
            List<String> names = new ArrayList<>(SkinCatalog.Rarity.values().length);
            for (SkinCatalog.Rarity r : SkinCatalog.Rarity.values()) names.add(r.key());
            return SharedSuggestionProvider.suggest(names, builder);
        };

        SuggestionProvider<CommandSourceStack> skinOrOriginIds = (ctx, builder) -> {
            List<String> all = new ArrayList<>(SkinCatalog.origins().size() + SkinCatalog.allIds().size());
            all.addAll(SkinCatalog.origins());
            all.addAll(SkinCatalog.allIds());
            return SharedSuggestionProvider.suggest(all, builder);
        };

        SuggestionProvider<CommandSourceStack> currentSelectors = (ctx, builder) -> {
            List<String> opts = new ArrayList<>();
            opts.add("legendary");
            opts.add("random_piece");
            opts.add("random_set");
            int max = Math.max(11, SkinCatalog.maxIndex());
            for (int i = 1; i <= max; i++) opts.add(Integer.toString(i));
            return SharedSuggestionProvider.suggest(opts, builder);
        };

        SuggestionProvider<CommandSourceStack> currentRevokeSelectors = (ctx, builder) -> {
            List<String> opts = new ArrayList<>();
            opts.add("legendary");
            int max = Math.max(11, SkinCatalog.maxIndex());
            for (int i = 1; i <= max; i++) opts.add(Integer.toString(i));
            return SharedSuggestionProvider.suggest(opts, builder);
        };

        SuggestionProvider<CommandSourceStack> grantArg2 = (ctx, builder) -> {
            String target = StringArgumentType.getString(ctx, "target");
            return SharedSuggestionProvider.suggest(suggestSecondToken(target, true), builder);
        };

        SuggestionProvider<CommandSourceStack> grantArg3 = (ctx, builder) -> {
            String target = StringArgumentType.getString(ctx, "target");
            String second = StringArgumentType.getString(ctx, "arg2");
            Optional<SkinCatalog.Entry> entry = resolveByOriginAndToken(target, second);
            return SharedSuggestionProvider.suggest(suggestPieceModes(entry.orElse(null), true), builder);
        };

        SuggestionProvider<CommandSourceStack> revokeArg2 = (ctx, builder) -> {
            String target = StringArgumentType.getString(ctx, "target");
            return SharedSuggestionProvider.suggest(suggestSecondToken(target, false), builder);
        };

        SuggestionProvider<CommandSourceStack> revokeArg3 = (ctx, builder) -> {
            String target = StringArgumentType.getString(ctx, "target");
            String second = StringArgumentType.getString(ctx, "arg2");
            Optional<SkinCatalog.Entry> entry = resolveByOriginAndToken(target, second);
            return SharedSuggestionProvider.suggest(suggestPieceModes(entry.orElse(null), false), builder);
        };

        SuggestionProvider<CommandSourceStack> genericGrantPieces = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("full", "next", "random",
                "head", "torso", "back", "right_arm", "left_arm"), builder);

        SuggestionProvider<CommandSourceStack> genericRevokePieces = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("full",
                "head", "torso", "back", "right_arm", "left_arm"), builder);

        SuggestionProvider<CommandSourceStack> modeArg2 = (ctx, builder) -> {
            String target = StringArgumentType.getString(ctx, "target");
            if (!SkinCatalog.forOrigin(target).isEmpty()) {
                List<String> opts = new ArrayList<>();
                opts.add("legendary");
                for (SkinCatalog.Entry e : SkinCatalog.forOrigin(target)) {
                    opts.add(Integer.toString(e.index()));
                }
                return SharedSuggestionProvider.suggest(opts, builder);
            }
            return SharedSuggestionProvider.suggest(List.of("whole", "parts"), builder);
        };

        SuggestionProvider<CommandSourceStack> wholeOrParts = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("whole", "parts"), builder);

        return Commands.literal("skin")
            .then(Commands.literal("gui")
                .executes(ctx -> {
                    if (!org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().enableWardrobe) {
                        ctx.getSource().sendFailure(Component.translatable("command.yggdrasil_origins.look.off"));
                        return 0;
                    }
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    if (StyleManager.currentOriginPath(player).isEmpty()) {
                        ctx.getSource().sendFailure(Component.translatable(
                            "command.yggdrasil_origins.customise.no_origin",
                            player.getGameProfile().getName()));
                        return 0;
                    }
                    ClassManager.promptCustomise(player, true);
                    return 1;
                }))
            .then(Commands.literal("list")
                .executes(ctx -> showList(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                .then(Commands.argument("player", EntityArgument.player())
                    .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                    .executes(ctx -> showList(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
            .then(Commands.literal("catalog")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .executes(ctx -> showCatalog(ctx.getSource(), null))
                .then(Commands.argument("origin", StringArgumentType.word()).suggests(catalogOrigins)
                    .executes(ctx -> showCatalog(ctx.getSource(), StringArgumentType.getString(ctx, "origin")))))
            .then(Commands.literal("info")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                    .executes(ctx -> showSkinInfo(ctx.getSource(),
                        StringArgumentType.getString(ctx, "target"), null))
                    .then(Commands.argument("arg2", StringArgumentType.word()).suggests(revokeArg2)
                        .executes(ctx -> showSkinInfo(ctx.getSource(),
                            StringArgumentType.getString(ctx, "target"),
                            StringArgumentType.getString(ctx, "arg2"))))))
            .then(Commands.literal("backup")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .executes(ctx -> createSkinBackup(ctx.getSource())))
            .then(Commands.literal("confirm")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .executes(ctx -> confirmPendingRevoke(ctx.getSource())))
            .then(Commands.literal("cancel")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .executes(ctx -> cancelPendingRevoke(ctx.getSource())))
            .then(Commands.literal("undo")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .executes(ctx -> undoLastBulkRevoke(ctx.getSource())))
            .then(Commands.literal("offline")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .then(Commands.literal("list")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .executes(ctx -> showOfflineList(ctx.getSource(),
                            StringArgumentType.getString(ctx, "player")))))
                .then(Commands.literal("give")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                            .executes(ctx -> offlineMutate(ctx.getSource(), true,
                                StringArgumentType.getString(ctx, "player"),
                                StringArgumentType.getString(ctx, "target"), null, null))
                            .then(Commands.argument("arg2", StringArgumentType.word()).suggests(revokeArg2)
                                .executes(ctx -> offlineMutate(ctx.getSource(), true,
                                    StringArgumentType.getString(ctx, "player"),
                                    StringArgumentType.getString(ctx, "target"),
                                    StringArgumentType.getString(ctx, "arg2"), null))
                                .then(Commands.argument("arg3", StringArgumentType.word()).suggests(revokeArg3)
                                    .executes(ctx -> offlineMutate(ctx.getSource(), true,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "target"),
                                        StringArgumentType.getString(ctx, "arg2"),
                                        StringArgumentType.getString(ctx, "arg3"))))))))
                .then(Commands.literal("take")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                            .executes(ctx -> offlineMutate(ctx.getSource(), false,
                                StringArgumentType.getString(ctx, "player"),
                                StringArgumentType.getString(ctx, "target"), null, null))
                            .then(Commands.argument("arg2", StringArgumentType.word()).suggests(revokeArg2)
                                .executes(ctx -> offlineMutate(ctx.getSource(), false,
                                    StringArgumentType.getString(ctx, "player"),
                                    StringArgumentType.getString(ctx, "target"),
                                    StringArgumentType.getString(ctx, "arg2"), null))
                                .then(Commands.argument("arg3", StringArgumentType.word()).suggests(revokeArg3)
                                    .executes(ctx -> offlineMutate(ctx.getSource(), false,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "target"),
                                        StringArgumentType.getString(ctx, "arg2"),
                                        StringArgumentType.getString(ctx, "arg3")))))))))
            .then(buildScrollBranch("scroll"))
            // the same, under the name loot-table authors look for
            .then(buildScrollBranch("token"))
            .then(buildGrantBranch("give", originIds, rarityIds, skinOrOriginIds,
                currentSelectors, grantArg2, grantArg3, genericGrantPieces))
            .then(buildGrantBranch("unlock", originIds, rarityIds, skinOrOriginIds,
                currentSelectors, grantArg2, grantArg3, genericGrantPieces))
            .then(buildRevokeBranch("take", originIds, skinOrOriginIds,
                currentRevokeSelectors, revokeArg2, revokeArg3, genericRevokePieces))
            .then(buildRevokeBranch("lock", originIds, skinOrOriginIds,
                currentRevokeSelectors, revokeArg2, revokeArg3, genericRevokePieces))
            .then(Commands.literal("mode")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .then(Commands.literal("list")
                    .executes(ctx -> showWholeOnlyList(ctx.getSource())))
                .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                    .then(Commands.argument("arg2", StringArgumentType.word()).suggests(modeArg2)
                        .executes(ctx -> setModeTwoArg(ctx.getSource(),
                            StringArgumentType.getString(ctx, "target"),
                            StringArgumentType.getString(ctx, "arg2")))
                        .then(Commands.argument("mode", StringArgumentType.word()).suggests(wholeOrParts)
                            .executes(ctx -> setModeThreeArg(ctx.getSource(),
                                StringArgumentType.getString(ctx, "target"),
                                StringArgumentType.getString(ctx, "arg2"),
                                StringArgumentType.getString(ctx, "mode")))))))
            .then(Commands.literal("equip")
                .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
                .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.literal("standard")
                        .executes(ctx -> equipStandard(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"))))
                    .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                        .executes(ctx -> equipResolved(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "target"), null, null))
                        .then(Commands.argument("arg2", StringArgumentType.word()).suggests(revokeArg2)
                            .executes(ctx -> equipResolved(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "target"),
                                StringArgumentType.getString(ctx, "arg2"), null))
                            .then(Commands.argument("arg3", StringArgumentType.word()).suggests(revokeArg3)
                                .executes(ctx -> equipResolved(ctx.getSource(),
                                    EntityArgument.getPlayers(ctx, "players"),
                                    StringArgumentType.getString(ctx, "target"),
                                    StringArgumentType.getString(ctx, "arg2"),
                                    StringArgumentType.getString(ctx, "arg3"))))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildGrantBranch(
            String literal,
            SuggestionProvider<CommandSourceStack> originIds,
            SuggestionProvider<CommandSourceStack> rarityIds,
            SuggestionProvider<CommandSourceStack> skinOrOriginIds,
            SuggestionProvider<CommandSourceStack> currentSelectors,
            SuggestionProvider<CommandSourceStack> arg2Suggest,
            SuggestionProvider<CommandSourceStack> arg3Suggest,
            SuggestionProvider<CommandSourceStack> genericPieces) {
        SuggestionProvider<CommandSourceStack> randomWords = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of(SkinGrant.RANDOM_PIECE, SkinGrant.RANDOM_SET), builder);
        return Commands.literal(literal)
            .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
            .then(Commands.argument("players", EntityArgument.players())
                .then(Commands.literal("all")
                    .executes(ctx -> unlockAll(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"))))
                .then(Commands.literal(SkinGrant.RANDOM_PIECE)
                    .executes(ctx -> applyGrant(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                        SkinGrant.RANDOM_PIECE)))
                .then(Commands.literal(SkinGrant.RANDOM_SET)
                    .executes(ctx -> applyGrant(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                        SkinGrant.RANDOM_SET)))
                .then(Commands.literal("legendary")
                    .executes(ctx -> unlockByRarity(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                        SkinCatalog.Rarity.LEGENDARY))
                    .then(Commands.argument("random", StringArgumentType.word()).suggests(randomWords)
                        .executes(ctx -> applyGrant(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                            "legendary " + StringArgumentType.getString(ctx, "random")))))
                .then(Commands.literal("rarity")
                    .then(Commands.argument("tier", StringArgumentType.word()).suggests(rarityIds)
                        .executes(ctx -> unlockByRarityName(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "tier")))
                        .then(Commands.argument("random", StringArgumentType.word()).suggests(randomWords)
                            .executes(ctx -> applyGrant(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                                "rarity " + StringArgumentType.getString(ctx, "tier")
                                    + " " + StringArgumentType.getString(ctx, "random"))))))
                .then(Commands.literal("origin")
                    .then(Commands.argument("origin", StringArgumentType.word()).suggests(originIds)
                        .executes(ctx -> unlockOrigin(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "origin")))))
                .then(Commands.literal("current")
                    .then(Commands.argument("selector", StringArgumentType.word()).suggests(currentSelectors)
                        .executes(ctx -> unlockForCurrentOrigin(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "selector"), "full"))
                        .then(Commands.argument("piece", StringArgumentType.word()).suggests(genericPieces)
                            .executes(ctx -> unlockForCurrentOrigin(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "selector"),
                                StringArgumentType.getString(ctx, "piece"))))))
                .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                    .executes(ctx -> unlockFlex(ctx.getSource(),
                        EntityArgument.getPlayers(ctx, "players"),
                        StringArgumentType.getString(ctx, "target"), null, null))
                    .then(Commands.argument("arg2", StringArgumentType.word()).suggests(arg2Suggest)
                        .executes(ctx -> unlockFlex(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "target"),
                            StringArgumentType.getString(ctx, "arg2"), null))
                        .then(Commands.argument("arg3", StringArgumentType.word()).suggests(arg3Suggest)
                            .executes(ctx -> unlockFlex(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "target"),
                                StringArgumentType.getString(ctx, "arg2"),
                                StringArgumentType.getString(ctx, "arg3")))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildRevokeBranch(
            String literal,
            SuggestionProvider<CommandSourceStack> originIds,
            SuggestionProvider<CommandSourceStack> skinOrOriginIds,
            SuggestionProvider<CommandSourceStack> currentSelectors,
            SuggestionProvider<CommandSourceStack> arg2Suggest,
            SuggestionProvider<CommandSourceStack> arg3Suggest,
            SuggestionProvider<CommandSourceStack> genericPieces) {
        return Commands.literal(literal)
            .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
            .then(Commands.argument("players", EntityArgument.players())
                .then(Commands.literal("all")
                    .executes(ctx -> lockAll(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"))))
                .then(Commands.literal("legendary")
                    .executes(ctx -> lockByRarity(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                        SkinCatalog.Rarity.LEGENDARY)))
                .then(Commands.literal("origin")
                    .then(Commands.argument("origin", StringArgumentType.word()).suggests(originIds)
                        .executes(ctx -> lockOrigin(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "origin")))))
                .then(Commands.literal("current")
                    .then(Commands.argument("selector", StringArgumentType.word()).suggests(currentSelectors)
                        .executes(ctx -> lockForCurrentOrigin(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "selector"), "full"))
                        .then(Commands.argument("piece", StringArgumentType.word()).suggests(genericPieces)
                            .executes(ctx -> lockForCurrentOrigin(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "selector"),
                                StringArgumentType.getString(ctx, "piece"))))))
                .then(Commands.argument("target", StringArgumentType.word()).suggests(skinOrOriginIds)
                    .executes(ctx -> lockFlex(ctx.getSource(),
                        EntityArgument.getPlayers(ctx, "players"),
                        StringArgumentType.getString(ctx, "target"), null, null))
                    .then(Commands.argument("arg2", StringArgumentType.word()).suggests(arg2Suggest)
                        .executes(ctx -> lockFlex(ctx.getSource(),
                            EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "target"),
                            StringArgumentType.getString(ctx, "arg2"), null))
                        .then(Commands.argument("arg3", StringArgumentType.word()).suggests(arg3Suggest)
                            .executes(ctx -> lockFlex(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "target"),
                                StringArgumentType.getString(ctx, "arg2"),
                                StringArgumentType.getString(ctx, "arg3")))))));
    }

    // ---------------------------------------------------------------- smart tab-completion & resolution

    private static List<String> suggestSecondToken(String target, boolean includeNextAndRandom) {
        List<SkinCatalog.Entry> originEntries = SkinCatalog.forOrigin(target);
        if (!originEntries.isEmpty()) {
            List<String> nums = new ArrayList<>(originEntries.size() + 3);
            nums.add("legendary");
            if (includeNextAndRandom) {
                nums.add(SkinGrant.RANDOM_PIECE);
                nums.add(SkinGrant.RANDOM_SET);
            }
            for (SkinCatalog.Entry e : originEntries) nums.add(Integer.toString(e.index()));
            return nums;
        }
        Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(target);
        if (direct.isPresent()) {
            return suggestPieceModes(direct.get(), includeNextAndRandom);
        }
        return List.of();
    }

    static List<String> suggestPieceModes(SkinCatalog.Entry entry, boolean includeNextAndRandom) {
        if (entry == null) {
            return includeNextAndRandom
                ? List.of("full", "next", "random", "head", "torso", "back", "right_arm", "left_arm")
                : List.of("full", "head", "torso", "back", "right_arm", "left_arm");
        }
        if (entry.isWholeSetOnly()) {
            return List.of("full");
        }
        List<String> out = new ArrayList<>();
        out.add("full");
        if (includeNextAndRandom && entry.slotCount() > 1) {
            out.add("next");
            out.add("random");
        }
        for (CosmeticSlot slot : entry.slots()) {
            out.add(slot.key());
        }
        return out;
    }

    private static Optional<SkinCatalog.Entry> resolveByOriginAndToken(String origin, String selector) {
        if (selector == null || selector.isBlank()) return Optional.empty();
        if ("legendary".equalsIgnoreCase(selector)) {
            return SkinCatalog.legendaryForOrigin(origin);
        }
        try {
            int idx = Integer.parseInt(selector);
            return SkinCatalog.byOriginAndIndex(origin, idx);
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    private record ResolvedTarget(SkinCatalog.Entry entry, String pieceMode) { }

    private static Optional<ResolvedTarget> resolveFlex(String target, String arg2, String arg3) {
        if (target == null || target.isBlank()) return Optional.empty();
        Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(target);
        if (direct.isPresent()) {
            if (arg3 != null) return Optional.empty();
            return Optional.of(new ResolvedTarget(direct.get(), arg2 == null ? "full" : arg2));
        }
        if (arg2 != null) {
            Optional<SkinCatalog.Entry> byOrigin = resolveByOriginAndToken(target, arg2);
            if (byOrigin.isPresent()) {
                return Optional.of(new ResolvedTarget(byOrigin.get(), arg3 == null ? "full" : arg3));
            }
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------- grant / unlock handlers

    private static int unlockFlex(CommandSourceStack source, Collection<ServerPlayer> targets,
                                  String target, String arg2, String arg3) {
        if (arg2 != null && arg3 == null && !SkinCatalog.forOrigin(target).isEmpty()
                && (SkinGrant.RANDOM_PIECE.equalsIgnoreCase(arg2) || SkinGrant.RANDOM_SET.equalsIgnoreCase(arg2))) {
            return applyGrant(source, targets, target + " " + arg2);
        }
        Optional<ResolvedTarget> resolved = resolveFlex(target, arg2, arg3);
        if (resolved.isEmpty()) {
            String desc = target + (arg2 != null ? " " + arg2 : "") + (arg3 != null ? " " + arg3 : "");
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", desc));
            return 0;
        }
        return grantEntryWithMode(source, targets, resolved.get().entry(), resolved.get().pieceMode());
    }

    /** Gives each player what a {@link SkinGrant} names, the way a Wardrobe Scroll would. */
    private static int applyGrant(CommandSourceStack source, Collection<ServerPlayer> targets, String rawGrant) {
        String grant = SkinGrant.normalize(rawGrant);
        Component problem = SkinGrant.check(grant);
        if (problem != null) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.grant.bad", problem));
            return 0;
        }
        int unlocked = 0;
        SkinGrantData data = SkinGrantData.of(grant);
        for (ServerPlayer player : targets) {
            SkinGrant.Result result = SkinGrantService.use(player, data, "command");
            if (result.problem() != null) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.grant.failed",
                    player.getGameProfile().getName(), result.problem()));
                continue;
            }
            unlocked += result.unlocked();
        }
        int total = unlocked;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.grant.done",
            SkinGrant.describe(grant), total, targets.size()), true);
        return total;
    }

    // ---------------------------------------------------------------- Wardrobe Scrolls

    /**
     * {@code /ygg skin scroll <players> [count] <grant...>}: hands out Wardrobe Scrolls. The grant is
     * typed word by word with the same suggestions as {@code give}, e.g. {@code elf 3 head} (one piece),
     * {@code elf 3} (the whole skin), {@code random_set} (a random skin).
     */
    private static LiteralArgumentBuilder<CommandSourceStack> buildScrollBranch(String literal) {
        SuggestionProvider<CommandSourceStack> grantWords = (ctx, builder) -> suggestGrantWords(builder);
        return Commands.literal(literal)
            .requires(source -> source.hasPermission(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel))
            .then(Commands.argument("players", EntityArgument.players())
                // a random set or piece of one origin (any, or the reader's own) and one rarity (or any):
                // /ygg skin scroll @p random elf epic piece 3
                .then(Commands.literal("random")
                    .then(Commands.argument("origin", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggestRandomOrigins(builder))
                        .executes(ctx -> giveRandomScrolls(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "origin"), "any", "set", 1))
                        .then(Commands.argument("rarity", StringArgumentType.word())
                            .suggests((ctx, builder) -> suggestRandomRarities(StringArgumentType.getString(ctx, "origin"), builder))
                            .executes(ctx -> giveRandomScrolls(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "origin"), StringArgumentType.getString(ctx, "rarity"),
                                "set", 1))
                            .then(Commands.argument("kind", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestRandomKinds(builder))
                                .executes(ctx -> giveRandomScrolls(ctx.getSource(),
                                    EntityArgument.getPlayers(ctx, "players"), StringArgumentType.getString(ctx, "origin"),
                                    StringArgumentType.getString(ctx, "rarity"), StringArgumentType.getString(ctx, "kind"), 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 64 * 36))
                                    .executes(ctx -> giveRandomScrolls(ctx.getSource(),
                                        EntityArgument.getPlayers(ctx, "players"),
                                        StringArgumentType.getString(ctx, "origin"),
                                        StringArgumentType.getString(ctx, "rarity"),
                                        StringArgumentType.getString(ctx, "kind"),
                                        IntegerArgumentType.getInteger(ctx, "count"))))))))
                // by the set's name or id: /ygg skin scroll @p set "Moon Silver" head 3
                .then(Commands.literal("set")
                    .then(Commands.argument("set", StringArgumentType.string())
                        .suggests((ctx, builder) -> suggestSets(builder))
                        .executes(ctx -> giveSetScrolls(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "set"), "full", 1))
                        .then(Commands.argument("part", StringArgumentType.word())
                            .suggests((ctx, builder) -> suggestSetParts(StringArgumentType.getString(ctx, "set"), builder))
                            .executes(ctx -> giveSetScrolls(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                                StringArgumentType.getString(ctx, "set"), StringArgumentType.getString(ctx, "part"), 1))
                            .then(Commands.argument("count", IntegerArgumentType.integer(1, 64 * 36))
                                .executes(ctx -> giveSetScrolls(ctx.getSource(),
                                    EntityArgument.getPlayers(ctx, "players"), StringArgumentType.getString(ctx, "set"),
                                    StringArgumentType.getString(ctx, "part"), IntegerArgumentType.getInteger(ctx, "count")))))))
                // the count goes first: a grant is several words, so it cannot be followed by one
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 64 * 36))
                    .then(Commands.argument("grant", StringArgumentType.greedyString()).suggests(grantWords)
                        .executes(ctx -> giveScrolls(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                            IntegerArgumentType.getInteger(ctx, "count"),
                            StringArgumentType.getString(ctx, "grant")))))
                .then(Commands.argument("grant", StringArgumentType.greedyString()).suggests(grantWords)
                    .executes(ctx -> giveScrolls(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"), 1,
                        StringArgumentType.getString(ctx, "grant")))));
    }

    /**
     * Sets for {@code set <set>}: by name in quotes when nothing or a name is being typed (a quote or
     * letters outside ASCII), by id otherwise. Each comes with its origin, rarity and pieces.
     */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestSets(SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        boolean byName = typed.isEmpty() || typed.startsWith("\"") || typed.chars().anyMatch(c -> c > 127);
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            if (!SkinSetNames.matches(entry, typed, SkinSetNames::displayName)) continue;
            String text = byName ? SkinSetNames.quoted(SkinSetNames.displayName(entry)) : entry.id();
            builder.suggest(text, setTip(entry));
        }
        return builder.buildFuture();
    }

    /** What may follow a set: the whole set, the next or a random piece, or one of its pieces. */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestSetParts(String typedSet, SuggestionsBuilder builder) {
        List<SkinCatalog.Entry> found = SkinSetNames.find(typedSet);
        if (found.size() != 1) return builder.buildFuture();
        SkinCatalog.Entry entry = found.get(0);
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String part : suggestPieceModes(entry, true)) {
            if (part.startsWith(typed)) builder.suggest(part, partTip(entry, part));
        }
        return builder.buildFuture();
    }

    private static int giveSetScrolls(CommandSourceStack source, Collection<ServerPlayer> targets, String typedSet,
                                      String rawPart, int count) {
        List<SkinCatalog.Entry> found = SkinSetNames.find(typedSet);
        if (found.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.no_set", typedSet));
            return 0;
        }
        if (found.size() > 1) {
            MutableComponent names = Component.empty();
            for (int i = 0; i < Math.min(6, found.size()); i++) {
                if (i > 0) names.append(", ");
                names.append(Component.translatable(found.get(i).translationKey())
                    .withStyle(found.get(i).rarity().chatColor()));
            }
            if (found.size() > 6) names.append(" …");
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.many_sets",
                typedSet, found.size(), names));
            return 0;
        }
        SkinCatalog.Entry entry = found.get(0);
        Component name = Component.translatable(entry.translationKey());
        String part = rawPart.trim().toLowerCase(Locale.ROOT);
        String grant;
        switch (part) {
            case "full", "whole", "set" -> grant = entry.id();
            case "next", "piece", "random" -> {
                if (entry.isWholeSetOnly()) {
                    source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.whole_only", name));
                    return 0;
                }
                grant = entry.id() + ("random".equals(part) ? " random" : " next");
            }
            default -> {
                CosmeticSlot slot = CosmeticSlot.parse(part);
                if (slot == null || !entry.hasSlot(slot)) {
                    source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.no_part",
                        name, rawPart, slotNames(new ArrayList<>(entry.slots()))));
                    return 0;
                }
                if (entry.isWholeSetOnly()) {
                    source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.whole_only", name));
                    return 0;
                }
                grant = entry.id() + " " + slot.key();
            }
        }
        return giveScrolls(source, targets, count, grant);
    }

    /** {@code any}, {@code current} and every origin, each with its name and how many sets it has. */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestRandomOrigins(SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        if ("any".startsWith(typed)) {
            builder.suggest("any", Component.translatable("command.yggdrasil_origins.skin.scroll.random.any_origin",
                SkinCatalog.all().size()));
        }
        if ("current".startsWith(typed)) {
            builder.suggest("current", Component.translatable("command.yggdrasil_origins.skin.scroll.random.current"));
        }
        for (String origin : SkinCatalog.origins()) {
            if (!origin.startsWith(typed) && !SharedSuggestionProvider.matchesSubStr(typed, origin)) continue;
            builder.suggest(origin, Component.translatable("command.yggdrasil_origins.skin.scroll.random.origin",
                originName(origin), SkinCatalog.forOrigin(origin).size()));
        }
        return builder.buildFuture();
    }

    /** {@code any} and the rarities, each with how many sets of the chosen origin have it. */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestRandomRarities(String originWord, SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        List<SkinCatalog.Entry> pool = randomPool(originWord);
        if ("any".startsWith(typed)) {
            builder.suggest("any", pool == null
                ? Component.translatable("command.yggdrasil_origins.skin.scroll.random.any_rarity_current")
                : Component.translatable("command.yggdrasil_origins.skin.scroll.random.any_rarity", pool.size()));
        }
        for (SkinCatalog.Rarity rarity : SkinCatalog.Rarity.values()) {
            if (!rarity.key().startsWith(typed)) continue;
            Component name = Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor());
            if (pool == null) {
                builder.suggest(rarity.key(), name);
                continue;
            }
            int sets = (int) pool.stream().filter(e -> e.rarity() == rarity).count();
            builder.suggest(rarity.key(), Component.translatable(
                "command.yggdrasil_origins.skin.scroll.random.rarity", name, sets));
        }
        return builder.buildFuture();
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestRandomKinds(SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        if ("set".startsWith(typed)) {
            builder.suggest("set", Component.translatable("command.yggdrasil_origins.skin.scroll.random.kind.set"));
        }
        if ("piece".startsWith(typed)) {
            builder.suggest("piece", Component.translatable("command.yggdrasil_origins.skin.scroll.random.kind.piece"));
        }
        return builder.buildFuture();
    }

    /** The sets a random scroll draws from: one origin's, every set ({@code any}), or null for {@code current}. */
    private static List<SkinCatalog.Entry> randomPool(String originWord) {
        String word = originWord.trim().toLowerCase(Locale.ROOT);
        if ("current".equals(word)) return null;
        if ("any".equals(word) || "all".equals(word)) return SkinCatalog.all();
        return SkinCatalog.forOrigin(SkinCatalog.originPathOf(word));
    }

    /**
     * Scrolls with a random set or piece of one origin ({@code any}: every origin, {@code current}: the
     * reader's own) and one rarity ({@code any}: every rarity). Refused when nothing fits, so a scroll
     * that could never give anything is not made.
     */
    private static int giveRandomScrolls(CommandSourceStack source, Collection<ServerPlayer> targets,
                                         String originWord, String rarityWord, String kindWord, int count) {
        String kind = kindWord.trim().toLowerCase(Locale.ROOT);
        boolean piece;
        switch (kind) {
            case "set", "full", "whole" -> piece = false;
            case "piece", "part" -> piece = true;
            default -> {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.random.bad_kind", kindWord));
                return 0;
            }
        }
        String rarityKey = rarityWord.trim().toLowerCase(Locale.ROOT);
        SkinCatalog.Rarity rarity = null;
        if (!"any".equals(rarityKey) && !"all".equals(rarityKey)) {
            rarity = SkinGrant.rarity(rarityKey);
            if (rarity == null) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.random.bad_rarity",
                    rarityWord));
                return 0;
            }
        }
        String random = piece ? SkinGrant.RANDOM_PIECE : SkinGrant.RANDOM_SET;
        String word = originWord.trim().toLowerCase(Locale.ROOT);
        String grant;
        if ("any".equals(word) || "all".equals(word)) {
            grant = rarity == null ? random : "rarity " + rarity.key() + " " + random;
            rarity = null; // the grant says it already
        } else if ("current".equals(word)) {
            grant = "current " + random;
        } else {
            String origin = SkinCatalog.originPathOf(word);
            if (SkinCatalog.forOrigin(origin).isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.random.bad_origin",
                    originWord));
                return 0;
            }
            grant = origin + " " + random;
        }
        SkinGrantData.Filter filter = rarity == null ? SkinGrantData.Filter.NONE
            : new SkinGrantData.Filter(Optional.of(rarity), Optional.empty(), Optional.empty(),
                List.of(), List.of(), List.of(), Optional.empty());
        SkinGrantData data = new SkinGrantData(Optional.of(grant), List.of(), filter, true,
            Optional.empty(), Optional.empty(), Optional.empty());
        // nothing to draw from: say so instead of handing out a scroll that never works
        SkinGrantService.Preview preview = SkinGrantService.preview(grant, filter, null, null);
        if (preview != null && preview.choices() == 0) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.random.none",
                SkinGrant.describe(grant), rarity == null ? Component.literal("—")
                    : Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor())));
            return 0;
        }
        return giveScrollData(source, targets, count, data);
    }

    /** "Moon Silver — Elf, Rare: Head, Back": the tooltip of a set in command suggestions. */
    private static Component setTip(SkinCatalog.Entry entry) {
        return Component.translatable("command.yggdrasil_origins.skin.scroll.set_tip",
            Component.translatable(entry.translationKey()).withStyle(entry.rarity().chatColor()),
            originName(entry.origin()),
            Component.translatable(entry.rarity().translationKey()).withStyle(entry.rarity().chatColor()),
            slotNames(new ArrayList<>(entry.slots())));
    }

    /** The tooltip of a part word ({@code full}, {@code next}, {@code random}, a slot) for {@code entry}. */
    private static Component partTip(SkinCatalog.Entry entry, String part) {
        return switch (part) {
            case "full", "set" -> entry == null
                ? Component.translatable("command.yggdrasil_origins.skin.scroll.part.full_any")
                : Component.translatable("command.yggdrasil_origins.skin.scroll.part.full",
                    slotNames(new ArrayList<>(entry.slots())));
            case "next", "piece" -> Component.translatable("command.yggdrasil_origins.skin.scroll.part.next");
            case "random" -> Component.translatable("command.yggdrasil_origins.skin.scroll.part.random");
            default -> {
                CosmeticSlot slot = CosmeticSlot.parse(part);
                yield slot == null ? Component.literal(part)
                    : Component.translatable("command.yggdrasil_origins.skin.scroll.part.slot", slotComponent(slot));
            }
        };
    }

    private static Component slotNames(List<CosmeticSlot> slots) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < slots.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(slotComponent(slots.get(i)));
        }
        return out;
    }

    /**
     * Suggests the next word of a grant typed into one greedy argument, each with what it means:
     * a set by number or id shows the set's name, a piece or mode word what it gives.
     */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestGrantWords(SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        int lastSpace = typed.lastIndexOf(' ');
        String before = typed.substring(0, lastSpace + 1);
        SuggestionsBuilder word = builder.createOffset(builder.getStart() + lastSpace + 1);
        String start = word.getRemaining().toLowerCase(Locale.ROOT);
        for (String next : SkinGrant.nextWords(before)) {
            if (!next.startsWith(start) && !SharedSuggestionProvider.matchesSubStr(start, next)) continue;
            Component tip = grantWordTip(before, next);
            if (tip == null) word.suggest(next);
            else word.suggest(next, tip);
        }
        return word.buildFuture();
    }

    /** What one suggested grant word stands for, or null when it speaks for itself. */
    private static Component grantWordTip(String before, String next) {
        List<String> t = SkinGrant.tokens(before);
        Optional<SkinCatalog.Entry> direct = SkinCatalog.byId(next);
        if (direct.isPresent()) return setTip(direct.get());
        if (t.isEmpty()) {
            return SkinCatalog.origins().contains(next) ? originName(next) : null;
        }
        String head = t.get(0);
        if (t.size() == 1 && "origin".equals(head)) return originName(next);
        if (t.size() == 1 && "rarity".equals(head)) {
            SkinCatalog.Rarity rarity = SkinGrant.rarity(next);
            return rarity == null ? null : Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor());
        }
        if (t.size() == 1 && SkinGrant.isSelector(next) && !"current".equals(head) && !"legendary".equals(head)
                && !"rarity".equals(head)) {
            return SkinGrant.byOriginSelector(SkinCatalog.originPathOf(head), next).map(SkinCommands::setTip).orElse(null);
        }
        boolean mode = (t.size() == 1 && SkinCatalog.byId(head).isPresent())
            || (t.size() == 2 && SkinGrant.isSelector(t.get(1)));
        if (mode) {
            SkinCatalog.Entry entry = SkinCatalog.byId(head)
                .or(() -> "current".equals(head) ? Optional.empty()
                    : SkinGrant.byOriginSelector(SkinCatalog.originPathOf(head), t.get(1)))
                .orElse(null);
            return partTip(entry, next);
        }
        return null;
    }

    private static int giveScrolls(CommandSourceStack source, Collection<ServerPlayer> targets, int count,
                                   String rawGrant) {
        String grant = SkinGrant.normalize(rawGrant);
        Component problem = SkinGrant.check(grant);
        if (problem != null) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.scroll.bad", problem));
            return 0;
        }
        return giveScrollData(source, targets, count, SkinGrantData.of(grant));
    }

    /** Puts {@code count} scrolls giving {@code data} into each player's inventory (or at their feet). */
    private static int giveScrollData(CommandSourceStack source, Collection<ServerPlayer> targets, int count,
                                      SkinGrantData data) {
        for (ServerPlayer player : targets) {
            handOver(player, data, count, "command", source.getTextName() + " -> " + player.getGameProfile().getName());
            SkinStorage.logEvent("SCROLL_GIVE", source.getTextName() + " gave " + count + " scroll(s) "
                + data.summary() + " to " + player.getGameProfile().getName(), false);
        }
        MutableComponent what = YggItems.skinScroll(data).getHoverName().copy();
        data.grant().ifPresent(grant -> what.append(Component.literal(" ("))
            .append(SkinGrant.describe(grant)).append(Component.literal(")")));
        if (targets.size() == 1) {
            String name = targets.iterator().next().getGameProfile().getName();
            source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.scroll.given",
                count, what, name), true);
        } else {
            source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.scroll.given_multi",
                count, what, targets.size()), true);
        }
        return targets.size();
    }

    /**
     * Puts {@code count} scrolls giving {@code data} into the player's inventory (or at their feet),
     * each stack sealed as made by {@code source}.
     */
    private static void handOver(ServerPlayer player, SkinGrantData data, int count, String source, String madeBy) {
        int left = count;
        while (left > 0) {
            ItemStack scroll = YggItems.skinScroll(data);
            int batch = Math.min(left, scroll.getMaxStackSize());
            scroll.setCount(batch);
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.sealNew(scroll, source, madeBy);
            left -= batch;
            boolean added = player.getInventory().add(scroll);
            if (!added || !scroll.isEmpty()) {
                ItemEntity dropped = player.drop(scroll, false);
                if (dropped != null) {
                    dropped.setNoPickUpDelay();
                    dropped.setTarget(player.getUUID());
                }
            }
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F,
            ((player.getRandom().nextFloat() - player.getRandom().nextFloat()) * 0.7F + 1.0F) * 2.0F);
        player.containerMenu.broadcastChanges();
    }

    /**
     * An admin takes one Wardrobe Scroll in the wardrobe: a skin, a piece of it, or a random one
     * (see {@link SkinGrant#forWardrobe}, {@link SkinGrant#randomGrant}). Anyone below the admin
     * permission level, or a grant that would give nothing, gets nothing.
     */
    public static void takeFromWardrobe(ServerPlayer player, String rawGrant) {
        if (!player.hasPermissions(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().adminPermissionLevel)) {
            return;
        }
        String grant = SkinGrant.normalize(rawGrant);
        if (grant.isEmpty() || SkinGrant.check(grant) != null) return;
        SkinGrantData data = SkinGrantData.of(grant);
        handOver(player, data, 1, "wardrobe", player.getGameProfile().getName());
        SkinStorage.logEvent("SCROLL_TAKE", player.getGameProfile().getName() + " took a scroll "
            + data.summary() + " in the wardrobe", false);
        player.displayClientMessage(Component.translatable("message.yggdrasil_origins.scroll_taken",
            YggItems.skinScroll(data).getHoverName()), true);
    }

    private static int unlockForCurrentOrigin(CommandSourceStack source, Collection<ServerPlayer> targets,
                                              String selector, String pieceMode) {
        String cleanSel = selector.trim().toLowerCase(Locale.ROOT);
        if ("random_piece".equals(cleanSel)) {
            return grantRandomOriginPiece(source, targets);
        }
        if ("random_set".equals(cleanSel)) {
            return grantRandomOriginSet(source, targets);
        }
        int totalAffected = 0;
        for (ServerPlayer player : targets) {
            String origin = StyleManager.currentOriginPath(player);
            if (origin.isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.customise.no_origin",
                    player.getGameProfile().getName()));
                continue;
            }
            Optional<SkinCatalog.Entry> entryOpt = resolveByOriginAndToken(origin, cleanSel);
            if (entryOpt.isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown",
                    origin + " #" + selector));
                continue;
            }
            totalAffected += grantEntryWithMode(source, List.of(player), entryOpt.get(), pieceMode);
        }
        return totalAffected;
    }

    private static int grantRandomOriginPiece(CommandSourceStack source, Collection<ServerPlayer> targets) {
        int granted = 0;
        for (ServerPlayer player : targets) {
            String origin = StyleManager.currentOriginPath(player);
            if (origin.isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.customise.no_origin",
                    player.getGameProfile().getName()));
                continue;
            }
            Set<String> owned = StyleManager.unlockedSkins(player);
            List<SkinCatalog.Entry> candidates = new ArrayList<>();
            for (SkinCatalog.Entry e : SkinCatalog.forOrigin(origin)) {
                if (!e.isWholeSetOnly() && !SkinUnlocks.missingSlots(owned, e.id()).isEmpty()) {
                    candidates.add(e);
                }
            }
            if (candidates.isEmpty()) {
                source.sendSuccess(() -> Component.translatable(
                    "command.yggdrasil_origins.skin.already_all_pieces",
                    player.getGameProfile().getName()), false);
                continue;
            }
            SkinCatalog.Entry picked = candidates.get(RNG.nextInt(candidates.size()));
            StyleManager.PieceGrantResult res = StyleManager.unlockRandomPiece(player, picked.id());
            if (res.granted() && res.slot() != null) {
                granted++;
                notifyPieceUnlock(player, picked, res);
                source.sendSuccess(() -> Component.translatable(
                    "command.yggdrasil_origins.skin.unlock.piece",
                    slotComponent(res.slot()),
                    Component.translatable(picked.translationKey()),
                    res.ownedCount(), res.totalCount(),
                    player.getGameProfile().getName()), true);
            }
        }
        return granted;
    }

    private static int grantRandomOriginSet(CommandSourceStack source, Collection<ServerPlayer> targets) {
        int granted = 0;
        for (ServerPlayer player : targets) {
            String origin = StyleManager.currentOriginPath(player);
            if (origin.isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.customise.no_origin",
                    player.getGameProfile().getName()));
                continue;
            }
            Set<String> owned = StyleManager.unlockedSkins(player);
            List<SkinCatalog.Entry> candidates = new ArrayList<>();
            for (SkinCatalog.Entry e : SkinCatalog.forOrigin(origin)) {
                if (!SkinUnlocks.hasFullSet(owned, e.id())) candidates.add(e);
            }
            if (candidates.isEmpty()) {
                source.sendSuccess(() -> Component.translatable(
                    "command.yggdrasil_origins.skin.already_all_pieces",
                    player.getGameProfile().getName()), false);
                continue;
            }
            SkinCatalog.Entry picked = candidates.get(RNG.nextInt(candidates.size()));
            if (StyleManager.unlockSkin(player, picked.id())) {
                granted++;
                notifyUnlock(player, picked);
                source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.unlock.one",
                    Component.translatable(picked.translationKey()), picked.id(), 1, 1), true);
            }
        }
        return granted;
    }

    private static int grantEntryWithMode(CommandSourceStack source, Collection<ServerPlayer> targets,
                                          SkinCatalog.Entry entry, String rawMode) {
        String mode = rawMode == null ? "full" : rawMode.trim().toLowerCase(Locale.ROOT);
        if ("full".equals(mode) || "set".equals(mode) || "all".equals(mode)) {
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

        if (entry.isWholeSetOnly()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.whole_only_no_pieces",
                Component.translatable(entry.translationKey()), entry.id()));
            return 0;
        }

        if ("next".equals(mode) || "piece".equals(mode) || "random".equals(mode)) {
            boolean random = "random".equals(mode);
            int granted = 0;
            int completed = 0;
            CosmeticSlot lastSlot = null;
            int lastOwned = 0;
            for (ServerPlayer player : targets) {
                StyleManager.PieceGrantResult res = random
                    ? StyleManager.unlockRandomPiece(player, entry.id())
                    : StyleManager.unlockNextPiece(player, entry.id());
                if (res.granted() && res.slot() != null) {
                    granted++;
                    if (res.completedFullSet()) completed++;
                    lastSlot = res.slot();
                    lastOwned = res.ownedCount();
                    notifyPieceUnlock(player, entry, res);
                }
            }
            if (granted == 0) {
                source.sendSuccess(() -> Component.translatable(
                    "command.yggdrasil_origins.skin.unlock.piece_already_complete",
                    Component.translatable(entry.translationKey()), targets.size()), false);
                return 0;
            }
            if (targets.size() == 1 && lastSlot != null) {
                CosmeticSlot slot = lastSlot;
                int ownedNow = lastOwned;
                String pName = targets.iterator().next().getGameProfile().getName();
                source.sendSuccess(() -> Component.translatable(
                    "command.yggdrasil_origins.skin.unlock.piece",
                    slotComponent(slot), Component.translatable(entry.translationKey()),
                    ownedNow, entry.slotCount(), pName), true);
            } else {
                int gCount = granted;
                int cCount = completed;
                source.sendSuccess(() -> Component.translatable(
                    "command.yggdrasil_origins.skin.unlock.piece_multi",
                    Component.translatable(entry.translationKey()), gCount, targets.size(), cCount), true);
            }
            return granted;
        }

        CosmeticSlot slot = CosmeticSlot.parse(mode);
        if (slot == null || !entry.hasSlot(slot)) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.slot_missing",
                mode, Component.translatable(entry.translationKey()), formatSlotList(entry.slots())));
            return 0;
        }

        int granted = 0;
        int lastOwned = 0;
        for (ServerPlayer player : targets) {
            StyleManager.PieceGrantResult res = StyleManager.unlockSkinPiece(player, entry.id(), slot);
            if (res.granted()) {
                granted++;
                lastOwned = res.ownedCount();
                notifyPieceUnlock(player, entry, res);
            }
        }
        int gCount = granted;
        int ownedNow = lastOwned;
        if (targets.size() == 1 && gCount == 1) {
            String pName = targets.iterator().next().getGameProfile().getName();
            source.sendSuccess(() -> Component.translatable(
                "command.yggdrasil_origins.skin.unlock.piece",
                slotComponent(slot), Component.translatable(entry.translationKey()),
                ownedNow, entry.slotCount(), pName), true);
        } else {
            source.sendSuccess(() -> Component.translatable(
                "command.yggdrasil_origins.skin.unlock.piece_slot_multi",
                slotComponent(slot), Component.translatable(entry.translationKey()),
                gCount, targets.size()), true);
        }
        return Math.max(1, gCount);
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
                sendUnlockMessage(player, Component.translatable(
                    "command.yggdrasil_origins.skin.notify_origin",
                    originName(cleanOrigin),
                    added));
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
                sendUnlockMessage(player, Component.translatable(
                    "command.yggdrasil_origins.skin.notify_all", added));
            }
        }
        int addedSum = totalAdded;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.unlock.all",
            addedSum, targets.size()), true);
        return Math.max(1, addedSum);
    }

    private static int unlockByRarityName(CommandSourceStack source, Collection<ServerPlayer> targets, String rawTier) {
        for (SkinCatalog.Rarity r : SkinCatalog.Rarity.values()) {
            if (r.key().equalsIgnoreCase(rawTier)) {
                return unlockByRarity(source, targets, r);
            }
        }
        source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", rawTier));
        return 0;
    }

    private static int unlockByRarity(CommandSourceStack source, Collection<ServerPlayer> targets,
                                      SkinCatalog.Rarity rarity) {
        List<SkinCatalog.Entry> entries = SkinCatalog.byRarity(rarity);
        int totalAdded = 0;
        for (ServerPlayer player : targets) {
            int added = 0;
            for (SkinCatalog.Entry entry : entries) {
                if (StyleManager.unlockSkin(player, entry.id())) added++;
            }
            totalAdded += added;
            if (added > 0) {
                sendUnlockMessage(player, Component.translatable(
                    "command.yggdrasil_origins.skin.notify_rarity",
                    Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor(), ChatFormatting.BOLD),
                    added), rarity.isLegendary());
            }
        }
        int addedSum = totalAdded;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.unlock.all",
            addedSum, targets.size()), true);
        return Math.max(1, addedSum);
    }

    // ---------------------------------------------------------------- lock / take handlers

    private static int lockFlex(CommandSourceStack source, Collection<ServerPlayer> targets,
                                String target, String arg2, String arg3) {
        Optional<ResolvedTarget> resolved = resolveFlex(target, arg2, arg3);
        if (resolved.isEmpty()) {
            String desc = target + (arg2 != null ? " " + arg2 : "") + (arg3 != null ? " " + arg3 : "");
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", desc));
            return 0;
        }
        SkinCatalog.Entry entry = resolved.get().entry();
        String pieceMode = resolved.get().pieceMode();
        if (targets.size() > 1) {
            return guardBulkRevoke(source, targets, entry.id() + " (" + pieceMode + ")",
                player -> countMatchingEntry(player, entry, pieceMode),
                (src, players) -> revokeEntryWithMode(src, players, entry, pieceMode));
        }
        return revokeEntryWithMode(source, targets, entry, pieceMode);
    }

    private static int lockForCurrentOrigin(CommandSourceStack source, Collection<ServerPlayer> targets,
                                            String selector, String pieceMode) {
        if (targets.size() > 1) {
            return guardBulkRevoke(source, targets, "current " + selector + " (" + pieceMode + ")",
                player -> {
                    String origin = StyleManager.currentOriginPath(player);
                    Optional<SkinCatalog.Entry> entryOpt = origin.isEmpty()
                        ? Optional.empty() : resolveByOriginAndToken(origin, selector);
                    return entryOpt.map(e -> countMatchingEntry(player, e, pieceMode)).orElse(0);
                },
                (src, players) -> executeLockForCurrentOrigin(src, players, selector, pieceMode));
        }
        return executeLockForCurrentOrigin(source, targets, selector, pieceMode);
    }

    private static int executeLockForCurrentOrigin(CommandSourceStack source, Collection<ServerPlayer> targets,
                                                   String selector, String pieceMode) {
        int total = 0;
        for (ServerPlayer player : targets) {
            String origin = StyleManager.currentOriginPath(player);
            if (origin.isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.customise.no_origin",
                    player.getGameProfile().getName()));
                continue;
            }
            Optional<SkinCatalog.Entry> entryOpt = resolveByOriginAndToken(origin, selector);
            if (entryOpt.isEmpty()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown",
                    origin + " #" + selector));
                continue;
            }
            total += revokeEntryWithMode(source, List.of(player), entryOpt.get(), pieceMode);
        }
        return total;
    }

    private static int countMatchingEntry(ServerPlayer player, SkinCatalog.Entry entry, String rawMode) {
        Set<String> owned = StyleManager.storedUnlocks(player);
        if (owned.isEmpty()) return 0;
        String mode = rawMode == null ? "full" : rawMode.trim().toLowerCase(Locale.ROOT);
        if ("full".equals(mode) || "set".equals(mode) || "all".equals(mode)) {
            return SkinUnlocks.hasAnyPiece(owned, entry.id()) ? 1 : 0;
        }
        CosmeticSlot slot = CosmeticSlot.parse(mode);
        return (slot != null && SkinUnlocks.hasSlot(owned, entry.id(), slot)) ? 1 : 0;
    }

    private static int revokeEntryWithMode(CommandSourceStack source, Collection<ServerPlayer> targets,
                                           SkinCatalog.Entry entry, String rawMode) {
        String mode = rawMode == null ? "full" : rawMode.trim().toLowerCase(Locale.ROOT);
        if ("full".equals(mode) || "set".equals(mode) || "all".equals(mode)) {
            int removed = 0;
            for (ServerPlayer player : targets) {
                if (StyleManager.lockSkin(player, entry.id())) removed++;
            }
            int count = removed;
            source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.one",
                Component.translatable(entry.translationKey()), entry.id(), count, targets.size()), true);
            return Math.max(1, count);
        }
        if (entry.isWholeSetOnly()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.whole_only_no_pieces",
                Component.translatable(entry.translationKey()), entry.id()));
            return 0;
        }
        CosmeticSlot slot = CosmeticSlot.parse(mode);
        if (slot == null || !entry.hasSlot(slot)) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.slot_missing",
                mode, Component.translatable(entry.translationKey()), formatSlotList(entry.slots())));
            return 0;
        }
        int removed = 0;
        for (ServerPlayer player : targets) {
            if (StyleManager.lockSkinPiece(player, entry.id(), slot)) removed++;
        }
        int count = removed;
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.piece",
            slotComponent(slot), Component.translatable(entry.translationKey()), count, targets.size()), true);
        return Math.max(1, count);
    }

    private static int lockByRarity(CommandSourceStack source, Collection<ServerPlayer> targets,
                                    SkinCatalog.Rarity rarity) {
        List<SkinCatalog.Entry> entries = SkinCatalog.byRarity(rarity);
        return guardBulkRevoke(source, targets, "rarity:" + rarity.key(),
            player -> {
                Set<String> owned = StyleManager.storedUnlocks(player);
                int hits = 0;
                for (SkinCatalog.Entry entry : entries) {
                    if (SkinUnlocks.hasAnyPiece(owned, entry.id())) hits++;
                }
                return hits;
            },
            (src, players) -> {
                int totalRemoved = 0;
                for (ServerPlayer player : players) {
                    for (SkinCatalog.Entry entry : entries) {
                        if (StyleManager.lockSkin(player, entry.id())) totalRemoved++;
                    }
                }
                int sum = totalRemoved;
                src.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.all",
                    sum, players.size()), true);
                return Math.max(1, sum);
            });
    }

    private static int lockOrigin(CommandSourceStack source, Collection<ServerPlayer> targets, String originKey) {
        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(originKey);
        if (entries.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown_origin", originKey));
            return 0;
        }
        String cleanOrigin = SkinCatalog.originPathOf(originKey);
        return guardBulkRevoke(source, targets, "origin:" + cleanOrigin,
            player -> {
                Set<String> owned = StyleManager.storedUnlocks(player);
                int hits = 0;
                for (SkinCatalog.Entry entry : entries) {
                    if (SkinUnlocks.hasAnyPiece(owned, entry.id())) hits++;
                }
                return hits;
            },
            (src, players) -> {
                int totalRemoved = 0;
                for (ServerPlayer player : players) {
                    totalRemoved += StyleManager.lockOriginSkins(player, cleanOrigin);
                }
                int sum = totalRemoved;
                src.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.origin",
                    cleanOrigin, sum, players.size()), true);
                return Math.max(1, sum);
            });
    }

    private static int lockAll(CommandSourceStack source, Collection<ServerPlayer> targets) {
        return guardBulkRevoke(source, targets, "all",
            player -> StyleManager.storedUnlocks(player).size(),
            (src, players) -> {
                int totalRemoved = 0;
                for (ServerPlayer player : players) {
                    totalRemoved += StyleManager.lockAllSkins(player);
                }
                int sum = totalRemoved;
                src.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.lock.all",
                    sum, players.size()), true);
                return Math.max(1, sum);
            });
    }

    // ---------------------------------------------------------------- bulk revoke safeguard & undo

    @FunctionalInterface
    private interface BulkRevokeAction {
        int run(CommandSourceStack source, List<ServerPlayer> players);
    }

    private static String senderKey(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return "player:" + player.getUUID();
        }
        return "source:" + source.getTextName();
    }

    /**
     * Zero-overhead safeguard for destructive mass/all skin revokes:
     * <ol>
     *   <li>If nothing would be removed, skips confirmation and backup completely.</li>
     *   <li>When {@code require_confirm_for_bulk_skin_revoke} is enabled, requires {@code /ygg skin confirm}
     *       within 30 seconds before deleting any player unlocks.</li>
     *   <li>Right before executing, snapshots every affected player into a bounded undo stack (max 5)
     *       and creates an automatic {@code pre-wipe} ZIP backup in {@code yggdrasil_skins/backups/}.</li>
     * </ol>
     */
    private static int guardBulkRevoke(CommandSourceStack source,
                                       Collection<ServerPlayer> targets,
                                       String scopeLabel,
                                       java.util.function.ToIntFunction<ServerPlayer> impactCounter,
                                       BulkRevokeAction action) {
        int affectedPlayers = 0;
        int affectedTokens = 0;
        List<UUID> targetIds = new ArrayList<>(targets.size());
        for (ServerPlayer player : targets) {
            targetIds.add(player.getUUID());
            int count = impactCounter.applyAsInt(player);
            if (count > 0) {
                affectedPlayers++;
                affectedTokens += count;
            }
        }
        if (affectedTokens == 0) {
            source.sendSuccess(() -> Component.translatable(
                "command.yggdrasil_origins.skin.safeguard.nothing", targets.size())
                .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }

        List<UUID> frozenIds = List.copyOf(targetIds);
        Function<CommandSourceStack, Integer> runner = confirmSource -> {
            List<ServerPlayer> liveTargets = new ArrayList<>(frozenIds.size());
            for (UUID id : frozenIds) {
                ServerPlayer online = confirmSource.getServer().getPlayerList().getPlayer(id);
                if (online != null) liveTargets.add(online);
            }
            if (liveTargets.isEmpty()) {
                confirmSource.sendFailure(Component.translatable(
                    "command.yggdrasil_origins.skin.safeguard.targets_gone"));
                return 0;
            }
            return executeWithSafetyBackup(confirmSource, liveTargets, scopeLabel, action);
        };

        if (!org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().requireConfirmForBulkSkinRevoke) {
            return runner.apply(source);
        }

        long now = System.currentTimeMillis();
        PENDING_CONFIRM.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= now);
        PENDING_CONFIRM.put(senderKey(source), new PendingBulkRevoke(scopeLabel, now + CONFIRM_TTL_MS, runner));

        int pCount = affectedPlayers;
        int tCount = affectedTokens;
        MutableComponent warning = Component.translatable(
                "command.yggdrasil_origins.skin.safeguard.prompt",
                scopeLabel, tCount, pCount, (int) (CONFIRM_TTL_MS / 1000L))
            .withStyle(ChatFormatting.GOLD);
        warning.append(Component.literal("\n  "))
            .append(clickChip(
                Component.translatable("command.yggdrasil_origins.skin.safeguard.confirm_btn"),
                ChatFormatting.RED,
                ClickEvent.Action.RUN_COMMAND,
                "/ygg skin confirm",
                Component.literal("/ygg skin confirm")))
            .append(Component.literal(" "))
            .append(clickChip(
                Component.translatable("command.yggdrasil_origins.skin.safeguard.cancel_btn"),
                ChatFormatting.GRAY,
                ClickEvent.Action.RUN_COMMAND,
                "/ygg skin cancel",
                Component.literal("/ygg skin cancel")));
        source.sendSuccess(() -> warning, false);
        return 0;
    }

    private static int executeWithSafetyBackup(CommandSourceStack source,
                                               List<ServerPlayer> liveTargets,
                                               String scopeLabel,
                                               BulkRevokeAction action) {
        List<SavedPlayerSkins> saved = new ArrayList<>();
        for (ServerPlayer player : liveTargets) {
            Set<String> current = StyleManager.storedUnlocks(player);
            if (!current.isEmpty()) {
                saved.add(new SavedPlayerSkins(
                    player.getUUID(),
                    player.getGameProfile().getName(),
                    Set.copyOf(current),
                    StyleManager.read(player)));
            }
        }
        if (!saved.isEmpty()) {
            synchronized (UNDO_STACK) {
                UNDO_STACK.push(new UndoSnapshot(scopeLabel, List.copyOf(saved), System.currentTimeMillis()));
                while (UNDO_STACK.size() > MAX_UNDO_HISTORY) {
                    UNDO_STACK.removeLast();
                }
            }
            if (org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().enableExternalSkinStorage) {
                SkinStorage.createBackup("pre-wipe", MAX_PRE_WIPE_BACKUPS);
            }
        }

        int result = action.run(source, liveTargets);
        if (!saved.isEmpty()) {
            MutableComponent hint = Component.translatable(
                    "command.yggdrasil_origins.skin.safeguard.undo_hint")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(" "))
                .append(clickChip(
                    Component.translatable("command.yggdrasil_origins.skin.safeguard.undo_btn"),
                    ChatFormatting.GREEN,
                    ClickEvent.Action.RUN_COMMAND,
                    "/ygg skin undo",
                    Component.literal("/ygg skin undo")));
            source.sendSuccess(() -> hint, false);
        }
        return result;
    }

    private static int confirmPendingRevoke(CommandSourceStack source) {
        long now = System.currentTimeMillis();
        PENDING_CONFIRM.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= now);
        PendingBulkRevoke pending = PENDING_CONFIRM.remove(senderKey(source));
        if (pending == null) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.safeguard.no_pending"));
            return 0;
        }
        return pending.executor().apply(source);
    }

    private static int cancelPendingRevoke(CommandSourceStack source) {
        PendingBulkRevoke removed = PENDING_CONFIRM.remove(senderKey(source));
        if (removed == null) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.safeguard.no_pending"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(
            "command.yggdrasil_origins.skin.safeguard.cancelled", removed.summary())
            .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int undoLastBulkRevoke(CommandSourceStack source) {
        UndoSnapshot snapshot;
        synchronized (UNDO_STACK) {
            snapshot = UNDO_STACK.pollFirst();
        }
        if (snapshot == null) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.safeguard.no_undo"));
            return 0;
        }
        int restoredOnline = 0;
        int restoredOffline = 0;
        for (SavedPlayerSkins entry : snapshot.players()) {
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(entry.uuid());
            if (online != null) {
                StyleManager.restoreUnlocks(online, entry.unlocks(), entry.style());
                restoredOnline++;
            } else if (SkinStorage.restoreOfflineUnlocks(entry.uuid(), entry.name(), entry.unlocks())) {
                restoredOffline++;
            }
        }
        int totalRestored = restoredOnline + restoredOffline;
        source.sendSuccess(() -> Component.translatable(
            "command.yggdrasil_origins.skin.safeguard.undo_done",
            snapshot.summary(), totalRestored, snapshot.players().size())
            .withStyle(ChatFormatting.GREEN), true);
        return Math.max(1, totalRestored);
    }

    // ---------------------------------------------------------------- skin info & backup (server admin)

    private static int showSkinInfo(CommandSourceStack source, String target, String arg2) {
        Optional<ResolvedTarget> resolved = resolveFlex(target, arg2, null);
        if (resolved.isEmpty()) {
            String desc = target + (arg2 != null ? " " + arg2 : "");
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", desc));
            return 0;
        }
        SkinCatalog.Entry e = resolved.get().entry();
        boolean whole = e.isWholeSetOnly();
        boolean overridden = SkinCatalog.wholeSetOnlyOverrides().containsKey(e.id());

        MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.info.header",
            Component.translatable(e.translationKey()).withStyle(e.rarity().chatColor(), ChatFormatting.BOLD),
            e.id()).withStyle(ChatFormatting.GOLD);
        msg.append(Component.literal("\n  Origin: ").withStyle(ChatFormatting.GRAY))
            .append(originName(e.origin()).withStyle(ChatFormatting.AQUA))
            .append(Component.literal(" (#" + e.index() + ")").withStyle(ChatFormatting.WHITE));
        msg.append(Component.literal("\n  Rarity: ").withStyle(ChatFormatting.GRAY))
            .append(Component.translatable(e.rarity().translationKey()).withStyle(e.rarity().chatColor()));
        msg.append(Component.literal("  |  Mode: ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(whole ? "WHOLE-ONLY" : "PARTS")
                .withStyle(whole ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GREEN))
            .append(Component.literal(overridden ? " (overridden)" : " (default)")
                .withStyle(ChatFormatting.DARK_GRAY));
        msg.append(Component.literal("\n  Slots (" + e.slotCount() + "): ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(formatSlotList(e.slots())).withStyle(ChatFormatting.WHITE));
        msg.append(Component.literal("\n  Glow: ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(Boolean.toString(e.glow()))
                .withStyle(e.glow() ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY))
            .append(Component.literal("  |  Particle: ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(e.particle().isEmpty() ? "(default)" : e.particle())
                .withStyle(ChatFormatting.AQUA));
        msg.append(Component.literal("\n  Name key: ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(e.translationKey()).withStyle(ChatFormatting.DARK_AQUA));
        String giveCmd = "/ygg skin give @s " + e.id() + " full";
        String modeCmd = "/ygg skin mode " + e.id() + (whole ? " parts" : " whole");
        msg.append(Component.literal("\n  "))
            .append(clickChip(
                Component.translatable("command.yggdrasil_origins.skin.catalog.give_full"),
                ChatFormatting.GREEN, ClickEvent.Action.SUGGEST_COMMAND, giveCmd, Component.literal(giveCmd)))
            .append(Component.literal(" "))
            .append(clickChip(
                Component.translatable(whole
                    ? "command.yggdrasil_origins.skin.catalog.to_parts"
                    : "command.yggdrasil_origins.skin.catalog.to_whole"),
                whole ? ChatFormatting.GRAY : ChatFormatting.LIGHT_PURPLE,
                ClickEvent.Action.RUN_COMMAND, modeCmd, Component.literal(modeCmd)));
        source.sendSuccess(() -> msg, false);
        return 1;
    }

    private static int createSkinBackup(CommandSourceStack source) {
        SkinStorage.BackupResult res = SkinStorage.createBackup();
        if (!res.success()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.backup.failed", res.error()));
            return 0;
        }
        String kb = String.format(Locale.ROOT, "%.1f KB", res.sizeBytes() / 1024.0);
        String name = res.archivePath().getFileName().toString();
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.backup.done",
            name, res.fileCount(), kb), true);
        return Math.max(1, res.fileCount());
    }

    private static int showOfflineList(CommandSourceStack source, String playerQuery) {
        Optional<SkinStorage.OfflineIdentity> resolved =
            SkinStorage.resolveOfflinePlayer(source.getServer(), playerQuery);
        if (resolved.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.offline.not_found", playerQuery));
            return 0;
        }
        SkinStorage.OfflineIdentity id = resolved.get();
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(id.uuid());
        if (online != null) {
            return showList(source, online);
        }
        Optional<SkinStorage.PlayerRecord> recOpt = SkinStorage.load(id.uuid());
        Set<String> tokens = recOpt.map(SkinStorage.PlayerRecord::unlockedSkins).orElse(Set.of());
        List<SkinCatalog.Entry> allEntries = SkinCatalog.all();
        int completedSets = SkinUnlocks.countCompletedSets(tokens, allEntries);
        int ownedPieces = SkinUnlocks.countOwnedPieces(tokens, allEntries);
        int totalPieces = SkinUnlocks.countTotalPieces(allEntries);

        MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.offline.list_header",
            id.name(), id.uuid().toString(), completedSets, allEntries.size(), ownedPieces, totalPieces)
            .withStyle(ChatFormatting.GOLD);
        if (tokens.isEmpty()) {
            msg.append(Component.literal("\n")).append(
                Component.translatable("command.yggdrasil_origins.skin.list.none")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            int shown = 0;
            for (String token : tokens) {
                if (shown++ >= 25) {
                    msg.append(Component.literal("\n  … +" + (tokens.size() - 25) + " more")
                        .withStyle(ChatFormatting.DARK_GRAY));
                    break;
                }
                msg.append(Component.literal("\n  • " + token).withStyle(ChatFormatting.AQUA));
            }
        }
        source.sendSuccess(() -> msg, false);
        return ownedPieces;
    }

    private static int offlineMutate(CommandSourceStack source, boolean grant, String playerQuery,
                                     String target, String arg2, String arg3) {
        Optional<SkinStorage.OfflineIdentity> resolvedPlayer =
            SkinStorage.resolveOfflinePlayer(source.getServer(), playerQuery);
        if (resolvedPlayer.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.offline.not_found", playerQuery));
            return 0;
        }
        SkinStorage.OfflineIdentity identity = resolvedPlayer.get();
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(identity.uuid());
        if (online != null) {
            return grant
                ? unlockFlex(source, List.of(online), target, arg2, arg3)
                : lockFlex(source, List.of(online), target, arg2, arg3);
        }

        Optional<ResolvedTarget> resolvedSkin = resolveFlex(target, arg2, arg3);
        if (resolvedSkin.isEmpty()) {
            String desc = target + (arg2 != null ? " " + arg2 : "") + (arg3 != null ? " " + arg3 : "");
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", desc));
            return 0;
        }
        SkinCatalog.Entry entry = resolvedSkin.get().entry();
        String mode = resolvedSkin.get().pieceMode().trim().toLowerCase(Locale.ROOT);
        boolean fullMode = "full".equals(mode) || "set".equals(mode) || "all".equals(mode);
        CosmeticSlot slot = null;
        if (!fullMode) {
            if (entry.isWholeSetOnly()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.whole_only_no_pieces",
                    Component.translatable(entry.translationKey()), entry.id()));
                return 0;
            }
            slot = CosmeticSlot.parse(mode);
            if (slot == null || !entry.hasSlot(slot)) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.slot_missing",
                    mode, Component.translatable(entry.translationKey()), formatSlotList(entry.slots())));
                return 0;
            }
        }

        boolean changed = grant
            ? SkinStorage.grantOffline(identity.uuid(), identity.name(), entry.id(), slot)
            : SkinStorage.revokeOffline(identity.uuid(), identity.name(), entry.id(), slot);
        String tokenDesc = entry.id() + (slot != null ? "@" + slot.key() : "");
        source.sendSuccess(() -> Component.translatable(
            grant ? "command.yggdrasil_origins.skin.offline.give_done"
                  : "command.yggdrasil_origins.skin.offline.take_done",
            tokenDesc, identity.name(), changed ? 1 : 0), true);
        return changed ? 1 : 0;
    }

    // ---------------------------------------------------------------- Whole-Only mode commands

    private static int setModeTwoArg(CommandSourceStack source, String skinId, String rawMode) {
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", skinId));
            return 0;
        }
        return applyMode(source, entry.get(), rawMode);
    }

    private static int setModeThreeArg(CommandSourceStack source, String origin, String variantToken, String rawMode) {
        Optional<SkinCatalog.Entry> entry = resolveByOriginAndToken(origin, variantToken);
        if (entry.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown",
                origin + " " + variantToken));
            return 0;
        }
        return applyMode(source, entry.get(), rawMode);
    }

    private static int applyMode(CommandSourceStack source, SkinCatalog.Entry entry, String rawMode) {
        String clean = rawMode == null ? "" : rawMode.trim().toLowerCase(Locale.ROOT);
        boolean wholeOnly;
        if ("whole".equals(clean) || "full".equals(clean) || "locked".equals(clean) || "true".equals(clean)) {
            wholeOnly = true;
        } else if ("parts".equals(clean) || "pieces".equals(clean) || "mix".equals(clean) || "false".equals(clean)) {
            wholeOnly = false;
        } else {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.mode.invalid", rawMode));
            return 0;
        }
        StyleManager.setWholeSetOnlyMode(source.getServer(), entry.id(), wholeOnly);
        source.sendSuccess(() -> Component.translatable(
            wholeOnly ? "command.yggdrasil_origins.skin.mode.set_whole"
                      : "command.yggdrasil_origins.skin.mode.set_parts",
            Component.translatable(entry.translationKey()), entry.id()), true);
        return 1;
    }

    private static int showWholeOnlyList(CommandSourceStack source) {
        Set<String> wholeIds = SkinCatalog.effectiveWholeSetOnlyIds();
        if (wholeIds.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.mode.list_empty")
                .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.mode.list_header",
            wholeIds.size()).withStyle(ChatFormatting.GOLD);
        for (String id : wholeIds) {
            SkinCatalog.Entry e = SkinCatalog.byId(id).orElse(null);
            if (e == null) continue;
            MutableComponent row = Component.literal("\n  ⛓ #" + e.index() + " ")
                .withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(originName(e.origin())
                    .withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.translatable(e.translationKey()).withStyle(e.rarity().chatColor()))
                .append(Component.literal(" "));
            row.append(clickChip(
                Component.translatable("command.yggdrasil_origins.skin.catalog.to_parts"),
                ChatFormatting.GREEN,
                ClickEvent.Action.RUN_COMMAND,
                "/ygg skin mode " + e.id() + " parts",
                Component.literal("/ygg skin mode " + e.id() + " parts")));
            msg.append(row);
        }
        source.sendSuccess(() -> msg, false);
        return wholeIds.size();
    }

    // ---------------------------------------------------------------- Interactive Chat Catalog (zero memorization!)

    private static int showCatalog(CommandSourceStack source, String requestedOrigin) {
        String origin = requestedOrigin;
        if (origin == null || origin.isBlank()) {
            if (source.getEntity() instanceof ServerPlayer player) {
                String cur = StyleManager.currentOriginPath(player);
                if (!cur.isEmpty()) origin = cur;
            }
        }
        if (origin == null || origin.isBlank() || "all".equalsIgnoreCase(origin)) {
            MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.catalog.origins_header")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
            int idx = 0;
            for (String o : SkinCatalog.origins()) {
                msg.append(Component.literal(idx % 4 == 0 ? "\n  " : " "));
                msg.append(clickChip(
                    originName(o),
                    ChatFormatting.AQUA,
                    ClickEvent.Action.RUN_COMMAND,
                    "/ygg skin catalog " + o,
                    Component.literal("/ygg skin catalog " + o)));
                idx++;
            }
            source.sendSuccess(() -> msg, false);
            return SkinCatalog.origins().size();
        }

        List<SkinCatalog.Entry> entries = SkinCatalog.forOrigin(origin);
        if (entries.isEmpty()) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown_origin", origin));
            return 0;
        }
        String cleanOrigin = SkinCatalog.originPathOf(origin);
        MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.catalog.header",
            originName(cleanOrigin))
            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal(" "))
            .append(clickChip(
                Component.translatable("command.yggdrasil_origins.skin.catalog.all_origins"),
                ChatFormatting.GRAY,
                ClickEvent.Action.RUN_COMMAND,
                "/ygg skin catalog all",
                Component.literal("/ygg skin catalog all")));

        for (SkinCatalog.Entry e : entries) {
            boolean whole = e.isWholeSetOnly();
            MutableComponent line = Component.literal("\n  #" + e.index() + " ")
                .withStyle(ChatFormatting.WHITE)
                .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.translatable(e.rarity().translationKey()).withStyle(e.rarity().chatColor()))
                .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
            if (whole) {
                line.append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.translatable("gui.yggdrasil_origins.customise.whole_tag")
                        .withStyle(ChatFormatting.LIGHT_PURPLE))
                    .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
            }
            line.append(Component.translatable(e.translationKey())
                .withStyle(e.isLegendary() ? ChatFormatting.GOLD : ChatFormatting.WHITE));

            // Clickable action row under each set: [+Set] [+Next] [+Head] [+Back]... [Whole/Parts]
            String baseCmd = "/ygg skin give @s " + cleanOrigin + " " + e.index() + " ";
            line.append(Component.literal("\n    "));
            line.append(clickChip(
                Component.translatable("command.yggdrasil_origins.skin.catalog.give_full"),
                ChatFormatting.GREEN,
                ClickEvent.Action.SUGGEST_COMMAND,
                baseCmd + "full",
                Component.literal(baseCmd + "full")));
            if (!whole && e.slotCount() > 1) {
                line.append(Component.literal(" "));
                line.append(clickChip(
                    Component.translatable("command.yggdrasil_origins.skin.catalog.give_next"),
                    ChatFormatting.YELLOW,
                    ClickEvent.Action.SUGGEST_COMMAND,
                    baseCmd + "next",
                    Component.literal(baseCmd + "next")));
                for (CosmeticSlot slot : e.slots()) {
                    line.append(Component.literal(" "));
                    line.append(clickChip(
                        Component.literal("+").append(slotComponent(slot)),
                        ChatFormatting.AQUA,
                        ClickEvent.Action.SUGGEST_COMMAND,
                        baseCmd + slot.key(),
                        Component.literal(baseCmd + slot.key())));
                }
            }
            line.append(Component.literal(" "));
            String modeCmd = "/ygg skin mode " + cleanOrigin + " " + e.index() + (whole ? " parts" : " whole");
            line.append(clickChip(
                Component.translatable(whole
                    ? "command.yggdrasil_origins.skin.catalog.to_parts"
                    : "command.yggdrasil_origins.skin.catalog.to_whole"),
                whole ? ChatFormatting.GRAY : ChatFormatting.LIGHT_PURPLE,
                ClickEvent.Action.RUN_COMMAND,
                modeCmd,
                Component.literal(modeCmd)));
            msg.append(line);
        }

        source.sendSuccess(() -> msg, false);
        return entries.size();
    }

    // ---------------------------------------------------------------- equip handlers

    private static int equipStandard(CommandSourceStack source, Collection<ServerPlayer> targets) {
        for (ServerPlayer player : targets) {
            VisualStyle cur = StyleManager.read(player);
            StyleManager.write(player, cur.withSkin(""));
        }
        source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.equip.standard",
            targets.size()), true);
        return targets.size();
    }

    private static int equipResolved(CommandSourceStack source, Collection<ServerPlayer> targets,
                                     String target, String arg2, String arg3) {
        Optional<ResolvedTarget> resolved = resolveFlex(target, arg2, arg3);
        if (resolved.isEmpty()) {
            String desc = target + (arg2 != null ? " " + arg2 : "") + (arg3 != null ? " " + arg3 : "");
            source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.unknown", desc));
            return 0;
        }
        SkinCatalog.Entry entry = resolved.get().entry();
        String mode = resolved.get().pieceMode().trim().toLowerCase(Locale.ROOT);
        boolean fullMode = "full".equals(mode) || "set".equals(mode) || "all".equals(mode);
        CosmeticSlot slot = fullMode ? null : CosmeticSlot.parse(mode);
        if (!fullMode) {
            if (entry.isWholeSetOnly()) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.whole_only_no_pieces",
                    Component.translatable(entry.translationKey()), entry.id()));
                return 0;
            }
            if (slot == null || !entry.hasSlot(slot)) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.slot_missing",
                    mode, Component.translatable(entry.translationKey()), formatSlotList(entry.slots())));
                return 0;
            }
        }

        int equipped = 0;
        for (ServerPlayer player : targets) {
            String curOrigin = StyleManager.currentOriginPath(player);
            if (curOrigin.isEmpty() || !curOrigin.equals(entry.origin())) {
                source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.equip.wrong_origin",
                    player.getGameProfile().getName(), entry.id(), entry.origin()));
                continue;
            }
            if (fullMode) {
                if (!StyleManager.hasSkinUnlocked(player, entry.id())) {
                    source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.equip.locked",
                        player.getGameProfile().getName(), entry.id()));
                    continue;
                }
                VisualStyle cur = StyleManager.read(player);
                StyleManager.write(player, StyleManager.buildFullSetStyle(cur, entry));
                equipped++;
            } else {
                if (!StyleManager.hasSlotUnlocked(player, entry.id(), slot)) {
                    source.sendFailure(Component.translatable("command.yggdrasil_origins.skin.equip.locked",
                        player.getGameProfile().getName(), entry.id() + "@" + slot.key()));
                    continue;
                }
                VisualStyle cur = StyleManager.read(player);
                // If player was wearing a Whole-Only set, clear it first before equipping an individual piece
                for (CosmeticSlot s : CosmeticSlot.values()) {
                    if (SkinCatalog.isWholeSetOnly(cur.slotSkin(s))) {
                        cur = cur.withSkin("");
                        break;
                    }
                }
                StyleManager.write(player, cur.withSlot(slot, entry.id()));
                equipped++;
            }
        }
        if (equipped > 0) {
            int done = equipped;
            if (fullMode) {
                source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.equip.done",
                    Component.translatable(entry.translationKey()), done), true);
            } else {
                CosmeticSlot eqSlot = slot;
                source.sendSuccess(() -> Component.translatable("command.yggdrasil_origins.skin.equip.piece_done",
                    slotComponent(eqSlot), Component.translatable(entry.translationKey()), done), true);
            }
        }
        return equipped;
    }

    // ---------------------------------------------------------------- list & notifications

    private static int showList(CommandSourceStack source, ServerPlayer player) {
        Set<String> tokens = StyleManager.unlockedSkins(player);
        VisualStyle worn = StyleManager.read(player);
        String origin = StyleManager.currentOriginPath(player);
        List<SkinCatalog.Entry> allEntries = SkinCatalog.all();
        int completedSets = SkinUnlocks.countCompletedSets(tokens, allEntries);
        int ownedPieces = SkinUnlocks.countOwnedPieces(tokens, allEntries);
        int totalPieces = SkinUnlocks.countTotalPieces(allEntries);

        MutableComponent msg = Component.translatable("command.yggdrasil_origins.skin.list.header_pieces",
            player.getGameProfile().getName(), completedSets, allEntries.size(), ownedPieces, totalPieces)
            .withStyle(ChatFormatting.GOLD);

        SkinCatalog.Entry activeFullSet = detectActiveFullSet(worn, origin);
        Component activeName;
        if (!worn.hasSkin()) {
            activeName = Component.translatable("gui.yggdrasil_origins.customise.skin_standard");
        } else if (activeFullSet != null) {
            MutableComponent fullName = Component.translatable(activeFullSet.translationKey())
                .withStyle(activeFullSet.rarity().chatColor());
            if (activeFullSet.isWholeSetOnly()) {
                fullName.append(Component.literal(" [").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.translatable("gui.yggdrasil_origins.customise.whole_tag")
                        .withStyle(ChatFormatting.LIGHT_PURPLE))
                    .append(Component.literal("]").withStyle(ChatFormatting.DARK_GRAY));
            }
            activeName = fullName;
        } else {
            activeName = Component.translatable("gui.yggdrasil_origins.customise.skin_mixed");
        }
        msg.append(Component.literal("\n")).append(
            Component.translatable("command.yggdrasil_origins.skin.list.active", activeName)
                .withStyle(ChatFormatting.AQUA));
        if (worn.hasSkin() && activeFullSet == null) {
            for (CosmeticSlot slot : CosmeticSlot.values()) {
                String sid = worn.slotSkin(slot);
                if (sid.isEmpty()) continue;
                Component piece = SkinCatalog.byId(sid)
                    .map(e -> (Component) Component.translatable(e.translationKey()).withStyle(e.rarity().chatColor()))
                    .orElse(Component.literal(sid).withStyle(ChatFormatting.WHITE));
                msg.append(Component.literal("\n    "))
                    .append(slotComponent(slot).withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(": ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(piece);
            }
        }
        if (tokens.isEmpty()) {
            msg.append(Component.literal("\n")).append(
                Component.translatable("command.yggdrasil_origins.skin.list.none")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            List<SkinCatalog.Entry> ownOrigin = SkinCatalog.forOrigin(origin);
            if (!ownOrigin.isEmpty()) {
                msg.append(Component.literal("\n")).append(
                    Component.translatable("command.yggdrasil_origins.skin.list.for_origin",
                        originName(origin))
                        .withStyle(ChatFormatting.YELLOW));
                for (SkinCatalog.Entry e : ownOrigin) {
                    boolean full = SkinUnlocks.hasFullSet(tokens, e.id());
                    EnumSet<CosmeticSlot> ownedSlots = SkinUnlocks.ownedSlots(tokens, e.id());
                    boolean partial = !full && !ownedSlots.isEmpty();
                    String icon = full ? "✓ " : (partial ? "◐ " : "🔒 ");
                    ChatFormatting stateCol = full ? ChatFormatting.GREEN : (partial ? ChatFormatting.AQUA : ChatFormatting.GRAY);
                    MutableComponent line = Component.literal("\n  " + icon + "#" + e.index() + " ")
                        .withStyle(stateCol)
                        .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                        .append(Component.translatable(e.rarity().translationKey()).withStyle(e.rarity().chatColor()))
                        .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
                    if (e.isWholeSetOnly()) {
                        line.append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                            .append(Component.translatable("gui.yggdrasil_origins.customise.whole_tag")
                                .withStyle(ChatFormatting.LIGHT_PURPLE))
                            .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
                    }
                    line.append(Component.translatable(e.translationKey())
                        .withStyle(full ? (e.isLegendary() ? ChatFormatting.GOLD : ChatFormatting.WHITE)
                            : (partial ? ChatFormatting.AQUA : ChatFormatting.GRAY)));
                    if (partial) {
                        line.append(Component.literal(" (" + ownedSlots.size() + "/" + e.slotCount() + ": ")
                            .withStyle(ChatFormatting.GRAY));
                        boolean first = true;
                        for (CosmeticSlot s : e.slots()) {
                            if (!first) line.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
                            first = false;
                            boolean hasS = ownedSlots.contains(s);
                            line.append(Component.literal(hasS ? "✓" : "×")
                                .append(slotComponent(s))
                                .withStyle(hasS ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
                        }
                        line.append(Component.literal(")").withStyle(ChatFormatting.GRAY));
                    }
                    msg.append(line);
                }
            }
            int otherOriginsSets = 0;
            for (SkinCatalog.Entry e : allEntries) {
                if (!e.origin().equals(origin) && SkinUnlocks.hasAnyPiece(tokens, e.id())) {
                    otherOriginsSets++;
                }
            }
            if (otherOriginsSets > 0) {
                msg.append(Component.literal("\n")).append(
                    Component.translatable("command.yggdrasil_origins.skin.list.other_origins", otherOriginsSets)
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        if (source.getEntity() == player && !origin.isEmpty()) {
            msg.append(Component.literal("\n")).append(wardrobeOpenButton());
        }
        source.sendSuccess(() -> msg, false);
        return ownedPieces;
    }

    private static SkinCatalog.Entry detectActiveFullSet(VisualStyle worn, String origin) {
        if (worn == null || !worn.hasSkin()) return null;
        for (SkinCatalog.Entry e : SkinCatalog.forOrigin(origin)) {
            boolean matches = true;
            for (CosmeticSlot slot : CosmeticSlot.values()) {
                String actual = worn.slotSkin(slot);
                if (e.hasSlot(slot)) {
                    if (!e.id().equals(actual)) { matches = false; break; }
                } else if (!actual.isEmpty()) {
                    matches = false; break;
                }
            }
            if (matches) return e;
        }
        return null;
    }

    static void notifyUnlock(ServerPlayer player, SkinCatalog.Entry entry) {
        MutableComponent rarityTag = Component.literal("[")
            .append(Component.translatable(entry.rarity().translationKey()))
            .append(Component.literal("] "))
            .withStyle(entry.rarity().chatColor(), ChatFormatting.BOLD);
        MutableComponent body = Component.empty()
            .append(rarityTag)
            .append(Component.translatable(
                entry.isWholeSetOnly()
                    ? "command.yggdrasil_origins.skin.notify_whole"
                    : "command.yggdrasil_origins.skin.notify_one",
                Component.translatable(entry.translationKey()),
                originName(entry.origin()))
                .withStyle(entry.isLegendary() ? ChatFormatting.GOLD : ChatFormatting.YELLOW));
        sendUnlockMessage(player, body, entry.isLegendary(),
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollService.previewLink(entry.id()));
    }

    static void notifyPieceUnlock(ServerPlayer player, SkinCatalog.Entry entry,
                                  StyleManager.PieceGrantResult res) {
        MutableComponent rarityTag = Component.literal("[")
            .append(Component.translatable(entry.rarity().translationKey()))
            .append(Component.literal("] "))
            .withStyle(entry.rarity().chatColor(), ChatFormatting.BOLD);
        MutableComponent body = Component.empty()
            .append(rarityTag)
            .append(Component.translatable(
                "command.yggdrasil_origins.skin.notify_piece",
                slotComponent(res.slot()).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                Component.translatable(entry.translationKey()),
                res.ownedCount(), res.totalCount())
                .withStyle(entry.isLegendary() ? ChatFormatting.GOLD : ChatFormatting.YELLOW));
        if (res.completedFullSet()) {
            body.append(Component.literal("\n  ★ "))
                .append(Component.translatable("command.yggdrasil_origins.skin.notify_set_completed",
                    Component.translatable(entry.translationKey()))
                    .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
        }
        sendUnlockMessage(player, body, res.completedFullSet() && entry.isLegendary(),
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollService.previewLink(
                res.completedFullSet() ? entry.id() : entry.id() + " " + res.slot().key()));
    }

    public static MutableComponent originName(String originPath) {
        String clean = SkinCatalog.originPathOf(originPath);
        return org.origins_yggdrasil.yggdrasil_origins.clazz.ClassRegistry.INSTANCE.resolveOriginId(clean)
            .map(id -> Component.translatable("origin." + id.getNamespace() + "." + id.getPath() + ".name"))
            .orElseGet(() -> Component.translatable("origin.yggdrasil_origins." + clean + ".name"));
    }

    private static MutableComponent slotComponent(CosmeticSlot slot) {
        return Component.translatable("gui.yggdrasil_origins.customise.zone." + slot.key());
    }

    private static String formatSlotList(Set<CosmeticSlot> slots) {
        List<String> keys = new ArrayList<>(slots.size());
        for (CosmeticSlot s : slots) keys.add(s.key());
        return String.join(", ", keys);
    }

    private static MutableComponent clickChip(Component label, ChatFormatting color,
                                              ClickEvent.Action action, String value, Component hover) {
        return Component.literal("[")
            .append(label)
            .append(Component.literal("]"))
            .withStyle(Style.EMPTY
                .withColor(color)
                .withClickEvent(new ClickEvent(action, value))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)));
    }

    private static void sendUnlockMessage(ServerPlayer player, MutableComponent text) {
        sendUnlockMessage(player, text, false);
    }

    static void sendUnlockMessage(ServerPlayer player, MutableComponent text, boolean legendary) {
        sendUnlockMessage(player, text, legendary, wardrobeOpenButton());
    }

    /** The unlock line with {@code link} after it: the wardrobe, or the one skin that was unlocked. */
    static void sendUnlockMessage(ServerPlayer player, MutableComponent text, boolean legendary, Component link) {
        MutableComponent full = Component.literal(legendary ? "★ " : "✦ ")
            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(text)
            .append(Component.literal(" "))
            .append(link);
        player.sendSystemMessage(full);
        player.playNotifySound(
            legendary ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP,
            SoundSource.PLAYERS, legendary ? 0.85f : 0.65f, legendary ? 1.05f : 1.35f);
    }

    private static MutableComponent wardrobeOpenButton() {
        return Component.translatable("command.yggdrasil_origins.skin.notify_open")
            .withStyle(Style.EMPTY
                .withColor(ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ygg skin gui"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    // the client fills in the key the player actually bound to the wardrobe
                    Component.translatable("command.yggdrasil_origins.skin.notify_hover",
                        Component.keybind("key.yggdrasil_origins.customise")))));
    }
}
