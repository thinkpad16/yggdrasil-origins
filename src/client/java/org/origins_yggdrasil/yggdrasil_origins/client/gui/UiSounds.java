package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/**
 * Tactile UI sound palette shared across Yggdrasil Origins screens and HUD cues.
 * Keeps every click, equip, camera flip, and cooldown cue quiet, crisp, and consistent.
 */
public final class UiSounds {

    private UiSounds() { }

    private static void play(SoundEvent event, float pitch, float volume) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getSoundManager() == null) return;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }

    /** Subtle navigation click for tabs, filter pills, and breadcrumb switches. */
    public static void tab() {
        play(SoundEvents.UI_BUTTON_CLICK.value(), 1.16f, 0.24f);
    }

    /** Soft selection sound for choosing an origin or path entry in the picker list. */
    public static void select() {
        play(SoundEvents.UI_BUTTON_CLICK.value(), 1.04f, 0.22f);
    }

    /** Crisp tactile snap when equipping an unlocked skin piece or full set. */
    public static void equip() {
        play(SoundEvents.BUNDLE_INSERT, 1.12f, 0.42f);
    }

    /** Regal gilded chord when equipping a Legendary cosmetic piece or full set. */
    public static void equipLegendary() {
        play(SoundEvents.BUNDLE_INSERT, 1.18f, 0.36f);
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.48f, 0.44f);
    }

    /** Soft crystal note when applying a colour palette or tint swatch. */
    public static void swatch() {
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.32f, 0.24f);
    }

    /** Light unequip cue when resetting a slot to Standard or dismissing locked try-ons. */
    public static void resetSlot() {
        play(SoundEvents.BUNDLE_REMOVE_ONE, 1.06f, 0.36f);
    }

    /** Distinct muted click when trying on a locked skin in preview-only mode. */
    public static void locked() {
        play(SoundEvents.WOODEN_BUTTON_CLICK_OFF, 0.78f, 0.28f);
    }

    /** Rewarding confirmation chime when saving a look or completing an action. */
    public static void confirm() {
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.22f, 0.46f);
    }

    /** Slightly lower-pitched click when stepping backwards or closing a panel. */
    public static void back() {
        play(SoundEvents.UI_BUTTON_CLICK.value(), 0.86f, 0.28f);
    }

    /** Delicate mechanical click for 3D preview pose, flip, spin, and camera reset controls. */
    public static void camera() {
        play(SoundEvents.ITEM_FRAME_ROTATE_ITEM, 1.15f, 0.22f);
    }

    /** Gentle combat-friendly ping when a tracked ability cooldown finishes. */
    public static void ready() {
        play(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.38f, 0.18f);
    }
}
