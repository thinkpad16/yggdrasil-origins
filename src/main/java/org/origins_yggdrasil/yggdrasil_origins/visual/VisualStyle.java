package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Player visual loadout: granular Dota-style per-slot unlockable Blockbench skins
 * ({@code headSkin}, {@code torsoSkin}, {@code backSkin}, {@code rightArmSkin}, {@code leftArmSkin},
 * where empty string {@code ""} = standard built-in origin part for that slot) plus colour tints
 * for recolourable standard parts, and a colour for the custom skin worn in each slot
 * ({@link #skinTint}: the skin is recoloured by brightness, so its pattern and shading stay).
 * <p>
 * A slot can also be taken off ({@link #bare}): it wears neither a custom skin nor the origin's
 * standard parts, so the player's own skin shows there. Taking a slot off needs no unlock.
 * <p>
 * Geometry/size/position/tilt/shape-variant editing is disabled by design — only colour tints and
 * unlocked skin slots are mutable, so changing colours never distorts shapes (e.g. elf earrings)
 * and every player of an origin keeps faithful proportions.
 */
public record VisualStyle(Map<VisualPart, Trim> trims,
                          String headSkin, String torsoSkin, String backSkin,
                          String rightArmSkin, String leftArmSkin,
                          Map<CosmeticSlot, Integer> skinTints,
                          Set<CosmeticSlot> bare) {

    public static final VisualStyle EMPTY = new VisualStyle(Map.of(), "", "", "", "", "");

    /** Compact storage / JSON key when all slots share one Full Set skin ID. */
    private static final String SKIN_KEY      = "_skin";
    /** Granular per-slot storage / JSON keys for Dota-style mixed loadouts. */
    private static final String HEAD_KEY      = "_head";
    private static final String TORSO_KEY     = "_torso";
    private static final String BACK_KEY      = "_back";
    private static final String RIGHT_ARM_KEY = "_right_arm";
    private static final String LEFT_ARM_KEY  = "_left_arm";
    /** Legacy 3-slot keys read transparently for backwards-compatible save migration. */
    private static final String LEGACY_BODY_KEY = "_body";
    private static final String LEGACY_ARM_KEY  = "_arm";
    /** Storage / JSON key prefix of a slot's custom-skin colour: {@code _tint_head} and so on. */
    private static final String SKIN_TINT_PREFIX = "_tint_";
    /** Storage / JSON key of the slots taken off: {@code _bare -> "head,left_arm"}. */
    private static final String BARE_KEY = "_bare";

    /**
     * Whether players may customise their look (equip unlocked skins/slots and pick colours).
     * Every player starts with only the standard origin look unlocked; extra Blockbench skins
     * are unlocked per-player on the server via {@code /ygg skin unlock ...}.
     */
    public static final boolean EDITABLE = true;

    public VisualStyle(Map<VisualPart, Trim> trims) {
        this(trims, "", "", "", "", "");
    }

    public VisualStyle(Map<VisualPart, Trim> trims, String fullSetSkin) {
        this(trims, fullSetSkin, fullSetSkin, fullSetSkin, fullSetSkin, fullSetSkin);
    }

    /** A look without custom-skin colours. */
    public VisualStyle(Map<VisualPart, Trim> trims, String headSkin, String torsoSkin, String backSkin,
                       String rightArmSkin, String leftArmSkin) {
        this(trims, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, Map.of());
    }

    /** A look with no slot taken off. */
    public VisualStyle(Map<VisualPart, Trim> trims, String headSkin, String torsoSkin, String backSkin,
                       String rightArmSkin, String leftArmSkin, Map<CosmeticSlot, Integer> skinTints) {
        this(trims, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, skinTints, Set.of());
    }

    public VisualStyle {
        trims = trims == null ? Map.of() : Map.copyOf(trims);
        headSkin = cleanId(headSkin);
        torsoSkin = cleanId(torsoSkin);
        backSkin = cleanId(backSkin);
        rightArmSkin = cleanId(rightArmSkin);
        leftArmSkin = cleanId(leftArmSkin);
        skinTints = cleanTints(skinTints);
        bare = cleanBare(bare, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin);
    }

    /** Only real colours (0xRRGGBB) for known slots; "no colour" is simply absent. */
    private static Map<CosmeticSlot, Integer> cleanTints(Map<CosmeticSlot, Integer> raw) {
        if (raw == null || raw.isEmpty()) return Map.of();
        Map<CosmeticSlot, Integer> out = new java.util.EnumMap<>(CosmeticSlot.class);
        raw.forEach((slot, tint) -> {
            if (slot != null && tint != null && tint >= 0 && tint <= 0xFFFFFF) out.put(slot, tint);
        });
        return out.isEmpty() ? Map.of() : Collections.unmodifiableMap(out);
    }

    /** Only slots that wear no custom skin can be taken off: a skin in the slot wins. */
    private static Set<CosmeticSlot> cleanBare(Set<CosmeticSlot> raw, String head, String torso, String back,
                                               String rightArm, String leftArm) {
        if (raw == null || raw.isEmpty()) return Set.of();
        EnumSet<CosmeticSlot> out = EnumSet.noneOf(CosmeticSlot.class);
        for (CosmeticSlot slot : raw) {
            if (slot == null) continue;
            String worn = switch (slot) {
                case HEAD      -> head;
                case TORSO     -> torso;
                case BACK      -> back;
                case RIGHT_ARM -> rightArm;
                case LEFT_ARM  -> leftArm;
            };
            if (worn.isEmpty()) out.add(slot);
        }
        return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
    }

    private static String cleanId(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    }

    public static final int NO_TINT = -1;

    /**
     * One part's settings. Only {@code tint} is player-editable; geometry fields remain fixed
     * at their neutral defaults so colours never alter shapes or proportions.
     */
    public record Trim(int tint, float scale, float dx, float dy, float dz, int variant,
                       float roll, float glow, boolean hidden, boolean shown) {

        public static final Trim DEFAULT =
            new Trim(NO_TINT, 1.0F, 0.0F, 0.0F, 0.0F, 0, 0.0F, 1.0F, false, false);

        public boolean isDefault() {
            return equals(DEFAULT);
        }

        /** Locks geometry, shape variant, and visibility to neutral defaults — only colour tint passes through. */
        public Trim clamped(VisualPart part) {
            if (!EDITABLE || part == null || !part.recolourable()) return DEFAULT;
            return new Trim(tint, 1.0F, 0.0F, 0.0F, 0.0F, 0, 0.0F, 1.0F, false, false);
        }

        public Trim withTint(int value) {
            return new Trim(value, 1.0F, 0.0F, 0.0F, 0.0F, 0, 0.0F, 1.0F, false, false);
        }
    }

    public Trim of(VisualPart part) {
        return trims.getOrDefault(part, Trim.DEFAULT);
    }

    /** The colour chosen for the custom skin in {@code slot}, or {@link #NO_TINT} for its own colours. */
    public int skinTint(CosmeticSlot slot) {
        return slot == null ? NO_TINT : skinTints.getOrDefault(slot, NO_TINT);
    }

    /** Colours the custom skin in one slot ({@link #NO_TINT} gives it back its own colours). */
    public VisualStyle withSkinTint(CosmeticSlot slot, int tint) {
        if (slot == null || skinTint(slot) == tint) return this;
        Map<CosmeticSlot, Integer> copy = new java.util.EnumMap<>(CosmeticSlot.class);
        copy.putAll(skinTints);
        if (tint == NO_TINT) copy.remove(slot);
        else copy.put(slot, tint);
        return new VisualStyle(trims, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, copy, bare);
    }

    /** The same look with skin colours kept only where a custom skin is worn: a standard slot has none. */
    public VisualStyle skinTintsOnSkins() {
        if (skinTints.isEmpty()) return this;
        Map<CosmeticSlot, Integer> kept = new java.util.EnumMap<>(CosmeticSlot.class);
        skinTints.forEach((slot, tint) -> {
            if (!slotSkin(slot).isEmpty()) kept.put(slot, tint);
        });
        if (kept.size() == skinTints.size()) return this;
        return new VisualStyle(trims, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, kept, bare);
    }

    /** Full-set ID when all five slots share the same non-empty skin, otherwise {@code ""}. */
    public String skin() {
        return (!headSkin.isEmpty()
            && headSkin.equals(torsoSkin)
            && torsoSkin.equals(backSkin)
            && backSkin.equals(rightArmSkin)
            && rightArmSkin.equals(leftArmSkin))
            ? headSkin : "";
    }

    /** Returns the skin ID equipped in a specific granular cosmetic slot ({@code ""} = Standard). */
    public String slotSkin(CosmeticSlot slot) {
        if (slot == null) return "";
        return switch (slot) {
            case HEAD      -> headSkin;
            case TORSO     -> torsoSkin;
            case BACK      -> backSkin;
            case RIGHT_ARM -> rightArmSkin;
            case LEFT_ARM  -> leftArmSkin;
        };
    }

    /** Whether {@code slot} is taken off: the player's own skin shows there, without origin parts. */
    public boolean isBare(CosmeticSlot slot) {
        return slot != null && bare.contains(slot);
    }

    /** True if any slot wears a custom Blockbench skin. */
    public boolean hasSkin() {
        return !headSkin.isEmpty() || !torsoSkin.isEmpty() || !backSkin.isEmpty()
            || !rightArmSkin.isEmpty() || !leftArmSkin.isEmpty();
    }

    /** True if custom skins differ across slots (a mixed Dota-style loadout). */
    public boolean isMixedSlots() {
        return hasSkin() && skin().isEmpty();
    }

    public boolean isEmpty() {
        return trims.isEmpty() && !hasSkin() && bare.isEmpty();
    }

    /**
     * Equips a complete Full Set across all five slots (or {@code ""} to return all slots to
     * Standard). Either way no slot stays taken off.
     */
    public VisualStyle withSkin(String fullSet) {
        String clean = cleanId(fullSet);
        if (bare.isEmpty() && clean.equals(headSkin) && clean.equals(torsoSkin) && clean.equals(backSkin)
            && clean.equals(rightArmSkin) && clean.equals(leftArmSkin)) return this;
        return new VisualStyle(trims, clean, clean, clean, clean, clean, skinTints, Set.of());
    }

    /**
     * Equips a skin into a single granular slot without disturbing the other slots ({@code ""}
     * puts the origin's standard parts back). The slot is no longer taken off either way.
     */
    public VisualStyle withSlot(CosmeticSlot slot, String skinId) {
        if (slot == null) return this;
        String clean = cleanId(skinId);
        if (clean.equals(slotSkin(slot)) && !isBare(slot)) return this;
        EnumSet<CosmeticSlot> nextBare = bareCopy();
        nextBare.remove(slot);
        return withSlotSkin(slot, clean, skinTints, nextBare);
    }

    /**
     * Takes a slot off: no custom skin and no standard origin parts there, the player's own skin
     * shows instead. Its skin colour goes too, as there is no skin left to colour.
     */
    public VisualStyle withBare(CosmeticSlot slot) {
        if (slot == null || isBare(slot)) return this;
        EnumSet<CosmeticSlot> nextBare = bareCopy();
        nextBare.add(slot);
        Map<CosmeticSlot, Integer> tints = skinTints;
        if (tints.containsKey(slot)) {
            tints = new java.util.EnumMap<>(skinTints);
            tints.remove(slot);
        }
        return withSlotSkin(slot, "", tints, nextBare);
    }

    /** Takes every slot off: the player's own skin, without any origin part or custom skin. */
    public VisualStyle withAllBare() {
        if (bare.size() == CosmeticSlot.values().length) return this;
        return new VisualStyle(trims, "", "", "", "", "", Map.of(), EnumSet.allOf(CosmeticSlot.class));
    }

    /** Whether every slot is taken off. */
    public boolean isAllBare() {
        return bare.size() == CosmeticSlot.values().length;
    }

    private EnumSet<CosmeticSlot> bareCopy() {
        return bare.isEmpty() ? EnumSet.noneOf(CosmeticSlot.class) : EnumSet.copyOf(bare);
    }

    private VisualStyle withSlotSkin(CosmeticSlot slot, String skin, Map<CosmeticSlot, Integer> tints,
                                     Set<CosmeticSlot> nextBare) {
        return switch (slot) {
            case HEAD      -> new VisualStyle(trims, skin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, tints, nextBare);
            case TORSO     -> new VisualStyle(trims, headSkin, skin, backSkin, rightArmSkin, leftArmSkin, tints, nextBare);
            case BACK      -> new VisualStyle(trims, headSkin, torsoSkin, skin, rightArmSkin, leftArmSkin, tints, nextBare);
            case RIGHT_ARM -> new VisualStyle(trims, headSkin, torsoSkin, backSkin, skin, leftArmSkin, tints, nextBare);
            case LEFT_ARM  -> new VisualStyle(trims, headSkin, torsoSkin, backSkin, rightArmSkin, skin, tints, nextBare);
        };
    }

    public VisualStyle with(VisualPart part, Trim trim) {
        Map<VisualPart, Trim> copy = new LinkedHashMap<>(trims);
        Trim clean = (trim == null || part == null) ? Trim.DEFAULT : trim.clamped(part);
        if (clean.isDefault()) copy.remove(part);
        else copy.put(part, clean);
        return new VisualStyle(Map.copyOf(copy), headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin,
            skinTints, bare);
    }

    /** {@code "head,left_arm"}: the slots taken off, in body order. */
    private String bareKeys() {
        StringJoiner out = new StringJoiner(",");
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            if (bare.contains(slot)) out.add(slot.key());
        }
        return out.toString();
    }

    /** The slots named in {@code "head,left_arm"}; words that name no slot are passed over. */
    private static Set<CosmeticSlot> readBare(String value) {
        if (value == null || value.isBlank()) return Set.of();
        EnumSet<CosmeticSlot> out = EnumSet.noneOf(CosmeticSlot.class);
        for (String word : value.split(",")) {
            CosmeticSlot slot = CosmeticSlot.parse(word);
            if (slot != null) out.add(slot);
        }
        return out;
    }

    /** Compact on purpose: this rides along with every look update. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        String uniform = skin();
        if (!uniform.isEmpty()) {
            json.addProperty(SKIN_KEY, uniform);
        } else {
            if (!headSkin.isEmpty()) json.addProperty(HEAD_KEY, headSkin);
            if (!torsoSkin.isEmpty()) json.addProperty(TORSO_KEY, torsoSkin);
            if (!backSkin.isEmpty()) json.addProperty(BACK_KEY, backSkin);
            if (!rightArmSkin.isEmpty()) json.addProperty(RIGHT_ARM_KEY, rightArmSkin);
            if (!leftArmSkin.isEmpty()) json.addProperty(LEFT_ARM_KEY, leftArmSkin);
        }
        trims.forEach((part, trim) -> json.addProperty(part.key(), encode(trim)));
        skinTints.forEach((slot, tint) -> json.addProperty(SKIN_TINT_PREFIX + slot.key(), tint));
        if (!bare.isEmpty()) json.addProperty(BARE_KEY, bareKeys());
        return json;
    }

    public static VisualStyle fromJson(JsonObject json) {
        if (json == null || json.isEmpty()) return EMPTY;
        Map<String, String> flat = new LinkedHashMap<>();
        for (var entry : json.entrySet()) {
            if (entry.getValue().isJsonPrimitive()) flat.put(entry.getKey(), entry.getValue().getAsString());
        }
        return fromStorage(flat);
    }

    /** {@code _tint_head -> 3368652}: a slot's skin colour, skipped when the slot or number is not readable. */
    private static void readSkinTint(String key, String value, Map<CosmeticSlot, Integer> into) {
        CosmeticSlot slot = CosmeticSlot.parse(key.substring(SKIN_TINT_PREFIX.length()));
        if (slot == null || value == null) return;
        try {
            int tint = Integer.parseInt(value.trim());
            if (tint >= 0 && tint <= 0xFFFFFF) into.put(slot, tint);
        } catch (NumberFormatException ignored) {
            // a damaged colour is simply not there
        }
    }

    public static String encode(Trim trim) {
        return trim.tint() + ";1.0;0.0;0.0;0.0;0;0.0;1.0";
    }

    public static Trim decode(String raw) {
        if (raw == null) return Trim.DEFAULT;
        String[] bits = raw.split(";");
        if (bits.length < 1) return Trim.DEFAULT;
        try {
            int tint = Integer.parseInt(bits[0]);
            return new Trim(tint, 1.0F, 0.0F, 0.0F, 0.0F, 0, 0.0F, 1.0F, false, false);
        } catch (NumberFormatException broken) {
            return Trim.DEFAULT;
        }
    }

    /** The stored form: slot keys + part keys -> packed strings, for player attachment. */
    public Map<String, String> toStorage() {
        Map<String, String> out = new LinkedHashMap<>();
        String uniform = skin();
        if (!uniform.isEmpty()) {
            out.put(SKIN_KEY, uniform);
        } else {
            if (!headSkin.isEmpty()) out.put(HEAD_KEY, headSkin);
            if (!torsoSkin.isEmpty()) out.put(TORSO_KEY, torsoSkin);
            if (!backSkin.isEmpty()) out.put(BACK_KEY, backSkin);
            if (!rightArmSkin.isEmpty()) out.put(RIGHT_ARM_KEY, rightArmSkin);
            if (!leftArmSkin.isEmpty()) out.put(LEFT_ARM_KEY, leftArmSkin);
        }
        trims.forEach((part, trim) -> out.put(part.key(), encode(trim)));
        skinTints.forEach((slot, tint) -> out.put(SKIN_TINT_PREFIX + slot.key(), String.valueOf(tint)));
        if (!bare.isEmpty()) out.put(BARE_KEY, bareKeys());
        return out;
    }

    public static VisualStyle fromStorage(Map<String, String> stored) {
        if (stored == null || stored.isEmpty()) return EMPTY;
        String legacySkin = "";
        String legacyBody = "";
        String legacyArm = "";
        boolean hasExplicitSlot = stored.containsKey(HEAD_KEY) || stored.containsKey(TORSO_KEY)
            || stored.containsKey(BACK_KEY) || stored.containsKey(RIGHT_ARM_KEY)
            || stored.containsKey(LEFT_ARM_KEY) || stored.containsKey(LEGACY_BODY_KEY)
            || stored.containsKey(LEGACY_ARM_KEY);
        String head = "";
        String torso = "";
        String back = "";
        String rightArm = "";
        String leftArm = "";
        boolean hasTorso = false;
        boolean hasBack = false;
        boolean hasRightArm = false;
        boolean hasLeftArm = false;
        Set<CosmeticSlot> bare = Set.of();
        Map<VisualPart, Trim> read = new LinkedHashMap<>();
        Map<CosmeticSlot, Integer> tints = new java.util.EnumMap<>(CosmeticSlot.class);
        for (var entry : stored.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (value == null) continue;
            if (SKIN_KEY.equals(key)) { if (EDITABLE) legacySkin = cleanId(value); continue; }
            if (HEAD_KEY.equals(key)) { if (EDITABLE) head = cleanId(value); continue; }
            if (TORSO_KEY.equals(key)) { if (EDITABLE) { torso = cleanId(value); hasTorso = true; } continue; }
            if (BACK_KEY.equals(key)) { if (EDITABLE) { back = cleanId(value); hasBack = true; } continue; }
            if (RIGHT_ARM_KEY.equals(key)) { if (EDITABLE) { rightArm = cleanId(value); hasRightArm = true; } continue; }
            if (LEFT_ARM_KEY.equals(key)) { if (EDITABLE) { leftArm = cleanId(value); hasLeftArm = true; } continue; }
            if (LEGACY_BODY_KEY.equals(key)) { if (EDITABLE) legacyBody = cleanId(value); continue; }
            if (LEGACY_ARM_KEY.equals(key)) { if (EDITABLE) legacyArm = cleanId(value); continue; }
            if (BARE_KEY.equals(key)) { if (EDITABLE) bare = readBare(value); continue; }
            if (key.startsWith(SKIN_TINT_PREFIX)) { readSkinTint(key, value, tints); continue; }
            VisualPart part = VisualPart.of(key);
            if (part == null) continue;
            Trim trim = decode(value).clamped(part);
            if (!trim.isDefault()) read.put(part, trim);
        }
        if (!hasExplicitSlot && !legacySkin.isEmpty()) {
            head = torso = back = rightArm = leftArm = legacySkin;
        } else {
            if (!legacyBody.isEmpty()) {
                if (!hasTorso) torso = legacyBody;
                if (!hasBack) back = legacyBody;
            }
            if (!legacyArm.isEmpty()) {
                if (!hasRightArm) rightArm = legacyArm;
                if (!hasLeftArm) leftArm = legacyArm;
            }
        }
        VisualStyle style = new VisualStyle(Map.copyOf(read), head, torso, back, rightArm, leftArm, tints, bare);
        return style.isEmpty() ? EMPTY : style;
    }
}
