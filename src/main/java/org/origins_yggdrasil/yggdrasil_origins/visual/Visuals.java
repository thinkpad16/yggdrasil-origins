package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassRegistry;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player looks on the server: keeps everyone's profile and sends it out,
 * so that others see the right proportions and parts.
 * <p>
 * The hitbox is computed from the same profile (see {@code PlayerDimensionsMixin}),
 * otherwise the model and the collision box would drift apart.
 */
public final class Visuals {

    private static final Map<UUID, VisualProfile> PROFILES = new ConcurrentHashMap<>();
    private static final Map<UUID, VisualStyle> STYLES = new ConcurrentHashMap<>();
    /** Primary origin ID per player (e.g. {@code "yggdrasil_origins:vortan"}) for overhead nameplate crests. */
    private static final Map<UUID, String> ORIGINS = new ConcurrentHashMap<>();
    /** The packet text per player, written once: every new pair of eyes used to rebuild it. */
    private static final Map<UUID, String> PACKETS = new ConcurrentHashMap<>();

    private Visuals() { }

    public static boolean enabled() {
        return YggdrasilOrigins.config().enableVisuals;
    }

    public static VisualProfile of(UUID player) {
        VisualProfile profile = PROFILES.get(player);
        return profile == null ? VisualProfile.NONE : profile;
    }

    /** Recomputes a player profile from their choice and broadcasts it if it changed. */
    public static void refresh(ServerPlayer player) {
        Map<String, String> chosen = ClassManager.chosen(player);
        VisualProfile profile = VisualProfile.NONE;
        if (enabled()) {
            for (String classId : chosen.values()) {
                ResourceLocation id = ResourceLocation.tryParse(classId);
                if (id == null) continue;
                VisualProfile part = ClassRegistry.INSTANCE.def(id)
                    .map(ClassRegistry.Def::visual)
                    .orElse(VisualProfile.NONE);
                profile = profile.merge(part);
            }
        }

        String originId = resolvePrimaryOriginId(chosen);
        VisualStyle currentStyle = StyleManager.read(player);
        VisualStyle previousStyle = STYLES.put(player.getUUID(), currentStyle);
        PACKETS.remove(player.getUUID());
        VisualProfile previous = PROFILES.put(player.getUUID(), profile);
        String previousOrigin = originId.isEmpty()
            ? ORIGINS.remove(player.getUUID())
            : ORIGINS.put(player.getUUID(), originId);
        String prevOriginClean = previousOrigin == null ? "" : previousOrigin;
        VisualSource.apply(player, profile);
        if (previous != null && previous.equals(profile)
                && prevOriginClean.equals(originId)
                && java.util.Objects.equals(previousStyle, currentStyle)) return;
        broadcast(player, profile);
    }

    private static String resolvePrimaryOriginId(Map<String, String> chosen) {
        if (chosen == null || chosen.isEmpty()) return "";
        String raw = chosen.get(YggdrasilOrigins.MOD_ID + ":origin");
        if (raw == null || raw.isBlank()) {
            var layers = ClassRegistry.INSTANCE.layers();
            if (!layers.isEmpty()) {
                raw = chosen.get(layers.get(0).id().toString());
            }
        }
        return raw == null ? "" : raw.trim();
    }

    /**
     * The profile is sent to whoever started seeing the player.
     * <p>
     * Here rather than "everyone at once": on a big server there is no point pushing a
     * hundred profiles to people who cannot see those players. The client in turn drops a
     * profile when the player leaves its view and receives it again on the next sighting.
     */
    public static void registerTracking() {
        net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents.START_TRACKING.register(
            (tracked, watcher) -> {
                if (!(tracked instanceof ServerPlayer seen)) return;
                VisualProfile profile = of(seen.getUUID());
                VisualStyle style = styleOf(seen.getUUID());
                String originId = ORIGINS.getOrDefault(seen.getUUID(), "");
                if (profile.isDefault() && profile.tint() == 0xFFFFFF && style.isEmpty() && originId.isEmpty()) return;
                sendOne(watcher, seen.getUUID(), profile);
            });
    }

    private static void sendOne(ServerPlayer target, UUID uuid, VisualProfile profile) {
        if (target.connection == null) return;
        if (!ServerPlayNetworking.canSend(target, YggPackets.Visuals.TYPE)) return;
        String json = packet(uuid, profile);
        if (tooLong(json, uuid)) return;
        ServerPlayNetworking.send(target, new YggPackets.Visuals(json));
    }

    /**
     * A profile too big for its packet (a datapack gone wild) is not sent at all: encoding it
     * would throw and drop the connection of everyone who can see the player.
     */
    private static boolean tooLong(String json, UUID uuid) {
        if (json.length() <= YggPackets.MAX_VISUALS_CHARS) return false;
        YggdrasilOrigins.LOGGER.error("Visuals of {} ({} chars) are over the packet limit - not sent",
            uuid, json.length());
        return true;
    }

    /** The packet text for one player, cached until their profile or style changes. */
    private static String packet(UUID uuid, VisualProfile profile) {
        String cached = PACKETS.get(uuid);
        if (cached != null) return cached;
        JsonArray array = new JsonArray();
        array.add(entry(uuid, profile));
        JsonObject root = new JsonObject();
        root.add("players", array);
        String json = root.toString();
        // only the current profile is cached: a stray profile passed in must not stick
        if (profile.equals(of(uuid))) PACKETS.put(uuid, json);
        return json;
    }

    /** On join a player gets their own profile (they do not "track" themselves). */
    public static void sendSelf(ServerPlayer target) {
        sendOne(target, target.getUUID(), of(target.getUUID()));
    }

    /** Origin changed - the packet goes only to those who see this player, plus the player. */
    private static void broadcast(ServerPlayer player, VisualProfile profile) {
        String json = packet(player.getUUID(), profile);
        if (tooLong(json, player.getUUID())) return;

        for (ServerPlayer watcher : net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(player)) {
            if (watcher.connection == null) continue;
            if (!ServerPlayNetworking.canSend(watcher, YggPackets.Visuals.TYPE)) continue;
            ServerPlayNetworking.send(watcher, new YggPackets.Visuals(json));
        }
        if (player.connection != null && ServerPlayNetworking.canSend(player, YggPackets.Visuals.TYPE)) {
            ServerPlayNetworking.send(player, new YggPackets.Visuals(json));
        }
    }

    private static JsonObject entry(UUID uuid, VisualProfile profile) {
        JsonObject entry = profile.toJson();
        entry.addProperty("id", uuid.toString());
        String originId = ORIGINS.getOrDefault(uuid, "");
        if (!originId.isEmpty()) entry.addProperty("oid", originId);
        VisualStyle style = STYLES.get(uuid);
        if (style != null && !style.isEmpty()) entry.add("s", style.toJson());
        return entry;
    }

    /** The player's own customisation - colours, sizes and shapes they picked themselves. */
    public static VisualStyle styleOf(UUID player) {
        return STYLES.getOrDefault(player, VisualStyle.EMPTY);
    }

    public static void setStyle(ServerPlayer player, VisualStyle style) {
        STYLES.put(player.getUUID(), style == null ? VisualStyle.EMPTY : style);
        PACKETS.remove(player.getUUID());
        broadcast(player, of(player.getUUID()));
    }

    public static void forget(UUID uuid) {
        PROFILES.remove(uuid);
        STYLES.remove(uuid);
        ORIGINS.remove(uuid);
        PACKETS.remove(uuid);
    }

    public static void clear() {
        PROFILES.clear();
        STYLES.clear();
        ORIGINS.clear();
        PACKETS.clear();
    }
}
