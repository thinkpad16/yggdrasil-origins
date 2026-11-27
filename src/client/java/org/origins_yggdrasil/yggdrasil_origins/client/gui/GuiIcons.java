package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Crisp pixel-art GUI icons drawn directly via {@link GuiGraphics#fill} so every button,
 * category slot, badge, and HUD pill renders sharply at any GUI scale without relying on
 * missing or inconsistently aligned Unicode glyphs.
 */
public final class GuiIcons {

    private GuiIcons() { }

    /** Draws any icon scaled cleanly around {@code (x, y)}. */
    public static void drawScaled(GuiGraphics g, int x, int y, float scale,
                                  YggButton.IconPainter icon, int color) {
        if (Math.abs(scale - 1.0f) < 0.001f) {
            icon.paint(g, x, y, color);
            return;
        }
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0f);
        pose.scale(scale, scale, 1f);
        icon.paint(g, 0, 0, color);
        pose.popPose();
    }

    private static int dim(int color) {
        int a = color & 0xFF000000;
        int r = ((color >> 16) & 0xFF) * 3 / 4;
        int g = ((color >> 8) & 0xFF) * 3 / 4;
        int b = (color & 0xFF) * 3 / 4;
        return a | (r << 16) | (g << 8) | b;
    }

    private static int bright(int color) {
        int a = color & 0xFF000000;
        int r = Math.min(255, ((color >> 16) & 0xFF) + 52);
        int g = Math.min(255, ((color >> 8) & 0xFF) + 52);
        int b = Math.min(255, (color & 0xFF) + 52);
        return a | (r << 16) | (g << 8) | b;
    }

    private static int cutout(int color) {
        return (color & 0xFF000000) | 0x11131C;
    }

    // ---------------------------------------------------------------- utility icons (10-12px)

    /** Two opposing shuffle arrows (11x11). */
    public static void shuffle(GuiGraphics g, int x, int y, int color) {
        // Top arrow pointing right
        g.fill(x, y + 2, x + 9, y + 4, color);
        g.fill(x + 6, y, x + 8, y + 2, color);
        g.fill(x + 8, y + 1, x + 10, y + 5, color);
        g.fill(x + 6, y + 4, x + 8, y + 6, color);

        // Bottom arrow pointing left
        g.fill(x + 2, y + 7, x + 11, y + 9, color);
        g.fill(x + 3, y + 5, x + 5, y + 7, color);
        g.fill(x + 1, y + 6, x + 3, y + 10, color);
        g.fill(x + 3, y + 9, x + 5, y + 11, color);
    }

    /** Crisp padlock icon (11x12). */
    public static void lock(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int hole = cutout(color);
        // Shackle arch
        g.fill(x + 3, y, x + 8, y + 2, color);
        g.fill(x + 2, y + 1, x + 4, y + 5, color);
        g.fill(x + 7, y + 1, x + 9, y + 5, color);
        // Body
        g.fill(x + 1, y + 5, x + 10, y + 12, color);
        g.fill(x, y + 6, x + 11, y + 11, color);
        g.fill(x + 2, y + 5, x + 9, y + 6, hi);
        // Keyhole
        g.fill(x + 5, y + 7, x + 6, y + 10, hole);
        g.fill(x + 4, y + 7, x + 7, y + 9, hole);
    }

    /** Crisp bold checkmark (11x11). */
    public static void check(GuiGraphics g, int x, int y, int color) {
        g.fill(x, y + 5, x + 2, y + 7, color);
        g.fill(x + 1, y + 6, x + 3, y + 8, color);
        g.fill(x + 2, y + 7, x + 4, y + 9, color);
        g.fill(x + 3, y + 8, x + 5, y + 10, color);
        g.fill(x + 4, y + 7, x + 6, y + 9, color);
        g.fill(x + 5, y + 6, x + 7, y + 8, color);
        g.fill(x + 6, y + 5, x + 8, y + 7, color);
        g.fill(x + 7, y + 4, x + 9, y + 6, color);
        g.fill(x + 8, y + 3, x + 10, y + 5, color);
        g.fill(x + 9, y + 2, x + 11, y + 4, color);
    }

    /** Four-point radiant sparkle icon (11x11) for glowing skins and effects. */
    public static void sparkle(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        g.fill(x + 5, y, x + 6, y + 11, color);
        g.fill(x, y + 5, x + 11, y + 6, color);
        g.fill(x + 4, y + 2, x + 7, y + 9, color);
        g.fill(x + 2, y + 4, x + 9, y + 7, color);
        g.fill(x + 4, y + 4, x + 7, y + 7, hi);
    }

    /** Radiant mythic crown icon (11x9) for Legendary cosmetic sets. */
    public static void rarityCrown(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        // Three crown peaks with bright jewel tips
        g.fill(x + 1, y + 1, x + 3, y + 6, color);
        g.fill(x + 1, y + 1, x + 2, y + 2, hi);
        g.fill(x + 4, y, x + 7, y + 6, color);
        g.fill(x + 5, y, x + 6, y + 2, hi);
        g.fill(x + 8, y + 1, x + 10, y + 6, color);
        g.fill(x + 9, y + 1, x + 10, y + 2, hi);
        // Solid gilded base band
        g.fill(x + 1, y + 5, x + 10, y + 8, color);
        g.fill(x + 1, y + 8, x + 10, y + 9, shade);
        // Center gem gleam
        g.fill(x + 5, y + 6, x + 6, y + 7, hi);
    }

    /** Magnifying lens icon (10x10) for search fields. */
    public static void searchLens(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        // Rim
        g.fill(x + 2, y, x + 6, y + 1, color);
        g.fill(x + 2, y + 6, x + 6, y + 7, color);
        g.fill(x, y + 2, x + 1, y + 5, color);
        g.fill(x + 6, y + 2, x + 7, y + 5, color);
        g.fill(x + 1, y + 1, x + 2, y + 2, color);
        g.fill(x + 5, y + 1, x + 6, y + 2, color);
        g.fill(x + 1, y + 5, x + 2, y + 6, color);
        g.fill(x + 5, y + 5, x + 6, y + 6, color);
        // Subtle glint inside lens
        g.fill(x + 2, y + 2, x + 3, y + 3, hi);
        // Handle
        g.fill(x + 6, y + 6, x + 8, y + 8, color);
        g.fill(x + 7, y + 7, x + 9, y + 9, color);
        g.fill(x + 8, y + 8, x + 10, y + 10, color);
    }

    /** Close X icon (9x9). */
    public static void closeX(GuiGraphics g, int x, int y, int color) {
        for (int i = 0; i < 8; i++) {
            g.fill(x + i, y + i, x + i + 2, y + i + 1, color);
            g.fill(x + 7 - i, y + i, x + 9 - i, y + i + 1, color);
        }
    }

    /** Undo curved arrow icon (11x10). */
    public static void undo(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 2, y + 2, x + 9, y + 4, color);
        g.fill(x + 8, y + 3, x + 10, y + 8, color);
        g.fill(x + 4, y + 7, x + 9, y + 9, color);
        // Arrowhead left
        g.fill(x + 1, y + 2, x + 3, y + 4, color);
        g.fill(x + 2, y + 1, x + 4, y + 2, color);
        g.fill(x + 3, y, x + 5, y + 1, color);
        g.fill(x + 2, y + 4, x + 4, y + 5, color);
        g.fill(x + 3, y + 5, x + 5, y + 6, color);
    }

    /** Open encyclopedia book icon (11x11). */
    public static void book(GuiGraphics g, int x, int y, int color) {
        int shade = dim(color);
        g.fill(x, y + 2, x + 5, y + 9, color);
        g.fill(x + 6, y + 2, x + 11, y + 9, color);
        g.fill(x + 1, y + 1, x + 5, y + 2, color);
        g.fill(x + 6, y + 1, x + 10, y + 2, color);
        g.fill(x + 5, y + 2, x + 6, y + 10, shade);
        // Page lines
        int cut = cutout(color);
        g.fill(x + 1, y + 4, x + 4, y + 5, cut);
        g.fill(x + 1, y + 6, x + 4, y + 7, cut);
        g.fill(x + 7, y + 4, x + 10, y + 5, cut);
        g.fill(x + 7, y + 6, x + 10, y + 7, cut);
    }

    /** Wardrobe / heraldic tunic icon (11x11). */
    public static void wardrobe(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        // Collar / shoulders
        g.fill(x + 2, y + 1, x + 9, y + 3, color);
        g.fill(x, y + 2, x + 3, y + 6, color);
        g.fill(x + 8, y + 2, x + 11, y + 6, color);
        // Torso
        g.fill(x + 2, y + 3, x + 9, y + 10, color);
        // Collar notch & center trim
        g.fill(x + 4, y + 1, x + 7, y + 3, cutout(color));
        g.fill(x + 5, y + 4, x + 6, y + 9, hi);
    }

    /** Eye icon (11x11) for toggling 3D looks. */
    public static void eye(GuiGraphics g, int x, int y, int color) {
        int cut = cutout(color);
        int hi = bright(color);
        g.fill(x + 3, y + 2, x + 8, y + 3, color);
        g.fill(x + 1, y + 3, x + 10, y + 4, color);
        g.fill(x, y + 4, x + 11, y + 7, color);
        g.fill(x + 1, y + 7, x + 10, y + 8, color);
        g.fill(x + 3, y + 8, x + 8, y + 9, color);
        g.fill(x + 4, y + 4, x + 7, y + 7, cut);
        g.fill(x + 5, y + 5, x + 6, y + 6, hi);
    }

    /** Stacked HUD bars icon (11x11) for toggling ability bars. */
    public static void hud(GuiGraphics g, int x, int y, int color) {
        int shade = dim(color);
        g.fill(x, y + 1, x + 11, y + 4, shade);
        g.fill(x, y + 1, x + 8, y + 4, color);
        g.fill(x, y + 6, x + 11, y + 9, shade);
        g.fill(x, y + 6, x + 5, y + 9, color);
    }

    // ---------------------------------------------------------------- status & ability badges (9x9)

    /** Crisp plus icon (9x9) for buffs/gains. */
    public static void badgeGain(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 3, y + 1, x + 6, y + 8, color);
        g.fill(x + 1, y + 3, x + 8, y + 6, color);
        g.fill(x + 4, y + 2, x + 5, y + 7, bright(color));
    }

    /** Crisp minus icon (9x9) for costs/drawbacks. */
    public static void badgeCost(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y + 3, x + 8, y + 6, color);
        g.fill(x + 2, y + 4, x + 7, y + 5, bright(color));
    }

    /** Crisp exclamation warning badge (9x9) for active negative HUD marks. */
    public static void badgeWarn(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 3, y + 1, x + 6, y + 5, color);
        g.fill(x + 4, y + 1, x + 5, y + 6, bright(color));
        g.fill(x + 3, y + 7, x + 6, y + 9, color);
    }

    /** Crisp diamond balance icon (9x9) for mixed/conditional traits. */
    public static void badgeMixed(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 4, y + 1, x + 5, y + 8, color);
        g.fill(x + 3, y + 2, x + 6, y + 7, color);
        g.fill(x + 2, y + 3, x + 7, y + 6, color);
        g.fill(x + 1, y + 4, x + 8, y + 5, color);
        g.fill(x + 4, y + 3, x + 5, y + 6, bright(color));
    }

    // ---------------------------------------------------------------- studio mini-control icons (7x7)

    /** Left arrow (7x7). */
    public static void arrowLeft(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 4, y, x + 5, y + 7, color);
        g.fill(x + 3, y + 1, x + 4, y + 6, color);
        g.fill(x + 2, y + 2, x + 3, y + 5, color);
        g.fill(x + 1, y + 3, x + 2, y + 4, color);
    }

    /** Right arrow (7x7). */
    public static void arrowRight(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 2, y, x + 3, y + 7, color);
        g.fill(x + 3, y + 1, x + 4, y + 6, color);
        g.fill(x + 4, y + 2, x + 5, y + 5, color);
        g.fill(x + 5, y + 3, x + 6, y + 4, color);
    }

    /** Play triangle (7x7). */
    public static void play(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y, x + 2, y + 7, color);
        g.fill(x + 2, y + 1, x + 4, y + 6, color);
        g.fill(x + 4, y + 2, x + 5, y + 5, color);
        g.fill(x + 5, y + 3, x + 6, y + 4, color);
    }

    /** Pause bars (7x7). */
    public static void pause(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y, x + 3, y + 7, color);
        g.fill(x + 4, y, x + 6, y + 7, color);
    }

    /** Orbit reset loop (7x7). */
    public static void resetOrbit(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y, x + 5, y + 1, color);
        g.fill(x + 5, y + 1, x + 6, y + 5, color);
        g.fill(x + 2, y + 5, x + 5, y + 6, color);
        g.fill(x + 1, y + 4, x + 2, y + 5, color);
        // Arrowhead at top-left
        g.fill(x, y + 1, x + 3, y + 2, color);
        g.fill(x + 1, y + 2, x + 2, y + 3, color);
    }

    /** Opposing 180-degree front/back flip arrows (7x7). */
    public static void flipView(GuiGraphics g, int x, int y, int color) {
        // Upper arrow pointing right
        g.fill(x + 1, y + 1, x + 6, y + 2, color);
        g.fill(x + 4, y, x + 5, y + 3, color);
        g.fill(x + 5, y + 1, x + 7, y + 2, color);
        // Lower arrow pointing left
        g.fill(x + 1, y + 5, x + 6, y + 6, color);
        g.fill(x + 2, y + 4, x + 3, y + 7, color);
        g.fill(x, y + 5, x + 2, y + 6, color);
    }

    // ---------------------------------------------------------------- Dota-style category icons (16x16)

    /** Full Sets category icon (16x16): crowned hero bust with cloak flare. */
    public static void slotFullSets(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        // Radiant crown / crest
        g.fill(x + 4, y + 1, x + 12, y + 2, hi);
        g.fill(x + 4, y, x + 5, y + 2, hi);
        g.fill(x + 7, y, x + 9, y + 2, hi);
        g.fill(x + 11, y, x + 12, y + 2, hi);
        // Head
        g.fill(x + 6, y + 3, x + 10, y + 7, color);
        g.fill(x + 7, y + 4, x + 9, y + 5, hi);
        // Shoulders & mantle
        g.fill(x + 2, y + 8, x + 14, y + 10, color);
        g.fill(x + 3, y + 7, x + 13, y + 9, hi);
        g.fill(x + 4, y + 10, x + 12, y + 13, color);
        // Cloak hem / legs
        g.fill(x + 2, y + 13, x + 6, y + 16, shade);
        g.fill(x + 10, y + 13, x + 14, y + 16, shade);
        g.fill(x + 6, y + 12, x + 10, y + 14, shade);
    }

    /** Head category icon (16x16): horned helm crest with glowing visor slit. */
    public static void slotHead(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        int cut = cutout(color);
        // Curved twin horns
        g.fill(x + 1, y, x + 3, y + 3, hi);
        g.fill(x + 2, y + 2, x + 4, y + 5, color);
        g.fill(x + 3, y + 4, x + 5, y + 6, color);

        g.fill(x + 13, y, x + 15, y + 3, hi);
        g.fill(x + 12, y + 2, x + 14, y + 5, color);
        g.fill(x + 11, y + 4, x + 13, y + 6, color);

        // Helmet dome & crown ridge
        g.fill(x + 5, y + 4, x + 11, y + 6, hi);
        g.fill(x + 4, y + 6, x + 12, y + 13, color);
        g.fill(x + 5, y + 13, x + 11, y + 15, shade);
        // Visor slit & glowing eyes
        g.fill(x + 5, y + 8, x + 11, y + 11, cut);
        g.fill(x + 6, y + 9, x + 7, y + 10, hi);
        g.fill(x + 9, y + 9, x + 10, y + 10, hi);
        // Nose guard
        g.fill(x + 7, y + 8, x + 9, y + 12, color);
    }

    /** Body (Front) / Torso category icon (16x16): sculpted breastplate cuirass with chest emblem. */
    public static void slotTorso(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        int cut = cutout(color);
        // Collar shoulders
        g.fill(x + 2, y + 1, x + 6, y + 4, hi);
        g.fill(x + 10, y + 1, x + 14, y + 4, hi);
        g.fill(x + 1, y + 3, x + 15, y + 6, color);
        // Neckline cutout
        g.fill(x + 6, y + 1, x + 10, y + 4, cut);
        // Sculpted breastplate chest & tapered waist
        g.fill(x + 2, y + 6, x + 14, y + 11, color);
        g.fill(x + 3, y + 11, x + 13, y + 14, shade);
        g.fill(x + 4, y + 14, x + 12, y + 15, shade);
        // Center ridge & emblem diamond
        g.fill(x + 7, y + 5, x + 9, y + 13, hi);
        g.fill(x + 6, y + 6, x + 10, y + 9, hi);
        g.fill(x + 7, y + 7, x + 9, y + 8, cut);
    }

    /** Back category icon (16x16): sweeping twin wings with central clasp. */
    public static void slotBack(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        // Left wing
        g.fill(x, y + 1, x + 4, y + 3, hi);
        g.fill(x + 1, y + 3, x + 6, y + 6, color);
        g.fill(x + 2, y + 6, x + 6, y + 10, color);
        g.fill(x + 3, y + 10, x + 6, y + 13, shade);
        g.fill(x + 1, y + 9, x + 3, y + 12, shade);
        // Right wing
        g.fill(x + 12, y + 1, x + 16, y + 3, hi);
        g.fill(x + 10, y + 3, x + 15, y + 6, color);
        g.fill(x + 10, y + 6, x + 14, y + 10, color);
        g.fill(x + 10, y + 10, x + 13, y + 13, shade);
        g.fill(x + 13, y + 9, x + 15, y + 12, shade);
        // Central spinal clasp
        g.fill(x + 7, y + 4, x + 9, y + 15, hi);
        g.fill(x + 6, y + 5, x + 10, y + 8, color);
    }

    /** Right Arm category icon (16x16): right-facing armoured gauntlet with outer flare on left edge. */
    public static void slotRightArm(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        // Outer shoulder pauldron flare (viewer left = player right arm)
        g.fill(x + 1, y + 1, x + 9, y + 4, hi);
        g.fill(x + 2, y + 4, x + 10, y + 6, color);
        // Forearm vambrace + outer ridge
        g.fill(x + 3, y + 6, x + 11, y + 11, color);
        g.fill(x + 2, y + 7, x + 4, y + 11, hi);
        // Fist & thumb pointing inward-right
        g.fill(x + 4, y + 11, x + 11, y + 15, shade);
        g.fill(x + 11, y + 10, x + 13, y + 13, hi);
        // Subtle "R" chevron cue at top-right
        g.fill(x + 12, y + 2, x + 15, y + 3, hi);
        g.fill(x + 12, y + 2, x + 13, y + 6, hi);
        g.fill(x + 14, y + 3, x + 15, y + 5, color);
    }

    /** Left Arm category icon (16x16): left-facing armoured vambrace/gauntlet with outer flare on right edge. */
    public static void slotLeftArm(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        // Outer shoulder pauldron flare (viewer right = player left arm)
        g.fill(x + 7, y + 1, x + 15, y + 4, hi);
        g.fill(x + 6, y + 4, x + 14, y + 6, color);
        // Forearm vambrace + outer ridge
        g.fill(x + 5, y + 6, x + 13, y + 11, color);
        g.fill(x + 12, y + 7, x + 14, y + 11, hi);
        // Fist & thumb pointing inward-left
        g.fill(x + 5, y + 11, x + 12, y + 15, shade);
        g.fill(x + 3, y + 10, x + 5, y + 13, hi);
        // Subtle "L" cue at top-left
        g.fill(x + 1, y + 2, x + 2, y + 6, hi);
        g.fill(x + 1, y + 5, x + 4, y + 6, hi);
    }

    /** Colours category icon (16x16): vibrant 2x2 beveled swatch palette. */
    public static void slotColours(GuiGraphics g, int x, int y, int color) {
        int a = color & 0xFF000000;
        // Outer subtle tile shadows + 4 chromatic swatches
        g.fill(x + 1, y + 1, x + 7, y + 7, a | 0xF2807E);
        g.fill(x + 2, y + 2, x + 6, y + 3, a | 0xFFAEAC);

        g.fill(x + 9, y + 1, x + 15, y + 7, a | 0xFFD479);
        g.fill(x + 10, y + 2, x + 14, y + 3, a | 0xFFECB5);

        g.fill(x + 1, y + 9, x + 7, y + 15, a | 0x7FD1FF);
        g.fill(x + 2, y + 10, x + 6, y + 11, a | 0xB8E6FF);

        g.fill(x + 9, y + 9, x + 15, y + 15, a | 0xC9A7FF);
        g.fill(x + 10, y + 10, x + 14, y + 11, a | 0xE2D0FF);

        // Center prism diamond
        g.fill(x + 6, y + 7, x + 10, y + 9, color);
        g.fill(x + 7, y + 6, x + 9, y + 10, bright(color));
    }

    /** Whole-Only indivisible set crest icon (10x10): sealed diamond-shield lock. */
    public static void wholeSet(GuiGraphics g, int x, int y, int color) {
        int hi = bright(color);
        int shade = dim(color);
        // Shield crest outline
        g.fill(x + 2, y, x + 8, y + 1, hi);
        g.fill(x + 1, y + 1, x + 9, y + 5, color);
        g.fill(x + 2, y + 5, x + 8, y + 7, color);
        g.fill(x + 3, y + 7, x + 7, y + 9, shade);
        g.fill(x + 4, y + 9, x + 6, y + 10, shade);
        // Inner specular keyhole / seal
        int core = (color & 0xFF000000) | 0x10121C;
        g.fill(x + 4, y + 2, x + 6, y + 5, core);
        g.fill(x + 3, y + 3, x + 7, y + 4, core);
        g.fill(x + 4, y + 6, x + 6, y + 7, hi);
    }
}
