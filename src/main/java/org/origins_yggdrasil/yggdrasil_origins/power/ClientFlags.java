package org.origins_yggdrasil.yggdrasil_origins.power;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.function.Predicate;

/**
 * A small mirror of the engine and server feature toggles for the client:
 * flags without which physics, rendering, and UI gating would disagree with the server.
 */
public final class ClientFlags {

    // Per-player active power flags
    public static boolean walkOnLava;
    public static boolean walkOnWater;
    public static boolean glowWounded;
    /** Lava carries the player the way water does. */
    public static boolean lavaSwim;
    /** The player sees through lava instead of a wall of orange. */
    public static boolean lavaSight;
    /** Player takes no lava burn or lava damage (either fire_immunity or lava_born.lava_immune). */
    public static boolean lavaImmune;
    /** Player is not pushed by flowing water currents ({@code apoli:ignore_water}). */
    public static boolean ignoreWaterPush;
    /** 0..1 - how bright night vision is (vanilla only knows 1.0). */
    public static float nightVisionStrength = 1f;
    /** Swim speed multiplier: the client needs it to predict movement. */
    public static float swimSpeed = 1f;
    /** Lava swim speed multiplier from {@code apoli:lava_born.speed}. */
    public static float lavaSwimSpeed = 1f;

    // Server-synced feature toggles (all true by default when offline)
    public static boolean wardrobeEnabled = true;
    public static boolean skinsEnabled = true;
    public static boolean pieceByPieceUnlocks = true;
    public static boolean wholeOnlySets = true;
    public static boolean bodyScaling = true;
    public static boolean visualParts = true;
    public static boolean firstPersonParts = true;
    public static boolean ambientParticlesServer = true;
    public static boolean skinParticlesServer = true;
    public static boolean nameplateIconsServer = true;

    /** Bound on the client so common mixins can identify the local player without importing client classes. */
    private static volatile Predicate<Player> localPlayerCheck = player -> false;

    private ClientFlags() { }

    /** Called once from client initialization so common physics mixins only apply flags to the local player. */
    public static void bindLocalPlayer(Predicate<Player> check) {
        localPlayerCheck = check == null ? player -> false : check;
    }

    public static boolean isLocalPlayer(Player player) {
        return player != null && player.level().isClientSide() && localPlayerCheck.test(player);
    }

    /** Back to defaults - on leaving a server. */
    public static void reset() {
        set(false, false, false, 1f, 1f, false, false, false, 1f, false);
        setFeatures(true, true, true, true, true, true, true, true, true, true);
    }

    public static void set(boolean lava, boolean water, boolean glow, float nightVision, float swim,
                           boolean swimsInLava, boolean seesInLava,
                           boolean immuneToLava, float lavaSpeed, boolean ignoreWater) {
        walkOnLava = lava;
        walkOnWater = water;
        glowWounded = glow;
        nightVisionStrength = nightVision;
        swimSpeed = swim;
        lavaSwim = swimsInLava;
        lavaSight = seesInLava;
        lavaImmune = immuneToLava;
        lavaSwimSpeed = lavaSpeed > 0.05f ? lavaSpeed : 1f;
        ignoreWaterPush = ignoreWater;
    }

    public static void setFeatures(boolean wardrobe, boolean skins, boolean pieceUnlocks,
                                   boolean wholeOnly, boolean scaling, boolean parts,
                                   boolean firstPerson, boolean particlesServer) {
        setFeatures(wardrobe, skins, pieceUnlocks, wholeOnly, scaling, parts,
            firstPerson, particlesServer, true, true);
    }

    public static void setFeatures(boolean wardrobe, boolean skins, boolean pieceUnlocks,
                                   boolean wholeOnly, boolean scaling, boolean parts,
                                   boolean firstPerson, boolean particlesServer,
                                   boolean skinParticles, boolean nameplateIcons) {
        wardrobeEnabled = wardrobe;
        skinsEnabled = skins;
        pieceByPieceUnlocks = pieceUnlocks;
        wholeOnlySets = wholeOnly;
        bodyScaling = scaling;
        visualParts = parts;
        firstPersonParts = firstPerson;
        ambientParticlesServer = particlesServer;
        skinParticlesServer = skinParticles;
        nameplateIconsServer = nameplateIcons;
    }

    /**
     * Authoritative check on server ({@link PowerEngine}) and predicted check on client ({@link ClientFlags})
     * for whether {@code player} currently has fluid-walking enabled for lava or water (ignoring sneak state).
     */
    public static boolean canWalkOnFluid(Player player, boolean lava) {
        if (player instanceof ServerPlayer serverPlayer) {
            return YggdrasilOrigins.config().enableLavaWalking
                && PowerEngine.INSTANCE.walksOnFluid(serverPlayer, lava);
        }
        return isLocalPlayer(player) && (lava ? walkOnLava : walkOnWater);
    }

    /** True when {@code player} swims through lava like water (server authoritative, client local-only). */
    public static boolean swimsInLava(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return YggdrasilOrigins.config().enableLavaSwimming
                && PowerEngine.INSTANCE.swimsInLava(serverPlayer);
        }
        return isLocalPlayer(player) && lavaSwim;
    }

    /** Lava swim speed multiplier for {@code player} (1.0 = normal water-equivalent speed). */
    public static float lavaSwimSpeed(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return (float) PowerEngine.INSTANCE.lavaSwimSpeed(serverPlayer);
        }
        return isLocalPlayer(player) ? lavaSwimSpeed : 1f;
    }

    /** True when {@code player} should never take lava burn/damage. */
    public static boolean isLavaImmune(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return PowerEngine.INSTANCE.fireImmune(serverPlayer)
                || (YggdrasilOrigins.config().enableLavaSwimming
                    && PowerEngine.INSTANCE.lavaImmune(serverPlayer));
        }
        return isLocalPlayer(player) && lavaImmune;
    }

    /** True when flowing water currents should not push {@code player} (both server and local client). */
    public static boolean ignoresWaterPush(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return PowerEngine.INSTANCE.ignoresWaterPush(serverPlayer);
        }
        return isLocalPlayer(player) && ignoreWaterPush;
    }
}
