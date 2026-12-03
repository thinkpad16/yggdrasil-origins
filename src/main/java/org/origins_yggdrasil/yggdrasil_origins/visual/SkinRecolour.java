package org.origins_yggdrasil.yggdrasil_origins.visual;

/**
 * How a custom skin takes the colour a player picked for it in the wardrobe. A skin's texture is
 * already coloured, so multiplying it by the colour (as standard parts are tinted) would only
 * muddy it. Instead every pixel keeps its brightness and takes the hue: a pixel as bright as the
 * texture on average becomes exactly the chosen colour, darker ones a darker shade of it, lighter
 * ones fade towards white. The pattern and shading stay; transparency is untouched.
 */
public final class SkinRecolour {

    private SkinRecolour() {
    }

    /** Perceived brightness of a colour, 0 to 1. */
    public static float luma(int r, int g, int b) {
        return (0.299F * r + 0.587F * g + 0.114F * b) / 255.0F;
    }

    /**
     * The pixel {@code rgb} (0xRRGGBB) in the colour {@code tint} (0xRRGGBB), for a texture whose
     * visible pixels average {@code meanLuma} in brightness.
     */
    public static int pixel(int rgb, int tint, float meanLuma) {
        float brightness = luma((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF)
            / Math.max(0.05F, meanLuma);
        return (channel((tint >> 16) & 0xFF, brightness) << 16)
            | (channel((tint >> 8) & 0xFF, brightness) << 8)
            | channel(tint & 0xFF, brightness);
    }

    private static int channel(int tint, float brightness) {
        float out = brightness <= 1.0F
            ? tint * brightness
            : tint + (255 - tint) * Math.min(1.0F, brightness - 1.0F) * 0.75F;
        return Math.max(0, Math.min(255, Math.round(out)));
    }
}
