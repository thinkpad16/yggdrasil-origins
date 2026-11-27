package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.client.render.CustomVisualModels;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dota 2 Armory–inspired 3-column character wardrobe for Yggdrasil Origins.
 * <p>
 * Opens automatically as Step 3 right after choosing an origin (and path), and is also reachable
 * anytime via {@code /ygg customise}, {@code /ygg look}, {@code K}, or {@code L → Customise}.
 * <ul>
 *   <li><b>Left column:</b> Interactive 3D character studio (drag orbit, scroll zoom, poses,
 *       depth-safe rendering via {@link PreviewStudio}) + status dock, quick slot bar, Revert,
 *       Randomize, and Apply / Enter World CTA.</li>
 *   <li><b>Middle column:</b> Vertical Dota-style 7-slot rail: Full Sets, Head, Body (Front),
 *       Back, Right Arm, Left Arm, and Colours.</li>
 *   <li><b>Right column:</b> Rarity-tiered, filterable live-3D cosmetic card grid for Full Sets
 *       and granular per-slot mixing across all 5 body slots, plus Origin Colour Presets &amp;
 *       swatches (changing colours only, never geometry or part shapes).</li>
 * </ul>
 */
public final class CustomiseScreen extends Screen {

    // ---------------------------------------------------------------- palette

    private static final int RGB_BG       = 0x0C0E18;
    private static final int RGB_PANEL    = 0x11131C;
    private static final int RGB_CARD     = 0x161926;
    private static final int RGB_CARD_HI  = 0x1E2334;
    private static final int RGB_EDGE     = 0x2E3344;
    private static final int RGB_TEXT     = 0xF2F3F7;
    private static final int RGB_DIM      = 0x9AA0B4;
    private static final int RGB_ACCENT   = 0xFFD479;
    private static final int RGB_ACCENT2  = 0x7FD1FF;
    private static final int RGB_LOOKS    = 0xC9A7FF;
    private static final int RGB_OK       = 0x6FBF8F;
    private static final int RGB_OK_BG    = 0x183428;
    private static final int RGB_LOCK     = 0xE8A054;
    private static final int RGB_LOCK_BG  = 0x2B2016;

    private static final int HUES = 12;
    private static final int SHADES = 4;
    private static final int[] PALETTE = buildPalette();

    private static int[] buildPalette() {
        int[] out = new int[1 + HUES * SHADES + HUES];
        int at = 0;
        out[at++] = VisualStyle.NO_TINT;
        for (int shade = 0; shade < SHADES; shade++) {
            float value = 1.0F - shade * 0.22F;
            float sat = shade == 0 ? 0.38F : 0.72F;
            for (int hue = 0; hue < HUES; hue++) {
                out[at++] = Mth.hsvToRgb(hue / (float) HUES, sat, value);
            }
        }
        for (int step = 0; step < HUES; step++) {
            int grey = Math.round(240 - step * (225f / (HUES - 1)));
            out[at++] = (grey << 16) | (grey << 8) | grey;
        }
        return out;
    }

    // ---------------------------------------------------------------- Dota slot rail

    public enum Category {
        FULL_SETS("full_sets", null, GuiIcons::slotFullSets),
        HEAD("head", CosmeticSlot.HEAD, GuiIcons::slotHead),
        TORSO("torso", CosmeticSlot.TORSO, GuiIcons::slotTorso),
        BACK("back", CosmeticSlot.BACK, GuiIcons::slotBack),
        RIGHT_ARM("right_arm", CosmeticSlot.RIGHT_ARM, GuiIcons::slotRightArm),
        LEFT_ARM("left_arm", CosmeticSlot.LEFT_ARM, GuiIcons::slotLeftArm),
        COLOURS("colours", null, GuiIcons::slotColours);

        final String key;
        final CosmeticSlot slot;
        final YggButton.IconPainter icon;

        Category(String key, CosmeticSlot slot, YggButton.IconPainter icon) {
            this.key = key;
            this.slot = slot;
            this.icon = icon;
        }

        boolean isSkinGrid() {
            return this != COLOURS;
        }

        Component label() {
            return Component.translatable("gui.yggdrasil_origins.customise.cat." + key);
        }
    }

    private record HitRect(int x, int y, int w, int h, int id, String payload) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record SkinCardItem(boolean standard, SkinCatalog.Entry entry) {
        String id() {
            return standard ? "" : entry.id();
        }

        boolean unlocked() {
            return standard || ClientClasses.hasSkinUnlocked(entry.id());
        }

        boolean glow() {
            return !standard && entry.glow();
        }

        SkinCatalog.Rarity rarity() {
            return standard ? null : entry.rarity();
        }

        boolean legendary() {
            return !standard && entry.isLegendary();
        }

        Component title() {
            return standard
                ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                : Component.translatable(entry.translationKey());
        }
    }

    // ---------------------------------------------------------------- state

    private final Screen parent;
    private final boolean onboarding;

    private String originPath = "";
    private VisualProfile originProfile = VisualProfile.NONE;
    private final List<VisualPart> parts = new ArrayList<>();
    private final List<SkinCatalog.Entry> originSkins = new ArrayList<>();
    private List<Integer> ownPalette = List.of();
    private List<VisualProfile.Look> looks = List.of();

    private VisualStyle savedStyle = VisualStyle.EMPTY;
    private VisualStyle style = VisualStyle.EMPTY;
    /** Per-slot try-on preview map (Dota dressing room: mix locked and unlocked slots simultaneously). */
    private final EnumMap<CosmeticSlot, String> lockedPreview = new EnumMap<>(CosmeticSlot.class);
    private final ArrayDeque<VisualStyle> history = new ArrayDeque<>();

    private Category activeCategory = Category.FULL_SETS;
    private VisualPart selectedPart;
    private boolean filterOwned = true;
    private boolean filterLocked = true;
    private boolean filterLegendaryOnly = false;
    private boolean filterGlowOnly = false;
    private boolean sortByRarity = false;

    private float gridScroll = 0f;
    private float gridScrollTarget = 0f;
    private float gridScrollMax = 0f;
    private boolean draggingScroll = false;
    private double scrollGrabOffset = 0.0;
    private long scrolledAt = 0L;

    // 3D studio state
    private RemotePlayer stageStand;
    private RemotePlayer cardStand;
    private float viewYaw = 24.0F;
    private float targetYaw = 24.0F;
    private boolean glidingYaw = false;
    private float viewPitch = 7.0F;
    private float viewZoom = 1.0F;
    private boolean viewPaused = false;
    private int viewPose = PreviewStudio.POSE_STAND;
    private long turnedByHandAt = 0L;
    private boolean draggingStage = false;
    private static final long HOLD_MS = 4500L;

    // Hover turntable state for skin cards
    private String hoverCardKey = "";
    private long hoverCardSince = 0L;
    private int hoveredStudioBtn = 0;

    // Animation timing
    private final long openedAt = Util.getMillis();
    private long lastFrame = Util.getMillis();
    private float frameDt = 0f;
    private float railGlide = 0f;
    private boolean relayout = false;

    // Layout rects
    private int headerH;
    private int bodyTop, bodyBottom, bodyH;
    private int stageX, stageW, stageBottom;
    private int railX, railW;
    private int gridX, gridW;
    private int contentLeft, contentTop, contentRight, contentBottom;
    private int swatchSize = 13;
    private int swatchCols = 12;
    private int swatchGridY = 0;

    // Interactive widgets & hitboxes
    private YggButton backBtn;
    private YggButton randomBtn;
    private YggButton applyBtn;
    private YggButton revertBtn;
    private YggButton closeBtn;
    private final List<HitRect> stepHits = new ArrayList<>();
    private final List<HitRect> studioHits = new ArrayList<>();
    private final List<HitRect> quickSlotHits = new ArrayList<>();
    private final List<HitRect> railHits = new ArrayList<>();
    private final List<HitRect> filterHits = new ArrayList<>();
    private final List<HitRect> cardHits = new ArrayList<>();
    private final List<HitRect> partTabHits = new ArrayList<>();
    private final List<HitRect> actionHits = new ArrayList<>();
    private HitRect lockedDismissHit;
    private boolean hoveredLockedDismiss;
    private boolean hoveredSortBtn;
    private SkinCardItem hoveredSkinCard;
    private Category hoveredQuickCat;
    private Category hoveredRailCat;
    private String hoveredStepLabel;

    // ---------------------------------------------------------------- factories

    private CustomiseScreen(Screen parent, boolean onboarding) {
        super(Component.translatable("gui.yggdrasil_origins.customise.title"));
        this.parent = parent;
        this.onboarding = onboarding;
    }

    /** Opens on demand via {@code /ygg look} or {@code /ygg skin gui}. */
    public static CustomiseScreen create() {
        return new CustomiseScreen(null, false);
    }

    /** Opens as a child of another screen (e.g. from {@code L → Customise}). */
    public static CustomiseScreen create(Screen parent) {
        return new CustomiseScreen(parent, false);
    }

    /** Opens automatically right after choosing an origin &amp; path (Step 3 onboarding). */
    public static CustomiseScreen createOnboarding() {
        return new CustomiseScreen(null, true);
    }

    /** Called by network receivers whenever skins, origin choices, or visuals sync from server. */
    public void synced() {
        if (!lockedPreview.isEmpty()) {
            VisualStyle next = style;
            var it = lockedPreview.entrySet().iterator();
            boolean promoted = false;
            while (it.hasNext()) {
                var e = it.next();
                if (!e.getValue().isEmpty() && ClientClasses.hasSkinUnlocked(e.getValue())) {
                    next = next.withSlot(e.getKey(), e.getValue());
                    it.remove();
                    promoted = true;
                }
            }
            if (promoted) apply(next);
        }
        reloadData(history.isEmpty() && style.equals(savedStyle) && lockedPreview.isEmpty());
        relayout = true;
    }

    // ---------------------------------------------------------------- data

    private void reloadData(boolean resetStyleFromServer) {
        parts.clear();
        originSkins.clear();
        originPath = ClientClasses.currentOriginPath();
        if (!originPath.isEmpty()) {
            originSkins.addAll(SkinCatalog.forOrigin(originPath));
        }

        originProfile = resolveOriginProfile();
        parts.addAll(originProfile.parts());
        ownPalette = originProfile.palette();
        looks = originProfile.looks();

        if (resetStyleFromServer && minecraft != null && minecraft.player != null) {
            VisualStyle worn = ClientVisuals.styleOf(minecraft.player.getUUID());
            VisualStyle clean = sanitizeClientStyle(worn == null ? VisualStyle.EMPTY : worn);
            savedStyle = clean;
            style = clean;
        }

        ensureValidSelectedPart();
        pushPreview();
    }

    private VisualStyle sanitizeClientStyle(VisualStyle raw) {
        VisualStyle clean = raw;
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            String id = clean.slotSkin(slot);
            if (!id.isEmpty() && !ClientClasses.hasSkinUnlocked(id)) {
                clean = clean.withSlot(slot, "");
            }
        }
        return clean;
    }

    private VisualProfile resolveOriginProfile() {
        if (minecraft != null && minecraft.player != null) {
            VisualProfile synced = ClientVisuals.raw(minecraft.player.getUUID());
            if (!synced.isDefault() || synced.tint() != 0xFFFFFF) {
                return synced;
            }
        }
        VisualProfile merged = VisualProfile.NONE;
        for (ClientClasses.LayerInfo layer : ClientClasses.layers()) {
            var chosenId = ClientClasses.chosen(layer.id());
            if (chosenId.isEmpty()) continue;
            for (ClientClasses.ClassInfo info : layer.classes()) {
                if (info.id().equals(chosenId.get())) {
                    merged = merged.merge(info.visual());
                    break;
                }
            }
        }
        return merged;
    }

    private List<VisualPart> recolourableParts() {
        List<VisualPart> out = new ArrayList<>();
        for (VisualPart part : parts) {
            if (part.recolourable()) out.add(part);
        }
        return out;
    }

    private void ensureValidSelectedPart() {
        List<VisualPart> scoped = recolourableParts();
        if (!scoped.isEmpty()) {
            if (selectedPart == null || !scoped.contains(selectedPart)) {
                selectedPart = scoped.get(0);
            }
        } else {
            selectedPart = null;
        }
    }

    private boolean isPreviewingLocked() {
        for (String id : lockedPreview.values()) {
            if (!id.isEmpty() && !ClientClasses.hasSkinUnlocked(id)) return true;
        }
        return false;
    }

    private VisualStyle effectivePreviewStyle() {
        if (lockedPreview.isEmpty()) return style;
        VisualStyle out = style;
        for (var entry : lockedPreview.entrySet()) {
            out = out.withSlot(entry.getKey(), entry.getValue());
        }
        return out;
    }

    /** Returns the active skin ID actually rendering on {@code slot}, or {@code ""} for Standard. */
    private static String effectiveSlotSkin(VisualStyle st, CosmeticSlot slot) {
        if (st == null || slot == null) return "";
        String id = st.slotSkin(slot);
        if (id.isEmpty()) return "";
        CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(id);
        return (part != null && part.hasSlot(slot)) ? id : "";
    }

    private void pushPreview() {
        ClientVisuals.previewStyle(effectivePreviewStyle());
    }

    /** Returns all skin cards (Standard + matching origin skins) for Full Sets or a specific granular slot. */
    private List<SkinCardItem> allCardsFor(Category category) {
        List<SkinCardItem> all = new ArrayList<>();
        all.add(new SkinCardItem(true, null));
        for (SkinCatalog.Entry entry : originSkins) {
            if (category == Category.FULL_SETS) {
                all.add(new SkinCardItem(false, entry));
            } else if (category.slot != null) {
                CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(entry.id());
                if (part != null && part.hasSlot(category.slot)) {
                    all.add(new SkinCardItem(false, entry));
                }
            }
        }
        return all;
    }

    private List<SkinCardItem> filteredCardsFor(Category category) {
        List<SkinCardItem> out = new ArrayList<>();
        for (SkinCardItem item : allCardsFor(category)) {
            boolean owned = item.unlocked();
            if (owned && !filterOwned) continue;
            if (!owned && !filterLocked) continue;
            if (filterLegendaryOnly && !item.legendary()) continue;
            if (filterGlowOnly && !item.glow()) continue;
            out.add(item);
        }
        if (sortByRarity) {
            out.sort((a, b) -> {
                if (a.standard() != b.standard()) return a.standard() ? -1 : 1;
                if (a.standard()) return 0;
                int cmp = Integer.compare(b.rarity().tier(), a.rarity().tier());
                return cmp != 0 ? cmp : Integer.compare(a.entry().index(), b.entry().index());
            });
        }
        return out;
    }

    private int ownedCountFor(Category category) {
        int count = 0;
        for (SkinCardItem item : allCardsFor(category)) {
            if (item.unlocked()) count++;
        }
        return count;
    }

    private int totalCountFor(Category category) {
        return allCardsFor(category).size();
    }

    private int lockedCountFor(Category category) {
        return Math.max(0, totalCountFor(category) - ownedCountFor(category));
    }

    /** Checks whether a card in {@code category} is currently equipped in {@link #style}. */
    private boolean isCardEquipped(Category category, String skinId) {
        if (category == Category.FULL_SETS) {
            return matchesFullSet(style, skinId);
        }
        if (category.slot != null) {
            return effectiveSlotSkin(style, category.slot).equals(skinId);
        }
        return false;
    }

    /** Checks whether a card in {@code category} is currently active in the preview mannequin. */
    private boolean isCardDisplayed(Category category, String skinId) {
        VisualStyle shown = effectivePreviewStyle();
        if (category == Category.FULL_SETS) {
            return matchesFullSet(shown, skinId);
        }
        if (category.slot != null) {
            return effectiveSlotSkin(shown, category.slot).equals(skinId);
        }
        return false;
    }

    private static boolean matchesFullSet(VisualStyle st, String skinId) {
        if (skinId == null || skinId.isEmpty()) {
            for (CosmeticSlot slot : CosmeticSlot.values()) {
                if (!effectiveSlotSkin(st, slot).isEmpty()) return false;
            }
            return true;
        }
        CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(skinId);
        if (part == null) return st.skin().equals(skinId);
        boolean anySlot = false;
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            String worn = effectiveSlotSkin(st, slot);
            if (part.hasSlot(slot)) {
                anySlot = true;
                if (!skinId.equals(worn)) return false;
            } else if (!worn.isEmpty()) {
                return false;
            }
        }
        return anySlot;
    }

    /** Whether a built-in recolourable part is completely hidden behind custom Blockbench slot skin(s). */
    private static boolean isPartOverriddenByCustom(VisualStyle st, VisualPart part) {
        if (st == null || part == null) return false;
        if (part.anchor() == VisualPart.Anchor.ARM) {
            return !effectiveSlotSkin(st, CosmeticSlot.RIGHT_ARM).isEmpty()
                && !effectiveSlotSkin(st, CosmeticSlot.LEFT_ARM).isEmpty();
        }
        return !effectiveSlotSkin(st, part.cosmeticSlot()).isEmpty();
    }

    /** Clears custom skin slot(s) obscuring a built-in part so its standard colour becomes visible. */
    private VisualStyle clearSlotsForPart(VisualStyle st, VisualPart part) {
        if (part == null) return st;
        if (part.anchor() == VisualPart.Anchor.ARM) {
            lockedPreview.remove(CosmeticSlot.RIGHT_ARM);
            lockedPreview.remove(CosmeticSlot.LEFT_ARM);
            return st.withSlot(CosmeticSlot.RIGHT_ARM, "").withSlot(CosmeticSlot.LEFT_ARM, "");
        }
        CosmeticSlot slot = part.cosmeticSlot();
        lockedPreview.remove(slot);
        return st.withSlot(slot, "");
    }

    private SkinCatalog.Rarity rarityOfSkin(String skinId) {
        if (skinId == null || skinId.isEmpty()) return null;
        for (SkinCatalog.Entry e : originSkins) {
            if (e.id().equals(skinId)) return e.rarity();
        }
        return SkinCatalog.byId(skinId).map(SkinCatalog.Entry::rarity).orElse(null);
    }

    private boolean hasLegendaryInStyle(VisualStyle st) {
        if (st == null) return false;
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            String id = effectiveSlotSkin(st, slot);
            if (!id.isEmpty() && rarityOfSkin(id) == SkinCatalog.Rarity.LEGENDARY) return true;
        }
        return false;
    }

    private boolean isFullLegendarySet(VisualStyle st) {
        if (st == null) return false;
        for (SkinCatalog.Entry e : originSkins) {
            if (e.isLegendary() && matchesFullSet(st, e.id())) return true;
        }
        return false;
    }

    private static float defaultYawForSlot(CosmeticSlot slot) {
        return slot == null ? 24.0F : slot.defaultPreviewYaw();
    }

    // ---------------------------------------------------------------- layout & widgets

    @Override
    protected void init() {
        boolean firstLoad = originPath.isEmpty() && history.isEmpty() && lockedPreview.isEmpty();
        reloadData(firstLoad);

        int margin = 10;
        int gap = 7;
        headerH = 36;
        bodyTop = headerH + 6;
        bodyBottom = height - margin;
        bodyH = Math.max(120, bodyBottom - bodyTop);

        int usableW = Math.max(260, width - margin * 2 - gap * 2);
        stageW = Mth.clamp((int) (usableW * 0.34f), 130, 248);
        railW = Mth.clamp((int) (usableW * 0.20f), 94, 140);
        stageX = margin;
        railX = stageX + stageW + gap;
        gridX = railX + railW + gap;
        gridW = Math.max(120, width - margin - gridX);

        stageBottom = onboarding ? bodyBottom - 90 : bodyBottom - 64;
        contentLeft = gridX + 6;
        contentTop = bodyTop + 30;
        contentRight = gridX + gridW - 10;
        contentBottom = bodyBottom - 5;

        swatchSize = gridW >= 240 ? 14 : 12;
        swatchCols = Math.max(8, (contentRight - contentLeft - 4) / swatchSize);

        closeBtn = YggButton.ghost(width - margin - 22, 7, 22, 22, Component.empty(), b -> onClose());
        closeBtn.icon(GuiIcons::closeX, 9);
        closeBtn.setTooltip(Tooltip.create(
            Component.translatable("gui.yggdrasil_origins.customise.close_hint")));
        addRenderableWidget(closeBtn);

        int revertW = Mth.clamp(stageW / 3, 46, 68);
        int revertY = onboarding ? bodyBottom - 74 : bodyBottom - 48;
        revertBtn = YggButton.ghost(stageX + stageW - revertW, revertY, revertW, 22,
            Component.translatable("gui.yggdrasil_origins.customise.revert"), b -> revertAction());
        if (revertW >= 62) revertBtn.icon(GuiIcons::undo, 10);
        revertBtn.setTooltip(Tooltip.create(
            Component.translatable("gui.yggdrasil_origins.customise.revert_hint")));
        addRenderableWidget(revertBtn);

        backBtn = null;
        if (onboarding) {
            // Onboarding Step 3 dock: [<- Back] [Randomize] above full-width [Enter World]
            int midY = bodyBottom - 48;
            int halfW = (stageW - 5) / 2;
            backBtn = YggButton.ghost(stageX, midY, halfW, 22,
                Component.translatable("gui.yggdrasil_origins.picker.back"), b -> goBack());
            backBtn.setTooltip(Tooltip.create(
                Component.translatable("gui.yggdrasil_origins.customise.back_hint")));
            addRenderableWidget(backBtn);

            randomBtn = YggButton.ghost(stageX + halfW + 5, midY, stageW - halfW - 5, 22,
                Component.translatable("gui.yggdrasil_origins.customise.random"), b -> randomise());
            randomBtn.icon(GuiIcons::shuffle, 11);
            addRenderableWidget(randomBtn);

            int bottomY = bodyBottom - 22;
            applyBtn = YggButton.primary(stageX, bottomY, stageW, 22,
                Component.translatable("gui.yggdrasil_origins.customise.enter_world"), b -> confirm());
            applyBtn.icon(GuiIcons::check, 11);
            addRenderableWidget(applyBtn);
        } else {
            // Standalone customisation (/ygg customise / /ygg look): no Back button
            int bottomY = bodyBottom - 22;
            int randW = Mth.clamp((stageW - 6) * 44 / 100, 58, 102);
            int applyW = stageW - randW - 5;
            randomBtn = YggButton.ghost(stageX, bottomY, randW, 22,
                Component.translatable("gui.yggdrasil_origins.customise.random"), b -> randomise());
            randomBtn.icon(GuiIcons::shuffle, 11);
            addRenderableWidget(randomBtn);

            applyBtn = YggButton.primary(stageX + randW + 5, bottomY, applyW, 22,
                Component.translatable("gui.yggdrasil_origins.customise.done"), b -> confirm());
            if (applyW >= 78) applyBtn.icon(GuiIcons::check, 11);
            addRenderableWidget(applyBtn);
        }

        updateDockButtons();
    }

    private void updateDockButtons() {
        if (applyBtn != null) {
            applyBtn.active = !isPreviewingLocked();
            applyBtn.setTooltip(Tooltip.create(Component.translatable(
                isPreviewingLocked()
                    ? "gui.yggdrasil_origins.customise.locked_done_hint"
                    : (onboarding
                        ? "gui.yggdrasil_origins.customise.enter_world_hint"
                        : "gui.yggdrasil_origins.customise.done_hint"))));
        }
        if (revertBtn != null) {
            revertBtn.active = !lockedPreview.isEmpty() || !style.equals(savedStyle) || !style.isEmpty();
        }
        if (randomBtn != null) {
            randomBtn.active = !recolourableParts().isEmpty() || ownedCountFor(Category.FULL_SETS) > 1;
            randomBtn.setTooltip(Tooltip.create(
                Component.translatable("gui.yggdrasil_origins.customise.random_hint")));
        }
    }

    // ---------------------------------------------------------------- actions

    private void setCategory(Category next) {
        if (activeCategory == next) return;
        activeCategory = next;
        UiSounds.tab();
        gridScroll = 0f;
        gridScrollTarget = 0f;
        ensureValidSelectedPart();
        if (next.slot != null) {
            String curSlot = effectivePreviewStyle().slotSkin(next.slot);
            CustomVisualModels.CustomPart part = curSlot.isEmpty()
                ? null : CustomVisualModels.INSTANCE.get(curSlot);
            glideCameraTo(part != null
                ? part.preferredPreviewYaw(next.slot)
                : defaultYawForSlot(next.slot));
        }
        relayout = true;
    }

    /** Equips or previews a Full Set (when {@code cat == FULL_SETS}) or a single granular slot piece. */
    private void selectCard(Category cat, String skinId) {
        String clean = skinId == null ? "" : skinId;
        if (cat == Category.FULL_SETS) {
            if (clean.isEmpty()) {
                lockedPreview.clear();
                apply(style.withSkin(""));
                UiSounds.resetSlot();
                glideCameraTo(24.0F);
                relayout = true;
                return;
            }
            CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(clean);
            if (ClientClasses.hasSkinUnlocked(clean)) {
                lockedPreview.clear();
                VisualStyle next = style;
                for (CosmeticSlot slot : CosmeticSlot.values()) {
                    next = next.withSlot(slot, (part == null || part.hasSlot(slot)) ? clean : "");
                }
                apply(next);
                if (rarityOfSkin(clean) == SkinCatalog.Rarity.LEGENDARY) UiSounds.equipLegendary();
                else UiSounds.equip();
            } else {
                lockedPreview.clear();
                for (CosmeticSlot slot : CosmeticSlot.values()) {
                    lockedPreview.put(slot, (part == null || part.hasSlot(slot)) ? clean : "");
                }
                pushPreview();
                UiSounds.locked();
            }
            if (part != null) glideCameraTo(part.preferredPreviewYaw());
            updateDockButtons();
            relayout = true;
            return;
        }

        if (cat.slot != null) {
            CosmeticSlot slot = cat.slot;
            if (clean.isEmpty()) {
                lockedPreview.remove(slot);
                apply(style.withSlot(slot, ""));
                UiSounds.resetSlot();
                glideCameraTo(defaultYawForSlot(slot));
                relayout = true;
                return;
            }
            if (ClientClasses.hasSkinUnlocked(clean)) {
                lockedPreview.remove(slot);
                apply(style.withSlot(slot, clean));
                if (rarityOfSkin(clean) == SkinCatalog.Rarity.LEGENDARY) UiSounds.equipLegendary();
                else UiSounds.equip();
            } else {
                // Dota dressing room: preview ONLY this slot while keeping all other 4 slots intact!
                lockedPreview.put(slot, clean);
                pushPreview();
                UiSounds.locked();
            }
            CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(clean);
            glideCameraTo(part != null
                ? part.preferredPreviewYaw(slot)
                : defaultYawForSlot(slot));
            updateDockButtons();
            relayout = true;
        }
    }

    /** Right-click quick-clear on any slot in the middle rail or quick-slot bar. */
    private void clearCategorySlot(Category cat) {
        if (cat == Category.FULL_SETS) {
            boolean hadAnything = !lockedPreview.isEmpty() || style.hasSkin();
            lockedPreview.clear();
            apply(style.withSkin(""));
            if (hadAnything) UiSounds.resetSlot();
            glideCameraTo(24.0F);
            updateDockButtons();
            relayout = true;
            return;
        }
        if (cat.slot != null) {
            CosmeticSlot slot = cat.slot;
            boolean hadAnything = lockedPreview.containsKey(slot) || !style.slotSkin(slot).isEmpty();
            lockedPreview.remove(slot);
            apply(style.withSlot(slot, ""));
            if (hadAnything) UiSounds.resetSlot();
            glideCameraTo(defaultYawForSlot(slot));
            updateDockButtons();
            relayout = true;
            return;
        }
        // COLOURS: reset tints on all recolourable parts
        VisualStyle cleared = style;
        boolean changed = false;
        for (VisualPart part : recolourableParts()) {
            if (cleared.of(part).tint() != VisualStyle.NO_TINT) {
                cleared = cleared.with(part, VisualStyle.Trim.DEFAULT);
                changed = true;
            }
        }
        if (changed) {
            apply(cleared);
            UiSounds.resetSlot();
            relayout = true;
        }
    }

    private void dismissLockedPreview() {
        if (lockedPreview.isEmpty()) return;
        lockedPreview.clear();
        pushPreview();
        UiSounds.resetSlot();
        updateDockButtons();
        relayout = true;
    }

    private void goBack() {
        if (!onboarding) return;
        UiSounds.back();
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        ClientPlayNetworking.send(new YggPackets.Back(ClassManager.CUSTOMISE_BACK_TOKEN));
    }

    private void jumpToLayer(String layerId) {
        if (!onboarding || layerId == null || layerId.isEmpty()) return;
        UiSounds.back();
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        ClientPlayNetworking.send(new YggPackets.Back(ClassManager.OPEN_LAYER_PREFIX + layerId));
    }

    private void glideCameraTo(float yawDeg) {
        targetYaw = ((yawDeg % 360.0F) + 360.0F) % 360.0F;
        glidingYaw = true;
        turnedByHandAt = Util.getMillis();
    }

    private void flipCamera180() {
        float base = glidingYaw ? targetYaw : viewYaw;
        glideCameraTo(base + 180.0F);
        UiSounds.camera();
    }

    private void revertAction() {
        if (!lockedPreview.isEmpty()) {
            lockedPreview.clear();
            pushPreview();
            UiSounds.resetSlot();
            updateDockButtons();
            relayout = true;
            return;
        }
        if (!history.isEmpty()) {
            style = history.removeLast();
            pushPreview();
            UiSounds.resetSlot();
            updateDockButtons();
            relayout = true;
            return;
        }
        if (!style.isEmpty()) {
            apply(VisualStyle.EMPTY);
            UiSounds.resetSlot();
            relayout = true;
        }
    }

    private VisualStyle.Trim trim() {
        return selectedPart == null ? VisualStyle.Trim.DEFAULT : style.of(selectedPart);
    }

    /** Changes ONLY colour tint on the selected recolourable part — never geometry or shape. */
    private void paintSelectedPart(int tint) {
        if (selectedPart == null || !selectedPart.recolourable()) return;
        VisualStyle next = style;
        if (isPartOverriddenByCustom(next, selectedPart)) {
            next = clearSlotsForPart(next, selectedPart);
        } else if (selectedPart.anchor() != VisualPart.Anchor.ARM) {
            lockedPreview.remove(selectedPart.cosmeticSlot());
        }
        apply(next.with(selectedPart, VisualStyle.Trim.DEFAULT.withTint(tint).clamped(selectedPart)));
        UiSounds.swatch();
    }

    private void apply(VisualStyle next) {
        if (next.equals(style)) {
            pushPreview();
            updateDockButtons();
            return;
        }
        history.addLast(style);
        while (history.size() > 24) history.removeFirst();
        style = next;
        pushPreview();
        updateDockButtons();
    }

    /** Checks ONLY whether every recolourable part wears this preset's colour tint (never shape/size). */
    private boolean wearingLook(VisualProfile.Look look) {
        List<VisualPart> recolour = recolourableParts();
        if (recolour.isEmpty()) return false;
        VisualStyle shown = effectivePreviewStyle();
        for (VisualPart part : recolour) {
            if (isPartOverriddenByCustom(shown, part)) return false;
            if (shown.of(part).tint() != look.tint()) return false;
        }
        return true;
    }

    /**
     * Applies ONLY the preset's colour tint to recolourable parts — never changes part shapes,
     * variants (e.g. elf earring shape), or sizes!
     */
    private void applyLook(VisualProfile.Look look) {
        VisualStyle painted = style;
        for (VisualPart part : recolourableParts()) {
            if (isPartOverriddenByCustom(painted, part)) {
                painted = clearSlotsForPart(painted, part);
            } else if (part.anchor() != VisualPart.Anchor.ARM) {
                lockedPreview.remove(part.cosmeticSlot());
            }
            painted = painted.with(part, VisualStyle.Trim.DEFAULT.withTint(look.tint()).clamped(part));
        }
        apply(painted);
        UiSounds.swatch();
        relayout = true;
    }

    private void colourAll() {
        int tint = trim().tint();
        VisualStyle painted = style;
        for (VisualPart part : recolourableParts()) {
            if (isPartOverriddenByCustom(painted, part)) {
                painted = clearSlotsForPart(painted, part);
            } else if (part.anchor() != VisualPart.Anchor.ARM) {
                lockedPreview.remove(part.cosmeticSlot());
            }
            painted = painted.with(part, VisualStyle.Trim.DEFAULT.withTint(tint).clamped(part));
        }
        apply(painted);
        UiSounds.swatch();
        relayout = true;
    }

    private void randomise() {
        var rng = new java.util.Random();
        if (activeCategory.isSkinGrid()) {
            List<String> unlocked = new ArrayList<>();
            for (SkinCardItem item : allCardsFor(activeCategory)) {
                if (item.unlocked()) unlocked.add(item.id());
            }
            if (unlocked.size() > 1) {
                String current = activeCategory == Category.FULL_SETS
                    ? style.skin()
                    : effectiveSlotSkin(style, activeCategory.slot);
                String pick = unlocked.get(rng.nextInt(unlocked.size()));
                if (pick.equals(current)) {
                    pick = unlocked.get((unlocked.indexOf(pick) + 1) % unlocked.size());
                }
                selectCard(activeCategory, pick);
                return;
            }
        }
        List<VisualPart> recolour = recolourableParts();
        if (recolour.isEmpty()) return;
        VisualStyle rolled = style;
        for (VisualPart part : recolour) {
            if (isPartOverriddenByCustom(rolled, part)) {
                rolled = clearSlotsForPart(rolled, part);
            } else if (part.anchor() != VisualPart.Anchor.ARM) {
                lockedPreview.remove(part.cosmeticSlot());
            }
            int tint = !ownPalette.isEmpty() && rng.nextInt(3) > 0
                ? ownPalette.get(rng.nextInt(ownPalette.size()))
                : PALETTE[1 + rng.nextInt(PALETTE.length - 1)];
            rolled = rolled.with(part, VisualStyle.Trim.DEFAULT.withTint(tint).clamped(part));
        }
        apply(rolled);
        UiSounds.swatch();
        relayout = true;
    }

    private void resetCamera() {
        VisualStyle shown = effectivePreviewStyle();
        float yaw = 24.0F;
        if (activeCategory.slot != null) {
            String id = shown.slotSkin(activeCategory.slot);
            CustomVisualModels.CustomPart part = id.isEmpty() ? null : CustomVisualModels.INSTANCE.get(id);
            yaw = part != null ? part.preferredPreviewYaw(activeCategory.slot)
                : defaultYawForSlot(activeCategory.slot);
        } else if (!shown.skin().isEmpty()) {
            CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(shown.skin());
            if (part != null) yaw = part.preferredPreviewYaw();
        }
        viewYaw = yaw;
        targetYaw = yaw;
        glidingYaw = false;
        viewPitch = 7.0F;
        viewZoom = 1.0F;
        viewPaused = false;
        turnedByHandAt = 0L;
        UiSounds.camera();
    }

    private void confirm() {
        if (isPreviewingLocked()) return;
        boolean changed = !style.equals(savedStyle);
        JsonObject json = style.toJson();
        ClientPlayNetworking.send(new YggPackets.Style(json.toString()));
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        if (minecraft != null) {
            if (!onboarding && changed && minecraft.player != null) {
                minecraft.player.displayClientMessage(
                    Component.translatable("message.yggdrasil_origins.look_saved")
                        .withStyle(ChatFormatting.GREEN), true);
            }
            minecraft.setScreen(parent);
        }
    }

    @Override
    public void onClose() {
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        if (minecraft != null) minecraft.setScreen(parent);
    }

    // ---------------------------------------------------------------- animation

    private void advance() {
        long now = Util.getMillis();
        float dt = Mth.clamp((now - lastFrame) / 1000f, 0f, 0.1f);
        lastFrame = now;
        frameDt = dt;
        float speed = Math.min(1f, dt * 14f);
        gridScroll = Mth.lerp(speed, gridScroll, gridScrollTarget);
        railGlide = Mth.lerp(Math.min(1f, dt * 16f), railGlide, activeCategory.ordinal());
        if (Math.abs(railGlide - activeCategory.ordinal()) < 0.004f) railGlide = activeCategory.ordinal();
        if (glidingYaw && !draggingStage) {
            float diff = Mth.wrapDegrees(targetYaw - viewYaw);
            if (Math.abs(diff) < 0.6f) {
                viewYaw = targetYaw;
                glidingYaw = false;
            } else {
                viewYaw = ((viewYaw + diff * Math.min(1f, dt * 11f)) % 360f + 360f) % 360f;
            }
        } else if (!viewPaused && !draggingStage && now - turnedByHandAt > HOLD_MS) {
            viewYaw = (viewYaw + dt * 18f) % 360f;
        }
    }

    private float entryProgress() {
        float raw = Mth.clamp((Util.getMillis() - openedAt) / 220f, 0f, 1f);
        return 1f - (1f - raw) * (1f - raw) * (1f - raw);
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFB0C0E18);
        float in = entryProgress();
        int auraRgb = originProfile.tint() == 0xFFFFFF ? RGB_ACCENT2 : originProfile.tint();
        graphics.fillGradient(0, 0, width, 68, withAlpha(auraRgb, 0.08f * in), withAlpha(RGB_BG, 0f));

        renderHeader(graphics, in, mouseX, mouseY);
        renderLeftColumn(graphics, in, mouseX, mouseY, auraRgb);
        renderMiddleRail(graphics, in, mouseX, mouseY);
        renderRightPanel(graphics, in, mouseX, mouseY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        advance();
        if (relayout) {
            relayout = false;
            rebuildWidgets();
        }

        float in = entryProgress();
        if (backBtn != null) backBtn.fade(in);
        if (randomBtn != null) randomBtn.fade(in);
        if (applyBtn != null) applyBtn.fade(in);
        if (revertBtn != null) revertBtn.fade(in);
        if (closeBtn != null) closeBtn.fade(in);

        super.render(graphics, mouseX, mouseY, partialTick);

        if (hoveredLockedDismiss) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.clear_locked_tip"), mouseX, mouseY);
        } else if (hoveredSortBtn) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.sort_tip"), mouseX, mouseY);
        } else if (hoveredSkinCard != null) {
            renderSkinCardTooltip(graphics, hoveredSkinCard, mouseX, mouseY);
        } else if (hoveredQuickCat != null) {
            renderSlotTooltip(graphics, hoveredQuickCat, mouseX, mouseY);
        } else if (hoveredRailCat != null) {
            renderSlotTooltip(graphics, hoveredRailCat, mouseX, mouseY);
        } else if (hoveredStepLabel != null) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.step_back_tip", hoveredStepLabel),
                mouseX, mouseY);
        } else if (hoveredStudioBtn > 0) {
            Component tip = studioBtnTooltip(hoveredStudioBtn);
            if (tip != null) graphics.renderTooltip(font, tip, mouseX, mouseY);
        }
    }

    private void renderSlotTooltip(GuiGraphics graphics, Category cat, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>();
        lines.add(cat.label().copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        VisualStyle shown = effectivePreviewStyle();
        if (cat == Category.FULL_SETS) {
            lines.add(Component.literal(activeLoadoutDisplayName())
                .withStyle(isPreviewingLocked() ? ChatFormatting.GOLD
                    : (isFullLegendarySet(shown) ? ChatFormatting.GOLD : ChatFormatting.AQUA)));
        } else if (cat.slot != null) {
            String sid = effectiveSlotSkin(shown, cat.slot);
            boolean lockedSlot = lockedPreview.containsKey(cat.slot) && !sid.isEmpty() && !ClientClasses.hasSkinUnlocked(sid);
            SkinCatalog.Rarity r = rarityOfSkin(sid);
            ChatFormatting col = lockedSlot ? ChatFormatting.GOLD
                : (sid.isEmpty() ? ChatFormatting.GRAY : (r != null ? r.chatColor() : ChatFormatting.GREEN));
            lines.add(Component.literal(slotDisplayName(sid)).withStyle(col));
            if (r != null) {
                lines.add(Component.literal("★ ")
                    .append(Component.translatable(r.translationKey()))
                    .withStyle(r.chatColor()));
            }
        } else {
            boolean tinted = recolourableParts().stream().anyMatch(p -> style.of(p).tint() != VisualStyle.NO_TINT);
            lines.add(Component.translatable(tinted
                    ? "gui.yggdrasil_origins.customise.colours_custom"
                    : "gui.yggdrasil_origins.customise.skin_standard")
                .withStyle(tinted ? ChatFormatting.AQUA : ChatFormatting.GRAY));
        }
        if (isCategoryActiveOrModified(cat)) {
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.slot_right_click_reset")
                .withStyle(ChatFormatting.DARK_GRAY));
        }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private String slotDisplayName(String skinId) {
        if (skinId == null || skinId.isEmpty()) {
            return Component.translatable("gui.yggdrasil_origins.customise.skin_standard").getString();
        }
        for (SkinCatalog.Entry e : originSkins) {
            if (e.id().equals(skinId)) {
                return "#" + e.index() + " · " + Component.translatable(e.translationKey()).getString();
            }
        }
        return skinId;
    }

    private Component studioBtnTooltip(int id) {
        return switch (id) {
            case 2 -> Component.translatable("gui.yggdrasil_origins.customise.studio.pause");
            case 4 -> Component.translatable("gui.yggdrasil_origins.customise.studio.reset");
            case 5 -> Component.translatable("gui.yggdrasil_origins.customise.studio.pose");
            case 6 -> Component.translatable("gui.yggdrasil_origins.customise.studio.flip");
            default -> null;
        };
    }

    private void renderHeader(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        stepHits.clear();
        hoveredStepLabel = null;
        int margin = 10;
        int crestX = margin;
        int crestY = 4;
        int crestSize = 28;
        int crestAura = originProfile.tint() == 0xFFFFFF ? RGB_ACCENT : originProfile.tint();
        rounded(graphics, crestX, crestY, crestX + crestSize, crestY + crestSize, withAlpha(RGB_CARD, 0.94f * in));
        graphics.fill(crestX + 2, crestY + 2, crestX + crestSize - 2, crestY + crestSize - 2,
            withAlpha(crestAura, 0.14f * in));
        frame(graphics, crestX, crestY, crestX + crestSize, crestY + crestSize, withAlpha(RGB_ACCENT, 0.80f * in));
        ItemStack icon = originIcon();
        if (!icon.isEmpty()) {
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(crestX + crestSize / 2f, crestY + crestSize / 2f, 0f);
            pose.scale(1.35f, 1.35f, 1f);
            pose.translate(-8f, -8f, 0f);
            graphics.renderItem(icon, 0, 0);
            pose.popPose();
        }

        Component originComp = originName();
        String originText = (originComp != null ? originComp.getString() : title.getString())
            .toUpperCase(Locale.ROOT);
        Component pathComp = pathName();
        String catText = activeCategory.label().getString().toUpperCase(Locale.ROOT);
        int tx = crestX + crestSize + 8;
        int ty = 14;
        graphics.drawString(font, originText, tx, ty, withAlpha(RGB_ACCENT, in), true);
        tx += font.width(originText) + 5;
        if (pathComp != null) {
            String pathStr = "· " + pathComp.getString().toUpperCase(Locale.ROOT);
            if (tx + font.width(pathStr) + 190 < width - margin - 26) {
                graphics.drawString(font, pathStr, tx, ty, withAlpha(RGB_ACCENT2, 0.92f * in), false);
                tx += font.width(pathStr) + 6;
            }
        }
        graphics.drawString(font, "—", tx, ty, withAlpha(RGB_DIM, 0.7f * in), false);
        tx += font.width("—") + 6;
        int rightLimit = width - margin - 28;
        String clippedCat = trimToWidth(catText, Math.max(40, rightLimit - tx - 140));
        graphics.drawString(font, clippedCat, tx, ty, withAlpha(RGB_TEXT, in), false);

        int pillsRight = width - margin - 28;
        if (onboarding) {
            renderOnboardingSteps(graphics, tx + font.width(clippedCat) + 10, pillsRight, in, mouseX, mouseY);
        } else if (!originSkins.isEmpty()) {
            int unlocked = Math.max(0, ownedCountFor(Category.FULL_SETS) - 1);
            Component badge = Component.translatable("gui.yggdrasil_origins.customise.skins_progress",
                unlocked, originSkins.size());
            int bw = font.width(badge) + 14;
            int bx = pillsRight - bw;
            if (bx > tx + font.width(clippedCat) + 8) {
                int pillRgb = unlocked > 0 ? RGB_OK : RGB_LOCK;
                rounded(graphics, bx, 10, bx + bw, 26, withAlpha(RGB_CARD, 0.9f * in));
                frame(graphics, bx, 10, bx + bw, 26, withAlpha(pillRgb, 0.65f * in));
                graphics.drawString(font, badge, bx + 7, 14, withAlpha(pillRgb, in), false);
            }
        }

        graphics.fillGradient(margin, headerH, width - margin, headerH + 1,
            withAlpha(RGB_ACCENT, 0.55f * in), withAlpha(RGB_EDGE, 0.15f * in));
    }

    private void renderOnboardingSteps(GuiGraphics graphics, int minLeftX, int rightEdge, float in,
                                       int mouseX, int mouseY) {
        List<ClientClasses.LayerInfo> layers = ClientClasses.layers();
        List<String> labels = new ArrayList<>();
        int totalW = 0;
        for (int i = 0; i < layers.size(); i++) {
            String lbl = "✓ " + layers.get(i).title().getString();
            labels.add(lbl);
            totalW += font.width(lbl) + 10 + (i > 0 ? 10 : 0);
        }
        String lastLbl = (layers.size() + 1) + ". " + title.getString();
        labels.add(lastLbl);
        totalW += font.width(lastLbl) + 10 + (layers.isEmpty() ? 0 : 10);

        int x = rightEdge - totalW;
        if (x < minLeftX) {
            String compact = (layers.size() + 1) + "/" + (layers.size() + 1) + " · " + title.getString();
            int w = font.width(compact) + 10;
            int bx = rightEdge - w;
            if (bx >= minLeftX) {
                rounded(graphics, bx, 10, bx + w, 26, withAlpha(RGB_ACCENT, 0.16f * in));
                frame(graphics, bx, 10, bx + w, 26, withAlpha(RGB_ACCENT, 0.85f * in));
                graphics.drawString(font, compact, bx + 5, 14, withAlpha(RGB_ACCENT, in), false);
            }
            return;
        }
        int y = 10;
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) {
                graphics.drawString(font, "›", x + 2, y + 4, withAlpha(RGB_DIM, 0.65f * in), false);
                x += 10;
            }
            String lbl = labels.get(i);
            int w = font.width(lbl) + 10;
            boolean active = i == labels.size() - 1;
            boolean over = false;
            if (!active && i < layers.size()) {
                HitRect hit = new HitRect(x, y, w, 16, i, layers.get(i).id().toString());
                stepHits.add(hit);
                over = hit.contains(mouseX, mouseY);
                if (over) hoveredStepLabel = layers.get(i).title().getString();
            }
            int accent = active ? RGB_ACCENT : (over ? RGB_ACCENT2 : RGB_OK);
            rounded(graphics, x, y, x + w, y + 16,
                withAlpha(active ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_PANEL), (active ? 0.18f : 0.88f) * in));
            frame(graphics, x, y, x + w, y + 16, withAlpha(accent, (active || over ? 0.90f : 0.55f) * in));
            graphics.drawString(font, lbl, x + 5, y + 4, withAlpha(accent, in), false);
            x += w;
        }
    }

    // ---------------------------------------------------------------- Left column (3D Studio + Dock)

    private void renderLeftColumn(GuiGraphics graphics, float in, int mouseX, int mouseY, int auraRgb) {
        studioHits.clear();
        quickSlotHits.clear();
        lockedDismissHit = null;
        hoveredLockedDismiss = false;
        hoveredQuickCat = null;
        hoveredStudioBtn = 0;

        panel(graphics, stageX, bodyTop, stageW, stageBottom - bodyTop, in);
        int x0 = stageX + 3;
        int x1 = stageX + stageW - 3;
        int y0 = bodyTop + 3;
        int y1 = stageBottom - 20;

        int centerX = (x0 + x1) / 2;
        int bottomY = y0 + (int) ((y1 - y0) * 0.87f);
        int baseSize = Math.max(22, Math.min((int) ((x1 - x0) * 0.52f), (int) ((bottomY - y0) / 2.65f)));
        int size = Math.max(16, Math.round(baseSize * viewZoom));

        graphics.enableScissor(x0, y0, x1, y1);
        VisualStyle shownStage = effectivePreviewStyle();
        boolean stageLegendary = hasLegendaryInStyle(shownStage);
        int stageAura = stageLegendary ? SkinCatalog.Rarity.LEGENDARY.rgb() : auraRgb;
        graphics.fillGradient(x0, y0, x1, y1,
            withAlpha(stageLegendary ? 0x1D160B : 0x0F1220, in),
            withAlpha(0x090B14, in));
        for (int ring = 5; ring >= 1; ring--) {
            int halfW = Math.round(size * (0.28f + ring * 0.18f));
            int halfH = Math.round(size * (0.42f + ring * 0.22f));
            int cy = bottomY - Math.round(size * 0.95f);
            rounded(graphics, Math.max(x0 + 1, centerX - halfW), Math.max(y0 + 1, cy - halfH),
                Math.min(x1 - 1, centerX + halfW), Math.min(y1 - 1, cy + halfH),
                withAlpha(stageAura, (stageLegendary ? 0.048f : 0.036f) * in));
        }
        int floorW = Math.round(size * 0.68f);
        graphics.fill(centerX - floorW, bottomY - 1, centerX + floorW, bottomY + 1,
            withAlpha(stageAura, (stageLegendary ? 0.26f : 0.14f) * in));
        for (int step = 0; step < 3; step++) {
            int half = Math.round(size * (0.56f - step * 0.14f));
            graphics.fill(centerX - half, bottomY - 2 + step, centerX + half, bottomY + step,
                withAlpha(0x04050A, (0.42f - step * 0.10f) * in));
        }

        stageStand = PreviewStudio.ensureMannequin(stageStand);
        if (stageStand != null) {
            PreviewStudio.applyPose(stageStand, viewPose, frameDt);
            ClientVisuals.preview(originProfile);
            ClientVisuals.previewStyle(shownStage);
            try {
                PreviewStudio.renderEntity(graphics, centerX, bottomY, size, viewYaw, viewPitch, stageStand);
            } finally {
                ClientVisuals.preview(null);
            }
        }

        if (isPreviewingLocked()) {
            Component banner = Component.translatable("gui.yggdrasil_origins.customise.locked_banner");
            int dismissW = 14;
            int bw = Math.min(x1 - x0 - 8, font.width(banner) + 28 + dismissW);
            int bx = centerX - bw / 2;
            int by = y0 + 4;
            rounded(graphics, bx, by, bx + bw, by + 18, withAlpha(RGB_LOCK_BG, 0.94f * in));
            frame(graphics, bx, by, bx + bw, by + 18, withAlpha(RGB_LOCK, 0.85f * in));
            GuiIcons.lock(graphics, bx + 5, by + 3, withAlpha(RGB_LOCK, in));
            graphics.drawString(font, trimToWidth(banner.getString(), Math.max(16, bw - 24 - dismissW)),
                bx + 19, by + 5, withAlpha(RGB_LOCK, in), false);
            int dx = bx + bw - dismissW - 2;
            int dy = by + 2;
            lockedDismissHit = new HitRect(dx, dy, dismissW, 14, 1, "");
            hoveredLockedDismiss = lockedDismissHit.contains(mouseX, mouseY);
            if (hoveredLockedDismiss) {
                rounded(graphics, dx, dy, dx + dismissW, dy + 14, withAlpha(RGB_LOCK, 0.30f * in));
            }
            GuiIcons.closeX(graphics, dx + 2, dy + 2,
                withAlpha(hoveredLockedDismiss ? RGB_TEXT : RGB_LOCK, in));
        } else {
            String turn = trimToWidth(
                Component.translatable("gui.yggdrasil_origins.customise.turn").getString(),
                x1 - x0 - 34);
            graphics.drawString(font, turn, x0 + 4, y0 + 3, withAlpha(RGB_DIM, 0.55f * in), false);
        }

        if (Math.abs(originProfile.height() - 1.0F) > 0.015F || Math.abs(originProfile.width() - 1.0F) > 0.015F) {
            String badge = String.format(Locale.ROOT, "%.2f×", originProfile.height());
            int bw = font.width(badge) + 6;
            rounded(graphics, x1 - bw - 2, y0 + 2, x1 - 2, y0 + 13, withAlpha(RGB_PANEL, 0.85f * in));
            frame(graphics, x1 - bw - 2, y0 + 2, x1 - 2, y0 + 13, withAlpha(RGB_EDGE, 0.8f * in));
            graphics.drawString(font, badge, x1 - bw + 1, y0 + 4, withAlpha(RGB_ACCENT2, in), false);
        }

        String activeName = activeLoadoutDisplayName();
        if (!activeName.isEmpty() && y1 - y0 >= 86) {
            boolean fullLeg = isFullLegendarySet(shownStage);
            int crownW = fullLeg ? 14 : 0;
            String clipped = trimToWidth(activeName, x1 - x0 - 14 - crownW);
            int nw = font.width(clipped) + 10 + crownW;
            int nx = centerX - nw / 2;
            int ny = y1 - 15;
            int legRgb = SkinCatalog.Rarity.LEGENDARY.rgb();
            int plateAccent = fullLeg ? legRgb
                : (isPreviewingLocked() ? RGB_LOCK : (!shownStage.hasSkin() ? RGB_EDGE : RGB_ACCENT));
            rounded(graphics, nx, ny, nx + nw, ny + 13,
                withAlpha(fullLeg ? 0x261B0A : RGB_PANEL, 0.88f * in));
            frame(graphics, nx, ny, nx + nw, ny + 13, withAlpha(plateAccent, (fullLeg ? 0.92f : 0.72f) * in));
            if (fullLeg) {
                GuiIcons.rarityCrown(graphics, nx + 4, ny + 2, withAlpha(legRgb, in));
            }
            graphics.drawString(font, clipped, nx + 5 + crownW, ny + 3,
                withAlpha(fullLeg ? legRgb : (isPreviewingLocked() ? RGB_LOCK : RGB_TEXT), in), false);
        }
        graphics.disableScissor();

        // Compact interactive studio controls bar along the bottom of the 3D stage
        int cy = stageBottom - 18;
        int btnH = 15;
        int btnW = stageW >= 186 ? 17 : 15;
        String poseText = Component.translatable(PreviewStudio.poseTranslationKey(viewPose)).getString();
        int iconsW = btnW * 5 + 8;
        int poseW = Math.min(x1 - x0 - iconsW - 4, Math.max(26, font.width(poseText) + 8));
        boolean showPose = poseW >= 24;
        int groupW = iconsW + (showPose ? 3 + poseW : 0);
        int cx = centerX - groupW / 2;

        drawMiniIconBtn(graphics, cx, cy, btnW, btnH, GuiIcons::arrowLeft, 1, false, in, mouseX, mouseY);
        cx += btnW + 2;
        drawMiniIconBtn(graphics, cx, cy, btnW, btnH,
            viewPaused ? GuiIcons::play : GuiIcons::pause, 2, viewPaused, in, mouseX, mouseY);
        cx += btnW + 2;
        drawMiniIconBtn(graphics, cx, cy, btnW, btnH, GuiIcons::arrowRight, 3, false, in, mouseX, mouseY);
        cx += btnW + 2;
        drawMiniIconBtn(graphics, cx, cy, btnW, btnH, GuiIcons::flipView, 6, false, in, mouseX, mouseY);
        cx += btnW + 2;
        drawMiniIconBtn(graphics, cx, cy, btnW, btnH, GuiIcons::resetOrbit, 4, false, in, mouseX, mouseY);
        cx += btnW + 3;
        if (showPose) {
            drawMiniBtn(graphics, cx, cy, poseW, btnH, trimToWidth(poseText, poseW - 6),
                5, viewPose != PreviewStudio.POSE_STAND, in, mouseX, mouseY);
        }

        // Dota-style status header ("PREVIEWING" / "MODIFIED" / "EQUIPPED")
        int statusY = stageBottom + 4;
        Component statusComp;
        int statusColor;
        if (isPreviewingLocked()) {
            statusComp = Component.translatable("gui.yggdrasil_origins.customise.previewing");
            statusColor = RGB_LOCK;
        } else if (!style.equals(savedStyle)) {
            statusComp = Component.translatable("gui.yggdrasil_origins.customise.modified");
            statusColor = RGB_ACCENT2;
        } else {
            statusComp = Component.translatable("gui.yggdrasil_origins.customise.equipped_state");
            statusColor = RGB_OK;
        }
        String statusStr = statusComp.getString();
        graphics.drawString(font, statusStr, stageX + (stageW - font.width(statusStr)) / 2,
            statusY, withAlpha(statusColor, in), false);

        // Quick-slot icon bar (7 Dota slots matching the middle rail 1-to-1)
        int revertW = Mth.clamp(stageW / 3, 46, 68);
        int barW = stageW - revertW - 4;
        int slotY = onboarding ? bodyBottom - 74 : bodyBottom - 48;
        int slotH = 22;
        Category[] quickCats = Category.values();
        int slotGap = barW < 130 ? 1 : 2;
        int slotSize = Math.min(20, Math.max(10, (barW - (quickCats.length - 1) * slotGap) / quickCats.length));
        int totalSlotsW = quickCats.length * slotSize + (quickCats.length - 1) * slotGap;
        int sx = stageX + Math.max(0, (barW - totalSlotsW) / 2);
        float iconScale = slotSize >= 20 ? 1.0f : Math.max(0.55f, (slotSize - 2) / 16.0f);
        int scaledPx = Math.round(16f * iconScale);
        for (int i = 0; i < quickCats.length; i++) {
            Category cat = quickCats[i];
            int bx = sx + i * (slotSize + slotGap);
            if (bx + slotSize > stageX + barW + 1) break;
            HitRect hit = new HitRect(bx, slotY, slotSize, slotH, i, cat.name());
            quickSlotHits.add(hit);
            boolean active = activeCategory == cat;
            boolean over = hit.contains(mouseX, mouseY);
            if (over) hoveredQuickCat = cat;
            boolean hasActivity = isCategoryActiveOrModified(cat);
            SkinCatalog.Rarity catRarity = categoryEquippedRarity(cat, shownStage);
            int activeBorder = catRarity == SkinCatalog.Rarity.LEGENDARY
                ? SkinCatalog.Rarity.LEGENDARY.rgb() : RGB_OK;
            int border = active ? RGB_ACCENT : (over ? RGB_ACCENT2 : (hasActivity ? activeBorder : RGB_EDGE));
            rounded(graphics, bx, slotY, bx + slotSize, slotY + slotH,
                withAlpha(active ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_CARD), (active ? 0.20f : 0.90f) * in));
            frame(graphics, bx, slotY, bx + slotSize, slotY + slotH, withAlpha(border, in));
            GuiIcons.drawScaled(graphics, bx + (slotSize - scaledPx) / 2, slotY + (slotH - scaledPx) / 2,
                iconScale, cat.icon, withAlpha(active ? RGB_ACCENT
                    : (catRarity == SkinCatalog.Rarity.LEGENDARY ? SkinCatalog.Rarity.LEGENDARY.rgb()
                    : (over ? RGB_TEXT : RGB_DIM)), in));
        }
    }

    private SkinCatalog.Rarity categoryEquippedRarity(Category cat, VisualStyle shown) {
        if (cat == Category.FULL_SETS) {
            return isFullLegendarySet(shown) ? SkinCatalog.Rarity.LEGENDARY : null;
        }
        if (cat.slot != null) {
            return rarityOfSkin(effectiveSlotSkin(shown, cat.slot));
        }
        return null;
    }

    private boolean isCategoryActiveOrModified(Category cat) {
        VisualStyle shown = effectivePreviewStyle();
        return switch (cat) {
            case FULL_SETS -> shown.hasSkin();
            case HEAD, TORSO, BACK, RIGHT_ARM, LEFT_ARM -> !effectiveSlotSkin(shown, cat.slot).isEmpty();
            case COLOURS -> recolourableParts().stream().anyMatch(p -> style.of(p).tint() != VisualStyle.NO_TINT);
        };
    }

    private void drawMiniIconBtn(GuiGraphics graphics, int x, int y, int w, int h, YggButton.IconPainter icon,
                                 int id, boolean active, float in, int mouseX, int mouseY) {
        HitRect hit = new HitRect(x, y, w, h, id, "");
        studioHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);
        if (over) hoveredStudioBtn = id;
        int accent = active ? RGB_ACCENT : RGB_ACCENT2;
        rounded(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_CARD, (over ? 0.26f : active ? 0.16f : 0.85f) * in));
        frame(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_EDGE, (over || active ? 0.85f : 0.65f) * in));
        icon.paint(graphics, x + (w - 7) / 2, y + (h - 7) / 2,
            withAlpha(over || active ? RGB_TEXT : RGB_DIM, in));
    }

    private void drawMiniBtn(GuiGraphics graphics, int x, int y, int w, int h, String label,
                             int id, boolean active, float in, int mouseX, int mouseY) {
        HitRect hit = new HitRect(x, y, w, h, id, "");
        studioHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);
        if (over) hoveredStudioBtn = id;
        int accent = active ? RGB_ACCENT : RGB_ACCENT2;
        rounded(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_CARD, (over ? 0.26f : active ? 0.16f : 0.85f) * in));
        frame(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_EDGE, (over || active ? 0.85f : 0.65f) * in));
        graphics.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2,
            withAlpha(over || active ? RGB_TEXT : RGB_DIM, in), false);
    }

    private String activeLoadoutDisplayName() {
        VisualStyle shown = effectivePreviewStyle();
        if (matchesFullSet(shown, "")) {
            return Component.translatable("gui.yggdrasil_origins.customise.skin_standard").getString();
        }
        for (SkinCatalog.Entry e : originSkins) {
            if (matchesFullSet(shown, e.id())) {
                return "#" + e.index() + " · " + Component.translatable(e.translationKey()).getString();
            }
        }
        // Build compact Dota mixed-slot badge (e.g. "Custom Mix (#2 + #11)")
        Set<String> tags = new LinkedHashSet<>();
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            String sid = effectiveSlotSkin(shown, slot);
            if (sid.isEmpty()) continue;
            for (SkinCatalog.Entry e : originSkins) {
                if (e.id().equals(sid)) {
                    tags.add("#" + e.index());
                    break;
                }
            }
        }
        String base = Component.translatable("gui.yggdrasil_origins.customise.skin_mixed").getString();
        return tags.isEmpty() ? base : base + " (" + String.join(" + ", tags) + ")";
    }

    // ---------------------------------------------------------------- Middle column (Dota 7-Slot Rail)

    private void renderMiddleRail(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        railHits.clear();
        hoveredRailCat = null;
        panel(graphics, railX, bodyTop, railW, bodyH, in);

        Category[] cats = Category.values();
        int pad = 4;
        int gap = 3;
        int availH = bodyH - pad * 2;
        int rowH = Mth.clamp((availH - gap * (cats.length - 1)) / cats.length, 20, 34);
        int rx = railX + pad;
        int rw = railW - pad * 2;
        int y = bodyTop + pad;

        VisualStyle shown = effectivePreviewStyle();
        for (int i = 0; i < cats.length; i++) {
            Category cat = cats[i];
            HitRect hit = new HitRect(rx, y, rw, rowH, i, cat.name());
            railHits.add(hit);

            boolean active = cat == activeCategory;
            boolean over = hit.contains(mouseX, mouseY);
            if (over) hoveredRailCat = cat;
            boolean modified = isCategoryActiveOrModified(cat);
            boolean slotLocked = cat.slot != null
                && lockedPreview.containsKey(cat.slot)
                && !effectiveSlotSkin(shown, cat.slot).isEmpty()
                && !ClientClasses.hasSkinUnlocked(effectiveSlotSkin(shown, cat.slot));
            SkinCatalog.Rarity catRarity = categoryEquippedRarity(cat, shown);
            boolean catLeg = catRarity == SkinCatalog.Rarity.LEGENDARY;

            int bg = active ? RGB_ACCENT : (over ? RGB_CARD_HI : (catLeg ? 0x1F1810 : RGB_CARD));
            float bgAlpha = active ? 0.16f : (over ? 0.95f : 0.80f);
            int border = active ? RGB_ACCENT
                : (slotLocked ? RGB_LOCK : (catLeg ? SkinCatalog.Rarity.LEGENDARY.rgb() : (over ? RGB_ACCENT2 : RGB_EDGE)));
            rounded(graphics, rx, y, rx + rw, y + rowH, withAlpha(bg, bgAlpha * in));
            frame(graphics, rx, y, rx + rw, y + rowH, withAlpha(border, (active || catLeg ? 0.90f : 0.65f) * in));

            int iconBox = Math.min(20, Math.max(14, rowH - 4));
            int ix = rx + 4;
            int iy = y + (rowH - iconBox) / 2;
            rounded(graphics, ix, iy, ix + iconBox, iy + iconBox,
                withAlpha(active ? 0x222638 : (catLeg ? 0x261B0D : 0x0E1019), 0.94f * in));
            int iconBorder = active ? RGB_ACCENT
                : (slotLocked ? RGB_LOCK : (catRarity != null ? catRarity.rgb()
                    : (modified ? RGB_OK : (over ? RGB_ACCENT2 : RGB_EDGE))));
            frame(graphics, ix, iy, ix + iconBox, iy + iconBox, withAlpha(iconBorder, 0.80f * in));
            float iconScale = iconBox >= 20 ? 1.0f : Math.max(0.68f, (iconBox - 3) / 16.0f);
            int scaledPx = Math.round(16f * iconScale);
            GuiIcons.drawScaled(graphics, ix + (iconBox - scaledPx) / 2, iy + (iconBox - scaledPx) / 2,
                iconScale, cat.icon, withAlpha(active ? RGB_ACCENT
                    : (catLeg ? SkinCatalog.Rarity.LEGENDARY.rgb() : (over ? RGB_TEXT : RGB_DIM)), in));

            int tx = ix + iconBox + 5;
            int rightReserve = active ? 8 : 4;
            String countTag = (cat.isSkinGrid() && totalCountFor(cat) > 1)
                ? ownedCountFor(cat) + "/" + totalCountFor(cat)
                : "";
            int countW = !countTag.isEmpty() ? font.width(countTag) + 4 : 0;
            boolean showCount = !countTag.isEmpty() && (rx + rw - rightReserve - tx - countW) >= 34;

            int titleMaxW = Math.max(20, rx + rw - tx - rightReserve - (showCount ? countW : 0));
            String titleStr = trimToWidth(cat.label().getString(), titleMaxW);
            boolean showSub = rowH >= 26;
            int titleY = showSub ? y + (rowH - 19) / 2 : y + (rowH - 8) / 2;
            graphics.drawString(font, titleStr, tx, titleY,
                withAlpha(active ? RGB_ACCENT : RGB_TEXT, (active || over ? 1f : 0.88f) * in),
                false);
            if (showCount) {
                graphics.drawString(font, countTag, rx + rw - rightReserve - font.width(countTag), titleY,
                    withAlpha(RGB_DIM, 0.72f * in), false);
            }

            if (showSub) {
                String sub = categorySubtitle(cat, shown);
                int subColor = slotLocked ? RGB_LOCK
                    : (catRarity != null ? catRarity.rgb()
                    : (modified ? RGB_OK : (active ? RGB_ACCENT2 : RGB_DIM)));
                int subMaxW = Math.max(20, rx + rw - tx - rightReserve);
                graphics.drawString(font, trimToWidth(sub, subMaxW), tx, titleY + 11,
                    withAlpha(subColor, 0.88f * in), false);
            }

            if (active) {
                graphics.drawString(font, "▸", rx + rw - 7, y + (rowH - 8) / 2,
                    withAlpha(RGB_ACCENT, in), false);
            }

            y += rowH + gap;
        }

        int glideY = bodyTop + pad + Math.round(railGlide * (rowH + gap));
        graphics.fill(rx + 1, glideY + 3, rx + 3, glideY + rowH - 3, withAlpha(RGB_ACCENT, in));
    }

    private String categorySubtitle(Category cat, VisualStyle shown) {
        return switch (cat) {
            case FULL_SETS -> activeLoadoutDisplayName();
            case HEAD, TORSO, BACK, RIGHT_ARM, LEFT_ARM -> {
                String sid = effectiveSlotSkin(shown, cat.slot);
                if (!sid.isEmpty()) yield slotDisplayName(sid);
                int total = totalCountFor(cat);
                yield total > 1
                    ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard").getString()
                    : Component.translatable("gui.yggdrasil_origins.customise.slot_standard_only").getString();
            }
            case COLOURS -> !looks.isEmpty()
                ? Component.translatable("gui.yggdrasil_origins.customise.looks_count", looks.size()).getString()
                : String.valueOf(PALETTE.length);
        };
    }

    // ---------------------------------------------------------------- Right column (Dota Card Grids & Colours)

    private void renderRightPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        filterHits.clear();
        cardHits.clear();
        partTabHits.clear();
        actionHits.clear();
        hoveredSkinCard = null;

        panel(graphics, gridX, bodyTop, gridW, bodyH, in);
        renderRightTopBar(graphics, in, mouseX, mouseY);
        graphics.fill(gridX + 5, bodyTop + 25, gridX + gridW - 5, bodyTop + 26,
            withAlpha(RGB_EDGE, 0.75f * in));

        if (activeCategory.isSkinGrid()) {
            renderSkinGrid(graphics, in, mouseX, mouseY);
        } else {
            renderColoursPanel(graphics, in, mouseX, mouseY);
        }
    }

    private void renderRightTopBar(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        hoveredSortBtn = false;
        int x = gridX + 8;
        int y = bodyTop + 6;
        if (activeCategory.isSkinGrid()) {
            // Right-aligned sort toggle (#1..11 <-> Rarity ★)
            String sortLbl = Component.translatable(sortByRarity
                ? "gui.yggdrasil_origins.customise.sort_rarity"
                : "gui.yggdrasil_origins.customise.sort_index").getString();
            int sortW = font.width(sortLbl) + 10;
            int sortX = gridX + gridW - 8 - sortW;
            int filterLimit = sortX - 6;

            // Dota-style filter checkboxes for Full Sets and all 5 granular slots!
            x = drawFilterCheck(graphics, x, y,
                Component.translatable("gui.yggdrasil_origins.customise.filter.owned",
                    ownedCountFor(activeCategory)).getString(),
                filterOwned, 1, RGB_ACCENT2, in, mouseX, mouseY) + 7;
            x = drawFilterCheck(graphics, x, y,
                Component.translatable("gui.yggdrasil_origins.customise.filter.locked",
                    lockedCountFor(activeCategory)).getString(),
                filterLocked, 2, RGB_ACCENT2, in, mouseX, mouseY) + 7;
            String legLbl = Component.translatable("gui.yggdrasil_origins.customise.filter.legendary").getString();
            if (x + 18 + font.width(legLbl) < filterLimit) {
                x = drawFilterCheck(graphics, x, y, legLbl, filterLegendaryOnly, 4,
                    SkinCatalog.Rarity.LEGENDARY.rgb(), in, mouseX, mouseY) + 7;
            }
            String glowLbl = Component.translatable("gui.yggdrasil_origins.customise.filter.glow").getString();
            if (x + 18 + font.width(glowLbl) < filterLimit) {
                drawFilterCheck(graphics, x, y, glowLbl, filterGlowOnly, 3, RGB_ACCENT, in, mouseX, mouseY);
            }
            if (sortX > x + 2) {
                int sortAccent = sortByRarity ? SkinCatalog.Rarity.LEGENDARY.rgb() : RGB_DIM;
                drawInlineAction(graphics, sortX, y - 1, sortW, 16, sortLbl, 13, sortAccent, in, mouseX, mouseY);
                if (mouseX >= sortX && mouseX <= sortX + sortW && mouseY >= y - 1 && mouseY <= y + 15) {
                    hoveredSortBtn = true;
                }
            }
            return;
        }

        // Colours top bar: recolourable part tabs + utility button
        List<VisualPart> scoped = recolourableParts();
        if (!scoped.isEmpty()) {
            for (int i = 0; i < scoped.size(); i++) {
                VisualPart part = scoped.get(i);
                String lbl = partName(part).getString();
                int pw = Math.min(92, font.width(lbl) + 12);
                if (x + pw > gridX + gridW - 86) break;
                boolean sel = part == selectedPart;
                HitRect hit = new HitRect(x, y - 1, pw, 16, i, part.key());
                partTabHits.add(hit);
                boolean over = hit.contains(mouseX, mouseY);
                rounded(graphics, x, y - 1, x + pw, y + 15,
                    withAlpha(sel ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_CARD), (sel ? 0.20f : 0.88f) * in));
                frame(graphics, x, y - 1, x + pw, y + 15,
                    withAlpha(sel ? RGB_ACCENT : (over ? RGB_ACCENT2 : RGB_EDGE), in));
                graphics.drawString(font, trimToWidth(lbl, pw - 8), x + 5, y + 3,
                    withAlpha(sel ? RGB_ACCENT : RGB_TEXT, in), false);
                x += pw + 4;
            }
        } else {
            graphics.drawString(font, trimToWidth(activeCategory.label().getString(), gridW - 16),
                x, y + 3, withAlpha(RGB_DIM, in), false);
        }

        VisualStyle shown = effectivePreviewStyle();
        boolean selectedSlotCustom = selectedPart != null
            && isPartOverriddenByCustom(shown, selectedPart);
        if (selectedSlotCustom) {
            String lbl = Component.translatable("gui.yggdrasil_origins.customise.switch_to_standard").getString();
            int bw = font.width(lbl) + 12;
            int bx = gridX + gridW - 8 - bw;
            if (bx > x + 4) {
                drawInlineAction(graphics, bx, y - 1, bw, 16, lbl, 11, RGB_ACCENT, in, mouseX, mouseY);
            }
        } else if (scoped.size() > 1) {
            String lbl = Component.translatable("gui.yggdrasil_origins.customise.colour_all").getString();
            int bw = font.width(lbl) + 12;
            int bx = gridX + gridW - 8 - bw;
            if (bx > x + 4) {
                drawInlineAction(graphics, bx, y - 1, bw, 16, lbl, 10, RGB_ACCENT2, in, mouseX, mouseY);
            }
        }
    }

    private int drawFilterCheck(GuiGraphics graphics, int x, int y, String label, boolean checked,
                                int id, int accentRgb, float in, int mouseX, int mouseY) {
        int box = 13;
        int w = box + 5 + font.width(label);
        HitRect hit = new HitRect(x, y, w, 15, id, "");
        filterHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);

        rounded(graphics, x, y + 1, x + box, y + 1 + box,
            withAlpha(checked ? accentRgb : RGB_CARD, (checked ? 0.24f : 0.90f) * in));
        frame(graphics, x, y + 1, x + box, y + 1 + box,
            withAlpha(over || checked ? accentRgb : RGB_EDGE, in));
        if (checked) {
            GuiIcons.check(graphics, x + 1, y + 2, withAlpha(accentRgb, in));
        }
        graphics.drawString(font, label, x + box + 5, y + 3,
            withAlpha(checked ? (accentRgb == RGB_ACCENT2 ? RGB_TEXT : accentRgb)
                : (over ? RGB_TEXT : RGB_DIM), in), false);
        return x + w;
    }

    private void drawInlineAction(GuiGraphics graphics, int x, int y, int w, int h, String label,
                                  int id, int accent, float in, int mouseX, int mouseY) {
        HitRect hit = new HitRect(x, y, w, h, id, "");
        actionHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);
        rounded(graphics, x, y, x + w, y + h,
            withAlpha(accent, (over ? 0.26f : 0.14f) * in));
        frame(graphics, x, y, x + w, y + h,
            withAlpha(accent, (over ? 0.95f : 0.65f) * in));
        graphics.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2,
            withAlpha(over ? RGB_TEXT : accent, in), false);
    }

    // ---------------------------------------------------------------- Dota Cosmetic Grid (Full Sets / Head / Body / Arms)

    private void renderSkinGrid(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        List<SkinCardItem> items = filteredCardsFor(activeCategory);
        int viewW = contentRight - contentLeft;
        int viewH = contentBottom - contentTop;

        if (items.isEmpty()) {
            gridScrollMax = 0f;
            Component empty = Component.translatable("gui.yggdrasil_origins.customise.filter.empty");
            int cy = contentTop + viewH / 2 - 14;
            graphics.drawString(font, empty,
                contentLeft + Math.max(4, (viewW - font.width(empty)) / 2),
                cy, withAlpha(RGB_DIM, in), false);
            String resetLbl = Component.translatable("gui.yggdrasil_origins.customise.filter.reset").getString();
            int rw = font.width(resetLbl) + 16;
            int rx = contentLeft + (viewW - rw) / 2;
            drawInlineAction(graphics, rx, cy + 16, rw, 18, resetLbl, 12, RGB_ACCENT2, in, mouseX, mouseY);
            return;
        }

        int cols = viewW >= 246 ? 3 : 2;
        int cardGap = 6;
        int cardW = (viewW - cardGap * (cols - 1)) / cols;
        int cardH = Mth.clamp((int) (cardW * 1.15f), 84, 126);
        int rows = (items.size() + cols - 1) / cols;
        int totalH = rows * cardH + Math.max(0, rows - 1) * cardGap;

        boolean emptySlotNote = activeCategory.slot != null && totalCountFor(activeCategory) <= 1;
        if (emptySlotNote) totalH += 36;

        gridScrollMax = Math.max(0f, totalH - viewH);
        gridScrollTarget = Mth.clamp(gridScrollTarget, 0f, gridScrollMax);
        gridScroll = Mth.clamp(gridScroll, 0f, gridScrollMax);

        cardStand = PreviewStudio.ensureMannequin(cardStand);
        if (cardStand != null) {
            PreviewStudio.applyPose(cardStand, PreviewStudio.POSE_STAND, 0f);
        }

        long nowMs = Util.getMillis();
        graphics.enableScissor(contentLeft, contentTop, contentRight, contentBottom);
        for (int i = 0; i < items.size(); i++) {
            SkinCardItem item = items.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = contentLeft + col * (cardW + cardGap);
            int cy = contentTop + row * (cardH + cardGap) - Math.round(gridScroll);
            if (cy + cardH < contentTop || cy > contentBottom) continue;

            boolean unlocked = item.unlocked();
            boolean equipped = isCardEquipped(activeCategory, item.id());
            boolean selected = isCardDisplayed(activeCategory, item.id());
            boolean previewing = selected && !equipped;
            SkinCatalog.Rarity itemRarity = item.rarity();
            boolean isLeg = item.legendary();
            int rarityRgb = item.standard() ? RGB_ACCENT : itemRarity.rgb();
            int rarityBgRgb = item.standard() ? 0x111626 : itemRarity.bgRgb();

            HitRect hit = new HitRect(cx, cy, cardW, cardH, i, item.id());
            boolean over = hit.contains(mouseX, mouseY)
                && mouseY >= contentTop && mouseY <= contentBottom
                && mouseX >= contentLeft && mouseX <= contentRight;
            if (over) hoveredSkinCard = item;
            cardHits.add(hit);

            float legPulse = isLeg
                ? (0.74f + 0.26f * Mth.sin(((nowMs + i * 210L) % 2400L) / 2400f * (float) Math.PI * 2f))
                : 1.0f;

            int cardBg = selected
                ? (unlocked ? (isLeg ? 0x2B2010 : 0x1D2538) : 0x261E19)
                : (over ? (isLeg ? 0x281F12 : RGB_CARD_HI) : (isLeg ? 0x1D1710 : RGB_CARD));
            int border = selected ? (unlocked ? (isLeg ? rarityRgb : RGB_ACCENT) : RGB_LOCK)
                : (equipped ? RGB_OK : (isLeg ? rarityRgb : (over ? RGB_ACCENT2 : RGB_EDGE)));
            float borderAlpha = (isLeg && !selected && !equipped) ? (0.78f * legPulse) : 1.0f;
            rounded(graphics, cx, cy, cx + cardW, cy + cardH, withAlpha(cardBg, 0.96f * in));
            frame(graphics, cx, cy, cx + cardW, cy + cardH, withAlpha(border, borderAlpha * in));

            int stripH = isLeg ? 3 : 2;
            graphics.fill(cx + 2, cy + 1, cx + cardW - 2, cy + 1 + stripH,
                withAlpha(rarityRgb, (isLeg ? 0.98f : 0.88f) * in));
            if (isLeg) {
                // Smooth molten-gold traveling shimmer across the top rarity strip
                float sweep = ((nowMs + i * 370L) % 2600L) / 2600f;
                int bandW = Math.max(12, cardW / 4);
                int sx0 = cx + 2 + Math.round((cardW - 4 - bandW) * sweep);
                graphics.fill(sx0, cy + 1, Math.min(cx + cardW - 2, sx0 + bandW), cy + 3,
                    withAlpha(0xFFF3B0, 0.72f * in));
            }

            int barH = 18;
            int titleH = 13;
            int vpX0 = cx + 2;
            int vpY0 = cy + 1 + stripH;
            int vpX1 = cx + cardW - 2;
            int vpY1 = cy + cardH - barH - titleH;

            if (vpY1 > vpY0 + 18) {
                int scX0 = Math.max(vpX0, contentLeft);
                int scY0 = Math.max(vpY0, contentTop);
                int scX1 = Math.min(vpX1, contentRight);
                int scY1 = Math.min(vpY1, contentBottom);
                if (scX1 > scX0 && scY1 > scY0) {
                    int vpTopRgb = unlocked ? rarityBgRgb : darkenRgb(rarityBgRgb, 0.65f);
                    graphics.fillGradient(vpX0, vpY0, vpX1, vpY1,
                        withAlpha(vpTopRgb, in),
                        withAlpha(0x0A0C14, in));

                    int midX = (vpX0 + vpX1) / 2;
                    int midY = (vpY0 + vpY1) / 2;
                    int spotR = Math.min((vpX1 - vpX0) / 2 - 2, (vpY1 - vpY0) / 2 - 2);
                    if (spotR > 4) {
                        float spotA = isLeg
                            ? (over ? 0.22f : 0.14f * legPulse)
                            : (unlocked ? (over ? 0.15f : 0.09f) : 0.06f);
                        rounded(graphics, midX - spotR, midY - spotR, midX + spotR, midY + spotR,
                            withAlpha(rarityRgb, spotA * in));
                    }

                    CustomVisualModels.CustomPart cardPart = item.standard()
                        ? null : CustomVisualModels.INSTANCE.get(item.id());

                    if (cardStand != null) {
                        graphics.enableScissor(scX0, scY0, scX1, scY1);
                        int baseMini = Math.max(15, Math.min((vpX1 - vpX0) * 38 / 100, (vpY1 - vpY0) * 47 / 100));
                        int miniSize = over ? Math.round(baseMini * 1.07f) : baseMini;
                        int footY = vpY0 + (int) ((vpY1 - vpY0) * 0.92f);

                        VisualStyle cardStyle;
                        if (item.standard()) {
                            cardStyle = style.withSkin("");
                        } else if (activeCategory == Category.FULL_SETS) {
                            cardStyle = VisualStyle.EMPTY.withSkin(item.id());
                        } else {
                            cardStyle = VisualStyle.EMPTY.withSlot(activeCategory.slot, item.id());
                        }

                        float baseYaw = cardPart != null
                            ? cardPart.preferredPreviewYaw(activeCategory.slot)
                            : defaultYawForSlot(activeCategory.slot);
                        float cardYaw = baseYaw;
                        if (over) {
                            String key = activeCategory.key + ":" + (item.standard() ? "__std__" : item.id());
                            if (!key.equals(hoverCardKey)) {
                                hoverCardKey = key;
                                hoverCardSince = nowMs;
                            }
                            float elapsed = (nowMs - hoverCardSince) / 1000.0F;
                            cardYaw = (baseYaw + elapsed * 72.0F) % 360.0F;
                        }

                        ClientVisuals.preview(originProfile);
                        ClientVisuals.previewStyle(cardStyle);
                        try {
                            PreviewStudio.renderEntity(graphics, midX, footY, miniSize, cardYaw, 8.0F, cardStand);
                        } finally {
                            ClientVisuals.preview(null);
                            ClientVisuals.previewStyle(effectivePreviewStyle());
                        }
                        graphics.disableScissor();
                    }
                }

                String cornerTag = item.standard() ? "★" : ("◆ #" + item.entry().index());
                graphics.drawString(font, cornerTag, vpX0 + 3, vpY0 + 3,
                    withAlpha(rarityRgb, 0.96f * in), false);
                if (!item.standard() && activeCategory == Category.FULL_SETS) {
                    CustomVisualModels.CustomPart zPart = CustomVisualModels.INSTANCE.get(item.id());
                    if (zPart != null) {
                        VisualStyle shownStyle = effectivePreviewStyle();
                        int dx = vpX0 + 3;
                        int dy = vpY0 + 13;
                        for (CosmeticSlot slot : CosmeticSlot.values()) {
                            if (!zPart.hasSlot(slot)) continue;
                            boolean worn = item.id().equals(effectiveSlotSkin(shownStyle, slot));
                            graphics.fill(dx, dy, dx + 3, dy + 3,
                                withAlpha(worn ? RGB_OK : zoneDotRgb(slot), (worn ? 1f : 0.76f) * in));
                            dx += 5;
                        }
                    }
                }
                if (isLeg) {
                    GuiIcons.rarityCrown(graphics, vpX1 - 13, vpY0 + 2, withAlpha(rarityRgb, legPulse * in));
                }
                if (item.glow()) {
                    float sp = 0.72f + 0.28f * Mth.sin((nowMs % 2000L) / 2000f * (float) Math.PI * 2f);
                    int spX = isLeg ? vpX1 - 25 : vpX1 - 13;
                    GuiIcons.sparkle(graphics, spX, vpY0 + 2, withAlpha(RGB_ACCENT, sp * in));
                }
            }

            String nameStr = trimToWidth(item.title().getString(), cardW - 8);
            int nameY = cy + cardH - barH - titleH + 2;
            int nameRgb = selected ? RGB_ACCENT : (isLeg ? rarityRgb : (unlocked ? RGB_TEXT : RGB_DIM));
            graphics.drawString(font, nameStr, cx + (cardW - font.width(nameStr)) / 2, nameY,
                withAlpha(nameRgb, in), false);

            int bx0 = cx + 2;
            int by0 = cy + cardH - barH - 2;
            int bx1 = cx + cardW - 2;
            int by1 = cy + cardH - 2;
            if (equipped) {
                graphics.fill(bx0, by0, bx1, by1, withAlpha(RGB_OK_BG, 0.95f * in));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_OK, 0.75f * in));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_equipped").getString();
                int totalW = 14 + font.width(lbl);
                int lx = bx0 + (bx1 - bx0 - totalW) / 2;
                GuiIcons.check(graphics, lx, by0 + (barH - 11) / 2, withAlpha(RGB_OK, in));
                graphics.drawString(font, lbl, lx + 14, by0 + (barH - 8) / 2, withAlpha(RGB_OK, in), false);
            } else if (unlocked) {
                int fill = over ? 0x266B4F : 0x1D533D;
                graphics.fill(bx0, by0, bx1, by1, withAlpha(fill, 0.95f * in));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_OK, 0.85f * in));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_equip").getString();
                graphics.drawString(font, lbl, bx0 + (bx1 - bx0 - font.width(lbl)) / 2, by0 + (barH - 8) / 2,
                    withAlpha(RGB_TEXT, in), false);
            } else if (previewing) {
                graphics.fill(bx0, by0, bx1, by1, withAlpha(0x473318, 0.95f * in));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_ACCENT, 0.9f * in));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_preview").getString();
                graphics.drawString(font, lbl, bx0 + (bx1 - bx0 - font.width(lbl)) / 2, by0 + (barH - 8) / 2,
                    withAlpha(RGB_ACCENT, in), false);
            } else {
                graphics.fill(bx0, by0, bx1, by1, withAlpha(over ? 0x31251B : RGB_LOCK_BG, 0.92f * in));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_LOCK, 0.45f * in));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_locked").getString();
                int totalW = 14 + font.width(lbl);
                int lx = bx0 + (bx1 - bx0 - totalW) / 2;
                GuiIcons.lock(graphics, lx, by0 + (barH - 12) / 2, withAlpha(RGB_LOCK, 0.92f * in));
                graphics.drawString(font, lbl, lx + 14, by0 + (barH - 8) / 2, withAlpha(RGB_LOCK, 0.92f * in), false);
            }
        }

        if (emptySlotNote) {
            int ny = contentTop + rows * (cardH + cardGap) - Math.round(gridScroll) + 4;
            int w = contentRight - contentLeft;
            rounded(graphics, contentLeft, ny, contentLeft + w, ny + 28, withAlpha(RGB_CARD, 0.80f * in));
            frame(graphics, contentLeft, ny, contentLeft + w, ny + 28, withAlpha(RGB_EDGE, 0.70f * in));
            Component msg = Component.translatable("gui.yggdrasil_origins.customise.no_skins_in_slot");
            int ly = ny + 6;
            for (FormattedCharSequence line : font.split(msg, w - 12)) {
                graphics.drawString(font, line, contentLeft + 6, ly, withAlpha(RGB_DIM, in), false);
                ly += 10;
            }
        }

        graphics.disableScissor();
        if (hoveredSkinCard == null) hoverCardKey = "";

        renderGridScrollbar(graphics, in);
    }

    // ---------------------------------------------------------------- COLOURS Panel (Tint-only Presets + Palette)

    private void renderColoursPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        gridScrollMax = 0f;
        int x = contentLeft + 2;
        int w = contentRight - contentLeft - 4;
        int y = contentTop;

        // Colour-only presets row (never changes part shapes or sizes!)
        if (!looks.isEmpty() && !recolourableParts().isEmpty()) {
            sectionRule(graphics, x, y, x + w, "gui.yggdrasil_origins.customise.presets_title", in);
            y += 12;
            int count = Math.min(3, looks.size());
            int gap = 5;
            int cw = (w - gap * (count - 1)) / count;
            int ch = 30;
            for (int i = 0; i < count; i++) {
                VisualProfile.Look look = looks.get(i);
                int cx = x + i * (cw + gap);
                boolean active = wearingLook(look);
                HitRect hit = new HitRect(cx, y, cw, ch, 40 + i, look.id());
                actionHits.add(hit);
                boolean over = hit.contains(mouseX, mouseY);
                int swatchRgb = look.tint() == VisualStyle.NO_TINT ? RGB_ACCENT : look.tint();

                rounded(graphics, cx, y, cx + cw, y + ch,
                    withAlpha(active ? RGB_LOOKS : (over ? RGB_CARD_HI : RGB_CARD), (active ? 0.18f : 0.92f) * in));
                frame(graphics, cx, y, cx + cw, y + ch,
                    withAlpha(active ? RGB_LOOKS : (over ? RGB_ACCENT2 : RGB_EDGE), in));
                graphics.fill(cx + 2, y + 2, cx + cw - 2, y + 6, withAlpha(swatchRgb, in));

                String lName = Component.translatable("look.yggdrasil_origins." + look.id()).getString();
                String trimmed = trimToWidth(lName, cw - 8);
                graphics.drawString(font, trimmed, cx + (cw - font.width(trimmed)) / 2, y + 11,
                    withAlpha(active ? RGB_ACCENT : RGB_TEXT, in), false);
                if (active) {
                    String eq = Component.translatable("gui.yggdrasil_origins.customise.action_equipped").getString();
                    graphics.drawString(font, trimToWidth(eq, cw - 6),
                        cx + (cw - font.width(trimToWidth(eq, cw - 6))) / 2, y + 21,
                        withAlpha(RGB_OK, in), false);
                }
            }
            y += ch + 9;
        }

        VisualPart part = selectedPart;
        if (part == null || !part.recolourable()) {
            Component msg = Component.translatable("gui.yggdrasil_origins.colour.nothing");
            graphics.drawString(font, msg, x, y + 6, withAlpha(RGB_DIM, in), false);
            return;
        }

        if (isPartOverriddenByCustom(effectivePreviewStyle(), part)) {
            rounded(graphics, x, y, x + w, y + 38, withAlpha(RGB_CARD, 0.9f * in));
            frame(graphics, x, y, x + w, y + 38, withAlpha(RGB_ACCENT, 0.6f * in));
            Component notice = Component.translatable("gui.yggdrasil_origins.customise.skin_active_notice");
            int ny = y + 6;
            for (FormattedCharSequence line : font.split(notice, w - 12)) {
                graphics.drawString(font, line, x + 6, ny, withAlpha(RGB_DIM, in), false);
                ny += 10;
            }
            return;
        }

        swatchGridY = y;
        if (!ownPalette.isEmpty()) {
            sectionRule(graphics, x, y, x + w, "gui.yggdrasil_origins.customise.group_own", in);
            y += 11;
            for (int i = 0; i < ownPalette.size() && i < swatchCols; i++) {
                drawSwatch(graphics, x + i * swatchSize, y, ownPalette.get(i), in, mouseX, mouseY);
            }
            y += swatchSize + 8;
        }

        sectionRule(graphics, x, y, x + w, "gui.yggdrasil_origins.customise.group_colour", in);
        y += 11;
        for (int i = 0; i < PALETTE.length; i++) {
            int sx = x + (i % swatchCols) * swatchSize;
            int sy = y + (i / swatchCols) * swatchSize;
            if (sy + swatchSize > contentBottom) break;
            drawSwatch(graphics, sx, sy, PALETTE[i], in, mouseX, mouseY);
        }
    }

    private void drawSwatch(GuiGraphics graphics, int x, int y, int colour, float in, int mouseX, int mouseY) {
        int s = swatchSize - 2;
        boolean chosen = trim().tint() == colour;
        boolean over = mouseX >= x && mouseX <= x + s && mouseY >= y && mouseY <= y + s;
        if (colour == VisualStyle.NO_TINT) {
            graphics.fill(x, y, x + s, y + s, withAlpha(chosen ? RGB_ACCENT : 0x2A2E3C, in));
            graphics.drawString(font, "×", x + (s - font.width("×")) / 2, y + (s - 8) / 2,
                withAlpha(chosen ? RGB_PANEL : RGB_TEXT, in), false);
        } else {
            graphics.fill(x, y, x + s, y + s, withAlpha(colour, in));
        }
        if (chosen) {
            graphics.renderOutline(x - 1, y - 1, s + 2, s + 2, withAlpha(RGB_ACCENT, in));
        } else if (over) {
            graphics.renderOutline(x - 1, y - 1, s + 2, s + 2, withAlpha(RGB_TEXT, 0.75f * in));
        }
    }

    private void renderGridScrollbar(GuiGraphics graphics, float in) {
        if (gridScrollMax <= 0.5f) return;
        int sx = gridX + gridW - 6;
        int track = contentBottom - contentTop;
        int barH = Math.max(18, (int) (track * track / (track + gridScrollMax)));
        int barY = contentTop + (int) ((track - barH) * Mth.clamp(gridScroll / gridScrollMax, 0f, 1f));
        float active = Mth.clamp(1f - (Util.getMillis() - scrolledAt) / 900f, 0f, 1f);
        float a = in * (0.45f + 0.55f * active);
        graphics.fill(sx, contentTop, sx + 3, contentBottom, withAlpha(0xFFFFFF, 0.06f * a));
        graphics.fill(sx, barY, sx + 3, barY + barH, withAlpha(RGB_ACCENT2, 0.65f * a));
    }

    private void renderSkinCardTooltip(GuiGraphics graphics, SkinCardItem item, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>();
        if (item.standard()) {
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            lines.add(Component.translatable(activeCategory == Category.FULL_SETS
                    ? "gui.yggdrasil_origins.customise.skin_standard_tip"
                    : "gui.yggdrasil_origins.customise.slot_standard_tip")
                .withStyle(ChatFormatting.GRAY));
        } else {
            SkinCatalog.Entry entry = item.entry();
            SkinCatalog.Rarity rarity = entry.rarity();
            boolean unlocked = item.unlocked();
            lines.add(Component.literal("#" + entry.index() + " ")
                .append(Component.translatable(entry.translationKey()))
                .withStyle(rarity.chatColor(), ChatFormatting.BOLD));
            lines.add(Component.literal("★ ")
                .append(Component.translatable(rarity.translationKey()))
                .withStyle(rarity.isLegendary()
                    ? new ChatFormatting[]{ChatFormatting.GOLD, ChatFormatting.BOLD}
                    : new ChatFormatting[]{rarity.chatColor()}));
            if (unlocked) {
                lines.add(Component.translatable(activeCategory == Category.FULL_SETS
                        ? "gui.yggdrasil_origins.customise.tip_unlocked"
                        : "gui.yggdrasil_origins.customise.tip_slot_equip")
                    .withStyle(ChatFormatting.GREEN));
            } else {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_locked")
                    .withStyle(ChatFormatting.GOLD));
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_unlock_cmd",
                        originPath, entry.index())
                    .withStyle(ChatFormatting.DARK_GRAY));
            }
            CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(entry.id());
            if (part != null) {
                List<String> zones = new ArrayList<>(5);
                for (CosmeticSlot slot : CosmeticSlot.values()) {
                    if (part.hasSlot(slot)) {
                        zones.add(Component.translatable(zoneTranslationKey(slot)).getString());
                    }
                }
                if (!zones.isEmpty()) {
                    lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_zones",
                            String.join(" · ", zones))
                        .withStyle(ChatFormatting.GRAY));
                }
            }
            if (entry.glow()) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.has_glow")
                    .withStyle(ChatFormatting.YELLOW));
            }
            if (activeCategory == Category.FULL_SETS && !isCardDisplayed(Category.FULL_SETS, entry.id())) {
                VisualStyle shownStyle = effectivePreviewStyle();
                List<String> wornSlots = new ArrayList<>(5);
                for (CosmeticSlot slot : CosmeticSlot.values()) {
                    if (entry.id().equals(effectiveSlotSkin(shownStyle, slot))) {
                        wornSlots.add(Component.translatable(zoneTranslationKey(slot)).getString());
                    }
                }
                if (!wornSlots.isEmpty()) {
                    lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_partial_worn",
                            String.join(" · ", wornSlots))
                        .withStyle(ChatFormatting.AQUA));
                }
            }
        }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private static String zoneTranslationKey(CosmeticSlot slot) {
        return "gui.yggdrasil_origins.customise.zone." + slot.key();
    }

    private static int zoneDotRgb(CosmeticSlot slot) {
        return switch (slot) {
            case HEAD      -> RGB_ACCENT;
            case TORSO     -> RGB_ACCENT2;
            case BACK      -> 0x78E0C8;
            case RIGHT_ARM -> RGB_LOOKS;
            case LEFT_ARM  -> 0xFF9EC7;
        };
    }

    private static int darkenRgb(int rgb, float factor) {
        int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * factor), 0, 255);
        int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * factor), 0, 255);
        int b = Mth.clamp(Math.round((rgb & 0xFF) * factor), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    // ---------------------------------------------------------------- input

    private boolean inStage(double mx, double my) {
        return mx >= stageX && mx <= stageX + stageW && my >= bodyTop && my <= stageBottom - 18;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1) {
            if (inStage(mouseX, mouseY)) {
                resetCamera();
                return true;
            }
            for (HitRect hit : railHits) {
                if (hit.contains(mouseX, mouseY)) {
                    clearCategorySlot(Category.valueOf(hit.payload()));
                    return true;
                }
            }
            for (HitRect hit : quickSlotHits) {
                if (hit.contains(mouseX, mouseY)) {
                    clearCategorySlot(Category.valueOf(hit.payload()));
                    return true;
                }
            }
        }
        if (button == 0) {
            if (lockedDismissHit != null && lockedDismissHit.contains(mouseX, mouseY)) {
                dismissLockedPreview();
                return true;
            }
            for (HitRect hit : stepHits) {
                if (hit.contains(mouseX, mouseY)) {
                    jumpToLayer(hit.payload());
                    return true;
                }
            }
            for (HitRect hit : studioHits) {
                if (hit.contains(mouseX, mouseY)) {
                    switch (hit.id()) {
                        case 1 -> { glidingYaw = false; viewYaw = (viewYaw - 28f + 360f) % 360f; turnedByHandAt = Util.getMillis(); UiSounds.camera(); }
                        case 2 -> { viewPaused = !viewPaused; UiSounds.camera(); }
                        case 3 -> { glidingYaw = false; viewYaw = (viewYaw + 28f) % 360f; turnedByHandAt = Util.getMillis(); UiSounds.camera(); }
                        case 4 -> resetCamera();
                        case 5 -> { viewPose = (viewPose + 1) % PreviewStudio.POSE_COUNT; UiSounds.camera(); }
                        case 6 -> flipCamera180();
                        default -> { }
                    }
                    return true;
                }
            }
            for (HitRect hit : quickSlotHits) {
                if (hit.contains(mouseX, mouseY)) {
                    setCategory(Category.valueOf(hit.payload()));
                    return true;
                }
            }
            for (HitRect hit : railHits) {
                if (hit.contains(mouseX, mouseY)) {
                    setCategory(Category.valueOf(hit.payload()));
                    return true;
                }
            }
            for (HitRect hit : filterHits) {
                if (hit.contains(mouseX, mouseY)) {
                    switch (hit.id()) {
                        case 1 -> filterOwned = !filterOwned;
                        case 2 -> filterLocked = !filterLocked;
                        case 3 -> filterGlowOnly = !filterGlowOnly;
                        case 4 -> filterLegendaryOnly = !filterLegendaryOnly;
                        default -> { }
                    }
                    UiSounds.tab();
                    gridScroll = 0f;
                    gridScrollTarget = 0f;
                    return true;
                }
            }
            for (HitRect hit : partTabHits) {
                if (hit.contains(mouseX, mouseY)) {
                    VisualPart clicked = VisualPart.of(hit.payload());
                    if (clicked != null && clicked != selectedPart) {
                        selectedPart = clicked;
                        UiSounds.tab();
                        relayout = true;
                    }
                    return true;
                }
            }
            for (HitRect hit : actionHits) {
                if (hit.contains(mouseX, mouseY)) {
                    handleActionClick(hit.id());
                    return true;
                }
            }
            if (activeCategory.isSkinGrid()
                    && mouseX >= contentLeft && mouseX <= contentRight
                    && mouseY >= contentTop && mouseY <= contentBottom) {
                for (HitRect hit : cardHits) {
                    if (hit.contains(mouseX, mouseY)) {
                        selectCard(activeCategory, hit.payload());
                        return true;
                    }
                }
            }
            if (activeCategory == Category.COLOURS && selectedPart != null
                    && !isPartOverriddenByCustom(effectivePreviewStyle(), selectedPart)
                    && clickedSwatch(mouseX, mouseY)) {
                return true;
            }
            if (gridScrollMax > 0.5f && mouseX >= gridX + gridW - 9 && mouseX <= gridX + gridW - 1
                    && mouseY >= contentTop && mouseY <= contentBottom) {
                draggingScroll = true;
                int track = contentBottom - contentTop;
                int barH = Math.max(18, (int) (track * track / (track + gridScrollMax)));
                int barY = contentTop + (int) ((track - barH) * Mth.clamp(gridScroll / gridScrollMax, 0f, 1f));
                scrollGrabOffset = (mouseY >= barY && mouseY <= barY + barH) ? mouseY - barY : barH / 2.0;
                dragScrollbar(mouseY);
                return true;
            }
            if (inStage(mouseX, mouseY)) {
                draggingStage = true;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void handleActionClick(int id) {
        if (id == 10) {
            colourAll();
        } else if (id == 11) {
            if (selectedPart != null) {
                apply(clearSlotsForPart(style, selectedPart));
                UiSounds.resetSlot();
                relayout = true;
            } else {
                selectCard(Category.FULL_SETS, "");
            }
        } else if (id == 12) {
            filterOwned = true;
            filterLocked = true;
            filterLegendaryOnly = false;
            filterGlowOnly = false;
            gridScroll = 0f;
            gridScrollTarget = 0f;
            UiSounds.resetSlot();
        } else if (id == 13) {
            sortByRarity = !sortByRarity;
            gridScroll = 0f;
            gridScrollTarget = 0f;
            UiSounds.tab();
        } else if (id >= 40 && id < 50) {
            int idx = id - 40;
            if (idx >= 0 && idx < looks.size()) applyLook(looks.get(idx));
        }
    }

    private boolean clickedSwatch(double mouseX, double mouseY) {
        if (selectedPart == null || !selectedPart.recolourable()) return false;
        int x = contentLeft + 2;
        int y = swatchGridY;
        int s = swatchSize - 2;
        if (!ownPalette.isEmpty()) {
            y += 11;
            for (int i = 0; i < ownPalette.size() && i < swatchCols; i++) {
                int sx = x + i * swatchSize;
                if (mouseX >= sx && mouseX <= sx + s && mouseY >= y && mouseY <= y + s) {
                    paintSelectedPart(ownPalette.get(i));
                    return true;
                }
            }
            y += swatchSize + 8;
        }
        y += 11;
        for (int i = 0; i < PALETTE.length; i++) {
            int sx = x + (i % swatchCols) * swatchSize;
            int sy = y + (i / swatchCols) * swatchSize;
            if (sy + swatchSize > contentBottom) break;
            if (mouseX >= sx && mouseX <= sx + s && mouseY >= sy && mouseY <= sy + s) {
                paintSelectedPart(PALETTE[i]);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && draggingScroll) {
            dragScrollbar(mouseY);
            return true;
        }
        if (button == 0 && draggingStage) {
            glidingYaw = false;
            viewYaw = (viewYaw + (float) dragX * 1.15F) % 360.0F;
            viewPitch = Mth.clamp(viewPitch + (float) dragY * 0.65F, -26.0F, 30.0F);
            turnedByHandAt = Util.getMillis();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            draggingStage = false;
            draggingScroll = false;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragScrollbar(double mouseY) {
        if (gridScrollMax <= 0.5f) return;
        scrolledAt = Util.getMillis();
        int track = contentBottom - contentTop;
        int barH = Math.max(18, (int) (track * track / (track + gridScrollMax)));
        float room = Math.max(1f, track - barH);
        float ratio = Mth.clamp((float) (mouseY - scrollGrabOffset - contentTop) / room, 0f, 1f);
        gridScrollTarget = ratio * gridScrollMax;
        gridScroll = gridScrollTarget;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (inStage(mouseX, mouseY)) {
            viewZoom = Mth.clamp(viewZoom + (float) deltaY * 0.08f, 0.72f, 1.48f);
            return true;
        }
        if (mouseX >= gridX && mouseX <= gridX + gridW && gridScrollMax > 0.5f) {
            scrolledAt = Util.getMillis();
            gridScrollTarget = Mth.clamp(gridScrollTarget - (float) deltaY * 26f, 0f, gridScrollMax);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (super.keyPressed(key, scan, modifiers)) return true;
        if (key == GLFW.GLFW_KEY_BACKSPACE && onboarding) {
            goBack();
            return true;
        }
        if (key == GLFW.GLFW_KEY_Z && hasControlDown()) {
            revertAction();
            return true;
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !isPreviewingLocked()) {
            UiSounds.confirm();
            confirm();
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            Category[] cats = Category.values();
            int next = Math.floorMod(activeCategory.ordinal() + (key == GLFW.GLFW_KEY_UP ? -1 : 1), cats.length);
            setCategory(cats[next]);
            return true;
        }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_7) {
            Category[] cats = Category.values();
            int idx = key - GLFW.GLFW_KEY_1;
            if (idx < cats.length) {
                setCategory(cats[idx]);
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            viewPaused = !viewPaused;
            UiSounds.camera();
            return true;
        }
        if (key == GLFW.GLFW_KEY_R) {
            resetCamera();
            return true;
        }
        if (key == GLFW.GLFW_KEY_F) {
            flipCamera180();
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- drawing helpers

    private void rounded(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        if (x1 - x0 < 4 || y1 - y0 < 4) {
            g.fill(x0, y0, x1, y1, color);
            return;
        }
        g.fill(x0 + 2, y0, x1 - 2, y1, color);
        g.fill(x0, y0 + 2, x0 + 2, y1 - 2, color);
        g.fill(x1 - 2, y0 + 2, x1, y1 - 2, color);
        g.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, color);
        g.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, color);
        g.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, color);
        g.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, color);
    }

    private void frame(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        g.fill(x0 + 2, y0, x1 - 2, y0 + 1, color);
        g.fill(x0 + 2, y1 - 1, x1 - 2, y1, color);
        g.fill(x0, y0 + 2, x0 + 1, y1 - 2, color);
        g.fill(x1 - 1, y0 + 2, x1, y1 - 2, color);
        g.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, color);
        g.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, color);
        g.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, color);
        g.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, color);
    }

    private void panel(GuiGraphics g, int x, int y, int w, int h, float alpha) {
        int x1 = x + w;
        int y1 = y + h;
        rounded(g, x, y, x1, y1, withAlpha(RGB_PANEL, 0.92f * alpha));
        g.fill(x + 2, y + 1, x1 - 2, y + 3, withAlpha(0xFFFFFF, 0.04f * alpha));
        frame(g, x, y, x1, y1, withAlpha(RGB_EDGE, alpha));
        int tick = withAlpha(RGB_ACCENT, 0.50f * alpha);
        g.fill(x + 2, y + 1, x + 10, y + 2, tick);
        g.fill(x + 1, y + 2, x + 2, y + 10, tick);
        g.fill(x1 - 10, y1 - 2, x1 - 2, y1 - 1, tick);
        g.fill(x1 - 2, y1 - 10, x1 - 1, y1 - 2, tick);
    }

    private void sectionRule(GuiGraphics g, int x, int y, int to, String key, float in) {
        Component label = Component.translatable(key);
        g.drawString(font, label, x, y, withAlpha(RGB_DIM, 0.85f * in), false);
        int from = x + font.width(label) + 5;
        if (to > from) g.fill(from, y + 4, to, y + 5, withAlpha(RGB_EDGE, 0.8f * in));
    }

    private Component originName() {
        if (!originPath.isEmpty()) {
            return Component.translatable("origin.yggdrasil_origins." + originPath + ".name");
        }
        for (var layer : ClientClasses.layers()) {
            var chosen = ClientClasses.chosen(layer.id());
            if (chosen.isEmpty()) continue;
            for (var info : layer.classes()) {
                if (info.id().equals(chosen.get())) return info.name();
            }
        }
        return null;
    }

    private Component pathName() {
        List<ClientClasses.LayerInfo> layers = ClientClasses.layers();
        for (int i = 1; i < layers.size(); i++) {
            var layer = layers.get(i);
            var chosen = ClientClasses.chosen(layer.id());
            if (chosen.isEmpty()) continue;
            for (var info : layer.classes()) {
                if (info.id().equals(chosen.get())) return info.name();
            }
        }
        return null;
    }

    private ItemStack originIcon() {
        for (var layer : ClientClasses.layers()) {
            var chosen = ClientClasses.chosen(layer.id());
            if (chosen.isEmpty()) continue;
            for (var info : layer.classes()) {
                if (info.id().equals(chosen.get())) return info.icon();
            }
        }
        return ItemStack.EMPTY;
    }

    private String trimToWidth(String text, int maxW) {
        if (font.width(text) <= maxW) return text;
        return font.plainSubstrByWidth(text, Math.max(8, maxW - font.width("…"))) + "…";
    }

    private static Component partName(VisualPart part) {
        return Component.translatable("part.yggdrasil_origins." + part.key());
    }

    private static int withAlpha(int rgb, float alpha) {
        int a = Mth.clamp((int) (alpha * 255f), 0, 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
