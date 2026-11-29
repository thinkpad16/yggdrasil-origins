package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.Util;

/**
 * A search field in the screen style: its own frame, a crisp 10x10 magnifying lens icon,
 * a subtle Ctrl+F hint pill when unfocused, a clickable pixel-art clear button, and a smooth
 * focus highlight instead of the vanilla grey border.
 */
public class YggSearchBox extends EditBox {

    private float focus = 0f;
    private float clearHover = 0f;
    private long lastFrame = Util.getMillis();

    private Component placeholder;

    private final int frameX;
    private final int frameY;
    private final int frameW;
    private final int frameH;

    /** The coordinates are the frame; the text field sits inside, leaving room for lens and clear button. */
    @SuppressWarnings("this-escape")
    public YggSearchBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x + 21, y + (height - 8) / 2, Math.max(24, width - 39), 8, message);
        this.frameX = x;
        this.frameY = y;
        this.frameW = width;
        this.frameH = height;
        this.setBordered(false);
    }

    /**
     * The form both a query and the text it searches are compared in: lower case, apostrophes
     * dropped. Ukrainian writes one apostrophe three ways (', ’, ʼ) and a keyboard types only one
     * of them, so "здоров'я" never found "здоровʼя"; without them it always does.
     */
    public static String fold(String text) {
        if (text == null || text.isEmpty()) return "";
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        StringBuilder out = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c == '\'' || c == '’' || c == 'ʼ' || c == '`') continue;
            out.append(c);
        }
        return out.toString();
    }

    /** Placeholder for the empty field - drawn by hand, because the vanilla one hides on focus. */
    public void placeholder(Component text) {
        this.placeholder = text;
    }

    /** Whether the point lies on the drawn frame - lens and clear button included, not just the text line. */
    public boolean overFrame(double mouseX, double mouseY) {
        return mouseX >= frameX && mouseX <= frameX + frameW && mouseY >= frameY && mouseY <= frameY + frameH;
    }

    private boolean overClear(double mouseX, double mouseY) {
        if (getValue().isEmpty()) return false;
        int cx = frameX + frameW - 17;
        return mouseX >= cx && mouseX <= frameX + frameW && mouseY >= frameY && mouseY <= frameY + frameH;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && overClear(mouseX, mouseY)) {
            setValue("");
            setFocused(true);
            UiSounds.resetSlot();
            return true;
        }
        if (mouseX >= frameX && mouseX <= frameX + frameW && mouseY >= frameY && mouseY <= frameY + frameH) {
            return super.mouseClicked(
                Mth.clamp(mouseX, getX(), getX() + width - 1),
                Mth.clamp(mouseY, getY(), getY() + height - 1), button);
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private int alpha(int rgb, float a) {
        int value = Mth.clamp((int) (a * 255f), 0, 255);
        return (value << 24) | (rgb & 0xFFFFFF);
    }

    private void frame(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0 + 1, y0, x1 - 1, y0 + 1, color);
        graphics.fill(x0 + 1, y1 - 1, x1 - 1, y1, color);
        graphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, color);
        graphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, color);
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        long now = Util.getMillis();
        float dt = Mth.clamp((now - lastFrame) / 1000f, 0f, 0.1f);
        lastFrame = now;
        focus = Mth.lerp(Math.min(1f, dt * 12f), focus, isFocused() ? 1f : 0f);
        clearHover = Mth.lerp(Math.min(1f, dt * 14f), clearHover, overClear(mouseX, mouseY) ? 1f : 0f);

        int x0 = frameX;
        int y0 = frameY;
        int x1 = frameX + frameW;
        int y1 = frameY + frameH;

        graphics.fill(x0 + 1, y0, x1 - 1, y1, alpha(0x0B0D15, 0.82f + 0.08f * focus));
        graphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, alpha(0x0B0D15, 0.82f + 0.08f * focus));
        graphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, alpha(0x0B0D15, 0.82f + 0.08f * focus));
        if (focus > 0.02f) {
            graphics.fill(x0 + 2, y0 + 1, x1 - 2, y0 + 2, alpha(ClassSelectScreen.RGB_ACCENT2, 0.25f * focus));
        }
        frame(graphics, x0, y0, x1, y1,
            alpha(focus > 0.02f ? ClassSelectScreen.RGB_ACCENT2 : ClassSelectScreen.RGB_EDGE, 0.56f + 0.42f * focus));

        // Larger crisp 10x10 magnifying lens icon
        GuiIcons.searchLens(graphics, x0 + 6, y0 + (frameH - 10) / 2,
            alpha(focus > 0.02f ? ClassSelectScreen.RGB_ACCENT2 : ClassSelectScreen.RGB_DIM, 0.72f + 0.28f * focus));

        var font = Minecraft.getInstance().font;
        if (placeholder != null && getValue().isEmpty()) {
            boolean showHintPill = frameW >= 152 && focus < 0.5f;
            int maxPlaceholderW = width - (showHintPill ? 36 : 2);
            String ph = placeholder.getString();
            if (font.width(ph) > maxPlaceholderW) {
                ph = font.plainSubstrByWidth(ph, Math.max(8, maxPlaceholderW - 6)) + "…";
            }
            graphics.drawString(font, ph,
                getX(), getY(), alpha(ClassSelectScreen.RGB_DIM, 0.48f + 0.18f * focus), false);

            if (showHintPill) {
                float pillA = 1f - focus * 2f;
                if (pillA >= 0.05f) {
                    String hint = "Ctrl+F";
                    int pw = font.width(hint) + 6;
                    int px = x1 - pw - 4;
                    int py = y0 + (frameH - 12) / 2;
                    graphics.fill(px, py, px + pw, py + 12, alpha(ClassSelectScreen.RGB_CARD, 0.80f * pillA));
                    frame(graphics, px, py, px + pw, py + 12, alpha(ClassSelectScreen.RGB_EDGE, 0.75f * pillA));
                    graphics.drawString(font, hint, px + 3, py + 2, alpha(ClassSelectScreen.RGB_DIM, 0.72f * pillA), false);
                }
            }
        }

        super.renderWidget(graphics, mouseX, mouseY, delta);

        // Clickable pixel-art clear button when the query is non-empty
        if (!getValue().isEmpty()) {
            int cx = x1 - 15;
            int cy = y0 + (frameH - 13) / 2;
            if (clearHover > 0.02f) {
                graphics.fill(cx, cy, cx + 13, cy + 13, alpha(ClassSelectScreen.RGB_ACCENT2, 0.24f * clearHover));
            }
            int crossCol = clearHover > 0.02f ? ClassSelectScreen.RGB_TEXT : ClassSelectScreen.RGB_DIM;
            GuiIcons.closeX(graphics, cx + 2, cy + 2, alpha(crossCol, 0.78f + 0.22f * clearHover));
        }
    }
}
