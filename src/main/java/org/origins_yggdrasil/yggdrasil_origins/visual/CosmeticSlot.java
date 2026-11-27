package org.origins_yggdrasil.yggdrasil_origins.visual;

import java.util.Locale;

/**
 * Granular Dota-style cosmetic equipment slots supported across player loadouts,
 * 3D Blockbench models, persistent storage, and the Customisation Wardrobe.
 * <p>
 * Unlocking a Full Set automatically unlocks every slot piece belonging to that set,
 * allowing players to freely mix Head, Body Front, Back, Right Arm, and Left Arm pieces
 * across any of their unlocked sets.
 */
public enum CosmeticSlot {

    HEAD("head", "_head", VisualPart.Anchor.HEAD, "", 24.0F),
    TORSO("torso", "_torso", VisualPart.Anchor.BODY, "", 16.0F),
    BACK("back", "_back", VisualPart.Anchor.BODY, "", 164.0F),
    RIGHT_ARM("right_arm", "_right_arm", VisualPart.Anchor.ARM, "right", 68.0F),
    LEFT_ARM("left_arm", "_left_arm", VisualPart.Anchor.ARM, "left", 292.0F);

    private final String key;
    private final String storageKey;
    private final VisualPart.Anchor anchor;
    private final String armSide;
    private final float defaultYaw;

    CosmeticSlot(String key, String storageKey, VisualPart.Anchor anchor,
                 String armSide, float defaultYaw) {
        this.key = key;
        this.storageKey = storageKey;
        this.anchor = anchor;
        this.armSide = armSide;
        this.defaultYaw = defaultYaw;
    }

    public String key() {
        return key;
    }

    public String storageKey() {
        return storageKey;
    }

    public VisualPart.Anchor anchor() {
        return anchor;
    }

    public String armSide() {
        return armSide;
    }

    public boolean isArm() {
        return anchor == VisualPart.Anchor.ARM;
    }

    public boolean isBody() {
        return anchor == VisualPart.Anchor.BODY;
    }

    public float defaultPreviewYaw() {
        return defaultYaw;
    }

    public static CosmeticSlot parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "head" -> HEAD;
            case "torso", "body_front", "front", "chest" -> TORSO;
            case "back", "body_back" -> BACK;
            case "right_arm", "arm_right", "r_arm" -> RIGHT_ARM;
            case "left_arm", "arm_left", "l_arm" -> LEFT_ARM;
            default -> null;
        };
    }
}
