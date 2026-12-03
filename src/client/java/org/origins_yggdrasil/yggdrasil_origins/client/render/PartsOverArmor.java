package org.origins_yggdrasil.yggdrasil_origins.client.render;

import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;

import java.util.Locale;

/**
 * Decides whether a race part is drawn while armour covers its spot: one rule for the built-in
 * parts, the Blockbench parts, the first-person arm and the menu preview.
 * <p>
 * Each part names the armour piece that hides it ({@code hidden_by}) and whether it sticks out of
 * that piece ({@code over_armor}); the player's {@code partsOverArmor} setting picks between them.
 * Parts drawn over armour are rendered after the armour layer and rely on the depth buffer: what
 * lies inside the helmet stays hidden, what sticks out of it shows.
 */
public final class PartsOverArmor {

    public enum Mode {
        /** every part is drawn over armour */
        ALL,
        /** parts that stick out are drawn over armour; the rest follow their own rule */
        ALLOWED,
        /** every part is hidden by the armour piece covering it */
        NONE;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Mode parse(String raw) {
            if (raw == null) return ALLOWED;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "all", "always", "true" -> ALL;
                case "none", "never", "false" -> NONE;
                default -> ALLOWED;
            };
        }
    }

    private PartsOverArmor() {
    }

    public static Mode mode() {
        return Mode.parse(YggdrasilOrigins.config().partsOverArmor);
    }

    /**
     * @param anchor    where the part sits (the head is covered by the helmet, the rest by the chestplate)
     * @param hiddenBy  the armour piece the part's own rule hides it under
     * @param overArmor whether the part sticks out of armour
     * @param helmet    anything is worn on the head (a carved pumpkin and a skull count)
     * @param chest     a chestplate is worn (an elytra does not count)
     */
    public static boolean shown(VisualPart.Anchor anchor, VisualPart.Hide hiddenBy, boolean overArmor,
                                boolean helmet, boolean chest) {
        // on Smooth Player Animations' bent model the forearm bends where no part can follow it
        if (anchor == VisualPart.Anchor.ARM
            && org.origins_yggdrasil.yggdrasil_origins.client.compat.AnimationModCompat.armsBent()) {
            return false;
        }
        return shown(mode(), anchor, hiddenBy, overArmor, helmet, chest);
    }

    public static boolean shown(Mode mode, VisualPart.Anchor anchor, VisualPart.Hide hiddenBy,
                                boolean overArmor, boolean helmet, boolean chest) {
        VisualPart.Hide cover = switch (mode) {
            case ALL -> VisualPart.Hide.NONE;
            case ALLOWED -> overArmor ? VisualPart.Hide.NONE : hiddenBy;
            case NONE -> hiddenBy != VisualPart.Hide.NONE ? hiddenBy
                : anchor == VisualPart.Anchor.HEAD ? VisualPart.Hide.HELMET : VisualPart.Hide.CHEST;
        };
        return switch (cover) {
            case HELMET -> !helmet;
            case CHEST -> !chest;
            case NONE -> true;
        };
    }

    /** Word stems of Blockbench group names that stick out of armour, for files without {@code over_armor}. */
    private static final String[] PROTRUDING = {
        "horn", "antler", "antenn", "tusk", "fin", "frill", "crest", "halo", "crescent", "ember",
        "flame", "plume", "tongue", "wisp", "mote", "spur", "spine", "spire", "shard", "talon",
        "claw", "vane", "wing", "tail"
    };

    /** Cloth and jewellery that only borrow a protruding word ("sash_tails", "ear_rings"). */
    private static final String[] WORN = {"sash", "scarf", "headband", "ring", "ribbon", "veil", "cape"};

    /**
     * Guesses {@code over_armor} for a Blockbench group from its name: "horn_left", "elf_ear_right",
     * "dorsal_spine" stick out; "hair_tuft", "headband_tails", "ear_rings_left" do not.
     */
    public static boolean protrudingName(String groupName) {
        if (groupName == null || groupName.isEmpty()) return false;
        String[] words = groupName.toLowerCase(Locale.ROOT).split("[^a-z]+");
        for (String word : words) {
            for (String worn : WORN) {
                if (word.startsWith(worn)) return false;
            }
        }
        for (String word : words) {
            if (word.equals("ear") || word.equals("ears")) return true;
            for (String stem : PROTRUDING) {
                if (word.equals(stem) || word.equals(stem + "s") || word.equals(stem + "es")
                    || (stem.equals("antenn") && word.startsWith(stem))) {
                    return true;
                }
            }
        }
        return false;
    }
}
