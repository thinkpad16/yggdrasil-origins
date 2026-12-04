package org.origins_yggdrasil.yggdrasil_origins.visual;

/**
 * How a texture takes the colour a player picked for it in the wardrobe. A texture is already
 * coloured, so multiplying it by the colour would only mix the two and muddy it. Instead every
 * pixel keeps its brightness and takes the colour: a pixel as bright as its surroundings on
 * average becomes exactly the chosen colour, darker ones a darker shade of it, lighter ones fade
 * towards white. The pattern and shading stay; transparency is untouched.
 * <p>
 * A custom skin is measured as a whole ({@link #pixel} with the texture's mean brightness). The
 * standard parts share one sheet, light parts beside dark ones, so each is measured on its own
 * ({@link #pieceBrightness}): whatever it was drawn in, a part takes the picked colour.
 */
public final class SkinRecolour {

    /** Pixels more transparent than this are left out of the brightness a colour is measured by. */
    private static final int SEEN_ALPHA = 16;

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

    /**
     * For every pixel, the mean brightness of the piece it belongs to. A piece is a run of
     * visible pixels that touch side by side, as each box of a model is laid out on its sheet.
     * Transparent pixels get 1. {@code argb}: the pixels row by row, as 0xAARRGGBB.
     */
    public static float[] pieceBrightness(int[] argb, int width, int height) {
        int size = width * height;
        float[] out = new float[size];
        boolean[] done = new boolean[size];
        int[] stack = new int[size];
        int[] members = new int[size];
        for (int start = 0; start < size; start++) {
            if (done[start]) continue;
            if (!seen(argb[start])) {
                done[start] = true;
                out[start] = 1.0F;
                continue;
            }
            int top = 0;
            int count = 0;
            double sum = 0.0D;
            stack[top++] = start;
            done[start] = true;
            while (top > 0) {
                int at = stack[--top];
                members[count++] = at;
                int c = argb[at];
                sum += luma((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF);
                int x = at % width;
                int y = at / width;
                if (x > 0) top = visit(argb, done, stack, top, at - 1);
                if (x < width - 1) top = visit(argb, done, stack, top, at + 1);
                if (y > 0) top = visit(argb, done, stack, top, at - width);
                if (y < height - 1) top = visit(argb, done, stack, top, at + width);
            }
            float mean = (float) (sum / count);
            for (int i = 0; i < count; i++) out[members[i]] = mean;
        }
        return out;
    }

    private static int visit(int[] argb, boolean[] done, int[] stack, int top, int at) {
        if (done[at] || !seen(argb[at])) return top;
        done[at] = true;
        stack[top] = at;
        return top + 1;
    }

    private static boolean seen(int argb) {
        return ((argb >>> 24) & 0xFF) > SEEN_ALPHA;
    }
}
