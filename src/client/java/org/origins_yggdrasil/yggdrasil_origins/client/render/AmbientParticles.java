package org.origins_yggdrasil.yggdrasil_origins.client.render;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

/**
 * Subtle client-side ambient elemental particles around players wearing magical/elemental parts
 * or glowing custom Blockbench skins.
 * <p>
 * Respects Minecraft's particle setting, {@code showVisuals}, {@code enableParticles},
 * part visibility ({@link VisualPartsLayer#worn}), and never spawns particles on the local
 * player in first-person view so vision is never obstructed.
 */
public final class AmbientParticles {

    private static final double RANGE_SQR = 24.0 * 24.0;

    private AmbientParticles() { }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(AmbientParticles::tick);
    }

    private static void tick(Minecraft client) {
        if (client.isPaused() || client.level == null || client.player == null) return;
        var cfg = YggdrasilOrigins.config();
        if (!cfg.showVisuals || !cfg.enableParticles) return;
        ParticleStatus status = client.options.particles().get();
        if (status == ParticleStatus.MINIMAL) return;

        int step = status == ParticleStatus.DECREASED ? 2 : 1;
        long gameTime = client.level.getGameTime();
        if (step == 2 && (gameTime & 1L) != 0L) return;

        var camPos = client.gameRenderer.getMainCamera().getPosition();
        boolean firstPerson = client.options.getCameraType().isFirstPerson();

        for (AbstractClientPlayer player : client.level.players()) {
            if (player.isSpectator() || player.isInvisibleTo(client.player)) continue;
            if (player == client.player && firstPerson) continue;
            if (camPos.distanceToSqr(player.getX(), player.getY(), player.getZ()) > RANGE_SQR) continue;

            VisualProfile profile = ClientVisuals.of(player.getUUID());
            VisualStyle style = ClientVisuals.styleOf(player.getUUID());
            CustomVisualModels.CustomPart equippedSkin = (!ClientVisuals.hasLocalPreview() && style.hasSkin())
                ? CustomVisualModels.INSTANCE.get(style.skin()) : null;
            if (profile.parts().isEmpty() && profile.customParts().isEmpty() && equippedSkin == null) continue;

            RandomSource rng = player.getRandom();
            double h = player.getBbHeight();

            if (equippedSkin != null) {
                if ((equippedSkin.glow() || equippedSkin.fullBright()) && rng.nextInt(14) == 0) {
                    ParticleOptions type = skinParticle(style.skin(), rng);
                    double yOff;
                    if (equippedSkin.hasHeadGroup() && !equippedSkin.hasBodyGroup() && !equippedSkin.hasArmGroup()) {
                        yOff = 0.92;
                    } else if (equippedSkin.hasHeadGroup() && (equippedSkin.hasBodyGroup() || equippedSkin.hasArmGroup())) {
                        yOff = rng.nextBoolean() ? 0.88 : 0.58;
                    } else {
                        yOff = 0.60;
                    }
                    spawn(client, type,
                        player.getX() + (rng.nextDouble() - 0.5) * 0.76,
                        player.getY() + h * yOff + (rng.nextDouble() - 0.5) * 0.32,
                        player.getZ() + (rng.nextDouble() - 0.5) * 0.76,
                        0.0, 0.012, 0.0);
                }
            } else {
                for (VisualPart part : profile.parts()) {
                    if (!VisualPartsLayer.worn(style, profile, part)) continue;
                    switch (part) {
                        case EMBERS, FLAME_CROWN -> {
                            if (rng.nextInt(14) == 0) {
                                spawn(client, rng.nextBoolean() ? ParticleTypes.SMALL_FLAME : ParticleTypes.SMOKE,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.55,
                                    player.getY() + h + 0.05 + rng.nextDouble() * 0.2,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.55,
                                    0.0, 0.015, 0.0);
                            }
                        }
                        case FROST_SHARDS -> {
                            if (rng.nextInt(16) == 0) {
                                spawn(client, ParticleTypes.SNOWFLAKE,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.85,
                                    player.getY() + h * 0.65 + (rng.nextDouble() - 0.5) * 0.4,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.85,
                                    0.0, -0.01, 0.0);
                            }
                        }
                        case HALO, MOTES -> {
                            if (rng.nextInt(18) == 0) {
                                spawn(client, ParticleTypes.END_ROD,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.75,
                                    player.getY() + h * 0.82 + (rng.nextDouble() - 0.5) * 0.35,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.75,
                                    0.0, 0.008, 0.0);
                            }
                        }
                        case CRESCENT, WISPS -> {
                            if (rng.nextInt(18) == 0) {
                                spawn(client, ParticleTypes.GLOW,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.8,
                                    player.getY() + h * 0.75 + (rng.nextDouble() - 0.5) * 0.4,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.8,
                                    0.0, 0.01, 0.0);
                            }
                        }
                        case WREATH, ANTLERS -> {
                            if (rng.nextInt(26) == 0) {
                                spawn(client, ParticleTypes.SPORE_BLOSSOM_AIR,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.65,
                                    player.getY() + h * 0.9,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.65,
                                    0.0, -0.005, 0.0);
                            }
                        }
                        case STREAMERS, VANES -> {
                            if ((player.isSprinting() || !player.onGround()) && rng.nextInt(10) == 0) {
                                spawn(client, ParticleTypes.WHITE_ASH,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.6,
                                    player.getY() + h * 0.55 + (rng.nextDouble() - 0.5) * 0.35,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.6,
                                    0.0, 0.01, 0.0);
                            }
                        }
                        case TENDRILS -> {
                            if (rng.nextInt(24) == 0) {
                                spawn(client, ParticleTypes.SMOKE,
                                    player.getX() + (rng.nextDouble() - 0.5) * 0.6,
                                    player.getY() + h * 0.5 + (rng.nextDouble() - 0.5) * 0.3,
                                    player.getZ() + (rng.nextDouble() - 0.5) * 0.6,
                                    0.0, 0.005, 0.0);
                            }
                        }
                        default -> { }
                    }
                }
            }

            for (String customId : profile.customParts()) {
                CustomVisualModels.CustomPart custom = CustomVisualModels.INSTANCE.get(customId);
                if (custom != null && (custom.glow() || custom.fullBright()) && rng.nextInt(20) == 0) {
                    spawn(client, ParticleTypes.ENCHANT,
                        player.getX() + (rng.nextDouble() - 0.5) * 0.7,
                        player.getY() + h * (custom.anchor() == VisualPart.Anchor.HEAD ? 0.95 : 0.65),
                        player.getZ() + (rng.nextDouble() - 0.5) * 0.7,
                        0.0, 0.02, 0.0);
                }
            }
        }
    }

    /** Picks a subtle lore-accurate particle for glowing Blockbench skins based on their origin & theme. */
    private static ParticleOptions skinParticle(String skinId, RandomSource rng) {
        if (skinId.startsWith("blazing_")) {
            return rng.nextInt(3) != 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.SMOKE;
        }
        if (skinId.startsWith("tiefling_")) {
            return rng.nextInt(4) != 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.SMOKE;
        }
        if (skinId.startsWith("amberborn_") || skinId.startsWith("vortan_")) {
            return rng.nextBoolean() ? ParticleTypes.WAX_ON : ParticleTypes.END_ROD;
        }
        if (skinId.startsWith("dragonborn_") || skinId.startsWith("serpentfolk_")) {
            return rng.nextBoolean() ? ParticleTypes.SPORE_BLOSSOM_AIR : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("hydroletilus_")) {
            if (skinId.contains("frost") || skinId.contains("ice")) {
                return ParticleTypes.SNOWFLAKE;
            }
            return rng.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.BUBBLE_POP;
        }
        if (skinId.startsWith("undine_")) {
            return rng.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.END_ROD;
        }
        if (skinId.startsWith("angel_")) {
            return ParticleTypes.END_ROD;
        }
        if (skinId.startsWith("aurelite_")) {
            return rng.nextBoolean() ? ParticleTypes.SPORE_BLOSSOM_AIR : ParticleTypes.WAX_ON;
        }
        if (skinId.startsWith("lunaris_")) {
            return rng.nextBoolean() ? ParticleTypes.END_ROD : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("mara_")) {
            return rng.nextInt(3) == 0 ? ParticleTypes.SMOKE : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("undead_")) {
            return rng.nextInt(3) == 0 ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("cantharis_")) {
            return ParticleTypes.GLOW;
        }
        if (skinId.startsWith("lisovyk_")) {
            return skinId.contains("lantern")
                ? (rng.nextBoolean() ? ParticleTypes.END_ROD : ParticleTypes.SPORE_BLOSSOM_AIR)
                : ParticleTypes.SPORE_BLOSSOM_AIR;
        }
        if (skinId.startsWith("geonite_")) {
            return rng.nextBoolean() ? ParticleTypes.WAX_OFF : ParticleTypes.END_ROD;
        }
        if (skinId.startsWith("ferrine_")) {
            return rng.nextBoolean() ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.WAX_OFF;
        }
        if (skinId.startsWith("sylph_")) {
            return ParticleTypes.WHITE_ASH;
        }
        if (skinId.startsWith("elf_")) {
            return rng.nextBoolean() ? ParticleTypes.SPORE_BLOSSOM_AIR : ParticleTypes.END_ROD;
        }
        return ParticleTypes.END_ROD;
    }

    private static void spawn(Minecraft client, ParticleOptions type,
                              double x, double y, double z, double vx, double vy, double vz) {
        if (client.level != null) {
            client.level.addParticle(type, x, y, z, vx, vy, vz);
        }
    }
}
