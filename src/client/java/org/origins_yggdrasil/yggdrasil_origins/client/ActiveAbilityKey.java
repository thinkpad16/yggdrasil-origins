package org.origins_yggdrasil.yggdrasil_origins.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;

/**
 * The active-ability key ({@code R} by default): sets off the origin's active power, such as the
 * Dragonborn's breath. The client only reports the press; the server checks the cooldown, the
 * conditions and the cost, and its HUD bar shows the cooldown.
 */
public final class ActiveAbilityKey {

    private static KeyMapping key;

    private ActiveAbilityKey() {
    }

    public static void register() {
        key = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.yggdrasil_origins.active",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R,
            "key.categories.yggdrasil_origins"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean pressed = false;
            while (key.consumeClick()) pressed = true;
            if (!pressed || client.player == null || client.screen != null) return;
            if (!ClientPlayNetworking.canSend(YggPackets.Activate.TYPE)) return;
            ClientPlayNetworking.send(YggPackets.Activate.INSTANCE);
        });
    }
}
