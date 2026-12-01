package org.origins_yggdrasil.yggdrasil_origins.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Player looks on the client: sent by the server, used by both the renderer and the hitbox. */
public final class ClientVisuals {

    private static final Gson GSON = new Gson();
    private static final Map<UUID, VisualProfile> PROFILES = new HashMap<>();
    private static final Map<UUID, org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle>
        STYLES = new HashMap<>();
    /** Synced primary origin ID per tracked player for overhead nameplate icons. */
    private static final Map<UUID, net.minecraft.resources.ResourceLocation> ORIGINS = new HashMap<>();
    /** Set while the picker previews a look that is not on anybody yet. */
    private static org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle previewStyle;

    private ClientVisuals() { }

    /** Profile temporarily substituted for the player to draw the picker portrait. */
    private static VisualProfile preview;
    /** Client-only live preview on the local player (via /yggpreview). */
    private static VisualProfile localPreview;

    public static void preview(VisualProfile profile) {
        preview = profile;
    }

    public static void localPreview(VisualProfile profile) {
        localPreview = profile;
    }

    public static boolean hasLocalPreview() {
        return localPreview != null;
    }

    /** True while the picker portrait is being drawn. */
    public static boolean previewing() {
        return preview != null;
    }

    /** The customisation on this player — colour tints and equipped cosmetic slots. */
    public static org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle styleOf(UUID player) {
        if (previewStyle != null) return previewStyle;
        if (preview != null) return org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY;
        return STYLES.getOrDefault(player,
            org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY);
    }

    /** The server-synced customisation on this player, bypassing any active GUI preview override. */
    public static org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle storedStyleOf(UUID player) {
        return STYLES.getOrDefault(player,
            org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY);
    }

    public static void previewStyle(org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle style) {
        previewStyle = style;
    }

    public static VisualProfile of(UUID player) {
        if (preview != null) return preview;
        if (!YggdrasilOrigins.config().showVisuals) return VisualProfile.NONE;
        if (localPreview != null) {
            var self = net.minecraft.client.Minecraft.getInstance().player;
            if (self != null && self.getUUID().equals(player)) return localPreview;
        }
        return raw(player);
    }

    /**
     * The profile as-is, ignoring the personal switch - used for the hitbox.
     * If the switch applied here too, the client would size the player differently from
     * the server and movement would start rubber-banding.
     */
    public static VisualProfile raw(UUID player) {
        VisualProfile profile = PROFILES.get(player);
        return profile == null ? VisualProfile.NONE : profile;
    }

    /** Primary origin ID synced for {@code player}, or {@code null} if unset/unknown. */
    public static net.minecraft.resources.ResourceLocation originOf(UUID player) {
        return player == null ? null : ORIGINS.get(player);
    }

    /**
     * The origin path ({@code "angel"}) the server says this player has, or {@code ""} when it is
     * not known. A skin is drawn on a player only when it belongs to this origin, whatever style
     * reached the client: a style that outlived an origin change (or arrived out of order) must
     * never put one origin's skin on another origin's body.
     */
    public static String originPathOf(UUID player) {
        net.minecraft.resources.ResourceLocation origin = originOf(player);
        return origin == null ? "" : origin.getPath();
    }

    public static void accept(String json) {
        try {
            JsonObject root = GSON.fromJson(json, JsonObject.class);
            if (root == null || !root.has("players")) return;
            for (var element : root.getAsJsonArray("players")) {
                JsonObject entry = element.getAsJsonObject();
                UUID id = UUID.fromString(entry.get("id").getAsString());
                VisualProfile profile = VisualProfile.fromJson(entry);
                PROFILES.put(id, profile);
                STYLES.put(id, entry.has("s")
                    ? org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle
                        .fromJson(entry.getAsJsonObject("s"))
                    : org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY);
                if (entry.has("oid") && entry.get("oid").isJsonPrimitive()) {
                    var parsedOrigin = net.minecraft.resources.ResourceLocation.tryParse(entry.get("oid").getAsString());
                    if (parsedOrigin != null) ORIGINS.put(id, parsedOrigin);
                    else ORIGINS.remove(id);
                } else {
                    ORIGINS.remove(id);
                }
                applyToEntity(id, profile);
            }
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error("Broken visuals packet: {}", e.toString());
        }
    }

    /** The player is already in the world - refresh dimensions so the hitbox matches the server. */
    private static void applyToEntity(UUID id, VisualProfile profile) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return;
        var player = level.getPlayerByUUID(id);
        if (player != null) {
            org.origins_yggdrasil.yggdrasil_origins.visual.VisualSource.apply(player, profile);
        }
    }

    /** The player left the world - the profile is no longer needed. */
    public static void forget(UUID id) {
        PROFILES.remove(id);
        STYLES.remove(id);
        ORIGINS.remove(id);
    }

    public static void clear() {
        PROFILES.clear();
        STYLES.clear();
        ORIGINS.clear();
        preview = null;
        localPreview = null;
        previewStyle = null;
    }
}
