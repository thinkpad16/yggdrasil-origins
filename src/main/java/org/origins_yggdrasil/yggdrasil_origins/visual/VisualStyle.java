package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Player visual loadout: granular Dota-style per-slot unlockable Blockbench skins
 * ({@code headSkin}, {@code torsoSkin}, {@code backSkin}, {@code rightArmSkin}, {@code leftArmSkin},
 * where empty string {@code ""} = standard built-in origin part for that slot) plus colour tints
 * for recolourable standard parts, and a colour for the custom skin worn in each slot
 * ({@link #skinTint}: the skin is recoloured by brightness, so its pattern and shading stay).
 * <p>
 * Geometry/size/position/tilt/shape-variant editing is disabled by design — only colour tints and
 * unlocked skin slots are mutable, so changing colours never distorts shapes (e.g. elf earrings)
 * and every player of an origin keeps faithful proportions.
 */
public record VisualStyle(Map<VisualPart, Trim> trims,
                          String headSkin, String torsoSkin, String backSkin,
                          String rightArmSkin, String leftArmSkin,
                          Map<CosmeticSlot, Integer> skinTints) {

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

    public VisualStyle {
        trims = trims == null ? Map.of() : Map.copyOf(trims);
        headSkin = cleanId(headSkin);
        torsoSkin = cleanId(torsoSkin);
        backSkin = cleanId(backSkin);
        rightArmSkin = cleanId(rightArmSkin);
        leftArmSkin = cleanId(leftArmSkin);
        skinTints = cleanTints(skinTints);
    }

    /** Only real colours (0xRRGGBB) for known slots; "no colour" is simply absent. */
    private static Map<CosmeticSlot, Integer> cleanTints(Map<CosmeticSlot, Integer> raw) {
        if (raw == null || raw.isEmpty()) return Map.of();
        Map<CosmeticSlot, Integer> out = new java.util.EnumMap<>(CosmeticSlot.class);
        raw.forEach((slot, tint) -> {
            if (slot != null && tint != null && tint >= 0 && tint <= 0xFFFFFF) out.put(slot, tint);
        });
        return out.isEmpty() ? Map.of() : java.util.Collections.unmodifiableMap(out);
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
        return new VisualStyle(trims, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, copy);
    }

    /** The same look with skin colours kept only where a custom skin is worn: a standard slot has none. */
    public VisualStyle skinTintsOnSkins() {
        if (skinTints.isEmpty()) return this;
        Map<CosmeticSlot, Integer> kept = new java.util.EnumMap<>(CosmeticSlot.class);
        skinTints.forEach((slot, tint) -> {
            if (!slotSkin(slot).isEmpty()) kept.put(slot, tint);
        });
        if (kept.size() == skinTints.size()) return this;
        return new VisualStyle(trims, headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, kept);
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
        return trims.isEmpty() && !hasSkin();
    }

    /** Equips a complete Full Set across all five slots (or {@code ""} to return all slots to Standard). */
    public VisualStyle withSkin(String fullSet) {
        String clean = cleanId(fullSet);
        if (clean.equals(headSkin) && clean.equals(torsoSkin) && clean.equals(backSkin)
            && clean.equals(rightArmSkin) && clean.equals(leftArmSkin)) return this;
        return new VisualStyle(trims, clean, clean, clean, clean, clean, skinTints);
    }

    /** Equips a skin into a single granular slot without disturbing the other slots. */
    public VisualStyle withSlot(CosmeticSlot slot, String skinId) {
        if (slot == null) return this;
        String clean = cleanId(skinId);
        return switch (slot) {
            case HEAD      -> clean.equals(headSkin)     ? this : new VisualStyle(trims, clean, torsoSkin, backSkin, rightArmSkin, leftArmSkin, skinTints);
            case TORSO     -> clean.equals(torsoSkin)    ? this : new VisualStyle(trims, headSkin, clean, backSkin, rightArmSkin, leftArmSkin, skinTints);
            case BACK      -> clean.equals(backSkin)     ? this : new VisualStyle(trims, headSkin, torsoSkin, clean, rightArmSkin, leftArmSkin, skinTints);
            case RIGHT_ARM -> clean.equals(rightArmSkin) ? this : new VisualStyle(trims, headSkin, torsoSkin, backSkin, clean, leftArmSkin, skinTints);
            case LEFT_ARM  -> clean.equals(leftArmSkin)  ? this : new VisualStyle(trims, headSkin, torsoSkin, backSkin, rightArmSkin, clean, skinTints);
        };
    }

    public VisualStyle with(VisualPart part, Trim trim) {
        Map<VisualPart, Trim> copy = new LinkedHashMap<>(trims);
        Trim clean = (trim == null || part == null) ? Trim.DEFAULT : trim.clamped(part);
        if (clean.isDefault()) copy.remove(part);
        else copy.put(part, clean);
        return new VisualStyle(Map.copyOf(copy), headSkin, torsoSkin, backSkin, rightArmSkin, leftArmSkin, skinTints);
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
        return json;
    }

    public static VisualStyle fromJson(JsonObject json) {
        if (json == null || json.isEmpty()) return EMPTY;
        String legacySkin = "";
        String legacyBody = "";
        String legacyArm = "";
        boolean hasExplicitSlot = json.has(HEAD_KEY) || json.has(TORSO_KEY) || json.has(BACK_KEY)
            || json.has(RIGHT_ARM_KEY) || json.has(LEFT_ARM_KEY)
            || json.has(LEGACY_BODY_KEY) || json.has(LEGACY_ARM_KEY);
        String head = "";
        String torso = "";
        String back = "";
        String rightArm = "";
        String leftArm = "";
        boolean hasTorso = false;
        boolean hasBack = false;
        boolean hasRightArm = false;
        boolean hasLeftArm = false;
        Map<VisualPart, Trim> read = new LinkedHashMap<>();
        Map<CosmeticSlot, Integer> tints = new java.util.EnumMap<>(CosmeticSlot.class);
        for (var entry : json.entrySet()) {
            String key = entry.getKey();
            if (!entry.getValue().isJsonPrimitive()) continue;
            String val = entry.getValue().getAsString();
            if (SKIN_KEY.equals(key)) { if (EDITABLE) legacySkin = cleanId(val); continue; }
            if (HEAD_KEY.equals(key)) { if (EDITABLE) head = cleanId(val); continue; }
            if (TORSO_KEY.equals(key)) { if (EDITABLE) { torso = cleanId(val); hasTorso = true; } continue; }
            if (BACK_KEY.equals(key)) { if (EDITABLE) { back = cleanId(val); hasBack = true; } continue; }
            if (RIGHT_ARM_KEY.equals(key)) { if (EDITABLE) { rightArm = cleanId(val); hasRightArm = true; } continue; }
            if (LEFT_ARM_KEY.equals(key)) { if (EDITABLE) { leftArm = cleanId(val); hasLeftArm = true; } continue; }
            if (LEGACY_BODY_KEY.equals(key)) { if (EDITABLE) legacyBody = cleanId(val); continue; }
            if (LEGACY_ARM_KEY.equals(key)) { if (EDITABLE) legacyArm = cleanId(val); continue; }
            if (key.startsWith(SKIN_TINT_PREFIX)) { readSkinTint(key, val, tints); continue; }
            VisualPart part = VisualPart.of(key);
            if (part == null) continue;
            Trim trim = decode(val).clamped(part);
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
        return (read.isEmpty() && head.isEmpty() && torso.isEmpty() && back.isEmpty()
            && rightArm.isEmpty() && leftArm.isEmpty())
            ? EMPTY : new VisualStyle(Map.copyOf(read), head, torso, back, rightArm, leftArm, tints);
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
        return (read.isEmpty() && head.isEmpty() && torso.isEmpty() && back.isEmpty()
            && rightArm.isEmpty() && leftArm.isEmpty())
            ? EMPTY : new VisualStyle(Map.copyOf(read), head, torso, back, rightArm, leftArm, tints);
    }
}
