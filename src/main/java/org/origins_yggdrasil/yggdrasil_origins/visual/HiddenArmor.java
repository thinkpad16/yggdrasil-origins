package org.origins_yggdrasil.yggdrasil_origins.visual;

import java.util.Locale;

/**
 * Whose armour a client leaves out (the button by the player picture in the inventory). A
 * personal setting: it changes only what this client draws and is never sent anywhere, so every
 * player sees the game the way they chose. Only the armour pieces are left out: origin parts and
 * skins, heads, pumpkins and elytras are drawn as usual.
 */
public enum HiddenArmor {
    /** armour is drawn as usual */
    NONE("off"),
    /** armour is hidden on every player, this one included */
    EVERYONE("all"),
    /** armour is hidden on this player only; the others wear theirs */
    SELF("self");

    private final String key;

    HiddenArmor(String key) {
        this.key = key;
    }

    /** The value in the config file. */
    public String key() {
        return key;
    }

    /** What one press of the button gives: hidden on everyone, then on yourself only, then shown again. */
    public HiddenArmor next() {
        return switch (this) {
            case NONE -> EVERYONE;
            case EVERYONE -> SELF;
            case SELF -> NONE;
        };
    }

    /** Whether a player's armour is left out; {@code self} when that player is this client's own. */
    public boolean hidesOn(boolean self) {
        return this == EVERYONE || (this == SELF && self);
    }

    /** The mode a config value names; a missing or unknown one shows armour. */
    public static HiddenArmor parse(String raw) {
        if (raw != null) {
            String key = raw.trim().toLowerCase(Locale.ROOT);
            for (HiddenArmor mode : values()) {
                if (mode.key.equals(key)) return mode;
            }
        }
        return NONE;
    }
}
