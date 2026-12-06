package org.origins_yggdrasil.yggdrasil_origins.clazz;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Stores the player choice, grants the powers and keeps pushing the picker until a choice is made. */
public final class ClassManager {

    /** The source all our powers are granted from, so they can be removed in one sweep. */
    public static final ResourceLocation SOURCE =
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "class");

    /** The player choice: layer -> class. Stored in player data and survives death. */
    public static final AttachmentType<Map<String, String>> CHOSEN = AttachmentRegistry.create(
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "chosen"),
        builder -> builder
            .persistent(Codec.unboundedMap(Codec.STRING, Codec.STRING))
            .copyOnDeath());

    private ClassManager() { }

    /** Who was already warned about a missing client-side mod, so the log is not spammed. */
    private static final java.util.Set<java.util.UUID> WARNED =
        java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Whether this player's client can accept our packets.
     * A vanilla client may join a public server; sending it a packet is not allowed,
     * otherwise the server throws an exception right as the player joins.
     */
    private static boolean canTalk(ServerPlayer player, net.minecraft.network.protocol.common.custom
            .CustomPacketPayload.Type<?> type) {
        // a fake player from an automation mod has no connection - skip it silently
        if (player.connection == null) return false;
        if (ServerPlayNetworking.canSend(player, type)) return true;
        if (WARNED.add(player.getUUID())) {
            YggdrasilOrigins.LOGGER.warn("{}: client without the mod - picker screen and bars unavailable",
                player.getGameProfile().getName());
        }
        return false;
    }

    public static Map<String, String> chosen(ServerPlayer player) {
        return new LinkedHashMap<>(player.getAttachedOrElse(CHOSEN, Map.of()));
    }

    /**
     * Whether this player carries a given class, without copying their choices first.
     * <p>
     * Counting a pack asks this of every player in range, several times a second: a copy of
     * the map per question is garbage nobody needs.
     */
    public static boolean wears(ServerPlayer player, String classId) {
        Map<String, String> chosen = player.getAttachedOrElse(CHOSEN, Map.of());
        if (chosen.isEmpty()) return false;
        for (String picked : chosen.values()) {
            if (classId.equals(picked)) return true;
        }
        return false;
    }

    public static void registerPayloads() {
        PayloadTypeRegistry.playS2C().register(YggPackets.Sync.TYPE, YggPackets.Sync.CODEC);
        PayloadTypeRegistry.playS2C().register(YggPackets.Skins.TYPE, YggPackets.Skins.CODEC);
        PayloadTypeRegistry.playS2C().register(YggPackets.Open.TYPE, YggPackets.Open.CODEC);
        PayloadTypeRegistry.playS2C().register(YggPackets.Hud.TYPE, YggPackets.Hud.CODEC);
        PayloadTypeRegistry.playS2C().register(YggPackets.Visuals.TYPE, YggPackets.Visuals.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.Choose.TYPE, YggPackets.Choose.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.Back.TYPE, YggPackets.Back.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.Activate.TYPE, YggPackets.Activate.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.Style.TYPE, YggPackets.Style.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.RequestMenu.TYPE, YggPackets.RequestMenu.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.TakeScroll.TYPE, YggPackets.TakeScroll.CODEC);
        PayloadTypeRegistry.playS2C().register(YggPackets.Customise.TYPE, YggPackets.Customise.CODEC);
        PayloadTypeRegistry.playS2C().register(YggPackets.OpenScrollWriter.TYPE, YggPackets.OpenScrollWriter.CODEC);
        PayloadTypeRegistry.playC2S().register(YggPackets.WriteScroll.TYPE, YggPackets.WriteScroll.CODEC);
    }

    private record PacketMark(String key, long timeMs) { }

    /** The last accepted selection packet, used against client spam. */
    private static final Map<java.util.UUID, PacketMark> LAST_PACKET =
        new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * A choice re-grants every power, so rapid duplicate packets for the exact same action+layer
     * are debounced using wall-clock milliseconds rather than world gameTime (which pauses in
     * singleplayer whenever a menu screen is open and previously caused Back clicks to be dropped).
     */
    private static boolean tooOften(ServerPlayer player, String key, long windowMs) {
        long now = System.currentTimeMillis();
        PacketMark last = LAST_PACKET.get(player.getUUID());
        boolean sameKey = last != null && last.key().equals(key);
        if (sameKey && now - last.timeMs() < windowMs) {
            YggdrasilOrigins.LOGGER.debug("{}: selection packet '{}' skipped (too frequent)",
                player.getGameProfile().getName(), key);
            return true;
        }
        LAST_PACKET.put(player.getUUID(), new PacketMark(key, now));
        return false;
    }

    /**
     * A selection in progress: what the player has picked so far in the open picker.
     * <p>
     * Nothing a player clicks in the picker touches their real origin. Origin, path and any further
     * layer are collected here and written in one go at the very end ({@link #commitDraft}): on
     * "Enter the world" in the wardrobe step, or on the last choice when the wardrobe is off.
     * Closing anything before that (Esc on any step including the wardrobe, the X, death, another
     * screen, leaving the game) throws the draft away and the player keeps exactly what they had.
     * A draft started by the Orb of Origins also carries the price: the Orb is taken only when the
     * change is actually written.
     */
    static final class Draft {
        final Map<String, String> choices;
        final boolean orb;
        long touchedAt;
        /** Every layer is picked and the player is on the last step, the wardrobe. */
        boolean atWardrobe;

        Draft(Map<String, String> choices, boolean orb) {
            this.choices = new LinkedHashMap<>(choices);
            this.orb = orb;
            this.touchedAt = System.currentTimeMillis();
        }
    }

    private static final Map<java.util.UUID, Draft> DRAFTS = new java.util.concurrent.ConcurrentHashMap<>();
    /** A draft nobody touched for this long is stale (the picker is long gone): long enough to read every card. */
    private static final long DRAFT_TTL_MS = 30L * 60L * 1000L;
    /** Set while the server itself replaces one of our menus with the next one, so that is not read as Esc. */
    private static final java.util.Set<java.util.UUID> SWITCHING_MENU =
        java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static Optional<Draft> draft(ServerPlayer player) {
        Draft draft = DRAFTS.get(player.getUUID());
        if (draft == null) return Optional.empty();
        // a player reading every card for half an hour still has their selection; only one whose
        // picker is gone (and somehow never closed) runs out
        if (System.currentTimeMillis() - draft.touchedAt > DRAFT_TTL_MS && !pickerOpen(player)) {
            DRAFTS.remove(player.getUUID(), draft);
            return Optional.empty();
        }
        return Optional.of(draft);
    }

    /** Whether the player is in the middle of a selection that has not been written yet. */
    public static boolean hasDraft(ServerPlayer player) {
        return draft(player).isPresent();
    }

    /**
     * The choices the client should see: the draft while its picker is actually open, the real
     * ones otherwise. A draft never leaks into the world view (wardrobe, nameplate, My Origin) -
     * whatever left it behind (death, a portal, a lost packet), outside the picker the player
     * sees exactly what they have.
     */
    private static Map<String, String> shownChoices(ServerPlayer player) {
        Optional<Draft> open = draft(player);
        if (open.isPresent() && pickerOpen(player)) return new LinkedHashMap<>(open.get().choices);
        return chosen(player);
    }

    /**
     * Whether the server has a step of a selection open for this player: one of our origin / path
     * pickers, or the wardrobe that ends a selection.
     */
    private static boolean pickerOpen(ServerPlayer player) {
        if (!(player.containerMenu instanceof org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu menu)) {
            return false;
        }
        if (YggMenus.isLayerMenu(menu.menuId())) return true;
        Draft draft = DRAFTS.get(player.getUUID());
        return draft != null && draft.atWardrobe && YggMenus.CUSTOMISE_ID.equals(menu.menuId());
    }

    /**
     * Ends any selection the player is in without changing anything: for a respawn or a change of
     * dimension, after which the client no longer shows the picker the server may still think is
     * open. The real choices are pushed again so nothing picked half-way stays on screen.
     */
    public static void dropSelection(ServerPlayer player) {
        boolean had = DRAFTS.containsKey(player.getUUID());
        abortDraft(player);
        if (had) syncNow(player);
    }

    /** Starts a fresh selection from what the player has now. */
    private static Draft beginDraft(ServerPlayer player, boolean orb) {
        Draft draft = new Draft(chosen(player), orb);
        DRAFTS.put(player.getUUID(), draft);
        return draft;
    }

    /** Throws the selection away; the client is sent the real choices again. */
    public static void cancelDraft(ServerPlayer player) {
        Draft dropped = DRAFTS.remove(player.getUUID());
        if (dropped == null) return;
        YggdrasilOrigins.LOGGER.debug("{}: selection closed before the end - nothing changed",
            player.getGameProfile().getName());
        // leaving the game closes the picker too: nobody is there to tell
        if (player.hasDisconnected() || player.connection == null) return;
        syncNow(player);
        // say what the player is left with: a choice still to make, or everything as it was
        String key = pending(player).isPresent()
            ? "gui.yggdrasil_origins.picker.later"
            : dropped.orb ? "message.yggdrasil_origins.change_cancelled.orb"
            : "message.yggdrasil_origins.change_cancelled";
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(key)
            .withStyle(net.minecraft.ChatFormatting.GRAY), false);
    }

    /**
     * Something outside the picker changed the player's choices (an admin, an addon, a reload):
     * a draft built on the old ones must not be written over them later, and a picker still
     * showing it is closed.
     */
    private static void abortDraft(ServerPlayer player) {
        boolean open = pickerOpen(player);
        if (DRAFTS.remove(player.getUUID()) == null) return;
        if (open && !player.hasDisconnected()) player.closeContainer();
    }

    /**
     * Called by {@link org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu#removed} on the server.
     * A step that closes for any reason other than the server opening the next one was left before
     * the end, so the selection is dropped: Esc in the picker or in the wardrobe step changes nothing.
     * A selection finished with "Enter the world" is already written by then.
     */
    public static void onMenuClosed(ServerPlayer player, ResourceLocation menuId) {
        if (SWITCHING_MENU.contains(player.getUUID())) return;
        if (YggMenus.isLayerMenu(menuId)) {
            cancelDraft(player);
        } else if (YggMenus.CUSTOMISE_ID.equals(menuId)) {
            Draft draft = DRAFTS.get(player.getUUID());
            if (draft != null && draft.atWardrobe) cancelDraft(player);
        }
    }

    /**
     * Opens one of our menus in place of the current one without the swap counting as closing it.
     * <p>
     * The old menu is closed on the server only: {@link ServerPlayer#openMenu} would first tell the
     * client to close its screen, and a client that drops to the world for a moment grabs the mouse
     * and puts the cursor back in the middle of the window when the next screen opens. The client
     * replaces its screen on the open packet by itself, so the cursor stays where it was.
     */
    private static void switchMenu(ServerPlayer player, net.minecraft.world.MenuProvider provider) {
        java.util.UUID uuid = player.getUUID();
        SWITCHING_MENU.add(uuid);
        try {
            if (player.containerMenu != player.inventoryMenu) player.doCloseContainer();
            player.openMenu(provider);
        } finally {
            SWITCHING_MENU.remove(uuid);
        }
    }

    /**
     * Whether this player may change an origin or path they already chose without an Orb of Origins:
     * as an admin, or where {@code free_origin_change} allows it. A choice that is still missing
     * never needs this.
     */
    public static boolean mayChangeChoice(ServerPlayer player) {
        var cfg = YggdrasilOrigins.config();
        return cfg.freeOriginChangeActive(player.getServer())
            || player.hasPermissions(cfg.adminPermissionLevel);
    }

    /** A change the player may not make: logged, told to them, and their picker set back to the truth. */
    private static void refuseChange(ServerPlayer player, ResourceLocation layerId, String held) {
        YggdrasilOrigins.LOGGER.warn("{} tried to change {} in layer {} without an Orb of Origins - refused",
            player.getGameProfile().getName(), held, layerId);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.yggdrasil_origins.change_locked")
            .withStyle(net.minecraft.ChatFormatting.RED), false);
        // the client already shows the new pick as chosen; a fresh snapshot puts the real one back
        syncNow(player);
        closePicker(player);
    }

    /** Closes a picker or selection wardrobe the server will not continue (refused, vetoed or unpaid). */
    private static void closePicker(ServerPlayer player) {
        if (player.hasDisconnected()) return;
        if (player.containerMenu instanceof org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu menu
                && (YggMenus.isLayerMenu(menu.menuId()) || YggMenus.CUSTOMISE_ID.equals(menu.menuId()))) {
            player.closeContainer();
        }
    }

    /**
     * Runs a packet's work right now, in packet order.
     * <p>
     * Fabric already calls play payload handlers on the server thread, from inside the task that
     * handles the packet; {@code server.execute} there does not run the work but queues it behind
     * every packet already received - so a Choose sent just before Esc was handled after the
     * picker had already been closed.
     */
    /** The active-ability key: fire what is ready, otherwise say why nothing happened. */
    private static void activate(ServerPlayer player) {
        if (player == null || player.containerMenu != player.inventoryMenu) return;
        var result = org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine.INSTANCE.activate(player);
        net.minecraft.network.chat.Component name = result.power() == null ? null
            : net.minecraft.network.chat.Component.translatable(
                "power." + result.power().getNamespace() + "." + result.power().getPath() + ".name");
        net.minecraft.network.chat.Component message = switch (result.outcome()) {
            case FIRED -> null;
            case COOLING_DOWN -> net.minecraft.network.chat.Component.translatable(
                "message.yggdrasil_origins.active.cooldown", name,
                String.format(java.util.Locale.ROOT, "%.1f", Math.max(0L, result.ticksLeft()) / 20.0));
            case BLOCKED -> net.minecraft.network.chat.Component.translatable(
                "message.yggdrasil_origins.active.blocked", name);
            case NONE -> net.minecraft.network.chat.Component.translatable("message.yggdrasil_origins.active.none");
        };
        if (message != null) {
            player.displayClientMessage(message.copy().withStyle(net.minecraft.ChatFormatting.GRAY), true);
        }
    }

    private static void onServerThread(net.minecraft.server.MinecraftServer server, Runnable work) {
        if (server.isSameThread()) {
            work.run();
        } else {
            server.execute(work);
        }
    }

    public static void registerServer() {

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.Choose.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> {
                ServerPlayer player = context.player();
                ResourceLocation layerId = ResourceLocation.tryParse(payload.layer());
                ResourceLocation classId = ResourceLocation.tryParse(payload.clazz());
                if (layerId == null || classId == null) return;
                if (tooOften(player, "choose:" + layerId, 250L)) return;
                chooseFromGui(player, layerId, classId);
            }));

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.Activate.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> activate(context.player())));

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.WriteScroll.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> {
                ServerPlayer player = context.player();
                if (tooOften(player, "write_scroll", 400L)) return;
                org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollService.write(
                    player, payload.hand(), payload.skin(), payload.piece());
            }));

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.TakeScroll.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> {
                ServerPlayer player = context.player();
                if (tooOften(player, "take_scroll", 120L)) return;
                org.origins_yggdrasil.yggdrasil_origins.visual.SkinCommands.takeFromWardrobe(
                    player, payload.grant());
            }));

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.Back.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> {
                ServerPlayer player = context.player();
                String raw = payload.layer();
                if (raw == null || raw.isBlank()) return;
                if (tooOften(player, "back:" + raw, 120L)) return;
                // stepping around works only inside a selection (the wardrobe step included):
                // a finished one is not reopened for free
                Optional<Draft> open = draft(player);
                if (open.isEmpty() || !pickerOpen(player)) return;
                open.get().touchedAt = System.currentTimeMillis();
                if (CUSTOMISE_BACK_TOKEN.equals(raw)) {
                    backFromCustomise(player);
                    return;
                }
                if (raw.startsWith(OPEN_LAYER_PREFIX)) {
                    ResourceLocation target = ResourceLocation.tryParse(raw.substring(OPEN_LAYER_PREFIX.length()));
                    if (target != null) reopenLayer(player, target);
                    return;
                }
                ResourceLocation layerId = ResourceLocation.tryParse(raw);
                if (layerId == null) return;
                back(player, layerId);
            }));

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.Style.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> {
                ServerPlayer player = context.player();
                // "Enter the world" in the wardrobe step: this is the end of the selection, so the
                // origin is written (and the Orb taken) now, and the look below goes onto it
                Optional<Draft> open = draft(player);
                if (open.isPresent() && open.get().atWardrobe && pickerOpen(player)) {
                    if (!commitDraft(player, open.get())) return;
                }
                // looks are not in a player's hands: a style packet is simply not read
                if (!org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
                    || !YggdrasilOrigins.config().enableWardrobe) return;
                if (tooOften(player, "style", 200L)) return;
                try {
                    var json = com.google.gson.JsonParser.parseString(payload.json());
                    var style = org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle
                        .fromJson(json.isJsonObject() ? json.getAsJsonObject() : null);
                    org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.write(player, style);
                } catch (Exception broken) {
                    // a client may send anything; a bad look is simply not applied
                    YggdrasilOrigins.LOGGER.debug("{}: unreadable style packet",
                        player.getGameProfile().getName());
                }
            }));

        ServerPlayNetworking.registerGlobalReceiver(YggPackets.RequestMenu.TYPE, (payload, context) ->
            onServerThread(context.server(), () -> {
                ServerPlayer player = context.player();
                String kind = payload.kind();
                if (kind == null || kind.isBlank()) return;
                if (tooOften(player, "menu:" + kind, 200L)) return;
                // a legit client cannot ask for another screen from inside the picker; if one does,
                // the selection ends here instead of lingering behind the new screen
                if (hasDraft(player)) dropSelection(player);
                if (YggMenus.REQUEST_MY_ORIGIN.equals(kind)) {
                    if (ClassRegistry.INSTANCE.layers().isEmpty()) {
                        player.displayClientMessage(
                            net.minecraft.network.chat.Component.translatable("message.yggdrasil_origins.no_class")
                                .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                        return;
                    }
                    openMyOrigin(player);
                } else if (YggMenus.REQUEST_CUSTOMISE.equals(kind)) {
                    if (!org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
                            || !YggdrasilOrigins.config().enableWardrobe) {
                        player.displayClientMessage(
                            net.minecraft.network.chat.Component.translatable("command.yggdrasil_origins.look.off")
                                .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                        return;
                    }
                    if (org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.currentOriginPath(player).isEmpty()) {
                        player.displayClientMessage(
                            net.minecraft.network.chat.Component.translatable("message.yggdrasil_origins.no_origin_wardrobe")
                                .withStyle(net.minecraft.ChatFormatting.GOLD), true);
                        return;
                    }
                    promptCustomise(player, true);
                }
            }));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            server.execute(() -> onJoin(handler.getPlayer())));
    }

    public static void onJoin(ServerPlayer player) {
        migrateLayerName(player);
        applyAutoAssignOrigin(player);
        applyDefaults(player);
        org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.onJoin(player);
        apply(player);
        syncSkinsCatalog(player);
        sync(player);
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.refresh(player);
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.sendSelf(player);
        promptIfNeeded(player);
    }

    /** Optional modpack setting {@code auto_assign_origin}: quietly assigns an origin on first join. */
    private static void applyAutoAssignOrigin(ServerPlayer player) {
        String configured = YggdrasilOrigins.config().autoAssignOrigin;
        if (configured == null || configured.isBlank()) return;
        ResourceLocation originId = ResourceLocation.tryParse(configured);
        if (originId == null || ClassRegistry.INSTANCE.def(originId).isEmpty()) return;
        Map<String, String> chosen = chosen(player);
        for (ClassRegistry.Layer layer : ClassRegistry.INSTANCE.layers()) {
            if (chosen.containsKey(layer.id().toString())) continue;
            boolean inLayer = ClassRegistry.INSTANCE.available(layer, chosen).stream()
                .anyMatch(def -> def.id().equals(originId));
            if (inLayer) {
                chosen.put(layer.id().toString(), originId.toString());
                player.setAttached(CHOSEN, Map.copyOf(chosen));
                return;
            }
        }
    }

    /** Sends the server's active datapack skin catalog so custom datapack skins appear live in the wardrobe. */
    public static void syncSkinsCatalog(ServerPlayer player) {
        if (!canTalk(player, YggPackets.Skins.TYPE)) return;
        String payload = org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.toSyncJson();
        if (payload.length() > YggPackets.MAX_SKINS_CHARS || !YggPackets.fits(payload)) {
            YggdrasilOrigins.LOGGER.error(
                "Skin catalog sync payload ({} chars) is over the 1 MiB packet limit; skipping sync for {}",
                payload.length(), player.getGameProfile().getName());
            return;
        }
        ServerPlayNetworking.send(player, new YggPackets.Skins(payload));
    }

    /** The layer this mod used to call "class" before it was renamed to what it always was. */
    private static final String OLD_CLASS_LAYER = YggdrasilOrigins.MOD_ID + ":class";
    private static final String ORIGIN_LAYER = YggdrasilOrigins.MOD_ID + ":origin";
    /** Sentinel layer token sent by onboarding CustomiseScreen when clicking Back. */
    public static final String CUSTOMISE_BACK_TOKEN = YggdrasilOrigins.MOD_ID + ":customise";
    /** Prefix sent by onboarding CustomiseScreen breadcrumbs to jump straight to a previous layer. */
    public static final String OPEN_LAYER_PREFIX = "open:";

    /**
     * Carries a choice saved under the old layer name across to the new one, so renaming the
     * layer does not quietly forget what every player had already picked.
     */
    private static void migrateLayerName(ServerPlayer player) {
        Map<String, String> chosen = chosen(player);
        String old = chosen.remove(OLD_CLASS_LAYER);
        if (old == null) return;
        chosen.putIfAbsent(ORIGIN_LAYER, old);
        player.setAttached(CHOSEN, Map.copyOf(chosen));
        YggdrasilOrigins.LOGGER.info("{}: choice moved from the old \"class\" layer to \"origin\"",
            player.getGameProfile().getName());
    }

    /** Layers with a {@code "default"} fill themselves in when the player has chosen nothing. */
    private static void applyDefaults(ServerPlayer player) {
        Map<String, String> chosen = chosen(player);
        boolean changed = false;
        for (ClassRegistry.Layer layer : ClassRegistry.INSTANCE.layers()) {
            if (chosen.containsKey(layer.id().toString())) continue;
            Optional<ResourceLocation> fallback = layer.defaultId();
            if (fallback.isPresent() && ClassRegistry.INSTANCE.def(fallback.get()).isPresent()
                && !layer.required()) {
                chosen.put(layer.id().toString(), fallback.get().toString());
                changed = true;
            }
        }
        if (changed) player.setAttached(CHOSEN, Map.copyOf(chosen));
    }

    /** @return false when the layer is missing or the class is unavailable to this player. */
    public static boolean choose(ServerPlayer player, ResourceLocation layerId, ResourceLocation classId) {

        Optional<ClassRegistry.Layer> layer = ClassRegistry.INSTANCE.layer(layerId);
        if (layer.isEmpty()) {
            YggdrasilOrigins.LOGGER.warn("Layer {} does not exist", layerId);
            return false;
        }

        Map<String, String> chosen = chosen(player);
        boolean allowed = ClassRegistry.INSTANCE.available(layer.get(), chosen).stream()
            .anyMatch(def -> def.id().equals(classId));
        if (!allowed) {
            YggdrasilOrigins.LOGGER.warn("{} tried to pick unavailable class {} in layer {}",
                player.getGameProfile().getName(), classId, layerId);
            return false;
        }

        String prevRaw = chosen.get(layerId.toString());
        ResourceLocation prevId = prevRaw == null ? null : ResourceLocation.tryParse(prevRaw);
        if (!org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.ORIGIN_CHANGING.invoker()
                .allowOriginChange(player, layerId, classId, prevId)) {
            return false;
        }

        // a choice made from outside the picker wins over a selection still open in it
        abortDraft(player);
        String prevOrigin = chosen.get(ORIGIN_LAYER);
        putChoice(chosen, layer.get(), classId);

        boolean switchedOrigin = !java.util.Objects.equals(prevOrigin, chosen.get(ORIGIN_LAYER));
        player.setAttached(CHOSEN, Map.copyOf(chosen));
        org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.onOriginChanged(player, switchedOrigin);
        apply(player);
        sync(player);
        grantGrace(player);
        org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.ORIGIN_CHANGED.invoker()
            .onOriginChanged(player, layerId, classId, prevId);
        YggdrasilOrigins.LOGGER.debug("{} chose {} in layer {}",
            player.getGameProfile().getName(), classId, layerId);
        promptIfNeeded(player);
        return true;
    }

    /**
     * Writes {@code classId} into {@code chosen} for {@code layer} and drops what it invalidates.
     * <p>
     * A choice in an earlier layer can make a later one impossible - those are cleared. The default
     * ("no path") stays valid for every class, so it used to survive a class change and the player
     * was never asked about paths again; if a later layer holds nothing but its default and the new
     * class actually offers something, it is dropped too so the picker asks once more.
     */
    static void putChoice(Map<String, String> chosen, ClassRegistry.Layer layer, ResourceLocation classId) {
        chosen.put(layer.id().toString(), classId.toString());
        for (ClassRegistry.Layer other : ClassRegistry.INSTANCE.layers()) {
            String current = chosen.get(other.id().toString());
            if (current == null || other.id().equals(layer.id())) continue;
            ResourceLocation currentId = ResourceLocation.tryParse(current);
            List<ClassRegistry.Def> options = ClassRegistry.INSTANCE.available(other, chosen);
            boolean stillAllowed = currentId != null
                && options.stream().anyMatch(def -> def.id().equals(currentId));
            if (!stillAllowed) {
                chosen.remove(other.id().toString());
                continue;
            }
            boolean holdsDefault = currentId != null
                && other.defaultId().map(id -> id.equals(currentId)).orElse(false);
            if (holdsDefault && other.order() > layer.order() && options.size() > 1) {
                chosen.remove(other.id().toString());
            }
        }
    }

    /** The first required layer without a choice in {@code chosen}. */
    static Optional<ClassRegistry.Layer> pendingIn(Map<String, String> chosen) {
        for (ClassRegistry.Layer layer : ClassRegistry.INSTANCE.layers()) {
            if (!layer.required()) continue;
            if (chosen.containsKey(layer.id().toString())) continue;
            if (ClassRegistry.INSTANCE.available(layer, chosen).isEmpty()) continue;
            return Optional.of(layer);
        }
        return Optional.empty();
    }

    /**
     * Handles a player clicking Confirm in the picker GUI.
     * <p>
     * The pick goes into the player's {@link Draft}, never straight onto the player: the next layer
     * is opened from the draft (so the path step lists the paths of the origin just picked), and
     * only the last confirmation writes everything at once. Re-confirming the same origin or path
     * (after Back or {@code /ygg gui}) still advances cleanly to the next step.
     */
    private static void chooseFromGui(ServerPlayer player, ResourceLocation layerId, ResourceLocation classId) {
        Optional<ClassRegistry.Layer> layerOpt = ClassRegistry.INSTANCE.layer(layerId);
        if (layerOpt.isEmpty()) return;
        ClassRegistry.Layer layer = layerOpt.get();

        Draft draft = draft(player).orElse(null);
        if (draft == null) {
            // every picker the server opens comes with a draft; without one this is a stray packet
            // (or a picker that outlived its selection). It may still answer a missing choice or
            // be allowed outright - a finished choice is otherwise not changed by a packet alone.
            Map<String, String> current = chosen(player);
            String held = current.get(layerId.toString());
            boolean unchanged = classId.toString().equals(held);
            if (held != null && !unchanged && !mayChangeChoice(player)) {
                refuseChange(player, layerId, held);
                return;
            }
            if (held != null && pending(player).isEmpty() && !mayChangeChoice(player)) {
                // nothing to answer and nothing to change: just put the screen right
                syncNow(player);
                closePicker(player);
                return;
            }
            draft = beginDraft(player, false);
        }
        draft.touchedAt = System.currentTimeMillis();

        Map<String, String> choices = draft.choices;
        boolean allowed = ClassRegistry.INSTANCE.available(layer, choices).stream()
            .anyMatch(def -> def.id().equals(classId));
        if (!allowed) {
            YggdrasilOrigins.LOGGER.warn("{} tried to pick unavailable class {} in layer {}",
                player.getGameProfile().getName(), classId, layerId);
            syncNow(player);
            return;
        }
        putChoice(choices, layer, classId);

        // Advance to the next required layer after layerId, auto-filling trivial 1-option defaults.
        List<ClassRegistry.Layer> layers = ClassRegistry.INSTANCE.layers();
        int curIdx = -1;
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).id().equals(layerId)) {
                curIdx = i;
                break;
            }
        }
        for (int i = curIdx + 1; i < layers.size(); i++) {
            ClassRegistry.Layer next = layers.get(i);
            if (!next.required()) continue;
            List<ClassRegistry.Def> options = ClassRegistry.INSTANCE.available(next, choices);
            if (options.isEmpty()) continue;
            if (options.size() == 1 && next.defaultId().isPresent()
                    && options.get(0).id().equals(next.defaultId().get())) {
                putChoice(choices, next, options.get(0).id());
                continue;
            }
            syncNow(player);
            openLayerMenu(player, next);
            return;
        }
        // a required layer earlier in the order can still be open (reached through the breadcrumbs)
        Optional<ClassRegistry.Layer> missing = pendingIn(choices);
        if (missing.isPresent()) {
            syncNow(player);
            openLayerMenu(player, missing.get());
            return;
        }
        // the last step is the wardrobe: the selection is written there, on "Enter the world"
        if (openSelectionWardrobe(player, draft)) return;
        boolean written = commitDraft(player, draft);
        // without a wardrobe the picker sees nothing left to choose and fades out by itself; one
        // that waits for a wardrobe that could not be opened is closed from here
        if (written && org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
                && YggdrasilOrigins.config().enableWardrobe) {
            closePicker(player);
        }
    }

    /**
     * Opens the wardrobe as the last step of a selection, dressed for the origin being picked.
     *
     * @return false when there is no wardrobe step (switched off, or no screen could be opened)
     */
    private static boolean openSelectionWardrobe(ServerPlayer player, Draft draft) {
        if (!org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
                || !YggdrasilOrigins.config().enableWardrobe) return false;
        if (!canOpenMenu(player) || !canTalk(player, YggPackets.Customise.TYPE)) return false;
        draft.atWardrobe = true;
        // still in the picker here, so the snapshot carries the selection, not the old origin
        syncNow(player);
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.sendSelf(player);
        var start = org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager
            .styleForOrigin(player, org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.originPathOf(draft.choices));
        ServerPlayNetworking.send(player, new YggPackets.Customise(false, start.toJson().toString()));
        switchMenu(player, YggMenus.customiseProvider(true));
        return true;
    }

    /**
     * The selection is finished: everything picked is written at once and the Orb (when the
     * selection came from one) is taken.
     *
     * @return true when the choices are now on the player (written, or nothing to change)
     */
    private static boolean commitDraft(ServerPlayer player, Draft draft) {
        if (!DRAFTS.remove(player.getUUID(), draft)) return false;
        String name = player.getGameProfile().getName();
        Map<String, String> before = chosen(player);
        Map<String, String> after = new LinkedHashMap<>(draft.choices);

        // a reload may have taken a class away while the picker was open
        for (ClassRegistry.Layer layer : ClassRegistry.INSTANCE.layers()) {
            String picked = after.get(layer.id().toString());
            if (picked == null) continue;
            ResourceLocation pickedId = ResourceLocation.tryParse(picked);
            boolean stillThere = pickedId != null && ClassRegistry.INSTANCE.available(layer, after).stream()
                .anyMatch(def -> def.id().equals(pickedId));
            if (!stillThere) {
                YggdrasilOrigins.LOGGER.warn("{}: {} is no longer available in layer {} - selection dropped",
                    name, picked, layer.id());
                syncNow(player);
                closePicker(player);
                return false;
            }
        }

        List<ResourceLocation> changedLayers = new ArrayList<>();
        for (ClassRegistry.Layer layer : ClassRegistry.INSTANCE.layers()) {
            String key = layer.id().toString();
            if (!java.util.Objects.equals(before.get(key), after.get(key))) changedLayers.add(layer.id());
        }
        // a layer the registry no longer knows still counts as a change of the map
        boolean changed = !before.equals(after);

        if (changed) {
            for (ResourceLocation layerId : changedLayers) {
                ResourceLocation next = parse(after.get(layerId.toString()));
                if (next == null) continue;
                ResourceLocation prev = parse(before.get(layerId.toString()));
                if (!org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.ORIGIN_CHANGING.invoker()
                        .allowOriginChange(player, layerId, next, prev)) {
                    YggdrasilOrigins.LOGGER.info("{}: change of {} to {} vetoed by an addon", name, layerId, next);
                    syncNow(player);
                    closePicker(player);
                    return false;
                }
            }
            if (draft.orb && !takeOrb(player)) {
                YggdrasilOrigins.LOGGER.info("{}: no Orb of Origins left to pay for the change - nothing changed", name);
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "message.yggdrasil_origins.class_orb.missing")
                    .withStyle(net.minecraft.ChatFormatting.RED), false);
                syncNow(player);
                closePicker(player);
                return false;
            }

            boolean switchedOrigin = !java.util.Objects.equals(before.get(ORIGIN_LAYER), after.get(ORIGIN_LAYER));
            player.setAttached(CHOSEN, Map.copyOf(after));
            org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.onOriginChanged(player, switchedOrigin);
            apply(player);
            syncNow(player);
            grantGrace(player);
            if (draft.orb) {
                player.level().playSound(null, player.blockPosition(),
                    net.minecraft.sounds.SoundEvents.ENDER_EYE_DEATH,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.2F);
            }
            for (ResourceLocation layerId : changedLayers) {
                ResourceLocation next = parse(after.get(layerId.toString()));
                if (next == null) continue;
                org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.ORIGIN_CHANGED.invoker()
                    .onOriginChanged(player, layerId, next, parse(before.get(layerId.toString())));
            }
            YggdrasilOrigins.LOGGER.info("{} changed origin{}: {} -> {}", name,
                draft.orb ? " with an Orb of Origins" : "", before, after);
        } else {
            // the same origin and path again: nothing to write and nothing to pay
            syncNow(player);
        }
        return true;
    }

    private static ResourceLocation parse(String raw) {
        return raw == null ? null : ResourceLocation.tryParse(raw);
    }

    /** Takes one Orb of Origins from the player (hands first); creative players pay nothing. */
    private static boolean takeOrb(ServerPlayer player) {
        if (player.hasInfiniteMaterials()) return true;
        var orb = org.origins_yggdrasil.yggdrasil_origins.item.YggItems.CLASS_ORB;
        for (net.minecraft.world.InteractionHand hand : net.minecraft.world.InteractionHand.values()) {
            net.minecraft.world.item.ItemStack held = player.getItemInHand(hand);
            if (held.is(orb)) {
                held.shrink(1);
                return true;
            }
        }
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            net.minecraft.world.item.ItemStack stack = inventory.getItem(slot);
            if (stack.is(orb)) {
                stack.shrink(1);
                inventory.setChanged();
                return true;
            }
        }
        return false;
    }

    /** Steps back from onboarding Customisation to the last layer that offers a real choice. */
    public static void backFromCustomise(ServerPlayer player) {
        List<ClassRegistry.Layer> layers = ClassRegistry.INSTANCE.layers();
        if (layers.isEmpty()) return;
        Map<String, String> current = shownChoices(player);
        ClassRegistry.Layer target = layers.get(0);
        for (int i = layers.size() - 1; i >= 0; i--) {
            ClassRegistry.Layer candidate = layers.get(i);
            List<ClassRegistry.Def> options = ClassRegistry.INSTANCE.available(candidate, current);
            if (options.size() > 1) {
                target = candidate;
                break;
            }
        }
        reopenLayer(player, target.id());
    }

    /** Re-opens a specific layer of the selection in progress, keeping what was picked so far. */
    private static void reopenLayer(ServerPlayer player, ResourceLocation layerId) {
        Optional<ClassRegistry.Layer> layer = ClassRegistry.INSTANCE.layer(layerId);
        if (layer.isEmpty()) return;
        if (ClassRegistry.INSTANCE.available(layer.get(), shownChoices(player)).isEmpty()) return;
        // the snapshot is sent while the current step is still open, so it carries the selection
        syncNow(player);
        openLayerMenu(player, layer.get());
        draft(player).ifPresent(open -> open.atWardrobe = false);
    }

    /**
     * "Back": returns cleanly to the previous selection layer (e.g. Path -> Origin) without
     * wiping the player's current choices prematurely; the previous choice stays pre-selected
     * so the player can either pick another origin or re-confirm smoothly.
     */
    public static void back(ServerPlayer player, ResourceLocation layerId) {
        List<ClassRegistry.Layer> layers = ClassRegistry.INSTANCE.layers();
        int index = -1;
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).id().equals(layerId)) {
                index = i;
                break;
            }
        }
        if (index <= 0) return;
        reopenLayer(player, layers.get(index - 1).id());
    }

    /** A random available class in a layer - for /ygg random. */
    public static Optional<ResourceLocation> randomFor(ServerPlayer player, ClassRegistry.Layer layer) {
        List<ClassRegistry.Def> options = ClassRegistry.INSTANCE.available(layer, chosen(player));
        if (options.isEmpty()) return Optional.empty();
        return Optional.of(options.get(player.getRandom().nextInt(options.size())).id());
    }

    /** Which powers the player currently has - for /ygg powers. */
    public static List<ResourceLocation> grantedPowers(ServerPlayer player) {
        List<ResourceLocation> out = new ArrayList<>();
        for (Map.Entry<String, String> picked : chosen(player).entrySet()) {
            ResourceLocation classId = ResourceLocation.tryParse(picked.getValue());
            if (classId == null) continue;
            ClassRegistry.INSTANCE.def(classId).ifPresent(def -> out.addAll(def.powers()));
        }
        return out;
    }

    /** Drops a choice that no longer exists in the data (the class was removed by a reload). */
    public static void dropUnknown(ServerPlayer player) {
        Map<String, String> chosen = chosen(player);
        boolean changed = chosen.entrySet().removeIf(entry -> {
            ResourceLocation classId = ResourceLocation.tryParse(entry.getValue());
            boolean gone = classId == null || ClassRegistry.INSTANCE.def(classId).isEmpty();
            if (gone) {
                YggdrasilOrigins.LOGGER.warn("{}: class {} is gone - choice in layer {} cleared",
                    player.getGameProfile().getName(), entry.getValue(), entry.getKey());
            }
            return gone;
        });
        if (changed) player.setAttached(CHOSEN, Map.copyOf(chosen));
    }

    private static void clearChoiceData(ServerPlayer player) {
        abortDraft(player);
        Map<String, String> previous = Map.copyOf(chosen(player));
        player.setAttached(CHOSEN, Map.of());
        // the look belonged to the origin that was just given up: its elements do not even
        // exist on the next one, and keeping it would mean the trim screen never opens again
        org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.write(
            player, org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY);
        apply(player);
        // the client keeps the last snapshot it was sent; forgetting it here means the empty
        // choice is pushed even if the hash happens to match something it already had
        LAST_SYNC.remove(player.getUUID());
        sync(player);
        org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.ORIGINS_CLEARED.invoker()
            .onOriginsCleared(player, previous);
    }

    public static void clear(ServerPlayer player) {
        clearChoiceData(player);
        promptIfNeeded(player);
    }

    /**
     * Clears the player's origin/path/style and unconditionally opens the picker menu — even when
     * {@code enable_selection_prompt} is {@code false} (e.g., tutorial servers where using the
     * Orb of Origins is the explicit trigger for choosing an origin).
     */
    public static void clearAndOpen(ServerPlayer player) {
        clearChoiceData(player);
        openFor(player);
    }

    /**
     * The Orb of Origins: opens the picker on a selection that costs one Orb, taken only when the
     * last choice is confirmed and something actually changes. Closing the picker early (Esc)
     * changes nothing and keeps the Orb.
     */
    public static void beginOrbChange(ServerPlayer player) {
        if (ClassRegistry.INSTANCE.layers().isEmpty()) return;
        beginDraft(player, true);
        LAST_PACKET.remove(player.getUUID());
        syncNow(player);
        // no picker could be shown (dead, gone, a client without the mod): no selection either
        if (!openLayerMenu(player, ClassRegistry.INSTANCE.layers().get(0))) cancelDraftQuietly(player);
    }

    /** Drops a selection whose picker never opened, without telling the player anything. */
    private static void cancelDraftQuietly(ServerPlayer player) {
        if (DRAFTS.remove(player.getUUID()) != null) syncNow(player);
    }

    /** Removes all of our powers and grants the ones belonging to the current choice. */
    public static void apply(ServerPlayer player) {

        PowerEngine.INSTANCE.revokeAll(player);
        if (!YggdrasilOrigins.config().enablePowers) {
            org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.POWERS_APPLIED.invoker()
                .onPowersApplied(player, List.of());
            return;
        }

        int granted = 0;
        List<String> unsupported = new ArrayList<>();
        List<ResourceLocation> toGrant = new ArrayList<>();

        for (Map.Entry<String, String> picked : chosen(player).entrySet()) {
            ResourceLocation classId = ResourceLocation.tryParse(picked.getValue());
            if (classId == null) continue;
            Optional<ClassRegistry.Def> def = ClassRegistry.INSTANCE.def(classId);
            if (def.isEmpty()) continue;
            for (ResourceLocation powerId : def.get().powers()) {
                if (PowerEngine.INSTANCE.supports(powerId)) {
                    toGrant.add(powerId);
                    granted++;
                } else {
                    unsupported.add(powerId.getPath());
                }
            }
        }

        // all at once: the engine rebuilds the player layout once instead of once per power
        PowerEngine.INSTANCE.grantAll(player, toGrant);
        org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents.POWERS_APPLIED.invoker()
            .onPowersApplied(player, List.copyOf(toGrant));

        if (YggdrasilOrigins.LOGGER.isDebugEnabled()) {
            YggdrasilOrigins.LOGGER.debug("{}: granted {} powers for choice {} | HP={}, armor={}",
                player.getGameProfile().getName(), granted, chosen(player),
                String.format("%.1f", player.getMaxHealth()),
                String.format("%.1f", player.getAttributeValue(
                    net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)));
        }

        if (!unsupported.isEmpty()) {
            YggdrasilOrigins.LOGGER.warn("  engine does not know the type of these powers: {}", unsupported);
        }
    }

    /** Hash of the last snapshot sent, so the same pile of JSON is not sent twice. */
    private static final Map<java.util.UUID, Integer> LAST_SYNC =
        new java.util.concurrent.ConcurrentHashMap<>();

    public static void forgetSync(java.util.UUID uuid) {
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.forget(uuid);
        LAST_SYNC.remove(uuid);
        LAST_PACKET.remove(uuid);
        WARNED.remove(uuid);
        DRAFTS.remove(uuid);
        SWITCHING_MENU.remove(uuid);
    }

    /** Clears all per-server caches on server shutdown. */
    public static void clearServerState() {
        LAST_SYNC.clear();
        LAST_PACKET.clear();
        WARNED.clear();
        DRAFTS.clear();
        SWITCHING_MENU.clear();
    }

    /**
     * A short ward right after picking an origin or respawning.
     * <p>
     * A racial curse starts the instant the origin does. Choose undead at noon, or respawn into
     * daylight, and you are on fire before the screen has closed - with no way to have avoided
     * it. The grace is the same ward the gem gives, so the curse is off and the gift that comes
     * with it is off too; the player gets long enough to reach shade, water or a roof.
     */
    public static void grantGrace(ServerPlayer player) {
        int seconds = YggdrasilOrigins.config().graceSeconds;
        if (seconds <= 0) return;
        var ward = org.origins_yggdrasil.yggdrasil_origins.item.WardItems.ward;
        if (ward == null) return;
        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
            ward, seconds * 20, 0, false, false, true));
    }

    /**
     * Pushes the player's attributes to their own client straight away.
     * <p>
     * The server is authoritative, so a reload already changes how much damage a player takes -
     * but their health bar and armour icons would keep showing the old numbers until something
     * else happened to mark the attributes dirty. After an edit that is exactly the moment an
     * admin looks at the screen to check whether it worked.
     */
    public static void pushAttributes(ServerPlayer player) {
        if (player.connection == null) return;
        var syncable = player.getAttributes().getSyncableAttributes();
        if (!syncable.isEmpty()) {
            player.connection.send(new net.minecraft.network.protocol.game
                .ClientboundUpdateAttributesPacket(player.getId(), syncable));
        }
        player.resetSentInfo();
    }

    /** Forces a fresh sync snapshot to the player (e.g. immediately after unlocking/locking skins). */
    public static void syncNow(ServerPlayer player) {
        LAST_SYNC.remove(player.getUUID());
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        var cfg = YggdrasilOrigins.config();
        Map<String, Boolean> flags = new LinkedHashMap<>();
        flags.put("walk_on_lava", cfg.enableLavaWalking && PowerEngine.INSTANCE.hasFluidWalk(player, true));
        flags.put("walk_on_water", cfg.enableLavaWalking && PowerEngine.INSTANCE.hasFluidWalk(player, false));
        flags.put("glow_wounded", cfg.enableWoundedGlow && PowerEngine.INSTANCE.glowsWounded(player));
        flags.put("lava_swim", cfg.enableLavaSwimming && PowerEngine.INSTANCE.swimsInLava(player));
        flags.put("lava_sight", cfg.enableLavaSight && PowerEngine.INSTANCE.seesInLava(player));
        flags.put("lava_immune", PowerEngine.INSTANCE.fireImmune(player)
            || (cfg.enableLavaSwimming && PowerEngine.INSTANCE.lavaImmune(player)));
        flags.put("ignore_water", PowerEngine.INSTANCE.ignoresWaterPush(player));
        // Server-authoritative feature switches
        flags.put("wardrobe_enabled", cfg.enableWardrobe);
        flags.put("skins_enabled", cfg.enableSkins);
        flags.put("piece_unlocks", cfg.enablePieceByPieceUnlocks);
        flags.put("whole_only_sets", cfg.enableWholeOnlySets);
        flags.put("body_scaling", cfg.enableVisuals && cfg.enableBodyScaling);
        flags.put("visual_parts", cfg.enableVisuals && cfg.enableVisualParts);
        flags.put("first_person_parts", cfg.enableVisuals && cfg.enableFirstPersonParts);
        flags.put("particles_server", cfg.enableVisuals && cfg.enableAmbientParticlesServer);
        flags.put("skin_particles", cfg.enableVisuals && cfg.enableAmbientParticlesServer && cfg.enableSkinParticles);
        flags.put("nameplate_icons", cfg.enableNameplateIcons);

        Map<String, Float> numbers = Map.of(
            "night_vision_strength", cfg.enableNightVisionDimming
                ? PowerEngine.INSTANCE.nightVisionStrength(player) : 1f,
            "swim_speed", (float) PowerEngine.INSTANCE.swimMultiplier(player),
            "lava_swim_speed", (float) PowerEngine.INSTANCE.lavaSwimSpeed(player),
            // the wardrobe shows its take-a-scroll buttons to players at this permission level
            "admin_level", (float) cfg.adminPermissionLevel);
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.refresh(player);
        var unlocked = org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager.unlockedSkins(player);
        var wholeOnly = org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.effectiveWholeSetOnlyIds();
        // an open picker is shown the selection in progress, so the next step lists what follows
        // from it (the paths of the origin just picked, not of the one the player still has)
        String snapshot = ClassRegistry.INSTANCE.snapshot(shownChoices(player), flags, numbers, unlocked, wholeOnly);
        Integer last = LAST_SYNC.get(player.getUUID());
        int hash = snapshot.hashCode();
        if ((last == null || last != hash) && canTalk(player, YggPackets.Sync.TYPE)) {
            if (snapshot.length() > YggPackets.MAX_SYNC_CHARS || !YggPackets.fits(snapshot)) {
                YggdrasilOrigins.LOGGER.error(
                    "Origin sync payload ({} chars) is over the 1 MiB packet limit; skipping sync for {}",
                    snapshot.length(), player.getGameProfile().getName());
            } else {
                LAST_SYNC.put(player.getUUID(), hash);
                ServerPlayNetworking.send(player, new YggPackets.Sync(snapshot));
            }
        }
        org.origins_yggdrasil.yggdrasil_origins.power.HudSync.send(player);
    }

    /**
     * A layer left with a single option that is also the default ("no path") carries no
     * choice - we set it ourselves so the player does not press a button on a one-row screen.
     * This happens for classes without their own paths, the human among them.
     */
    private static void skipEmptyChoices(ServerPlayer player) {
        for (int guard = 0; guard < ClassRegistry.INSTANCE.layers().size(); guard++) {
            Optional<ClassRegistry.Layer> next = pending(player);
            if (next.isEmpty()) return;
            ClassRegistry.Layer layer = next.get();
            List<ClassRegistry.Def> options = ClassRegistry.INSTANCE.available(layer, chosen(player));
            if (options.size() != 1 || layer.defaultId().isEmpty()) return;
            ResourceLocation only = options.get(0).id();
            if (!only.equals(layer.defaultId().get())) return;
            if (!choose(player, layer.id(), only)) return;
        }
    }

    /** The first required layer without a choice - that is where the player is sent. */
    public static Optional<ClassRegistry.Layer> pending(ServerPlayer player) {
        return pendingIn(chosen(player));
    }

    private static boolean canOpenMenu(ServerPlayer player) {
        return player != null && player.connection != null && player.isAlive() && !player.hasDisconnected();
    }

    /**
     * Opens a registered {@link YggMenus} container menu for the given selection layer via
     * {@link ServerPlayer#openMenu}, ensuring standard server &amp; client menu hooks observe it.
     */
    private static boolean openLayerMenu(ServerPlayer player, ClassRegistry.Layer layer) {
        if (layer == null || !canOpenMenu(player) || !canTalk(player, YggPackets.Open.TYPE)) return false;
        ResourceLocation layerId = layer.id();
        // Custom 3rd+ datapack layers share yggdrasil_origins:layer_select; send the exact layer ID
        // immediately before ClientboundOpenScreenPacket so the client resolves it on frame 0.
        if (!YggMenus.ORIGIN_LAYER_ID.equals(layerId) && !YggMenus.PATH_LAYER_ID.equals(layerId)) {
            ServerPlayNetworking.send(player, new YggPackets.Open(layerId.toString()));
        }
        switchMenu(player, YggMenus.layerProvider(layerId, null));
        return true;
    }

    /** Opens the read-only My Origin / Encyclopedia screen ({@code yggdrasil_origins:my_origin}). */
    public static void openMyOrigin(ServerPlayer player) {
        if (!canOpenMenu(player) || !canTalk(player, YggPackets.Sync.TYPE)) return;
        sync(player);
        switchMenu(player, YggMenus.myOriginProvider());
    }

    /**
     * Opens the customisation wardrobe ({@code yggdrasil_origins:customise}) for the player.
     * {@code forced == true}: opened on demand via {@code /ygg look}, {@code /ygg skin gui}, or {@code J}.
     * {@code forced == false}: post-origin onboarding step right after choosing origin (and path).
     */
    public static void promptCustomise(ServerPlayer player, boolean forced) {
        if (!org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
            || !YggdrasilOrigins.config().enableWardrobe) return;
        if (!canOpenMenu(player) || !canTalk(player, YggPackets.Customise.TYPE)) return;
        // the wardrobe on its own is not a step of a selection: one still open ends here unchanged
        if (hasDraft(player)) dropSelection(player);
        syncNow(player);
        org.origins_yggdrasil.yggdrasil_origins.visual.Visuals.sendSelf(player);
        // Send onboarding/standalone hint right before ClientboundOpenScreenPacket (also backed by ContainerData).
        ServerPlayNetworking.send(player, new YggPackets.Customise(forced, ""));
        switchMenu(player, YggMenus.customiseProvider(!forced));
    }

    public static void promptIfNeeded(ServerPlayer player) {
        skipEmptyChoices(player);
        if (!YggdrasilOrigins.config().enableSelectionPrompt) return;
        pending(player).ifPresent(layer -> {
            if (!canOpenMenu(player) || !canTalk(player, YggPackets.Open.TYPE)) return;
            // a picker already open on a selection (a reload, a second prompt) is left alone, so
            // what the player has picked so far is not thrown away under them
            if (hasDraft(player) && pickerOpen(player)) return;
            YggdrasilOrigins.LOGGER.debug("{}: layer {} has no choice - opening the screen",
                player.getGameProfile().getName(), layer.id());
            beginDraft(player, false);
            syncNow(player);
            if (!openLayerMenu(player, layer)) cancelDraftQuietly(player);
        });
    }

    /**
     * {@code /ygg gui} run by a player on themselves. A choice still missing always opens; a finished
     * one opens only where the player may change it ({@link #mayChangeChoice}), so the command is not
     * a free Orb of Origins.
     *
     * @return false when nothing was opened because the player's choices are locked
     */
    public static boolean openForSelf(ServerPlayer player) {
        boolean finished = pending(player).isEmpty() && !chosen(player).isEmpty();
        if (finished && !mayChangeChoice(player)) return false;
        openFor(player);
        return true;
    }

    /** Opens the picker and hands the player the choice: for admins, the Orb, addons and {@link #openForSelf}. */
    public static void openFor(ServerPlayer player) {
        beginDraft(player, false);
        // the screen is built from the snapshot the client holds; forgetting the last hash
        // makes sure it has a fresh one, otherwise the command can open nothing at all
        LAST_SYNC.remove(player.getUUID());
        LAST_PACKET.remove(player.getUUID());
        sync(player);
        ClassRegistry.Layer layer = pending(player)
            .orElseGet(() -> ClassRegistry.INSTANCE.layers().isEmpty() ? null
                : ClassRegistry.INSTANCE.layers().get(0));
        if (layer == null || !openLayerMenu(player, layer)) cancelDraftQuietly(player);
    }
}
