package org.origins_yggdrasil.yggdrasil_origins.visual;

import java.util.Locale;

/**
 * Visual parts. Names from JSON are converted into this enum **once**, when the data is read,
 * so that no string comparison happens inside a frame.
 * <p>
 * {@code anchor} is what it attaches to, {@code detail} marks small things invisible from afar
 * (those are skipped at distance), {@code hiddenBy} is the armour piece that covers it.
 * {@link #overArmor()} marks the parts that stick out of a helmet or a chestplate (horns, ears,
 * fins, halos, glowing bits, spikes) and are drawn over armour unless the player's
 * {@code partsOverArmor} setting says otherwise; hair and small details stay under it.
 */
public enum VisualPart {

    ELF_EARS(Anchor.HEAD, false, Hide.NONE, true),
    WOLF_EARS(Anchor.HEAD, false, Hide.HELMET, true),
    HAIR_TUFT(Anchor.HEAD, false, Hide.HELMET, true),
    BROW(Anchor.HEAD, true, Hide.HELMET, true),
    BEARD(Anchor.HEAD, false, Hide.NONE, false),
    TUSKS(Anchor.HEAD, true, Hide.NONE, false),
    HORNS(Anchor.HEAD, false, Hide.HELMET, false),
    FINS(Anchor.HEAD, false, Hide.NONE, false),
    GILLS(Anchor.HEAD, true, Hide.NONE, false),
    FRILL(Anchor.HEAD, false, Hide.NONE, false),
    ANTENNAE(Anchor.HEAD, false, Hide.HELMET, false),
    HALO(Anchor.HEAD, false, Hide.NONE, false),
    CRESCENT(Anchor.HEAD, false, Hide.NONE, false),
    EMBERS(Anchor.HEAD, true, Hide.NONE, false),

    WINGS(Anchor.BODY, false, Hide.NONE, false),
    SHARDS(Anchor.BODY, false, Hide.NONE, false),
    PLATES(Anchor.BODY, false, Hide.CHEST, false),
    BONE_SPUR(Anchor.BODY, false, Hide.CHEST, false),
    RIBS(Anchor.BODY, false, Hide.CHEST, false),
    SCARF(Anchor.BODY, false, Hide.NONE, false),
    WISPS(Anchor.BODY, true, Hide.NONE, false),
    STREAMERS(Anchor.BODY, false, Hide.NONE, false),
    VAMBRACE(Anchor.ARM, false, Hide.CHEST, false),
    TENDRILS(Anchor.BODY, false, Hide.NONE, false),
    CARAPACE(Anchor.BODY, false, Hide.CHEST, false),
    TAIL(Anchor.BODY, false, Hide.NONE, false),
    DRAGON_TAIL(Anchor.BODY, false, Hide.NONE, false),
    DEMON_TAIL(Anchor.BODY, false, Hide.NONE, false),
    SERPENT_TAIL(Anchor.BODY, false, Hide.NONE, false),
    ANTLERS(Anchor.HEAD, false, Hide.HELMET, false),
    ROOTS(Anchor.BODY, false, Hide.NONE, false),
    MOTES(Anchor.BODY, true, Hide.NONE, false),
    FLAME_CROWN(Anchor.HEAD, true, Hide.HELMET, false),
    FROST_SHARDS(Anchor.BODY, true, Hide.NONE, false),

    MARKINGS(Anchor.HEAD, true, Hide.HELMET, false),
    FORELOCK(Anchor.HEAD, false, Hide.HELMET, false),
    WREATH(Anchor.HEAD, false, Hide.HELMET, false),
    DIADEM(Anchor.HEAD, false, Hide.HELMET, false),
    HEADBAND(Anchor.HEAD, false, Hide.HELMET, false),
    IRON_SPINE(Anchor.BODY, false, Hide.CHEST, false),
    VANES(Anchor.BODY, false, Hide.NONE, false),
    SASH(Anchor.BODY, false, Hide.CHEST, false),
    GORGET(Anchor.BODY, false, Hide.CHEST, false),
    STONE_FISTS(Anchor.ARM, true, Hide.NONE, false),
    ARMBAND(Anchor.ARM, true, Hide.CHEST, false),
    TRAVEL_PACK(Anchor.BODY, false, Hide.NONE, false),
    AMBER_SPIKES(Anchor.BODY, false, Hide.NONE, false),
    AMBER_SPURS(Anchor.ARM, true, Hide.NONE, false),
    EARRING(Anchor.HEAD, true, Hide.HELMET, false),
    BRAID(Anchor.HEAD, false, Hide.HELMET, false),
    PAULDRONS(Anchor.BODY, false, Hide.CHEST, false),
    MANE(Anchor.BODY, false, Hide.CHEST, false),
    TORC(Anchor.BODY, false, Hide.CHEST, false),
    CREST(Anchor.HEAD, false, Hide.HELMET, false),

    ARM_SCALES(Anchor.ARM, true, Hide.CHEST, false),
    CLAWS(Anchor.ARM, true, Hide.NONE, false);

    /** Built-in parts drawn on the full-bright emissive buffer. */
    private static final java.util.EnumSet<VisualPart> GLOWING =
        java.util.EnumSet.of(HALO, CRESCENT, EMBERS, WISPS, MOTES, FLAME_CROWN);

    public boolean glows() {
        return GLOWING.contains(this);
    }

    /**
     * Elements with a lit detail rather than a lit whole: the stone in a gorget, the tips of
     * a crest. They are drawn a second time from a sheet that is empty but for those pixels.
     */
    private static final java.util.EnumSet<VisualPart> ACCENTED =
        java.util.EnumSet.of(GORGET, DIADEM, TORC, IRON_SPINE, CREST, SHARDS, FROST_SHARDS);

    public boolean accented() {
        return ACCENTED.contains(this);
    }

    /** Bands that encircle the head or waist closely. */
    private static final java.util.EnumSet<VisualPart> ENCIRCLING =
        java.util.EnumSet.of(DIADEM, HEADBAND, TORC, SASH, GORGET);

    public boolean encircles() {
        return ENCIRCLING.contains(this);
    }

    public enum Anchor { HEAD, BODY, ARM }

    public enum Hide { NONE, HELMET, CHEST }

    private final Anchor anchor;
    private final boolean detail;
    private final Hide hiddenBy;
    private final boolean skinColored;

    VisualPart(Anchor anchor, boolean detail, Hide hiddenBy, boolean skinColored) {
        this.anchor = anchor;
        this.detail = detail;
        this.hiddenBy = hiddenBy;
        this.skinColored = skinColored;
    }

    public Anchor anchor() {
        return anchor;
    }

    /** Built-in BODY parts mounted on the front/chest/collar rather than the back. */
    private static final java.util.EnumSet<VisualPart> FRONT_BODY =
        java.util.EnumSet.of(RIBS, SCARF, SASH, GORGET, TORC, PAULDRONS, MANE);

    /** Returns the primary cosmetic slot for this built-in part (arms render on both RIGHT_ARM and LEFT_ARM). */
    public CosmeticSlot cosmeticSlot() {
        return switch (anchor) {
            case HEAD -> CosmeticSlot.HEAD;
            case BODY -> FRONT_BODY.contains(this) ? CosmeticSlot.TORSO : CosmeticSlot.BACK;
            case ARM  -> CosmeticSlot.RIGHT_ARM;
        };
    }

    /** A small detail: unreadable at distance anyway, so it is not drawn there. */
    public boolean detail() {
        return detail;
    }

    public Hide hiddenBy() {
        return hiddenBy;
    }

    /** Parts that stick out of armour rather than lie under it. */
    private static final java.util.EnumSet<VisualPart> OVER_ARMOR = java.util.EnumSet.of(
        ELF_EARS, WOLF_EARS, TUSKS, HORNS, FINS, FRILL, ANTENNAE, HALO, CRESCENT, EMBERS,
        WINGS, SHARDS, BONE_SPUR, WISPS, TAIL, DRAGON_TAIL, DEMON_TAIL, SERPENT_TAIL, ANTLERS,
        MOTES, FLAME_CROWN, FROST_SHARDS, IRON_SPINE, VANES, AMBER_SPIKES, AMBER_SPURS, CREST,
        CLAWS);

    /** Whether this part sticks out of the armour covering it, so it may be drawn over it. */
    public boolean overArmor() {
        return OVER_ARMOR.contains(this);
    }

    /** Drawn with the player skin texture rather than our own. */
    public boolean skinColored() {
        return skinColored;
    }

    /** Whether a player may recolour this part. Skin-coloured parts follow the skin instead. */
    public boolean recolourable() {
        return !skinColored;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static VisualPart of(String name) {
        if (name == null) return null;
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
