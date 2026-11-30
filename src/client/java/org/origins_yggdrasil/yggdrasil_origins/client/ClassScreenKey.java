package org.origins_yggdrasil.yggdrasil_origins.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.UiSounds;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

/**
 * Client quick-access keys and commands:
 * <ul>
 *   <li>{@code I} (default) / {@code /yggclass} — opens the "My Origin" reference & encyclopedia.</li>
 *   <li>{@code J} (default) / {@code /yggcustomise} — opens the standalone Customisation Wardrobe directly.</li>
 * </ul>
 * Pressing the same key inside the screen it opened closes it again, as the inventory key does.
 * <p>
 * I, not L or O: L is vanilla's Advancements key, and vanilla gives a key to one mapping only -
 * sharing it left either the advancements or this screen dead, depending on the modpack. In
 * packs with Origins, O is already their "view origin". Both screens run from the client
 * snapshot synced on join and after every origin or skin update.
 */
public final class ClassScreenKey {

    private static KeyMapping myClassKey;
    private static KeyMapping wardrobeKey;

    private ClassScreenKey() { }

    /** Whether a key pressed inside a screen is the "My Origin" key - pressing it there closes the hub. */
    public static boolean isMyOriginKey(int keyCode, int scanCode) {
        return myClassKey != null && myClassKey.matches(keyCode, scanCode);
    }

    /** Whether a key pressed inside a screen is the Wardrobe key - pressing it there closes the wardrobe. */
    public static boolean isWardrobeKey(int keyCode, int scanCode) {
        return wardrobeKey != null && wardrobeKey.matches(keyCode, scanCode);
    }

    public static void register() {

        myClassKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.yggdrasil_origins.my_class",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_I,
            "key.categories.yggdrasil_origins"));

        wardrobeKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.yggdrasil_origins.customise",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J,
            "key.categories.yggdrasil_origins"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (myClassKey.consumeClick()) openMyClass(client);
            while (wardrobeKey.consumeClick()) openWardrobe(client);
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            dispatcher.register(ClientCommandManager.literal("yggclass")
                .executes(context -> {
                    openMyClass(Minecraft.getInstance());
                    return 1;
                }));
            dispatcher.register(ClientCommandManager.literal("yggcustomise")
                .executes(context -> {
                    openWardrobe(Minecraft.getInstance());
                    return 1;
                }));
        });
    }

    private static void openMyClass(Minecraft client) {
        if (client.player == null || client.screen != null) return;
        if (!ClientPlayNetworking.canSend(YggPackets.RequestMenu.TYPE)) {
            client.player.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.no_class")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        UiSounds.tab();
        ClientPlayNetworking.send(new YggPackets.RequestMenu(YggMenus.REQUEST_MY_ORIGIN));
    }

    private static void openWardrobe(Minecraft client) {
        if (client.player == null || client.screen != null) return;
        requestWardrobe(client);
    }

    /** Requests the server-backed {@code yggdrasil_origins:customise} menu (usable from world or My Origin). */
    public static void requestWardrobe(Minecraft client) {
        if (client == null || client.player == null) return;
        if (!VisualStyle.EDITABLE
            || !org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.wardrobeEnabled) {
            client.player.displayClientMessage(
                Component.translatable("command.yggdrasil_origins.look.off")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (ClientClasses.currentOriginPath().isEmpty()) {
            client.player.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.no_origin_wardrobe")
                    .withStyle(ChatFormatting.GOLD), true);
            UiSounds.locked();
            return;
        }
        if (!ClientPlayNetworking.canSend(YggPackets.RequestMenu.TYPE)) return;
        UiSounds.tab();
        ClientPlayNetworking.send(new YggPackets.RequestMenu(YggMenus.REQUEST_CUSTOMISE));
    }
}
