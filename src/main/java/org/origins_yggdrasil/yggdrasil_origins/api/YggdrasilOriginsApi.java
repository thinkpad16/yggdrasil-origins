package org.origins_yggdrasil.yggdrasil_origins.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOriginsConfig;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassRegistry;
import org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine;
import org.origins_yggdrasil.yggdrasil_origins.power.PowerState;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.StyleManager;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Stable public Java facade for integrating third-party Fabric mods with Yggdrasil Origins.
 * <p>
 * Provides clean read/write access to player origins &amp; paths, active power engine state,
 * cooldowns &amp; resources, cosmetic skins (full sets, piece-by-piece unlocks, and Whole-Only
 * sets), live client synchronization, and GUI triggers without coupling to internal classes.
 *
 * @see YggdrasilEvents
 * @see YggdrasilPowerRegistry
 */
public final class YggdrasilOriginsApi {

    /** Monotonically increasing API revision for compatibility checks. */
    public static final int API_VERSION = 1;

    /** Canonical mod identifier ({@code "yggdrasil_origins"}). */
    public static final String MOD_ID = YggdrasilOrigins.MOD_ID;

    /** Built-in primary origin selection layer ({@code yggdrasil_origins:origin}). */
    public static final ResourceLocation ORIGIN_LAYER =
        ResourceLocation.fromNamespaceAndPath(MOD_ID, "origin");

    /** Built-in specialization path selection layer ({@code yggdrasil_origins:path}). */
    public static final ResourceLocation PATH_LAYER =
        ResourceLocation.fromNamespaceAndPath(MOD_ID, "path");

    private YggdrasilOriginsApi() { }

    // ------------------------------------------------------------------ configuration & registries

    /** Returns the active configuration snapshot (reloaded on {@code /reload} and {@code /ygg config reload}). */
    public static YggdrasilOriginsConfig config() {
        return YggdrasilOrigins.config();
    }

    /** Returns an unmodifiable view of all loaded origin and path definitions. */
    public static Map<ResourceLocation, ClassRegistry.Def> getLoadedOrigins() {
        return Collections.unmodifiableMap(ClassRegistry.INSTANCE.defs());
    }

    /** Returns all active selection layers in presentation order (respecting config filters). */
    public static List<ClassRegistry.Layer> getLoadedLayers() {
        return ClassRegistry.INSTANCE.layers();
    }

    /** Looks up a loaded origin or path definition by its full {@link ResourceLocation}. */
    public static Optional<ClassRegistry.Def> getOriginDefinition(ResourceLocation id) {
        return id == null ? Optional.empty() : ClassRegistry.INSTANCE.def(id);
    }

    // ------------------------------------------------------------------ player origins & paths

    /** Returns a mutable copy of the player's chosen layer -> origin map ({@code "ns:layer" -> "ns:origin"}). */
    public static Map<String, String> getChosen(ServerPlayer player) {
        return player == null ? Map.of() : ClassManager.chosen(player);
    }

    /** Returns the player's chosen entry in a specific selection layer, if any. */
    public static Optional<ResourceLocation> getChoice(ServerPlayer player, ResourceLocation layerId) {
        if (player == null || layerId == null) return Optional.empty();
        String raw = ClassManager.chosen(player).get(layerId.toString());
        return raw == null ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(raw));
    }

    /** Returns the player's primary origin ({@link #ORIGIN_LAYER}), if chosen. */
    public static Optional<ResourceLocation> getOrigin(ServerPlayer player) {
        return getChoice(player, ORIGIN_LAYER);
    }

    /** Returns the player's specialization path ({@link #PATH_LAYER}), if chosen. */
    public static Optional<ResourceLocation> getPath(ServerPlayer player) {
        return getChoice(player, PATH_LAYER);
    }

    /** Fast zero-copy check for whether the player currently wears a given origin or path. */
    public static boolean hasOrigin(ServerPlayer player, ResourceLocation originId) {
        return player != null && originId != null && ClassManager.wears(player, originId.toString());
    }

    /**
     * Sets a player's origin or path in a layer, triggering validation, {@link YggdrasilEvents#ORIGIN_CHANGING},
     * power re-application, visual refresh, client sync, and {@link YggdrasilEvents#ORIGIN_CHANGED}.
     *
     * @return {@code true} if the choice was accepted and applied.
     */
    public static boolean setOrigin(ServerPlayer player, ResourceLocation layerId, ResourceLocation originId) {
        return player != null && layerId != null && originId != null
            && ClassManager.choose(player, layerId, originId);
    }

    /** Clears all chosen layers for a player, resets their style, revokes powers, and reopens the picker. */
    public static void clearOrigins(ServerPlayer player) {
        if (player != null) ClassManager.clear(player);
    }

    // ------------------------------------------------------------------ power engine & state

    /** Returns all power IDs belonging to the player's currently chosen origins and paths. */
    public static List<ResourceLocation> getGrantedPowers(ServerPlayer player) {
        return player == null ? List.of() : ClassManager.grantedPowers(player);
    }

    /** Returns {@code true} if the player currently has {@code powerId} active in the power engine. */
    public static boolean hasPower(ServerPlayer player, ResourceLocation powerId) {
        return player != null && powerId != null && PowerEngine.INSTANCE.hasGrantedPower(player, powerId);
    }

    public static boolean isFireImmune(ServerPlayer player) {
        return player != null && PowerEngine.INSTANCE.fireImmune(player);
    }

    public static boolean isLavaImmune(ServerPlayer player) {
        return player != null && PowerEngine.INSTANCE.lavaImmune(player);
    }

    public static boolean swimsInLava(ServerPlayer player) {
        return player != null && PowerEngine.INSTANCE.swimsInLava(player);
    }

    public static boolean seesInLava(ServerPlayer player) {
        return player != null && PowerEngine.INSTANCE.seesInLava(player);
    }

    public static boolean walksOnFluid(ServerPlayer player, boolean lava) {
        return player != null && PowerEngine.INSTANCE.walksOnFluid(player, lava);
    }

    public static double getSwimMultiplier(ServerPlayer player) {
        return player == null ? 1.0D : PowerEngine.INSTANCE.swimMultiplier(player);
    }

    /** Returns {@code true} if the given cooldown power is ready (not currently cooling down). */
    public static boolean isCooldownReady(ServerPlayer player, ResourceLocation powerId) {
        return player != null && powerId != null && PowerState.ready(player, powerId);
    }

    /** Starts the cooldown timer for a cooldown power and marks the player's HUD for sync. */
    public static void triggerCooldown(ServerPlayer player, ResourceLocation powerId) {
        if (player != null && powerId != null) PowerState.triggerCooldown(player, powerId);
    }

    /** Reads the current integer value of a resource power for a player. */
    public static int getResource(ServerPlayer player, ResourceLocation powerId) {
        return (player == null || powerId == null) ? 0 : PowerState.resource(player, powerId);
    }

    /** Sets a resource power value (clamped to its configured min/max) and updates the player's HUD. */
    public static void setResource(ServerPlayer player, ResourceLocation powerId, int value) {
        if (player != null && powerId != null) PowerState.setResource(player, powerId, value);
    }

    /** Adds {@code delta} to a resource power value (clamped to min/max) and updates the player's HUD. */
    public static void changeResource(ServerPlayer player, ResourceLocation powerId, int delta) {
        if (player != null && powerId != null) PowerState.changeResource(player, powerId, delta);
    }

    // ------------------------------------------------------------------ skins & wardrobe cosmetics

    /** Looks up a skin catalog entry by its ID (e.g. {@code "elf_11_crown"}). */
    public static Optional<SkinCatalog.Entry> getSkin(String skinId) {
        return SkinCatalog.byId(skinId);
    }

    /** Returns all registered skins belonging to an origin (accepts {@code "elf"} or {@code "yggdrasil_origins:elf"}). */
    public static List<SkinCatalog.Entry> getSkinsForOrigin(String originIdOrPath) {
        return SkinCatalog.forOrigin(originIdOrPath);
    }

    /** Returns an unmodifiable list of all skins currently loaded from built-in and datapack catalogs. */
    public static List<SkinCatalog.Entry> getAllSkins() {
        return SkinCatalog.all();
    }

    /** Returns {@code true} if {@code skinId} is enforced as an indivisible Whole-Only set. */
    public static boolean isWholeSetOnly(String skinId) {
        return SkinCatalog.isWholeSetOnly(skinId);
    }

    /** Toggles a skin's Whole-Only mode, persists {@code skin_modes.json}, and syncs online players. */
    public static boolean setWholeSetOnlyMode(MinecraftServer server, String skinId, boolean wholeOnly) {
        return StyleManager.setWholeSetOnlyMode(server, skinId, wholeOnly);
    }

    /** Returns the normalized set of unlock tokens owned by the player (full IDs and {@code skin@slot} pieces). */
    public static Set<String> getUnlockedSkinTokens(ServerPlayer player) {
        return player == null ? Set.of() : StyleManager.unlockedSkins(player);
    }

    /** Returns {@code true} if the player owns the complete full set of {@code skinId}. */
    public static boolean hasFullSkin(ServerPlayer player, String skinId) {
        return player != null && StyleManager.hasSkinUnlocked(player, skinId);
    }

    /** Returns {@code true} if the player owns {@code slot} of {@code skinId} (or the complete set). */
    public static boolean hasSkinSlot(ServerPlayer player, String skinId, CosmeticSlot slot) {
        return player != null && StyleManager.hasSlotUnlocked(player, skinId, slot);
    }

    /** Unlocks a complete full set for the player and persists to both player data and {@code yggdrasil_skins/}. */
    public static boolean unlockSkin(ServerPlayer player, String skinId) {
        return player != null && StyleManager.unlockSkin(player, skinId);
    }

    /** Unlocks one specific cosmetic slot piece of a mixable skin set (auto-completes when all slots are owned). */
    public static StyleManager.PieceGrantResult unlockSkinPiece(ServerPlayer player, String skinId, CosmeticSlot slot) {
        if (player == null) return new StyleManager.PieceGrantResult(false, false, slot, 0, 0, false);
        return StyleManager.unlockSkinPiece(player, skinId, slot);
    }

    /** Unlocks the next missing slot piece of {@code skinId} in canonical order. */
    public static StyleManager.PieceGrantResult unlockNextSkinPiece(ServerPlayer player, String skinId) {
        if (player == null) return new StyleManager.PieceGrantResult(false, false, null, 0, 0, false);
        return StyleManager.unlockNextPiece(player, skinId);
    }

    /** Unlocks one random missing slot piece of {@code skinId}. */
    public static StyleManager.PieceGrantResult unlockRandomSkinPiece(ServerPlayer player, String skinId) {
        if (player == null) return new StyleManager.PieceGrantResult(false, false, null, 0, 0, false);
        return StyleManager.unlockRandomPiece(player, skinId);
    }

    /** Revokes a complete skin set (and any partial pieces), unequipping it if worn. */
    public static boolean lockSkin(ServerPlayer player, String skinId) {
        return player != null && StyleManager.lockSkin(player, skinId);
    }

    /** Revokes a single slot piece of a mixable skin set, unequipping that slot if worn. */
    public static boolean lockSkinPiece(ServerPlayer player, String skinId, CosmeticSlot slot) {
        return player != null && StyleManager.lockSkinPiece(player, skinId, slot);
    }

    /**
     * Grants a full cosmetic skin set to a player by UUID, seamlessly delegating to the live
     * online player if connected or writing atomically to {@code yggdrasil_skins/players/<uuid>.json}
     * if offline (ideal for web stores, Discord bots, and economy plugins).
     */
    public static boolean unlockSkinOffline(MinecraftServer server, java.util.UUID uuid,
                                            String playerName, String skinId) {
        if (uuid == null) return false;
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) return StyleManager.unlockSkin(online, skinId);
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage
            .grantOffline(uuid, playerName, skinId, null);
    }

    /** Grants a single slot piece to an online or offline player by UUID. */
    public static boolean unlockSkinPieceOffline(MinecraftServer server, java.util.UUID uuid,
                                                 String playerName, String skinId, CosmeticSlot slot) {
        if (uuid == null || slot == null) return false;
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) return StyleManager.unlockSkinPiece(online, skinId, slot).granted();
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage
            .grantOffline(uuid, playerName, skinId, slot);
    }

    /** Revokes a full cosmetic skin set from an online or offline player by UUID. */
    public static boolean lockSkinOffline(MinecraftServer server, java.util.UUID uuid,
                                          String playerName, String skinId) {
        if (uuid == null) return false;
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) return StyleManager.lockSkin(online, skinId);
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage
            .revokeOffline(uuid, playerName, skinId, null);
    }

    /** Returns the player's current server-validated cosmetic loadout and tints. */
    public static VisualStyle getEquippedStyle(ServerPlayer player) {
        return player == null ? VisualStyle.EMPTY : StyleManager.read(player);
    }

    /** Writes a new cosmetic loadout (sanitized against owned unlocks, origin, and Whole-Only rules). */
    public static void setEquippedStyle(ServerPlayer player, VisualStyle style) {
        if (player != null) StyleManager.write(player, style);
    }

    // ------------------------------------------------------------------ sync & UI triggers

    /** Forces a fresh sync snapshot (choices, flags, unlocked skins, Whole-Only modes, HUD) to the player. */
    public static void syncPlayer(ServerPlayer player) {
        if (player != null) ClassManager.syncNow(player);
    }

    /** Opens the origin/path selection GUI for the player. */
    public static void openOriginPicker(ServerPlayer player) {
        if (player != null) ClassManager.openFor(player);
    }

    /** Opens the standalone 5-slot Customisation Wardrobe GUI for the player (if enabled in config). */
    public static void openWardrobe(ServerPlayer player) {
        if (player != null) ClassManager.promptCustomise(player, true);
    }

    /** Opens the read-only My Origin / Encyclopedia screen for the player. */
    public static void openMyOrigin(ServerPlayer player) {
        if (player != null) ClassManager.openMyOrigin(player);
    }

    /**
     * Returns all {@code BuiltInRegistries.MENU} IDs registered by Yggdrasil Origins:
     * {@code yggdrasil_origins:origin_select}, {@code yggdrasil_origins:path_select},
     * {@code yggdrasil_origins:customise}, {@code yggdrasil_origins:my_origin}, and
     * {@code yggdrasil_origins:layer_select}.
     */
    public static List<ResourceLocation> menuIds() {
        return org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.allIds();
    }
}
