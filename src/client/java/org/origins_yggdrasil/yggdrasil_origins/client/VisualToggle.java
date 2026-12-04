package org.origins_yggdrasil.yggdrasil_origins.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

/**
 * Client-side switch for class looks: a key in the controls settings
 * and the {@code /yggvisuals} command. The state goes into the player config; the server
 * never learns about it - it is purely "how I prefer to look at the game".
 */
public final class VisualToggle {

    private static KeyMapping key;

    private VisualToggle() { }

    public static void register() {

        key = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.yggdrasil_origins.toggle_visuals",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.yggdrasil_origins"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.consumeClick()) {
                toggle(client, !YggdrasilOrigins.config().showVisuals);
            }
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("yggvisuals")
                .executes(context -> {
                    toggle(Minecraft.getInstance(), !YggdrasilOrigins.config().showVisuals);
                    return 1;
                })
                .then(ClientCommandManager.literal("on").executes(context -> {
                    toggle(Minecraft.getInstance(), true);
                    return 1;
                }))
                .then(ClientCommandManager.literal("off").executes(context -> {
                    toggle(Minecraft.getInstance(), false);
                    return 1;
                }))));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("yggparticles")
                .executes(context -> particles(!YggdrasilOrigins.config().enableParticles))
                .then(ClientCommandManager.literal("on").executes(context -> particles(true)))
                .then(ClientCommandManager.literal("off").executes(context -> particles(false)))));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("yggbadges")
                .executes(context -> badges(!YggdrasilOrigins.config().showConditionBadges))
                .then(ClientCommandManager.literal("on").executes(context -> badges(true)))
                .then(ClientCommandManager.literal("off").executes(context -> badges(false)))));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("yggnameplates")
                .executes(context -> nameplates(!YggdrasilOrigins.config().showNameplateIcons))
                .then(ClientCommandManager.literal("on").executes(context -> nameplates(true)))
                .then(ClientCommandManager.literal("off").executes(context -> nameplates(false)))));

        // which race parts are drawn over armour: all, the ones that stick out, or none
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            var command = ClientCommandManager.literal("yggarmorparts")
                .executes(context -> armorParts(null));
            for (var mode : org.origins_yggdrasil.yggdrasil_origins.client.render.PartsOverArmor.Mode.values()) {
                command.then(ClientCommandManager.literal(mode.key()).executes(context -> armorParts(mode)));
            }
            dispatcher.register(command);
        });

        // whose armour this client leaves out, as the button by the player picture in the inventory
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            var command = ClientCommandManager.literal("ygghidearmor")
                .executes(context -> hideArmor(null));
            for (var mode : org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.values()) {
                command.then(ClientCommandManager.literal(mode.key()).executes(context -> hideArmor(mode)));
            }
            dispatcher.register(command);
        });
    }

    /** Sets whose armour this client hides; {@code null} goes on to the next mode, like the button. */
    private static int hideArmor(org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor mode) {
        var current = org.origins_yggdrasil.yggdrasil_origins.client.render.ArmorVisibility.mode();
        var chosen = mode == null ? current.next() : mode;
        if (chosen != current) org.origins_yggdrasil.yggdrasil_origins.client.render.ArmorVisibility.set(chosen);
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.displayClientMessage(
                Component.translatable("gui.yggdrasil_origins.hide_armor." + chosen.key())
                    .withStyle(ChatFormatting.GREEN), false);
        }
        return 1;
    }

    /** Sets (or, with {@code null}, reports) which race parts are drawn over armour on this client. */
    private static int armorParts(org.origins_yggdrasil.yggdrasil_origins.client.render.PartsOverArmor.Mode mode) {
        var current = org.origins_yggdrasil.yggdrasil_origins.client.render.PartsOverArmor.mode();
        if (mode != null && mode != current) {
            YggdrasilOrigins.config().partsOverArmor = mode.key();
            YggdrasilOrigins.config().save();
            current = mode;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.parts_over_armor." + current.key())
                    .withStyle(ChatFormatting.GREEN), false);
        }
        return 1;
    }

    /** Public quick toggles called from both commands and the "My Origin" UI toolbar. */
    public static void toggleVisuals() {
        toggle(Minecraft.getInstance(), !YggdrasilOrigins.config().showVisuals);
    }

    public static void toggleParticles() {
        particles(!YggdrasilOrigins.config().enableParticles);
    }

    private static int particles(boolean on) {
        YggdrasilOrigins.config().enableParticles = on;
        YggdrasilOrigins.config().save();
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.displayClientMessage(
                Component.translatable(on
                        ? "message.yggdrasil_origins.particles_on"
                        : "message.yggdrasil_origins.particles_off")
                    .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        }
        return 1;
    }

    private static int badges(boolean on) {
        YggdrasilOrigins.config().showConditionBadges = on;
        YggdrasilOrigins.config().save();
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.displayClientMessage(
                Component.translatable(on
                        ? "message.yggdrasil_origins.badges_on"
                        : "message.yggdrasil_origins.badges_off")
                    .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        }
        return 1;
    }

    private static int nameplates(boolean on) {
        YggdrasilOrigins.config().showNameplateIcons = on;
        YggdrasilOrigins.config().save();
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.displayClientMessage(
                Component.translatable(on
                        ? "message.yggdrasil_origins.nameplates_on"
                        : "message.yggdrasil_origins.nameplates_off")
                    .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
        }
        return 1;
    }

    private static void toggle(Minecraft client, boolean on) {
        if (YggdrasilOrigins.config().showVisuals == on) {
            message(client, on);
            return;
        }
        YggdrasilOrigins.config().showVisuals = on;
        YggdrasilOrigins.config().save();
        // models and hitboxes re-read the profile - refreshing the players is enough
        if (client.level != null) {
            client.level.players().forEach(player -> player.refreshDimensions());
        }
        message(client, on);
    }

    private static void message(Minecraft client, boolean on) {
        if (client.player == null) return;
        client.player.displayClientMessage(
            Component.translatable(on
                    ? "message.yggdrasil_origins.visuals_on"
                    : "message.yggdrasil_origins.visuals_off")
                .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
    }
}
