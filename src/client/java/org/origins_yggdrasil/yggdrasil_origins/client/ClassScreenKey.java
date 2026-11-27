package org.origins_yggdrasil.yggdrasil_origins.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.ClassSelectScreen;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.CustomiseScreen;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.UiSounds;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

/**
 * Client quick-access keys and commands:
 * <ul>
 *   <li>{@code L} (default) / {@code /yggclass} — opens the "My Origin" reference & encyclopedia.</li>
 *   <li>{@code K} (default) / {@code /yggcustomise} — opens the standalone Customisation Wardrobe directly.</li>
 * </ul>
 * L and not O: in packs with Origins the O key is already their "view origin",
 * and one press would fire two actions. Both screens run from the client snapshot
 * synced on join and after every origin or skin update.
 */
public final class ClassScreenKey {

    private static KeyMapping myClassKey;
    private static KeyMapping wardrobeKey;

    private ClassScreenKey() { }

    public static void register() {

        myClassKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.yggdrasil_origins.my_class",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_L,
            "key.categories.yggdrasil_origins"));

        wardrobeKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.yggdrasil_origins.customise",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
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
        ClassSelectScreen screen = ClassSelectScreen.mine();
        if (screen == null) {
            // Even before picking an origin, let the player browse the encyclopedia if synced
            screen = ClassSelectScreen.browse();
            if (screen == null) {
                client.player.displayClientMessage(
                    Component.translatable("message.yggdrasil_origins.no_class")
                        .withStyle(ChatFormatting.GRAY), true);
                return;
            }
        }
        UiSounds.tab();
        client.setScreen(screen);
    }

    private static void openWardrobe(Minecraft client) {
        if (client.player == null || client.screen != null) return;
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
        UiSounds.tab();
        client.setScreen(CustomiseScreen.create());
    }
}
