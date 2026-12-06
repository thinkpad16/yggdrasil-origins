package org.origins_yggdrasil.yggdrasil_origins.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.CustomiseScreen;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.UiSounds;
import org.origins_yggdrasil.yggdrasil_origins.item.SkinScrollTooltip;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;
import org.origins_yggdrasil.yggdrasil_origins.mixin.client.ContainerScreenAccess;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Seeing the skin a Wardrobe Scroll gives before it is read, and the skin a chat line is about:
 * <ul>
 *   <li>hold {@code H} (rebindable) over a scroll in any inventory or chest, or with one in hand;</li>
 *   <li>click "show this skin" in chat after an unlock or a scroll opening
 *   ({@code /yggpreview skin <id> [piece]}, a client command).</li>
 * </ul>
 * A skin of the player's own origin opens the real wardrobe on it (from the world or chat; owned,
 * it is worn there and Done keeps it). Any other skin, and any skin looked at from a chest or an
 * inventory, opens the wardrobe as a showcase: that origin's body and skins, on that skin, saving
 * nothing; Esc goes back to where it was opened.
 */
public final class ScrollPreviewKey {

    /** How long the key is held before the preview opens: a quick tap while typing does nothing. */
    private static final int HOLD_TICKS = 5;

    private static KeyMapping key;
    private static int heldTicks;
    private static boolean firedThisHold;
    /** Work a chat click asked for, done on the next tick (after the chat screen is done with the click). */
    private static Runnable pending;

    private ScrollPreviewKey() {
    }

    /** One skin, whole ({@code slot} null) or one piece of it. */
    public record Target(String skinId, CosmeticSlot slot) {
    }

    /** Whether the key is bound at all: the tooltip offers it only then. */
    public static boolean bound() {
        return key != null && !key.isUnbound();
    }

    public static void register() {
        key = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            SkinScrollTooltip.PREVIEW_KEY,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            "key.categories.yggdrasil_origins"));
        ClientTickEvents.END_CLIENT_TICK.register(ScrollPreviewKey::tick);

        SuggestionProvider<FabricClientCommandSource> skins = (context, builder) -> {
            List<String> ids = new ArrayList<>();
            for (SkinCatalog.Entry entry : SkinCatalog.all()) ids.add(entry.id());
            return SharedSuggestionProvider.suggest(ids, builder);
        };
        SuggestionProvider<FabricClientCommandSource> pieces = (context, builder) -> {
            List<String> keys = new ArrayList<>();
            keys.add("full");
            for (CosmeticSlot slot : CosmeticSlot.values()) keys.add(slot.key());
            return SharedSuggestionProvider.suggest(keys, builder);
        };
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("yggpreview")
                .then(ClientCommandManager.literal("skin")
                    .then(ClientCommandManager.argument("id", StringArgumentType.word()).suggests(skins)
                        .executes(context -> link(StringArgumentType.getString(context, "id"), null))
                        .then(ClientCommandManager.argument("piece", StringArgumentType.word()).suggests(pieces)
                            .executes(context -> link(StringArgumentType.getString(context, "id"),
                                StringArgumentType.getString(context, "piece"))))))));
    }

    /** {@code /yggpreview skin}: opens on the next tick, so the chat screen the click came from is gone. */
    private static int link(String rawId, String rawPiece) {
        String id = rawId.toLowerCase(Locale.ROOT);
        CosmeticSlot slot = rawPiece == null ? null : CosmeticSlot.parse(rawPiece);
        pending = () -> open(id, slot, null, true);
        return 1;
    }

    // ---------------------------------------------------------------- the key

    private static void tick(Minecraft client) {
        if (pending != null) {
            Runnable work = pending;
            pending = null;
            work.run();
        }
        if (key == null) return;
        while (key.consumeClick()) {
            // the hold below decides; clicks are not counted
        }
        if (client.player == null || !physicallyDown(client)) {
            heldTicks = 0;
            firedThisHold = false;
            return;
        }
        if (firedThisHold || ++heldTicks < HOLD_TICKS) return;

        Target target = null;
        Screen parent = null;
        boolean fromWorld = false;
        if (client.screen == null) {
            target = targetOf(client.player.getItemInHand(InteractionHand.MAIN_HAND));
            if (target == null) target = targetOf(client.player.getItemInHand(InteractionHand.OFF_HAND));
            fromWorld = true;
        } else if (client.screen instanceof AbstractContainerScreen<?> container
                && !typing(container) && container.getMenu().getCarried().isEmpty()) {
            Slot hovered = ((ContainerScreenAccess) container).yggdrasil$hoveredSlot();
            if (hovered != null && hovered.hasItem()) target = targetOf(hovered.getItem());
            parent = container;
        }
        // nothing to show yet: moving onto a scroll with the key still held opens it then
        if (target == null) return;
        firedThisHold = true;
        open(target.skinId(), target.slot(), parent, fromWorld);
    }

    /**
     * Whether the key is held right now. Asked of the window: with a screen open the game does not
     * update key mappings, and the preview is mostly asked for from an inventory.
     */
    private static boolean physicallyDown(Minecraft client) {
        InputConstants.Key bound = KeyBindingHelper.getBoundKeyOf(key);
        if (bound == null || bound == InputConstants.UNKNOWN) return false;
        long window = client.getWindow().getWindow();
        return switch (bound.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(window, bound.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(window, bound.getValue()) == GLFW.GLFW_PRESS;
            default -> false;
        };
    }

    /** A text field of the screen has the keyboard (the creative search, an anvil's name): H is a letter there. */
    private static boolean typing(Screen screen) {
        GuiEventListener focused = screen.getFocused();
        if (focused instanceof EditBox box && box.isFocused()) return true;
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox box && box.isFocused() && box.isVisible()) return true;
        }
        return false;
    }

    /** The one skin a scroll names (not random ones, not collections), or null. */
    public static Target targetOf(ItemStack stack) {
        if (stack == null || !stack.is(YggItems.SKIN_SCROLL)) return null;
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null || data.grant().isEmpty()) return null;
        String grant = data.grant().get();
        Optional<SkinCatalog.Entry> entry = SkinGrant.namedSkin(grant, ClientClasses.currentOriginPath());
        if (entry.isEmpty()) return null;
        String[] words = SkinGrant.normalize(grant).split(" ");
        CosmeticSlot slot = words.length >= 2 ? CosmeticSlot.parse(words[words.length - 1]) : null;
        if (slot != null && !entry.get().hasSlot(slot)) slot = null;
        return new Target(entry.get().id(), slot);
    }

    // ---------------------------------------------------------------- opening

    /**
     * Shows {@code skinId}: the real wardrobe on it when {@code wardrobeFirst} and it is a skin of
     * the player's origin, else a showcase that goes back to {@code parent}.
     */
    public static void open(String skinId, CosmeticSlot slot, Screen parent, boolean wardrobeFirst) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        Optional<SkinCatalog.Entry> entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) {
            client.player.displayClientMessage(Component.translatable("message.yggdrasil_origins.skin_preview.unknown", skinId)
                .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        CosmeticSlot piece = slot != null && entry.get().hasSlot(slot) ? slot : null;
        boolean own = entry.get().origin().equals(ClientClasses.currentOriginPath());
        if (wardrobeFirst && own && VisualStyle.EDITABLE
                && org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.wardrobeEnabled
                && ClientPlayNetworking.canSend(YggPackets.RequestMenu.TYPE)) {
            ClientMenuState.setWardrobeFocus(entry.get().id(), piece);
            ClassScreenKey.requestWardrobe(client);
            return;
        }
        CustomiseScreen screen = CustomiseScreen.showcase(entry.get().id(), piece, parent);
        if (screen == null) return;
        UiSounds.tab();
        client.setScreen(screen);
    }
}
