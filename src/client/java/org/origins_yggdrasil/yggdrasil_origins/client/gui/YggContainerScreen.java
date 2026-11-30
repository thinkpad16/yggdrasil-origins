package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu;

/**
 * Full-screen {@link AbstractContainerScreen} base for Yggdrasil Origins menus.
 * <p>
 * Extending {@link AbstractContainerScreen} (which also implements {@code MenuAccess}) makes
 * every Yggdrasil screen detectable as a standard Minecraft container screen with its own
 * registered {@code BuiltInRegistries.MENU} ID, while suppressing vanilla slot/label rendering,
 * preventing {@code E} (inventory key) from hijacking search input or closing onboarding screens,
 * and setting full-screen bounds so recipe overlays (JEI/REI/EMI) do not overlap custom panels.
 */
public abstract class YggContainerScreen extends AbstractContainerScreen<YggMenu> {

    protected YggContainerScreen(YggMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
    }

    @Override
    protected void init() {
        this.imageWidth = this.width;
        this.imageHeight = this.height;
        this.leftPos = 0;
        this.topPos = 0;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // Rendered directly in renderBackground / render.
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Suppress vanilla container/inventory titles.
    }

    @Override
    public boolean isPauseScreen() {
        // Preserve singleplayer pause safety while reading origins or customising looks.
        return true;
    }

    /** Standard {@code ContainerEventHandler#mouseClicked} widget dispatch without vanilla slot logic. */
    protected final boolean dispatchWidgetMouseClicked(double mouseX, double mouseY, int button) {
        for (GuiEventListener child : children()) {
            if (child.mouseClicked(mouseX, mouseY, button)) {
                setFocused(child);
                if (button == 0) setDragging(true);
                return true;
            }
        }
        return false;
    }

    /** Standard {@code ContainerEventHandler#mouseDragged} widget dispatch without vanilla slot dragging. */
    protected final boolean dispatchWidgetMouseDragged(double mouseX, double mouseY, int button,
                                                       double dragX, double dragY) {
        return getFocused() != null && isDragging() && button == 0
            && getFocused().mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /** Standard {@code ContainerEventHandler#mouseReleased} widget dispatch without vanilla slot clicks. */
    protected final boolean dispatchWidgetMouseReleased(double mouseX, double mouseY, int button) {
        setDragging(false);
        return getChildAt(mouseX, mouseY)
            .filter(child -> child.mouseReleased(mouseX, mouseY, button))
            .isPresent();
    }

    /**
     * Standard {@code Screen#keyPressed} dispatch (Esc + focused widget) without
     * {@link AbstractContainerScreen}'s inventory-key auto-close or hotbar slot swapping.
     */
    protected final boolean dispatchWidgetKeyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && shouldCloseOnEsc()) {
            onClose();
            return true;
        }
        return getFocused() != null && getFocused().keyPressed(keyCode, scanCode, modifiers);
    }

    /** Closes both the server-backed container menu (when active) and the client screen cleanly. */
    protected final void closeContainerScreen() {
        if (minecraft == null) return;
        if (minecraft.player != null && minecraft.player.containerMenu == this.menu) {
            minecraft.player.closeContainer();
        } else {
            minecraft.setScreen(null);
        }
    }
}
