package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.origins_yggdrasil.yggdrasil_origins.visual.Hsv;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

/**
 * The wardrobe's palette: three sliders, hue, saturation and brightness, that together reach
 * every colour. Each bar shows what its slider would give with the other two as they stand.
 * The screen paints the chosen colour; this only keeps the sliders and draws them.
 */
final class HsvPicker {

    private static final int HUE = 0;
    private static final int SATURATION = 1;
    private static final int BRIGHTNESS = 2;
    private static final Component[] LABELS = {
        Component.translatable("gui.yggdrasil_origins.customise.palette.hue"),
        Component.translatable("gui.yggdrasil_origins.customise.palette.saturation"),
        Component.translatable("gui.yggdrasil_origins.customise.palette.brightness")};
    private static final int RGB_FRAME = 0x2E3344;
    private static final int RGB_HANDLE_EDGE = 0x0C0E18;

    private float hue = 0.0F;
    private float saturation = 0.7F;
    private float brightness = 0.9F;
    /** The colour the sliders were last set to or from; another one means it changed elsewhere. */
    private int follows = Integer.MIN_VALUE;
    private int dragging = -1;

    private int barX;
    private int barW;
    private int barH;
    private final int[] barY = new int[3];
    private int bars;

    /** The colour the sliders give now, 0xRRGGBB. */
    int rgb() {
        return Hsv.toRgb(hue, saturation, brightness);
    }

    boolean dragging() {
        return dragging >= 0;
    }

    /**
     * Moves the sliders to {@code tint} when it was changed elsewhere: undo, a preset, the
     * origin's own colours or another tab. With no colour they stay where they were; a grey keeps
     * the hue and black keeps the saturation, so the next pull starts from where it was left.
     */
    void follow(int tint) {
        if (dragging >= 0 || tint == follows) return;
        follows = tint;
        if (tint == VisualStyle.NO_TINT) return;
        float[] hsv = Hsv.fromRgb(tint);
        if (hsv[1] > 0.0F && hsv[2] > 0.0F) hue = hsv[0];
        if (hsv[2] > 0.0F) saturation = hsv[1];
        brightness = hsv[2];
    }

    /**
     * Draws the three sliders from {@code y} down, each with its name in front, those that fit
     * above {@code bottom}. Returns the y under them.
     */
    int render(GuiGraphics graphics, Font font, int x, int y, int w, int bottom,
               float alpha, int labelRgb, int mouseX, int mouseY) {
        int labelW = 0;
        for (Component label : LABELS) labelW = Math.max(labelW, font.width(label));
        labelW += 6;
        barX = x + labelW;
        barW = Math.max(24, w - labelW - 3);
        int row = Mth.clamp((bottom - y) / 3, 11, 15);
        barH = row - 5;
        bars = 0;
        for (int i = 0; i < 3; i++) {
            int top = y + i * row + 2;
            if (top + barH + 2 > bottom) break;
            barY[i] = top;
            bars++;
            graphics.drawString(font, LABELS[i], x, top + (barH - 8) / 2 + 1, argb(labelRgb, alpha), false);
            for (int px = 0; px < barW; px++) {
                float at = px / (float) (barW - 1);
                int colour = switch (i) {
                    case HUE -> Hsv.toRgb(at, 1.0F, 1.0F);
                    case SATURATION -> Hsv.toRgb(hue, at, brightness);
                    default -> Hsv.toRgb(hue, saturation, at);
                };
                graphics.fill(barX + px, top, barX + px + 1, top + barH, argb(colour, alpha));
            }
            boolean over = dragging == i || dragging < 0 && onBar(i, mouseX, mouseY);
            graphics.renderOutline(barX - 1, top - 1, barW + 2, barH + 2, argb(over ? 0x9AA0B4 : RGB_FRAME, alpha));
            int hx = barX + Math.round(valueOf(i) * (barW - 1));
            graphics.fill(hx - 2, top - 2, hx + 3, top + barH + 2, argb(RGB_HANDLE_EDGE, alpha));
            graphics.fill(hx - 1, top - 1, hx + 2, top + barH + 1, argb(0xFFFFFF, alpha));
            graphics.fill(hx, top, hx + 1, top + barH, argb(rgb(), alpha));
        }
        return y + row * 3;
    }

    /** Takes hold of the slider under the mouse and moves it there; false when no slider is. */
    boolean press(double mouseX, double mouseY) {
        for (int i = 0; i < bars; i++) {
            if (onBar(i, mouseX, mouseY)) {
                dragging = i;
                drag(mouseX);
                return true;
            }
        }
        return false;
    }

    /** Moves the slider being held to the mouse. */
    void drag(double mouseX) {
        float at = Mth.clamp((float) ((mouseX - barX) / Math.max(1, barW - 1)), 0.0F, 1.0F);
        switch (dragging) {
            case HUE -> hue = at;
            case SATURATION -> saturation = at;
            case BRIGHTNESS -> brightness = at;
            default -> {
                return;
            }
        }
        follows = rgb();
    }

    void release() {
        dragging = -1;
    }

    /** Not drawn this frame: no slider can be pressed until it is drawn again. */
    void hide() {
        bars = 0;
        dragging = -1;
    }

    private boolean onBar(int i, double mouseX, double mouseY) {
        return i < bars && mouseX >= barX - 3 && mouseX <= barX + barW + 2
            && mouseY >= barY[i] - 2 && mouseY <= barY[i] + barH + 2;
    }

    private float valueOf(int i) {
        return switch (i) {
            case HUE -> hue;
            case SATURATION -> saturation;
            default -> brightness;
        };
    }

    private static int argb(int rgb, float alpha) {
        return (Mth.clamp(Math.round(alpha * 255.0F), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }
}
