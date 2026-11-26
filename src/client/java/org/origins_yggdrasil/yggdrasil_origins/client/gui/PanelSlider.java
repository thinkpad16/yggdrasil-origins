package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/**
 * A slider in the picker's own style: a rounded dark track, smooth hover warmth, an optional
 * default-value center tick, a filled accent bar with a bright handle, scroll-wheel nudging,
 * and right-click-to-reset back to default.
 */
public final class PanelSlider extends AbstractWidget {

    private static final int TRACK = 0x141824;
    private static final int TRACK_EDGE = 0x2E3547;
    private static final int TEXT = 0xF2F3F7;

    private final float min;
    private final float max;
    private final float step;
    private final float defaultValue;
    private final int accent;
    private final java.util.function.Consumer<Float> onChange;
    private final java.util.function.Function<Float, Component> label;
    private float value;

    private float warmth = 0f;
    private long lastFrame = Util.getMillis();

    public PanelSlider(int x, int y, int width, int height, float min, float max, float step,
                       float value, int accent,
                       java.util.function.Function<Float, Component> label,
                       java.util.function.Consumer<Float> onChange) {
        this(x, y, width, height, min, max, step, value, Float.NaN, accent, label, onChange);
    }

    public PanelSlider(int x, int y, int width, int height, float min, float max, float step,
                       float value, float defaultValue, int accent,
                       java.util.function.Function<Float, Component> label,
                       java.util.function.Consumer<Float> onChange) {
        super(x, y, width, height, Component.empty());
        this.min = min;
        this.max = max;
        this.step = step;
        this.defaultValue = defaultValue;
        this.accent = accent;
        this.label = label;
        this.onChange = onChange;
        this.value = Mth.clamp(value, min, max);
        setMessage(label.apply(this.value));
    }

    private void set(float raw, boolean notify) {
        float snapped = min + Math.round((Mth.clamp(raw, min, max) - min) / step) * step;
        snapped = Mth.clamp(snapped, min, max);
        if (Math.abs(snapped - value) < 1e-5f) return;
        value = snapped;
        setMessage(label.apply(value));
        if (notify) onChange.accept(value);
    }

    private void fromMouse(double mouseX) {
        set(min + (float) ((mouseX - getX() - 2) / Math.max(1, width - 4)) * (max - min), true);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (active && visible && button == 1 && !Float.isNaN(defaultValue)
                && isMouseOver(mouseX, mouseY)) {
            set(defaultValue, true);
            Minecraft.getInstance().getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    SoundEvents.UI_BUTTON_CLICK.value(), 1.15f, 0.35f));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (active && visible && isMouseOver(mouseX, mouseY) && deltaY != 0.0) {
            set(value + (float) Math.signum(deltaY) * step, true);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        fromMouse(mouseX);
    }

    @Override
    protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
        fromMouse(mouseX);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT) {
            set(value - step, true);
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT) {
            set(value + step, true);
            return true;
        }
        return false;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float dt = Mth.clamp((now - lastFrame) / 1000f, 0f, 0.1f);
        lastFrame = now;
        warmth = Mth.lerp(Math.min(1f, dt * 14f), warmth, isHoveredOrFocused() ? 1f : 0f);

        int x = getX();
        int y = getY();
        int right = x + width;
        int bottom = y + height;

        // Rounded track backdrop
        int bg = PanelButton.blend(TRACK, 0x1D2233, warmth * 0.65f);
        graphics.fill(x + 1, y, right - 1, bottom, 0xFF000000 | bg);
        graphics.fill(x, y + 1, x + 1, bottom - 1, 0xFF000000 | bg);
        graphics.fill(right - 1, y + 1, right, bottom - 1, 0xFF000000 | bg);

        int edge = PanelButton.blend(TRACK_EDGE, accent, 0.15f + 0.85f * warmth);
        graphics.fill(x + 1, y, right - 1, y + 1, 0xFF000000 | edge);
        graphics.fill(x + 1, bottom - 1, right - 1, bottom, 0xFF000000 | edge);
        graphics.fill(x, y + 1, x + 1, bottom - 1, 0xFF000000 | edge);
        graphics.fill(right - 1, y + 1, right, bottom - 1, 0xFF000000 | edge);

        // Optional default-value tick marker (right-click resets to this tick)
        if (!Float.isNaN(defaultValue) && max > min && defaultValue > min && defaultValue < max) {
            float defAlong = (defaultValue - min) / (max - min);
            int tx = x + 2 + Math.round((width - 4) * defAlong);
            graphics.fill(tx, y + 2, tx + 1, bottom - 2, 0x66FFFFFF);
        }

        float along = max > min ? (value - min) / (max - min) : 0.0F;
        int filled = Math.round((width - 4) * along);
        if (filled > 0) {
            int fillCol = PanelButton.blend(TRACK, accent, 0.28f + 0.14f * warmth);
            graphics.fill(x + 2, y + 2, x + 2 + filled, bottom - 2, 0xFF000000 | fillCol);
            graphics.fill(x + 2, y + 2, x + 2 + filled, y + 3,
                0xFF000000 | PanelButton.blend(fillCol, accent, 0.45f));
        }

        // Crisp glowing thumb bar
        int handle = Mth.clamp(x + 2 + filled - 1, x + 2, right - 5);
        int handleCol = PanelButton.blend(accent, 0xFFFFFF, 0.25f * warmth);
        graphics.fill(handle, y + 1, handle + 3, bottom - 1, 0xFF000000 | handleCol);

        var font = Minecraft.getInstance().font;
        graphics.drawString(font, getMessage(),
            x + (width - font.width(getMessage())) / 2, y + (height - 8) / 2,
            0xFF000000 | TEXT, true);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, getMessage());
    }
}
