package org.origins_yggdrasil.yggdrasil_origins;

import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourcePackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.world.item.ItemStack;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassRegistry.Layer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassRegistry;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;
import org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResultHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A standalone class mod.
 * <p>
 * Origins is not required: the choice, its storage, the picker screen and the commands are ours.
 * Powers keep the Apoli JSON shape (RPG Series attributes, conditions, procs): they live in
 * {@code data/yggdrasil_origins/powers/} and this mod grants and runs them itself.
 */
public class YggdrasilOrigins implements ModInitializer {

    /** Which classes suffer because some powers do not work. */
    private static String ownersOf(java.util.Set<ResourceLocation> powers) {
        java.util.LinkedHashSet<String> owners = new java.util.LinkedHashSet<>();
        ClassRegistry.INSTANCE.defs().forEach((id, def) -> {
            for (ResourceLocation power : def.powers()) {
                if (powers.contains(power)) {
                    owners.add(shortId(id.toString()));
                    return;
                }
            }
        });
        return String.join(", ", owners);
    }

    /** How many lines of a diagnostic list are worth printing before it becomes a wall. */
    private static final int DOCTOR_LIST_LIMIT = 10;

    private static int chosenPercent(int count, int total) {
        return total <= 0 ? 0 : (int) Math.round(count * 100.0 / total);
    }

    /** In a report the class matters, not the namespace - lines must stay readable. */
    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    public static final String MOD_ID = "yggdrasil_origins";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** Built-in datapack: silences the default Origins origins when Origins is still installed. */
    public static final ResourceLocation DISABLE_VANILLA_PACK =
        ResourceLocation.fromNamespaceAndPath(MOD_ID, "disable_vanilla_origins");

    private static volatile YggdrasilOriginsConfig config = new YggdrasilOriginsConfig();

    public static YggdrasilOriginsConfig config() {
        return config;
    }

    /** Re-reads {@code config/yggdrasil_origins.json} from disk (called at the start of datapack reload and /ygg config reload). */
    public static void reloadConfig() {
        config = YggdrasilOriginsConfig.load();
    }

    @Override
    public void onInitialize() {

        config = YggdrasilOriginsConfig.load();

        org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.touch();
        YggItems.register();
        org.origins_yggdrasil.yggdrasil_origins.item.WardItems.register();
        org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.register();
        registerDisableVanillaPack();

        ResourceManagerHelper.get(PackType.SERVER_DATA).registerReloadListener(ClassRegistry.INSTANCE);

        ClassManager.registerPayloads();
        ClassManager.registerServer();
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.registerTracking();

        ServerTickEvents.END_SERVER_TICK.register(PowerEngine.INSTANCE::tick);

        // raised minions: their time and foes, whom they may bite, and none left over from a save
        ServerTickEvents.END_SERVER_TICK.register(org.origins_yggdrasil.yggdrasil_origins.power.Minions::tick);
        ServerTickEvents.END_SERVER_TICK.register(org.origins_yggdrasil.yggdrasil_origins.power.Shields::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(org.origins_yggdrasil.yggdrasil_origins.power.Minions::allowDamage);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, world) ->
            org.origins_yggdrasil.yggdrasil_origins.power.Minions.onLoad(entity));

        // fire & lava immunity: cancel the damage itself
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer player)) return true;
            if (source.is(DamageTypeTags.IS_FIRE) && PowerEngine.INSTANCE.fireImmune(player)) return false;
            if (source.is(net.minecraft.world.damagesource.DamageTypes.LAVA)
                && config().enableLavaSwimming
                && PowerEngine.INSTANCE.lavaImmune(player)) return false;
            // invulnerability powers: damage of their kind does not land at all
            return !PowerEngine.INSTANCE.invulnerableTo(player, source);
        });

        // hit reactions: we were hit / we hit someone
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseAmount, taken, blocked) -> {
            if (entity instanceof ServerPlayer victim) {
                PowerEngine.INSTANCE.onDamaged(victim, source, taken);
            }
            org.origins_yggdrasil.yggdrasil_origins.power.Minions.afterDamage(entity, source);
            if (source.getEntity() instanceof ServerPlayer attacker && attacker != entity && taken > 0.0F) {
                PowerEngine.INSTANCE.onDealt(attacker, entity, source);
                boolean projectile = source.getDirectEntity() != null && source.getDirectEntity() != attacker;
                PowerEngine.INSTANCE.onDamageLanded(attacker, entity, source, projectile, taken);
            }
        });

        // powers that save from death
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
            !(entity instanceof ServerPlayer player) || !PowerEngine.INSTANCE.preventDeath(player, source));

        // optional survival boss-kill skin progression (solo/LAN by default, off on dedicated servers)
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register(
            (world, killer, killed) -> {
                if (killer instanceof ServerPlayer serverPlayer) {
                    org.origins_yggdrasil.yggdrasil_origins.visual.SkinProgression.onBossKilled(serverPlayer, killed);
                }
            });

        // actions on breaking a block (e.g. the forge palm of the blazing class)
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register(
            (world, player, pos, state, entity) -> {
                if (player instanceof ServerPlayer serverPlayer) {
                    PowerEngine.INSTANCE.onBlockBroken(serverPlayer, state);
                }
            });

        // item bans (e.g. a bow for the werewolf)
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (player instanceof ServerPlayer serverPlayer
                && PowerEngine.INSTANCE.preventsUse(serverPlayer, player.getItemInHand(hand))) {
                return InteractionResultHolder.fail(player.getItemInHand(hand));
            }
            return InteractionResultHolder.pass(player.getItemInHand(hand));
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            java.util.UUID uuid = handler.getPlayer().getUUID();
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.forget(uuid);
            PowerEngine.INSTANCE.forget(uuid);
            ClassManager.forgetSync(uuid);
            org.origins_yggdrasil.yggdrasil_origins.power.HudSync.forget(uuid);
        });

        // Fabric copies a player's attachments (origin, path, look, cooldowns) onto the new body in
        // its own AFTER_RESPAWN listener, in the default phase. Listeners run in registration
        // order, so ours could run first: the new body then had no origin yet, every power was
        // taken away until the next relog, the client was sent an empty origin, the body parts
        // vanished for everyone around, and the picker flashed open. Ours now runs strictly after.
        ResourceLocation afterAttachments = ResourceLocation.fromNamespaceAndPath(MOD_ID, "after_attachments");
        ServerPlayerEvents.AFTER_RESPAWN.addPhaseOrdering(
            net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, afterAttachments);
        ServerPlayerEvents.AFTER_RESPAWN.register(afterAttachments, (oldPlayer, newPlayer, alive) -> {
            // a picker open at death (or on the way out of the End) is gone on the client, and the
            // new body never had it: the selection ends there with nothing changed
            ClassManager.dropSelection(newPlayer);
            // a new body has a new inventory menu: watch that one for scrolls
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.watch(newPlayer);
            ClassManager.apply(newPlayer);
            ClassManager.syncNow(newPlayer);
            ClassManager.pushAttributes(newPlayer);
            org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.sendSelf(newPlayer);
            // Only grant post-death grace on actual death (not when returning alive via the End portal)
            if (!alive) {
                ClassManager.grantGrace(newPlayer);
            }
            // the player could die with the picker open - bring them back to it
            ClassManager.promptIfNeeded(newPlayer);
        });

        net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD
            .register((player, origin, destination) -> {
                // the loading screen of a dimension change replaces any open picker on the client
                ClassManager.dropSelection(player);
                org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.refresh(player);
                org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.sendSelf(player);
                ClassManager.syncNow(player);
                ClassManager.pushAttributes(player);
            });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage.init(server.getServerDirectory());
            // after the skin storage: the scroll ledger lives next to it
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.bind(server);
            if (config().scrollGuard) org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollLedger.start(server);
        });

        // the scroll ledger knows what the world has saved: what came before a finished save
        // needs no care after a crash (see ScrollLedger)
        ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) ->
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollLedger.beforeSave());
        ServerLifecycleEvents.AFTER_SAVE.register((server, flush, force) ->
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollLedger.afterSave());
        ServerTickEvents.END_SERVER_TICK.register(
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.watch(handler.getPlayer());
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollService.onJoin(handler.getPlayer());
        }));

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            // everything is saved by now: the ledger can fold its journal and drop the crash mark
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollLedger.stop();
            org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.clear();
            PowerEngine.INSTANCE.clearRuntimeState();
            org.origins_yggdrasil.yggdrasil_origins.power.Minions.clear();
            ClassManager.clearServerState();
            org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.clear();
            org.origins_yggdrasil.yggdrasil_origins.power.HudSync.clear();
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.clearRuntimeOverrides();
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinCommands.clearRuntimeState();
        });

        // skin grants met in loot tables are collected afresh on every reload, for /ygg doctor
        ServerLifecycleEvents.START_DATA_PACK_RELOAD.register((server, manager) -> {
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData.clearProblems();
            org.origins_yggdrasil.yggdrasil_origins.item.SkinGrantFunction.forgetSeen();
        });
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, manager, success) -> {
            config = YggdrasilOriginsConfig.load();
            if (!success) return;
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.loadWholeSetOnlyOverrides(
                org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage.loadSkinModes());
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                // push updated datapack skin catalog first so client resolves custom skins & modes cleanly
                ClassManager.syncSkinsCatalog(player);
                // a reload may have removed the class the player had - then they must pick again
                ClassManager.dropUnknown(player);
                org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.revalidateEquipped(player);
                ClassManager.apply(player);
                ClassManager.syncNow(player);
                ClassManager.pushAttributes(player);
                ClassManager.promptIfNeeded(player);
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
            dispatcher.register(buildCommand()));
    }

    private static boolean isAdmin(CommandSourceStack source) {
        return source.hasPermission(config().adminPermissionLevel);
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> buildCommand() {

        SuggestionProvider<CommandSourceStack> layerIds = (context, builder) -> SharedSuggestionProvider.suggest(
            ClassRegistry.INSTANCE.layers().stream().map(layer -> layer.id().toString()).toList(), builder);
        SuggestionProvider<CommandSourceStack> classIds = (context, builder) -> SharedSuggestionProvider.suggest(
            ClassRegistry.INSTANCE.defs().keySet().stream().map(ResourceLocation::toString).toList(), builder);

        return Commands.literal("ygg")
            .then(Commands.literal("gui")
                .executes(context -> {
                    // a missing choice always opens; a finished one only where it may be changed,
                    // otherwise this command would be a free Orb of Origins
                    if (!ClassManager.openForSelf(context.getSource().getPlayerOrException())) {
                        context.getSource().sendFailure(Component.translatable(
                            "command.yggdrasil_origins.gui.locked",
                            Component.keybind("key.yggdrasil_origins.my_class")));
                        return 0;
                    }
                    return 1;
                })
                .then(Commands.argument("player", EntityArgument.players())
                    .requires(YggdrasilOrigins::isAdmin)
                    .executes(context -> {
                        var targets = EntityArgument.getPlayers(context, "player");
                        targets.forEach(ClassManager::openFor);
                        return targets.size();
                    })))
            .then(Commands.literal("set")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .then(Commands.argument("layer", ResourceLocationArgument.id()).suggests(layerIds)
                        .then(Commands.argument("class", ResourceLocationArgument.id()).suggests(classIds)
                            .executes(context -> {
                                var targets = EntityArgument.getPlayers(context, "player");
                                ResourceLocation layer = ResourceLocationArgument.getId(context, "layer");
                                ResourceLocation clazz = ResourceLocationArgument.getId(context, "class");
                                int done = 0;
                                for (ServerPlayer player : targets) {
                                    if (ClassManager.choose(player, layer, clazz)) done++;
                                }
                                if (done == 0) {
                                    context.getSource().sendFailure(Component.translatable(
                                        "command.yggdrasil_origins.set.unavailable",
                                        clazz.toString(), layer.toString()));
                                    return 0;
                                }
                                int count = done;
                                context.getSource().sendSuccess(() -> Component.translatable(
                                    "command.yggdrasil_origins.set.done",
                                    clazz.toString(), layer.toString(), count), true);
                                return count;
                            })))))
            .then(Commands.literal("clear")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .executes(context -> {
                        var targets = EntityArgument.getPlayers(context, "player");
                        targets.forEach(ClassManager::clear);
                        context.getSource().sendSuccess(() -> Component.translatable(
                            "command.yggdrasil_origins.clear.done", targets.size()), true);
                        return targets.size();
                    })))
            .then(Commands.literal("get")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .executes(context -> {
                        var targets = EntityArgument.getPlayers(context, "player");
                        for (ServerPlayer player : targets) {
                            var chosen = ClassManager.chosen(player);
                            String name = player.getGameProfile().getName();
                            if (chosen.isEmpty()) {
                                context.getSource().sendSuccess(() -> Component.translatable(
                                    "command.yggdrasil_origins.get.none", name), false);
                            } else {
                                context.getSource().sendSuccess(() -> Component.literal(name + ":"), false);
                                chosen.forEach((layer, clazz) -> context.getSource().sendSuccess(() ->
                                    Component.literal("  " + layer + " -> " + clazz), false));
                            }
                        }
                        return targets.size();
                    })))
            .then(Commands.literal("has")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .then(Commands.argument("class", ResourceLocationArgument.id()).suggests(classIds)
                        .executes(context -> {
                            var targets = EntityArgument.getPlayers(context, "player");
                            String wanted = ResourceLocationArgument.getId(context, "class").toString();
                            int matches = 0;
                            for (ServerPlayer player : targets) {
                                boolean has = ClassManager.chosen(player).containsValue(wanted);
                                if (has) matches++;
                                String name = player.getGameProfile().getName();
                                context.getSource().sendSuccess(() -> Component.translatable(
                                    has ? "command.yggdrasil_origins.has.yes"
                                        : "command.yggdrasil_origins.has.no",
                                    name, wanted.toString()), false);
                            }
                            // number of matches: handy for execute store / if
                            return matches;
                        }))))
            .then(Commands.literal("random")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .executes(context -> randomFor(context, null))
                    .then(Commands.argument("layer", ResourceLocationArgument.id()).suggests(layerIds)
                        .executes(context -> randomFor(context,
                            ResourceLocationArgument.getId(context, "layer"))))))
            .then(Commands.literal("powers")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .executes(context -> {
                        var targets = EntityArgument.getPlayers(context, "player");
                        int total = 0;
                        for (ServerPlayer player : targets) {
                            var powers = ClassManager.grantedPowers(player);
                            total += powers.size();
                            String name = player.getGameProfile().getName();
                            context.getSource().sendSuccess(() -> Component.translatable(
                                "command.yggdrasil_origins.powers.count", name, powers.size()), false);
                            powers.forEach(id -> context.getSource().sendSuccess(() ->
                                Component.literal("  " + id), false));
                        }
                        return total;
                    })))
            .then(Commands.literal("list")
                .executes(context -> {
                    for (Layer layer : ClassRegistry.INSTANCE.layers()) {
                        context.getSource().sendSuccess(() -> Component.literal(
                            layer.id() + " (" + layer.entries().size() + "):"), false);
                        layer.entries().forEach(entry -> context.getSource().sendSuccess(() -> Component.literal(
                            "  " + entry.id() + entry.requires()
                                .map(req -> " <- " + req).orElse("")), false));
                    }
                    return 1;
                }))
            .then(Commands.literal("give")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .executes(context -> {
                        var targets = EntityArgument.getPlayers(context, "player");
                        targets.forEach(player ->
                            player.getInventory().placeItemBackInInventory(new ItemStack(YggItems.CLASS_ORB)));
                        context.getSource().sendSuccess(() -> Component.translatable(
                            "command.yggdrasil_origins.give.done", targets.size()), true);
                        return targets.size();
                    })))
            .then(Commands.literal("debug")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .executes(context -> {
                        for (ServerPlayer player : EntityArgument.getPlayers(context, "player")) {
                        var level = player.serverLevel();
                        StringBuilder out = new StringBuilder("ENGINE for ")
                            .append(player.getGameProfile().getName()).append(": ");
                        for (String type : new String[]{"generic", "magic", "arrow", "on_fire"}) {
                            var source = level.damageSources().source(net.minecraft.resources.ResourceKey.create(
                                net.minecraft.core.registries.Registries.DAMAGE_TYPE,
                                ResourceLocation.withDefaultNamespace(type)));
                            float modified = PowerEngine.INSTANCE.modifyIncoming(player, source, 10.0F);
                            out.append(type).append("=").append(String.format("%.2f", modified)).append("  ");
                        }
                        out.append("| swim=").append(
                            String.format("%.2f", PowerEngine.INSTANCE.swimMultiplier(player)));
                        out.append(" | fireImmune=").append(PowerEngine.INSTANCE.fireImmune(player));
                        out.append(" | enginePowers=").append(PowerEngine.INSTANCE.grantedCount(player));
                        context.getSource().sendSuccess(() -> Component.literal(out.toString()), true);
                        }
                        return 1;
                    })))
            .then(Commands.literal("cooldowns")
                .requires(YggdrasilOrigins::isAdmin)
                .then(Commands.argument("player", EntityArgument.players())
                    .then(Commands.literal("clear")
                        .executes(context -> {
                            var targets = EntityArgument.getPlayers(context, "player");
                            int cleared = 0;
                            for (ServerPlayer player : targets) {
                                cleared += org.origins_yggdrasil.yggdrasil_origins.power.PowerState.reset(player);
                            }
                            int total = cleared;
                            context.getSource().sendSuccess(() -> Component.translatable(
                                "command.yggdrasil_origins.cooldowns.done",
                                total, targets.size()), true);
                            return total;
                        }))))
            .then(Commands.literal("customise")
                .executes(context -> openStandaloneCustomise(context.getSource(),
                    List.of(context.getSource().getPlayerOrException())))
                .then(Commands.argument("targets", EntityArgument.players())
                    .requires(YggdrasilOrigins::isAdmin)
                    .executes(context -> openStandaloneCustomise(context.getSource(),
                        EntityArgument.getPlayers(context, "targets")))))
            .then(Commands.literal("look")
                .executes(context -> openStandaloneCustomise(context.getSource(),
                    List.of(context.getSource().getPlayerOrException())))
                .then(Commands.argument("targets", EntityArgument.players())
                    .requires(YggdrasilOrigins::isAdmin)
                    .executes(context -> openStandaloneCustomise(context.getSource(),
                        EntityArgument.getPlayers(context, "targets")))))
            .then(org.origins_yggdrasil.yggdrasil_origins.visual.SkinCommands.branch())
            .then(org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollCommands.branch())
            .then(Commands.literal("reload")
                .requires(YggdrasilOrigins::isAdmin)
                .executes(context -> {
                    // a full datapack reload, which the END_DATA_PACK_RELOAD hook follows by
                    // re-granting every online player their powers - edit a file, run this,
                    // and the people wearing that origin change with it
                    CommandSourceStack source = context.getSource();
                    MinecraftServer server = source.getServer();
                    int online = server.getPlayerList().getPlayers().size();
                    source.sendSuccess(() -> Component.translatable(
                        "command.yggdrasil_origins.reload.start"), true);
                    server.reloadResources(server.getPackRepository().getSelectedIds())
                        .thenRun(() -> server.execute(() -> source.sendSuccess(() ->
                            Component.translatable("command.yggdrasil_origins.reload.done",
                                ClassRegistry.INSTANCE.defs().size(),
                                PowerEngine.INSTANCE.supportedCount(),
                                online), true)))
                        .exceptionally(error -> {
                            server.execute(() -> source.sendFailure(Component.translatable(
                                "command.yggdrasil_origins.reload.failed", error.getMessage())));
                            return null;
                        });
                    return online;
                }))
            .then(Commands.literal("stats")
                .requires(YggdrasilOrigins::isAdmin)
                .executes(context -> {
                    MinecraftServer server = context.getSource().getServer();
                    List<ServerPlayer> online = server.getPlayerList().getPlayers();
                    MutableComponent report = Component.literal(
                        "Origin spread \u2014 players online: " + online.size());
                    int layers = 0;
                    for (ClassRegistry.Layer layer : ClassRegistry.INSTANCE.layers()) {
                        Map<String, Integer> counts = new LinkedHashMap<>();
                        int chosen = 0;
                        for (ServerPlayer player : online) {
                            String id = ClassManager.chosen(player).get(layer.id().toString());
                            if (id == null) continue;
                            chosen++;
                            counts.merge(id, 1, Integer::sum);
                        }
                        layers++;
                        report.append(Component.literal("\n§6" + layer.id().getPath()
                            + "§r \u2014 chosen by " + chosen + " of " + online.size()));
                        if (counts.isEmpty()) {
                            report.append(Component.literal("\n  (nobody)"));
                            continue;
                        }
                        counts.entrySet().stream()
                            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                            .forEach(entry -> {
                                int count = entry.getValue();
                                int percent = chosenPercent(count, online.size());
                                report.append(Component.literal("\n  " + shortId(entry.getKey())
                                    + ": " + count + " (" + percent + "%)"));
                            });
                    }
                    if (layers == 0) {
                        context.getSource().sendFailure(Component.literal("No layers loaded"));
                        return 0;
                    }
                    context.getSource().sendSuccess(() -> report, false);
                    return online.size();
                }))
            .then(Commands.literal("doctor")
                .requires(YggdrasilOrigins::isAdmin)
                .executes(context -> {
                    MutableComponent report = Component.literal("Mod health in this pack:");
                    int problems = 0;

                    var missing = PowerEngine.INSTANCE.missingAttributeUsers();
                    if (missing.isEmpty()) {
                        report.append(Component.literal("\n§aAll attributes present§r"));
                    } else {
                        problems += missing.size();
                        report.append(Component.literal("\n§eMissing attributes: " + missing.size()
                            + "§r \u2014 the mods providing them are not installed, so these"
                            + " classes silently lose what their text promises:"));
                        // a wall of 60 lines helps nobody: show the worst offenders, count the rest
                        int shown = 0;
                        for (var entry : missing.entrySet()) {
                            if (shown++ >= DOCTOR_LIST_LIMIT) break;
                            String owners = ownersOf(entry.getValue());
                            report.append(Component.literal("\n  " + entry.getKey() + " \u2014 powers: "
                                + entry.getValue().size()
                                + (owners.isEmpty() ? "" : " (" + owners + ")")));
                        }
                        if (missing.size() > DOCTOR_LIST_LIMIT) {
                            report.append(Component.literal("\n  \u2026 and "
                                + (missing.size() - DOCTOR_LIST_LIMIT) + " more"));
                        }
                        report.append(Component.literal(
                            "\n  §7Install the mod that owns the namespace, or accept that those"
                                + " modifiers are skipped. Everything else keeps working.§r"));
                    }

                    var starved = PowerEngine.INSTANCE.attributeStarvedPowers();
                    if (!starved.isEmpty()) {
                        report.append(Component.literal("\n§eAbilities switched off: " + starved.size()
                            + "§r \u2014 every attribute they touch comes from a mod that is absent."
                            + " This is expected without the RPG stack, not a broken install."));
                    }

                    var broken = PowerEngine.INSTANCE.unsupportedPowers();
                    if (!broken.isEmpty()) {
                        problems += broken.size();
                        report.append(Component.literal("\n§cUnknown ability types: "
                            + broken.size() + "§r \u2014 the engine cannot run these at all:"));
                        broken.entrySet().stream().limit(DOCTOR_LIST_LIMIT).forEach(entry ->
                            report.append(Component.literal("\n  " + shortId(entry.getKey().toString())
                                + " \u2014 type " + entry.getValue())));
                        if (broken.size() > DOCTOR_LIST_LIMIT) {
                            report.append(Component.literal("\n  \u2026 and "
                                + (broken.size() - DOCTOR_LIST_LIMIT) + " more"));
                        }
                    }

                    var runtimeBroken = PowerEngine.INSTANCE.brokenPowers();
                    if (!runtimeBroken.isEmpty()) {
                        problems += runtimeBroken.size();
                        report.append(Component.literal("\n§cPowers disabled by runtime exceptions: "
                            + runtimeBroken.size() + "§r:"));
                        runtimeBroken.stream().limit(DOCTOR_LIST_LIMIT).forEach(id ->
                            report.append(Component.literal("\n  " + id)));
                        if (runtimeBroken.size() > DOCTOR_LIST_LIMIT) {
                            report.append(Component.literal("\n  \u2026 and "
                                + (runtimeBroken.size() - DOCTOR_LIST_LIMIT) + " more"));
                        }
                    }

                    List<String> unknownOrigins = new ArrayList<>();
                    for (String id : config().disabledOrigins) {
                        ResourceLocation parsed = ResourceLocation.tryParse(id);
                        if (parsed == null || ClassRegistry.INSTANCE.def(parsed).isEmpty()) {
                            unknownOrigins.add(id);
                        }
                    }
                    if (!unknownOrigins.isEmpty()) {
                        problems += unknownOrigins.size();
                        report.append(Component.literal("\n§cUnknown ids in disabled_origins: "
                            + String.join(", ", unknownOrigins) + "§r"));
                    }

                    var loadedLayerIds = ClassRegistry.INSTANCE.allLoadedLayers().stream()
                        .map(l -> l.id().toString()).collect(java.util.stream.Collectors.toSet());
                    List<String> unknownLayers = new ArrayList<>();
                    for (String id : config().disabledLayers) {
                        if (!loadedLayerIds.contains(id)) unknownLayers.add(id);
                    }
                    if (!unknownLayers.isEmpty()) {
                        problems += unknownLayers.size();
                        report.append(Component.literal("\n§cUnknown ids in disabled_layers: "
                            + String.join(", ", unknownLayers) + "§r"));
                    }

                    List<String> unknownPowers = new ArrayList<>();
                    for (String id : config().disabledPowers) {
                        ResourceLocation parsed = ResourceLocation.tryParse(id);
                        if (parsed == null || !PowerEngine.INSTANCE.hasData(parsed)) {
                            unknownPowers.add(id);
                        }
                    }
                    if (!unknownPowers.isEmpty()) {
                        problems += unknownPowers.size();
                        report.append(Component.literal("\n§cUnknown ids in disabled_powers: "
                            + String.join(", ", unknownPowers) + "§r"));
                    }

                    if (!config().autoAssignOrigin.isEmpty()) {
                        ResourceLocation autoId = ResourceLocation.tryParse(config().autoAssignOrigin);
                        if (autoId == null || ClassRegistry.INSTANCE.def(autoId).isEmpty()) {
                            problems++;
                            report.append(Component.literal("\n§cUnknown auto_assign_origin: "
                                + config().autoAssignOrigin + "§r"));
                        }
                    }

                    // Wardrobe Scroll grants: malformed JSON in loot tables or /give, and names the catalog lacks
                    List<String> grantProblems = new ArrayList<>(
                        org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData.problems());
                    grantProblems.addAll(org.origins_yggdrasil.yggdrasil_origins.item.SkinGrantFunction.unknownNames());
                    if (grantProblems.isEmpty()) {
                        report.append(Component.literal("\n§aSkin grants in loot tables: OK§r"));
                    } else {
                        problems += grantProblems.size();
                        report.append(Component.literal("\n§cSkin grant problems: " + grantProblems.size()
                            + "§r \u2014 loot tables or scrolls that cannot give what they say:"));
                        grantProblems.stream().limit(DOCTOR_LIST_LIMIT).forEach(problem ->
                            report.append(Component.literal("\n  " + problem)));
                        if (grantProblems.size() > DOCTOR_LIST_LIMIT) {
                            report.append(Component.literal("\n  \u2026 and "
                                + (grantProblems.size() - DOCTOR_LIST_LIMIT) + " more"));
                        }
                    }

                    if (FabricLoader.getInstance().isModLoaded("origins")) {
                        report.append(Component.literal(
                            "\n§eOrigins is installed§r \u2014 keep the datapack"
                                + " yggdrasil_origins:disable_vanilla_origins enabled, or players are asked twice"));
                    }

                    int skinCount = org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.allIds().size();
                    int wholeOnlyCount = org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog
                        .effectiveWholeSetOnlyIds().size();
                    long savedProfiles = org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage.profileCount();
                    int apiExts = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry
                        .totalRegisteredExtensions();

                    report.append(Component.literal("\n§7Origins: "
                        + ClassRegistry.INSTANCE.defs().size()
                        + ", active layers: " + ClassRegistry.INSTANCE.layers().size()
                        + ", working powers: " + PowerEngine.INSTANCE.supportedCount()
                        + ", players online: "
                        + context.getSource().getServer().getPlayerList().getPlayerCount() + "§r"));
                    report.append(Component.literal("\n§7Skins: " + skinCount
                        + " (whole-only: " + wholeOnlyCount + ")"
                        + " | external storage: "
                        + (config().enableExternalSkinStorage
                            ? (savedProfiles >= 0 ? savedProfiles + " profiles" : "unreadable")
                            : "disabled")
                        + (apiExts > 0 ? (" | API extensions: " + apiExts) : "") + "§r"));
                    if (problems == 0) {
                        report.append(Component.literal("\n§aNo problems found§r"));
                    }
                    context.getSource().sendSuccess(() -> report, false);
                    return problems;
                }))
            .then(Commands.literal("config")
                .requires(YggdrasilOrigins::isAdmin)
                .executes(context -> showConfigSummary(context.getSource()))
                .then(Commands.literal("show")
                    .executes(context -> showConfigSummary(context.getSource())))
                .then(Commands.literal("reload")
                    .executes(context -> reloadConfigOnly(context.getSource()))))
            .then(Commands.literal("perf")
                .requires(YggdrasilOrigins::isAdmin)
                .executes(context -> {
                    String line = PowerEngine.INSTANCE.performance(context.getSource().getServer());
                    context.getSource().sendSuccess(() -> Component.literal(line), true);
                    return 1;
                })
                .then(Commands.literal("reset")
                    .executes(context -> {
                        PowerEngine.INSTANCE.resetPerformance();
                        context.getSource().sendSuccess(() -> Component.translatable(
                            "command.yggdrasil_origins.perf.reset"), false);
                        return 1;
                    })))
            .then(Commands.literal("info")
                .executes(context -> {
                    int classes = ClassRegistry.INSTANCE.defs().size();
                    int layers = ClassRegistry.INSTANCE.layers().size();
                    int skins = org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.allIds().size();
                    context.getSource().sendSuccess(() -> Component.literal(
                        "Yggdrasil Origins — origins: " + classes + ", layers: " + layers
                            + ", skins: " + skins), false);
                    return 1;
                }))
            .then(Commands.literal("help")
                .executes(context -> showHelp(context.getSource())));
    }

    private static int showHelp(CommandSourceStack source) {
        MutableComponent msg = Component.translatable("command.yggdrasil_origins.help.header")
            .withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD);
        // keybind components: each player's client fills in the key they actually bound
        msg.append(Component.literal("\n")).append(Component.translatable("command.yggdrasil_origins.help.keys",
                Component.keybind("key.yggdrasil_origins.my_class"),
                Component.keybind("key.yggdrasil_origins.customise"))
            .withStyle(net.minecraft.ChatFormatting.AQUA));
        msg.append(Component.literal("\n")).append(Component.translatable("command.yggdrasil_origins.help.player")
            .withStyle(net.minecraft.ChatFormatting.WHITE));
        msg.append(Component.literal("\n")).append(Component.translatable("command.yggdrasil_origins.help.client")
            .withStyle(net.minecraft.ChatFormatting.GRAY));
        msg.append(Component.literal("\n  "))
            .append(helpChip("/ygg look", net.minecraft.ChatFormatting.AQUA))
            .append(Component.literal(" "))
            .append(helpChip("/ygg skin list", net.minecraft.ChatFormatting.GREEN))
            .append(Component.literal(" "))
            .append(helpChip("/ygg list", net.minecraft.ChatFormatting.YELLOW));
        if (isAdmin(source)) {
            msg.append(Component.literal("\n")).append(Component.translatable("command.yggdrasil_origins.help.admin")
                .withStyle(net.minecraft.ChatFormatting.GOLD));
            msg.append(Component.literal("\n  "))
                .append(helpChip("/ygg doctor", net.minecraft.ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(helpChip("/ygg config", net.minecraft.ChatFormatting.AQUA))
                .append(Component.literal(" "))
                .append(helpChip("/ygg skin catalog", net.minecraft.ChatFormatting.LIGHT_PURPLE))
                .append(Component.literal(" "))
                .append(helpChip("/ygg skin backup", net.minecraft.ChatFormatting.YELLOW))
                .append(Component.literal(" "))
                .append(helpChip("/ygg perf", net.minecraft.ChatFormatting.GRAY));
        }
        source.sendSuccess(() -> msg, false);
        return 1;
    }

    private static MutableComponent helpChip(String cmd, net.minecraft.ChatFormatting color) {
        return Component.literal("[" + cmd + "]")
            .withStyle(net.minecraft.network.chat.Style.EMPTY
                .withColor(color)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                    net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, cmd))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                    net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal(cmd))));
    }

    private static int showConfigSummary(CommandSourceStack source) {
        YggdrasilOriginsConfig c = config();
        MutableComponent msg = Component.translatable("command.yggdrasil_origins.config.header")
            .withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD);
        msg.append(Component.literal("\n  Core: ")
            .append(flagChip("powers", c.enablePowers))
            .append(Component.literal(" "))
            .append(flagChip("prompt", c.enableSelectionPrompt))
            .append(Component.literal(" "))
            .append(flagChip("paths", c.enablePathsLayer))
            .append(Component.literal(" "))
            .append(flagChip("wardrobe", c.enableWardrobe))
            .append(Component.literal(" "))
            .append(flagChip("skins", c.enableSkins))
            .append(Component.literal(" "))
            .append(flagChip("pieces", c.enablePieceByPieceUnlocks))
            .append(Component.literal(" "))
            .append(flagChip("whole_only", c.enableWholeOnlySets)));
        msg.append(Component.literal("\n  Physics: ")
            .append(flagChip("lava_walk", c.enableLavaWalking))
            .append(Component.literal(" "))
            .append(flagChip("lava_swim", c.enableLavaSwimming))
            .append(Component.literal(" "))
            .append(flagChip("lava_sight", c.enableLavaSight))
            .append(Component.literal(" "))
            .append(flagChip("nv_dim", c.enableNightVisionDimming))
            .append(Component.literal(" "))
            .append(flagChip("glow", c.enableWoundedGlow)));
        msg.append(Component.literal("\n  Visuals & Storage: ")
            .append(flagChip("visuals", c.enableVisuals))
            .append(Component.literal(" "))
            .append(flagChip("scaling", c.enableBodyScaling))
            .append(Component.literal(" "))
            .append(flagChip("parts", c.enableVisualParts))
            .append(Component.literal(" "))
            .append(flagChip("skin_particles", c.enableSkinParticles))
            .append(Component.literal(" "))
            .append(flagChip("nameplates", c.enableNameplateIcons))
            .append(Component.literal(" "))
            .append(flagChip("ext_storage", c.enableExternalSkinStorage))
            .append(Component.literal(" "))
            .append(flagChip("revoke_guard", c.requireConfirmForBulkSkinRevoke))
            .append(Component.literal(" "))
            .append(flagChip("creative_skins", c.unlockSkinsInCreative))
            .append(Component.literal(" "))
            .append(flagChip("unlock_all", c.unlockAllSkinsByDefault)));
        msg.append(Component.literal("\n  Limits: grace=" + c.graceSeconds + "s"
            + ", op=" + c.adminPermissionLevel
            + ", rewards=" + c.survivalSkinRewards
            + ", free_change=" + c.freeOriginChange
            + ", auto_origin=" + (c.autoAssignOrigin.isEmpty() ? "(none)" : c.autoAssignOrigin)
            + ", disabled[layers=" + c.disabledLayers.size()
            + ", origins=" + c.disabledOrigins.size()
            + ", powers=" + c.disabledPowers.size()
            + ", skins=" + c.disabledSkins.size() + "]")
            .withStyle(net.minecraft.ChatFormatting.GRAY));
        source.sendSuccess(() -> msg, false);
        return 1;
    }

    private static MutableComponent flagChip(String label, boolean on) {
        return Component.literal(label + ":" + (on ? "ON" : "OFF"))
            .withStyle(on ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.RED);
    }

    private static int reloadConfigOnly(CommandSourceStack source) {
        reloadConfig();
        ClassRegistry.INSTANCE.invalidateSnapshotCache();
        MinecraftServer server = source.getServer();
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        for (ServerPlayer player : online) {
            org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.revalidateEquipped(player);
            ClassManager.apply(player);
            ClassManager.syncNow(player);
            ClassManager.pushAttributes(player);
            org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.refresh(player);
            player.refreshDimensions();
        }
        int count = online.size();
        source.sendSuccess(() -> Component.translatable(
            "command.yggdrasil_origins.config.reloaded", count), true);
        return Math.max(1, count);
    }

    private static int openStandaloneCustomise(CommandSourceStack source,
                                               java.util.Collection<ServerPlayer> targets) {
        if (!org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
            || !config().enableWardrobe) {
            source.sendFailure(Component.translatable("command.yggdrasil_origins.look.off"));
            return 0;
        }
        int opened = 0;
        for (ServerPlayer player : targets) {
            if (org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.currentOriginPath(player).isEmpty()) {
                source.sendFailure(Component.translatable(
                    "command.yggdrasil_origins.customise.no_origin",
                    player.getGameProfile().getName()));
                continue;
            }
            ClassManager.promptCustomise(player, true);
            opened++;
        }
        return opened;
    }

    private static int randomFor(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context,
                                ResourceLocation layerId) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        java.util.List<Layer> layers = layerId == null
            ? ClassRegistry.INSTANCE.layers()
            : ClassRegistry.INSTANCE.layer(layerId).map(java.util.List::of).orElse(java.util.List.of());
        int done = 0;
        for (ServerPlayer player : EntityArgument.getPlayers(context, "player")) {
            for (Layer layer : layers) {
                var picked = ClassManager.randomFor(player, layer);
                if (picked.isEmpty()) continue;
                ClassManager.choose(player, layer.id(), picked.get());
                ResourceLocation chosenId = picked.get();
                context.getSource().sendSuccess(() -> Component.literal(
                    player.getGameProfile().getName() + ": " + layer.id() + " -> " + chosenId), true);
                done++;
            }
        }
        return done;
    }

    private void registerDisableVanillaPack() {

        ModContainer container = FabricLoader.getInstance()
            .getModContainer(MOD_ID)
            .orElseThrow(() -> new IllegalStateException("Own ModContainer not found: " + MOD_ID));

        ResourcePackActivationType activationType = config.removeVanillaOrigins
            ? ResourcePackActivationType.DEFAULT_ENABLED
            : ResourcePackActivationType.NORMAL;

        boolean registered = ResourceManagerHelper.registerBuiltinResourcePack(
            DISABLE_VANILLA_PACK,
            container,
            Component.translatable("pack." + MOD_ID + ".disable_vanilla_origins"),
            activationType
        );

        if (registered) {
            LOGGER.debug("Datapack \"{}\" registered ({})", DISABLE_VANILLA_PACK, activationType);
        } else {
            LOGGER.error("Failed to register built-in datapack \"{}\"", DISABLE_VANILLA_PACK);
        }
    }
}
