package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu;

/**
 * Full-screen base for Yggdrasil Origins menus: a plain {@link Screen} that is still bound to
 * its server-side {@link YggMenu} through {@link MenuAccess}, so every screen keeps its own
 * registered {@code BuiltInRegistries.MENU} id and the server stays in charge of opening and
 * closing it.
 * <p>
 * It deliberately does <b>not</b> extend {@code AbstractContainerScreen}. Recipe viewers
 * (JEI, REI, EMI), inventory sorters (Inventory Profiles, Nemo's sorting, Mouse Tweaks) and
 * FTB Library's sidebar decide to draw themselves by checking for that class; our menus have
 * no slots, and those overlays landed on top of our header, search box and preview. What the
 * container screen did for us that still matters is kept here: Esc closes the menu on the
 * server too, {@link YggMenu#removed} runs when the screen goes away, and the screen closes
 * itself once the player is dead or removed.
 */
public abstract class YggContainerScreen extends Screen implements MenuAccess<YggMenu> {

    protected final YggMenu menu;

    /** Where the cursor was when one of our screens went away, and when; see {@link #added()}. */
    private static double leftCursorX = -1, leftCursorY = -1;
    private static long leftAt;
    private static final long CURSOR_KEEP_MS = 500L;
    private boolean restoreCursor;

    protected YggContainerScreen(YggMenu menu, Inventory playerInventory, Component title) {
        super(title);
        this.menu = menu;
    }

    @Override
    public YggMenu getMenu() {
        return menu;
    }

    @Override
    public void added() {
        super.added();
        // one of our screens replaced by another within a moment: the step-to-step flow of a
        // selection. The server swaps menus without closing the screen in between, but a client
        // that does drop to the world for a frame grabs the mouse and puts the cursor back in the
        // middle of the window; it is put back where the player left it once this screen is built.
        restoreCursor = leftAt != 0L && net.minecraft.Util.getMillis() - leftAt <= CURSOR_KEEP_MS
            && leftCursorX >= 0 && leftCursorY >= 0;
    }

    @Override
    protected void init() {
        // full-screen layouts are built by the subclasses; this runs after the mouse is released
        if (!restoreCursor || minecraft == null) return;
        restoreCursor = false;
        if (!minecraft.isWindowActive() || minecraft.mouseHandler.isMouseGrabbed()) return;
        double x = minecraft.mouseHandler.xpos(), y = minecraft.mouseHandler.ypos();
        if (Math.abs(x - leftCursorX) < 1 && Math.abs(y - leftCursorY) < 1) return;
        GLFW.glfwSetCursorPos(minecraft.getWindow().getWindow(), leftCursorX, leftCursorY);
    }

    @Override
    public final void tick() {
        super.tick();
        if (minecraft == null || minecraft.player == null) return;
        if (minecraft.player.isAlive() && !minecraft.player.isRemoved()) {
            containerTick();
        } else {
            // a dead or removed player keeps nothing open; the server cancels any pending choice
            minecraft.player.closeContainer();
        }
    }

    /** Called every client tick while the player is alive. */
    protected void containerTick() {
    }

    @Override
    public void onClose() {
        closeContainerScreen();
    }

    @Override
    public void removed() {
        if (minecraft != null && !minecraft.mouseHandler.isMouseGrabbed()) {
            leftCursorX = minecraft.mouseHandler.xpos();
            leftCursorY = minecraft.mouseHandler.ypos();
            leftAt = net.minecraft.Util.getMillis();
        }
        if (minecraft != null && minecraft.player != null) {
            menu.removed(minecraft.player);
        }
        super.removed();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        dropForeignWidgets();
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    /**
     * A safety net for mods that hang buttons on every screen, not only on container screens.
     * Ours are full-screen menus without an inventory, and such buttons landed on top of our
     * header and search box. They are added after our own widgets (on every init and rebuild),
     * so whatever did not come from this mod or from the game itself is taken off before the
     * frame is drawn.
     */
    private void dropForeignWidgets() {
        java.util.List<GuiEventListener> foreign = null;
        for (GuiEventListener child : children()) {
            if (!isOwnWidget(child)) {
                if (foreign == null) foreign = new java.util.ArrayList<>();
                foreign.add(child);
            }
        }
        // a widget added to be drawn only is not among the children; Fabric's view of the screen lists it
        for (var drawn : net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(this)) {
            if (!isOwnWidget(drawn)) {
                if (foreign == null) foreign = new java.util.ArrayList<>();
                if (!foreign.contains(drawn)) foreign.add(drawn);
            }
        }
        if (foreign == null) return;
        for (GuiEventListener widget : foreign) {
            if (getFocused() == widget) setFocused(null);
            removeWidget(widget);
        }
    }

    private static boolean isOwnWidget(Object widget) {
        String name = widget.getClass().getName();
        return name.startsWith("org.origins_yggdrasil.") || name.startsWith("net.minecraft.")
            || name.startsWith("com.mojang.");
    }

    @Override
    public boolean isPauseScreen() {
        // Preserve singleplayer pause safety while reading origins or customising looks.
        return true;
    }

    /** Standard {@code ContainerEventHandler#mouseClicked} widget dispatch. */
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

    /** Standard {@code ContainerEventHandler#mouseDragged} widget dispatch. */
    protected final boolean dispatchWidgetMouseDragged(double mouseX, double mouseY, int button,
                                                       double dragX, double dragY) {
        return getFocused() != null && isDragging() && button == 0
            && getFocused().mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /** Standard {@code ContainerEventHandler#mouseReleased} widget dispatch. */
    protected final boolean dispatchWidgetMouseReleased(double mouseX, double mouseY, int button) {
        setDragging(false);
        return getChildAt(mouseX, mouseY)
            .filter(child -> child.mouseReleased(mouseX, mouseY, button))
            .isPresent();
    }

    /**
     * Esc + focused-widget key dispatch, without the inventory-key close or hotbar swapping that
     * container screens add: typing E into a search box must not close the menu.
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
