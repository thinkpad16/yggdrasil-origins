package org.origins_yggdrasil.yggdrasil_origins.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.ArrayList;
import java.util.List;

/**
 * What the server's status packet ({@code YggPackets.Hud}) says is in force: the conditional
 * powers working on the local player right now, for the pulsing ACTIVE badge in My Origin.
 * <p>
 * The packet also carries cooldown and resource bars. They used to be drawn beside the hotbar;
 * that HUD is gone, so the bars are read past and nothing is drawn in the world. The packet
 * itself is unchanged, so a server and a client of different builds still understand each other.
 */
public final class ClientHud {

    private static final Gson GSON = new Gson();

    /** Conditional powers the server says are in force right now. */
    private static final List<ResourceLocation> MARKS = new ArrayList<>();

    private ClientHud() { }

    /** Returns true if the given conditional power is currently active on the local player. */
    public static boolean isMarkActive(ResourceLocation powerId) {
        return powerId != null && MARKS.contains(powerId);
    }

    public static void accept(String json) {
        try {
            parse(json);
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error(
                "Broken packet from server, keeping previous data: {}", e.toString());
        }
    }

    private static void parse(String json) {
        JsonObject root = GSON.fromJson(json, JsonObject.class);
        if (root == null) return;
        List<ResourceLocation> marks = new ArrayList<>();
        if (root.has("marks") && root.get("marks").isJsonArray()) {
            for (var element : root.getAsJsonArray("marks")) {
                if (!element.isJsonPrimitive()) continue;
                ResourceLocation markId = ResourceLocation.tryParse(element.getAsString());
                if (markId != null) marks.add(markId);
            }
        }
        MARKS.clear();
        MARKS.addAll(marks);
    }

    public static void clear() {
        MARKS.clear();
    }
}
