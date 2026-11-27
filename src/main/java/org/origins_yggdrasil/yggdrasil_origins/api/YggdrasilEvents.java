package org.origins_yggdrasil.yggdrasil_origins.api;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.List;
import java.util.Map;

/**
 * Public Fabric events fired by Yggdrasil Origins for third-party mods, economy plugins,
 * quest systems, Discord webhooks, and addon packs.
 * <p>
 * All callbacks run on the server thread.
 */
public final class YggdrasilEvents {

    private YggdrasilEvents() { }

    /**
     * Fired <b>before</b> a player's origin or path choice in a layer is persisted.
     * Return {@code false} from any listener to cancel the change (e.g. guild locks,
     * cooldowns, quest prerequisites, or economy gates).
     */
    public static final Event<OriginChanging> ORIGIN_CHANGING = EventFactory.createArrayBacked(
        OriginChanging.class,
        listeners -> (player, layerId, newOriginId, previousOriginId) -> {
            for (OriginChanging listener : listeners) {
                if (!listener.allowOriginChange(player, layerId, newOriginId, previousOriginId)) {
                    return false;
                }
            }
            return true;
        });

    /**
     * Fired <b>after</b> a player's origin or path choice in a layer has been persisted,
     * powers have been applied, and visuals have been synced.
     */
    public static final Event<OriginChanged> ORIGIN_CHANGED = EventFactory.createArrayBacked(
        OriginChanged.class,
        listeners -> (player, layerId, newOriginId, previousOriginId) -> {
            for (OriginChanged listener : listeners) {
                listener.onOriginChanged(player, layerId, newOriginId, previousOriginId);
            }
        });

    /**
     * Fired when all origin/path choices are cleared for a player (via Orb of Origins,
     * {@code /ygg clear}, or {@link YggdrasilOriginsApi#clearOrigins(ServerPlayer)}).
     */
    public static final Event<OriginsCleared> ORIGINS_CLEARED = EventFactory.createArrayBacked(
        OriginsCleared.class,
        listeners -> (player, previousChoices) -> {
            for (OriginsCleared listener : listeners) {
                listener.onOriginsCleared(player, previousChoices);
            }
        });

    /**
     * Fired right after Yggdrasil Origins finishes rebuilding and granting a player's
     * active powers (on join, respawn, origin change, or {@code /reload}).
     */
    public static final Event<PowersApplied> POWERS_APPLIED = EventFactory.createArrayBacked(
        PowersApplied.class,
        listeners -> (player, grantedPowers) -> {
            for (PowersApplied listener : listeners) {
                listener.onPowersApplied(player, grantedPowers);
            }
        });

    /**
     * Fired whenever a player unlocks a full cosmetic skin set or an individual slot piece.
     * When a full set is granted directly, {@code slot} is {@code null} and
     * {@code completedFullSet} is {@code true}. When a piece is granted, {@code slot} is
     * non-null and {@code completedFullSet} is {@code true} if that piece completed the set.
     */
    public static final Event<SkinUnlocked> SKIN_UNLOCKED = EventFactory.createArrayBacked(
        SkinUnlocked.class,
        listeners -> (player, entry, slot, completedFullSet) -> {
            for (SkinUnlocked listener : listeners) {
                listener.onSkinUnlocked(player, entry, slot, completedFullSet);
            }
        });

    /**
     * Fired whenever a player's server-validated cosmetic {@link VisualStyle} changes
     * (wardrobe save, admin equip, skin revocation, or origin switch).
     */
    public static final Event<SkinEquipped> SKIN_EQUIPPED = EventFactory.createArrayBacked(
        SkinEquipped.class,
        listeners -> (player, previousStyle, newStyle) -> {
            for (SkinEquipped listener : listeners) {
                listener.onSkinEquipped(player, previousStyle, newStyle);
            }
        });

    /**
     * Fired at the end of datapack loading / {@code /reload} once powers, origins,
     * selection layers, and the skin catalog have all finished reloading.
     */
    public static final Event<DataReloaded> DATA_RELOADED = EventFactory.createArrayBacked(
        DataReloaded.class,
        listeners -> (originCount, layerCount, powerCount, skinCount) -> {
            for (DataReloaded listener : listeners) {
                listener.onDataReloaded(originCount, layerCount, powerCount, skinCount);
            }
        });

    @FunctionalInterface
    public interface OriginChanging {
        boolean allowOriginChange(ServerPlayer player, ResourceLocation layerId,
                                  ResourceLocation newOriginId, @Nullable ResourceLocation previousOriginId);
    }

    @FunctionalInterface
    public interface OriginChanged {
        void onOriginChanged(ServerPlayer player, ResourceLocation layerId,
                             ResourceLocation newOriginId, @Nullable ResourceLocation previousOriginId);
    }

    @FunctionalInterface
    public interface OriginsCleared {
        void onOriginsCleared(ServerPlayer player, Map<String, String> previousChoices);
    }

    @FunctionalInterface
    public interface PowersApplied {
        void onPowersApplied(ServerPlayer player, List<ResourceLocation> grantedPowers);
    }

    @FunctionalInterface
    public interface SkinUnlocked {
        void onSkinUnlocked(ServerPlayer player, SkinCatalog.Entry entry,
                            @Nullable CosmeticSlot slot, boolean completedFullSet);
    }

    @FunctionalInterface
    public interface SkinEquipped {
        void onSkinEquipped(ServerPlayer player, VisualStyle previousStyle, VisualStyle newStyle);
    }

    @FunctionalInterface
    public interface DataReloaded {
        void onDataReloaded(int originCount, int layerCount, int powerCount, int skinCount);
    }
}
