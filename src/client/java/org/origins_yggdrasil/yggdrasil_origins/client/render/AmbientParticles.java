package org.origins_yggdrasil.yggdrasil_origins.client.render;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

/**
 * Subtle client-side ambient elemental particles around players wearing magical/elemental parts,
 * glowing custom Blockbench skins, or datapack-defined custom {@code "particle"} IDs on origins,
 * skins, and visual part models.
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
        if (!cfg.showVisuals || !cfg.enableParticles
            || !org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.ambientParticlesServer) return;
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
            boolean allowCustom = !ClientVisuals.hasLocalPreview()
                && org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.skinsEnabled;
            CustomVisualModels.CustomPart headSkin     = resolveSlot(allowCustom, style.headSkin(),     CosmeticSlot.HEAD);
            CustomVisualModels.CustomPart torsoSkin    = resolveSlot(allowCustom, style.torsoSkin(),    CosmeticSlot.TORSO);
            CustomVisualModels.CustomPart backSkin     = resolveSlot(allowCustom, style.backSkin(),     CosmeticSlot.BACK);
            CustomVisualModels.CustomPart rightArmSkin = resolveSlot(allowCustom, style.rightArmSkin(), CosmeticSlot.RIGHT_ARM);
            CustomVisualModels.CustomPart leftArmSkin  = resolveSlot(allowCustom, style.leftArmSkin(),  CosmeticSlot.LEFT_ARM);
            if (profile.parts().isEmpty() && profile.customParts().isEmpty() && profile.particle().isEmpty()
                && headSkin == null && torsoSkin == null && backSkin == null
                && rightArmSkin == null && leftArmSkin == null) continue;

            RandomSource rng = player.getRandom();
            double h = player.getBbHeight();

            // Origin-level custom datapack particle ("visual": { "particle": "minecraft:..." })
            if (!profile.particle().isEmpty() && rng.nextInt(16) == 0) {
                ParticleOptions customOriginParticle = resolveParticle(profile.particle());
                if (customOriginParticle != null) {
                    spawn(client, customOriginParticle,
                        player.getX() + (rng.nextDouble() - 0.5) * 0.78,
                        player.getY() + h * 0.65 + (rng.nextDouble() - 0.5) * 0.45,
                        player.getZ() + (rng.nextDouble() - 0.5) * 0.78,
                        0.0, 0.012, 0.0);
                }
            }

            boolean allowSkinParticles = allowCustom
                && cfg.enableSkinParticles
                && org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.skinParticlesServer;
            boolean wearingLegendary = isLegendarySkin(style.headSkin())
                || isLegendarySkin(style.torsoSkin())
                || isLegendarySkin(style.backSkin())
                || isLegendarySkin(style.rightArmSkin())
                || isLegendarySkin(style.leftArmSkin());

            if (allowSkinParticles) {
                emitSlotParticle(client, player, rng, h, headSkin,     style.headSkin(),     0.92, 16);
                emitSlotParticle(client, player, rng, h, torsoSkin,    style.torsoSkin(),    0.62, 18);
                emitSlotParticle(client, player, rng, h, backSkin,     style.backSkin(),     0.60, 16);
                emitSlotParticle(client, player, rng, h, rightArmSkin, style.rightArmSkin(), 0.56, 22);
                emitSlotParticle(client, player, rng, h, leftArmSkin,  style.leftArmSkin(),  0.56, 22);
            }

            if (org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.visualParts) {
                for (VisualPart part : profile.parts()) {
                    if (!VisualPartsLayer.worn(style, profile, part)) continue;
                    if (part.anchor() == VisualPart.Anchor.HEAD && headSkin != null) continue;
                    if (part.anchor() == VisualPart.Anchor.BODY) {
                        if (part.cosmeticSlot() == CosmeticSlot.TORSO && torsoSkin != null) continue;
                        if (part.cosmeticSlot() == CosmeticSlot.BACK && backSkin != null) continue;
                    }
                    if (part.anchor() == VisualPart.Anchor.ARM && rightArmSkin != null && leftArmSkin != null) continue;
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
                            if (!wearingLegendary && rng.nextInt(18) == 0) {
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
                            if (!wearingLegendary && (player.isSprinting() || !player.onGround()) && rng.nextInt(10) == 0) {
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
                if (custom == null) continue;
                ParticleOptions explicit = resolveParticle(custom.particle());
                if (explicit == null && !(custom.glow() || custom.fullBright())) continue;
                if (rng.nextInt(20) == 0) {
                    spawn(client, explicit != null ? explicit : ParticleTypes.ENCHANT,
                        player.getX() + (rng.nextDouble() - 0.5) * 0.7,
                        player.getY() + h * (custom.anchor() == VisualPart.Anchor.HEAD ? 0.95 : 0.65),
                        player.getZ() + (rng.nextDouble() - 0.5) * 0.7,
                        0.0, 0.02, 0.0);
                }
            }
        }
    }

    private static CustomVisualModels.CustomPart resolveSlot(boolean allowed, String skinId,
                                                             CosmeticSlot slot) {
        if (!allowed || skinId == null || skinId.isEmpty() || slot == null) return null;
        CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(skinId);
        return (part != null && part.hasSlot(slot)) ? part : null;
    }

    private static boolean isLegendarySkin(String skinId) {
        return skinId != null && !skinId.isEmpty()
            && SkinCatalog.byId(skinId).map(SkinCatalog.Entry::isLegendary).orElse(false);
    }

    private static void emitSlotParticle(Minecraft client, AbstractClientPlayer player,
                                         RandomSource rng, double h,
                                         CustomVisualModels.CustomPart part, String skinId,
                                         double yOff, int chance) {
        if (part == null) return;
        SkinCatalog.Entry entry = SkinCatalog.byId(skinId).orElse(null);
        ParticleOptions explicit = entry != null ? resolveParticle(entry.particle()) : null;
        if (explicit == null) explicit = resolveParticle(part.particle());
        if (explicit == null && !(part.glow() || part.fullBright())) return;

        boolean legendary = entry != null && entry.isLegendary();
        int effChance = legendary ? Math.max(8, chance - 5) : chance;
        if (rng.nextInt(effChance) != 0) return;
        ParticleOptions type = explicit != null ? explicit : skinParticle(skinId, legendary, rng);
        spawn(client, type,
            player.getX() + (rng.nextDouble() - 0.5) * 0.76,
            player.getY() + h * yOff + (rng.nextDouble() - 0.5) * 0.30,
            player.getZ() + (rng.nextDouble() - 0.5) * 0.76,
            0.0, 0.012, 0.0);
    }

    /** Resolves a data-driven particle ID (e.g. {@code "minecraft:soul_fire_flame"}) if it is a simple particle. */
    private static ParticleOptions resolveParticle(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        ResourceLocation id = ResourceLocation.tryParse(rawId.trim());
        if (id == null) return null;
        ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.get(id);
        return type instanceof ParticleOptions options ? options : null;
    }

    /**
     * Picks a subtle lore-accurate colored particle for glowing Blockbench skins based on their
     * origin & theme — avoiding white particles ({@code END_ROD}, {@code WAX_OFF}, {@code WHITE_ASH})
     * on Legendary sets.
     */
    private static ParticleOptions skinParticle(String skinId, boolean legendary, RandomSource rng) {
        if (skinId.startsWith("blazing_")) {
            return rng.nextInt(3) != 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.SMOKE;
        }
        if (skinId.startsWith("tiefling_")) {
            return rng.nextInt(4) != 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.SMOKE;
        }
        if (skinId.startsWith("amberborn_") || skinId.startsWith("vortan_")) {
            return ParticleTypes.WAX_ON;
        }
        if (skinId.startsWith("dragonborn_") || skinId.startsWith("serpentfolk_")) {
            return rng.nextBoolean() ? ParticleTypes.SPORE_BLOSSOM_AIR : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("hydroletilus_")) {
            if (!legendary && (skinId.contains("frost") || skinId.contains("ice"))) {
                return ParticleTypes.SNOWFLAKE;
            }
            return rng.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.BUBBLE_POP;
        }
        if (skinId.startsWith("undine_")) {
            return rng.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.BUBBLE_POP;
        }
        if (skinId.startsWith("angel_")) {
            return ParticleTypes.WAX_ON;
        }
        if (skinId.startsWith("aurelite_")) {
            return rng.nextBoolean() ? ParticleTypes.SPORE_BLOSSOM_AIR : ParticleTypes.WAX_ON;
        }
        if (skinId.startsWith("lunaris_")) {
            return rng.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.ENCHANT;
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
            return ParticleTypes.SPORE_BLOSSOM_AIR;
        }
        if (skinId.startsWith("geonite_")) {
            return rng.nextBoolean() ? ParticleTypes.WAX_ON : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("ferrine_")) {
            return rng.nextBoolean() ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SCRAPE;
        }
        if (skinId.startsWith("sylph_")) {
            return rng.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.SPORE_BLOSSOM_AIR;
        }
        if (skinId.startsWith("elf_")) {
            return rng.nextBoolean() ? ParticleTypes.SPORE_BLOSSOM_AIR : ParticleTypes.GLOW;
        }
        if (skinId.startsWith("dwarf_") || skinId.startsWith("orc_") || skinId.startsWith("half_giant_")) {
            return rng.nextBoolean() ? ParticleTypes.WAX_ON : ParticleTypes.SMALL_FLAME;
        }
        if (skinId.startsWith("werewolf_")) {
            return rng.nextBoolean() ? ParticleTypes.SMOKE : ParticleTypes.GLOW;
        }
        return ParticleTypes.WAX_ON;
    }

    private static void spawn(Minecraft client, ParticleOptions type,
                              double x, double y, double z, double vx, double vy, double vz) {
        if (client.level != null) {
            client.level.addParticle(type, x, y, z, vx, vy, vz);
        }
    }
}
