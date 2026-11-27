package org.origins_yggdrasil.yggdrasil_origins.visual;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.entity.monster.warden.Warden;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Natural Survival cosmetic progression for solo players (and servers that opt in via
 * {@code survival_skin_rewards: "always"}).
 * <p>
 * Default mode is {@code "singleplayer"}: active automatically in singleplayer/LAN worlds so
 * solo survival players earn Dota-style cosmetic pieces and Legendary sets by playing Minecraft,
 * while remaining disabled by default on dedicated servers so server owners retain full control
 * over cosmetic shops, events, and rewards.
 */
public final class SkinProgression {

    private static final Random RNG = new Random();

    private SkinProgression() { }

    /** Called when a player finishes an advancement. Ignores hidden/recipe advancements. */
    public static void onAdvancementCompleted(ServerPlayer player, AdvancementHolder holder) {
        if (player == null || holder == null) return;
        if (!YggdrasilOrigins.config().survivalSkinRewardsActive(player.getServer())) return;
        // Skip Creative players so testing/building does not silently auto-unlock survival rewards
        if (player.isCreative() || player.isSpectator()) return;

        Optional<DisplayInfo> displayOpt = holder.value().display();
        if (displayOpt.isEmpty()) return;
        DisplayInfo display = displayOpt.get();
        if (!display.shouldAnnounceChat() || display.isHidden()) return;

        AdvancementType type = display.getType();
        List<Set<SkinCatalog.Rarity>> tiers = switch (type) {
            case CHALLENGE -> List.of(
                Set.of(SkinCatalog.Rarity.LEGENDARY),
                Set.of(SkinCatalog.Rarity.EPIC, SkinCatalog.Rarity.RARE),
                Set.of(SkinCatalog.Rarity.UNCOMMON, SkinCatalog.Rarity.COMMON));
            case GOAL -> List.of(
                Set.of(SkinCatalog.Rarity.RARE, SkinCatalog.Rarity.EPIC),
                Set.of(SkinCatalog.Rarity.COMMON, SkinCatalog.Rarity.UNCOMMON),
                Set.of(SkinCatalog.Rarity.LEGENDARY));
            case TASK -> List.of(
                Set.of(SkinCatalog.Rarity.COMMON, SkinCatalog.Rarity.UNCOMMON),
                Set.of(SkinCatalog.Rarity.RARE, SkinCatalog.Rarity.EPIC),
                Set.of(SkinCatalog.Rarity.LEGENDARY));
        };
        grantProgressionReward(player, tiers, "advancement:" + holder.id());
    }

    /** Called when a player deals the killing blow to a major Minecraft boss. */
    public static void onBossKilled(ServerPlayer player, LivingEntity killed) {
        if (player == null || killed == null) return;
        if (!YggdrasilOrigins.config().survivalSkinRewardsActive(player.getServer())) return;
        if (player.isCreative() || player.isSpectator()) return;
        boolean majorBoss = killed instanceof EnderDragon
            || killed instanceof WitherBoss
            || killed instanceof Warden
            || killed instanceof ElderGuardian;
        if (!majorBoss) return;

        List<Set<SkinCatalog.Rarity>> tiers = List.of(
            Set.of(SkinCatalog.Rarity.LEGENDARY),
            Set.of(SkinCatalog.Rarity.EPIC, SkinCatalog.Rarity.RARE),
            Set.of(SkinCatalog.Rarity.UNCOMMON, SkinCatalog.Rarity.COMMON));
        grantProgressionReward(player, tiers, "boss:" + killed.getType().toShortString());
    }

    private static void grantProgressionReward(ServerPlayer player,
                                               List<Set<SkinCatalog.Rarity>> tierPriority,
                                               String reason) {
        String origin = StyleManager.currentOriginPath(player);
        if (origin.isEmpty()) return;

        List<SkinCatalog.Entry> originSkins = SkinCatalog.forOrigin(origin);
        if (originSkins.isEmpty()) return;

        Set<String> owned = StyleManager.storedUnlocks(player);
        boolean allowPieces = YggdrasilOrigins.config().enablePieceByPieceUnlocks;

        SkinCatalog.Entry picked = null;
        for (Set<SkinCatalog.Rarity> allowedRarities : tierPriority) {
            List<SkinCatalog.Entry> candidates = new ArrayList<>();
            for (SkinCatalog.Entry entry : originSkins) {
                if (!allowedRarities.contains(entry.rarity())) continue;
                if (!SkinUnlocks.hasFullSet(owned, entry.id())) {
                    candidates.add(entry);
                }
            }
            if (!candidates.isEmpty()) {
                picked = candidates.get(RNG.nextInt(candidates.size()));
                break;
            }
        }
        if (picked == null) return;

        if (!allowPieces || picked.isWholeSetOnly() || picked.slotCount() <= 1) {
            if (StyleManager.unlockSkin(player, picked.id())) {
                SkinStorage.logEvent("PROGRESSION",
                    player.getGameProfile().getName() + " +set [" + picked.id() + "] via " + reason, false);
                SkinCommands.notifyUnlock(player, picked);
            }
        } else {
            StyleManager.PieceGrantResult res = StyleManager.unlockRandomPiece(player, picked.id());
            if (res.granted() && res.slot() != null) {
                SkinStorage.logEvent("PROGRESSION",
                    player.getGameProfile().getName() + " +piece [" + picked.id() + "@" + res.slot().key()
                        + "] via " + reason, false);
                SkinCommands.notifyPieceUnlock(player, picked, res);
            }
        }
    }
}
