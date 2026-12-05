package org.origins_yggdrasil.yggdrasil_origins.visual;

/**
 * Colours as hue, saturation and value, for the palette in the wardrobe: three sliders that can
 * reach every 0xRRGGBB colour. A colour turned into HSV and back is the same colour again.
 */
public final class Hsv {

    private static final float EPSILON = 1.0E-6F;

    private Hsv() {
    }

    /**
     * The colour 0xRRGGBB for {@code hue} (a full turn is 1, so 1 is red again, like 0),
     * {@code saturation} and {@code value}, each from 0 to 1.
     */
    public static int toRgb(float hue, float saturation, float value) {
        float h = (hue - (float) Math.floor(hue)) * 6.0F;
        float s = clamp(saturation);
        float v = clamp(value);
        int sector = Math.min(5, (int) h);
        float f = h - sector;
        float p = v * (1.0F - s);
        float q = v * (1.0F - f * s);
        float t = v * (1.0F - (1.0F - f) * s);
        return switch (sector) {
            case 0 -> pack(v, t, p);
            case 1 -> pack(q, v, p);
            case 2 -> pack(p, v, t);
            case 3 -> pack(p, q, v);
            case 4 -> pack(t, p, v);
            default -> pack(v, p, q);
        };
    }

    /**
     * Hue, saturation and value of 0xRRGGBB, each from 0 to 1. A grey has no hue and black no
     * saturation either: both come back as 0 there.
     */
    public static float[] fromRgb(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float hue;
        if (delta < EPSILON) hue = 0.0F;
        else if (max == r) hue = (g - b) / delta;
        else if (max == g) hue = (b - r) / delta + 2.0F;
        else hue = (r - g) / delta + 4.0F;
        hue /= 6.0F;
        if (hue < 0.0F) hue += 1.0F;
        float saturation = max < EPSILON ? 0.0F : delta / max;
        return new float[] {hue, saturation, max};
    }

    private static int pack(float r, float g, float b) {
        return (channel(r) << 16) | (channel(g) << 8) | channel(b);
    }

    private static int channel(float c) {
        return Math.round(clamp(c) * 255.0F);
    }

    private static float clamp(float c) {
        return c < 0.0F ? 0.0F : Math.min(c, 1.0F);
    }
}
