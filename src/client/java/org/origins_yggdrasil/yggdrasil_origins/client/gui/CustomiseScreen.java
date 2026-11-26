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
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.client.VisualToggle;
import org.origins_yggdrasil.yggdrasil_origins.client.render.CustomVisualModels;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dota 2 Armory–inspired 3-column character customisation screen adapted for Yggdrasil Origins.
 * <p>
 * Opens automatically as Step 3 right after choosing an origin (and path), and is also reachable
 * anytime via {@code /ygg look} or {@code L → Customise}.
 * <ul>
 *   <li><b>Left column:</b> Interactive 3D character studio (drag orbit, scroll zoom, poses,
 *       depth-safe rendering via {@link PreviewStudio}) + status dock, quick slot bar, Revert,
 *       Randomize, and Apply / Enter World CTA.</li>
 *   <li><b>Middle column:</b> Vertical Dota-style category/slot rail ({@link Category}), structured
 *       for both current origin skins/parts and future cosmetic expansions.</li>
 *   <li><b>Right column:</b> Filterable cosmetic card grid with live 3D previews (Full Sets),
 *       per-part shape/slider tailoring (Head / Back &amp; Body / Arms), Origin Looks &amp; colour
 *       swatches (Colours), Aura &amp; Effects, and interactive Poses.</li>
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
    private static final int RGB_SOON     = 0x6F7890;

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

    // ---------------------------------------------------------------- extensible categories

    /**
     * Vertical slot categories in the middle navigation rail.
     * Add new entries here to expand cosmetic slots in future updates.
     */
    public enum Category {
        FULL_SETS("full_sets", null, GuiIcons::slotFullSets),
        HEAD("head", VisualPart.Anchor.HEAD, GuiIcons::slotHead),
        BODY("body", VisualPart.Anchor.BODY, GuiIcons::slotBack),
        ARMS("arms", VisualPart.Anchor.ARM, GuiIcons::slotArms),
        COLOURS("colours", null, GuiIcons::slotColours),
        AURA("aura", null, GuiIcons::slotAura),
        POSES("poses", null, GuiIcons::slotPoses);

        final String key;
        final VisualPart.Anchor anchor;
        final YggButton.IconPainter icon;

        Category(String key, VisualPart.Anchor anchor, YggButton.IconPainter icon) {
            this.key = key;
            this.anchor = anchor;
            this.icon = icon;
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

    private record SetCardItem(boolean standard, SkinCatalog.Entry entry) {
        String id() {
            return standard ? "" : entry.id();
        }

        boolean unlocked() {
            return standard || ClientClasses.hasSkinUnlocked(entry.id());
        }

        boolean glow() {
            return !standard && entry.glow();
        }

        Component title() {
            return standard
                ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                : Component.translatable(entry.translationKey());
        }
    }

    private record FutureCard(String titleKey, String descKey, int accentRgb, YggButton.IconPainter icon) { }

    private static final List<FutureCard> AURA_FUTURE_CARDS = List.of(
        new FutureCard("gui.yggdrasil_origins.customise.aura.elemental",
            "gui.yggdrasil_origins.customise.aura.elemental_desc", RGB_ACCENT, GuiIcons::slotAura),
        new FutureCard("gui.yggdrasil_origins.customise.aura.trail",
            "gui.yggdrasil_origins.customise.aura.trail_desc", RGB_ACCENT2, GuiIcons::slotPoses),
        new FutureCard("gui.yggdrasil_origins.customise.aura.ability",
            "gui.yggdrasil_origins.customise.aura.ability_desc", RGB_LOOKS,
            (g, ix, iy, col) -> GuiIcons.drawScaled(g, ix + 1, iy + 1, 1.3f, GuiIcons::sparkle, col))
    );

    private static final List<FutureCard> POSE_FUTURE_CARDS = List.of(
        new FutureCard("gui.yggdrasil_origins.customise.pose.battle",
            "gui.yggdrasil_origins.customise.pose.battle_desc", RGB_ACCENT, GuiIcons::slotArms),
        new FutureCard("gui.yggdrasil_origins.customise.pose.taunt",
            "gui.yggdrasil_origins.customise.pose.taunt_desc", RGB_LOOKS, GuiIcons::slotFullSets)
    );

    // ---------------------------------------------------------------- state

    private final Screen parent;
    private final boolean onboarding;

    private String originPath = "";
    private VisualProfile originProfile = VisualProfile.NONE;
    private final List<VisualPart> parts = new ArrayList<>();
    private final List<SkinCatalog.Entry> originSkins = new ArrayList<>();
    private List<Integer> ownPalette = List.of();
    private List<VisualProfile.Look> looks = List.of();
    private List<VisualPart> optional = List.of();

    private VisualStyle savedStyle = VisualStyle.EMPTY;
    private VisualStyle style = VisualStyle.EMPTY;
    private String previewLockedSkin = "";
    private final ArrayDeque<VisualStyle> history = new ArrayDeque<>();

    private Category activeCategory = Category.FULL_SETS;
    private VisualPart selectedPart;
    private boolean filterOwned = true;
    private boolean filterLocked = true;
    private boolean filterGlowOnly = false;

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

    // Hover turntable state for Full Set cards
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
    private YggButton randomBtn;
    private YggButton applyBtn;
    private YggButton revertBtn;
    private YggButton closeBtn;
    private final List<HitRect> studioHits = new ArrayList<>();
    private final List<HitRect> quickSlotHits = new ArrayList<>();
    private final List<HitRect> railHits = new ArrayList<>();
    private final List<HitRect> filterHits = new ArrayList<>();
    private final List<HitRect> cardHits = new ArrayList<>();
    private final List<HitRect> partTabHits = new ArrayList<>();
    private final List<HitRect> actionHits = new ArrayList<>();
    private SetCardItem hoveredSetCard;
    private Category hoveredQuickCat;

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
        if (!previewLockedSkin.isEmpty() && ClientClasses.hasSkinUnlocked(previewLockedSkin)) {
            apply(style.withSkin(previewLockedSkin));
            previewLockedSkin = "";
        }
        reloadData(history.isEmpty() && style.equals(savedStyle) && previewLockedSkin.isEmpty());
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
        optional = originProfile.optional();

        if (resetStyleFromServer && minecraft != null && minecraft.player != null) {
            VisualStyle worn = ClientVisuals.styleOf(minecraft.player.getUUID());
            VisualStyle clean = worn == null ? VisualStyle.EMPTY : worn;
            if (clean.hasSkin() && !ClientClasses.hasSkinUnlocked(clean.skin())) {
                clean = clean.withSkin("");
            }
            savedStyle = clean;
            style = clean;
        }

        ensureValidSelectedPart();
        pushPreview();
    }

    private VisualProfile resolveOriginProfile() {
        if (minecraft != null && minecraft.player != null) {
            VisualProfile synced = ClientVisuals.raw(minecraft.player.getUUID());
            if (!synced.isDefault() || synced.tint() != 0xFFFFFF) {
                return synced;
            }
        }
        // Fallback directly to ClientClasses layers while the visuals packet is still in flight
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

    private List<VisualPart> partsForCategory(Category category) {
        if (category == Category.COLOURS) {
            List<VisualPart> out = new ArrayList<>();
            for (VisualPart part : parts) {
                if (part.recolourable()) out.add(part);
            }
            return out.isEmpty() ? parts : out;
        }
        if (category.anchor == null) return List.of();
        List<VisualPart> out = new ArrayList<>();
        for (VisualPart part : parts) {
            if (part.anchor() == category.anchor) out.add(part);
        }
        return out;
    }

    private void ensureValidSelectedPart() {
        List<VisualPart> scoped = partsForCategory(activeCategory);
        if (!scoped.isEmpty()) {
            if (selectedPart == null || !scoped.contains(selectedPart)) {
                selectedPart = scoped.get(0);
            }
        } else if (!parts.isEmpty() && (selectedPart == null || !parts.contains(selectedPart))) {
            selectedPart = parts.get(0);
        } else if (parts.isEmpty()) {
            selectedPart = null;
        }
    }

    private boolean isPreviewingLocked() {
        return !previewLockedSkin.isEmpty();
    }

    private String displayedSkinId() {
        return isPreviewingLocked() ? previewLockedSkin : style.skin();
    }

    private VisualStyle effectivePreviewStyle() {
        return isPreviewingLocked() ? style.withSkin(previewLockedSkin) : style;
    }

    private void pushPreview() {
        ClientVisuals.previewStyle(effectivePreviewStyle());
    }

    private List<SetCardItem> filteredSetCards() {
        List<SetCardItem> all = new ArrayList<>();
        all.add(new SetCardItem(true, null));
        for (SkinCatalog.Entry entry : originSkins) {
            all.add(new SetCardItem(false, entry));
        }
        List<SetCardItem> out = new ArrayList<>();
        for (SetCardItem item : all) {
            boolean owned = item.unlocked();
            if (owned && !filterOwned) continue;
            if (!owned && !filterLocked) continue;
            if (filterGlowOnly && !item.glow()) continue;
            out.add(item);
        }
        return out;
    }

    private int ownedSetCount() {
        int count = 1; // Standard is always owned
        for (SkinCatalog.Entry e : originSkins) {
            if (ClientClasses.hasSkinUnlocked(e.id())) count++;
        }
        return count;
    }

    private int lockedSetCount() {
        return Math.max(0, (1 + originSkins.size()) - ownedSetCount());
    }

    // ---------------------------------------------------------------- layout & widgets

    @Override
    protected void init() {
        boolean firstLoad = originPath.isEmpty() && history.isEmpty() && previewLockedSkin.isEmpty();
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

        stageBottom = bodyBottom - 64;
        contentLeft = gridX + 6;
        contentTop = bodyTop + 30;
        contentRight = gridX + gridW - 10;
        contentBottom = bodyBottom - 5;

        swatchSize = gridW >= 240 ? 14 : 12;
        swatchCols = Math.max(8, (contentRight - contentLeft - 4) / swatchSize);

        // Close [X] button in top-right header
        closeBtn = YggButton.ghost(width - margin - 22, 7, 22, 22, Component.empty(), b -> onClose());
        closeBtn.icon(GuiIcons::closeX, 9);
        addRenderableWidget(closeBtn);

        // Left column bottom dock buttons (Dota reference: Quick slots + Revert | Randomize + Primary CTA)
        int revertW = Mth.clamp(stageW / 3, 46, 68);
        int revertY = bodyBottom - 48;
        revertBtn = YggButton.ghost(stageX + stageW - revertW, revertY, revertW, 22,
            Component.translatable("gui.yggdrasil_origins.customise.revert"), b -> revertAction());
        if (revertW >= 62) revertBtn.icon(GuiIcons::undo, 10);
        revertBtn.setTooltip(Tooltip.create(
            Component.translatable("gui.yggdrasil_origins.customise.revert_hint")));
        addRenderableWidget(revertBtn);

        int bottomY = bodyBottom - 22;
        int randW = Mth.clamp((stageW - 6) * 44 / 100, 58, 102);
        int applyW = stageW - randW - 5;
        randomBtn = YggButton.ghost(stageX, bottomY, randW, 22,
            Component.translatable("gui.yggdrasil_origins.customise.random"), b -> randomise());
        randomBtn.icon(GuiIcons::shuffle, 11);
        addRenderableWidget(randomBtn);

        Component applyLabel = onboarding
            ? Component.translatable("gui.yggdrasil_origins.customise.enter_world")
            : Component.translatable("gui.yggdrasil_origins.customise.done");
        applyBtn = YggButton.primary(stageX + randW + 5, bottomY, applyW, 22, applyLabel, b -> confirm());
        if (applyW >= 78) applyBtn.icon(GuiIcons::check, 11);
        addRenderableWidget(applyBtn);

        buildRightPanelWidgets();
        updateDockButtons();
    }

    private void buildRightPanelWidgets() {
        if (activeCategory.anchor == null || !displayedSkinId().isEmpty()) return;
        List<VisualPart> scoped = partsForCategory(activeCategory);
        if (scoped.isEmpty()) return;
        ensureValidSelectedPart();
        VisualPart part = selectedPart;
        if (part == null) return;

        int x = contentLeft + 2;
        int w = Math.max(80, contentRight - contentLeft - 4);
        // Reserve top space for worn/variants cards, then mount precision sliders (right-click resets each)
        int y = contentTop + (part.variants() > 1 ? 49 : 26);
        Tooltip sliderTip = Tooltip.create(Component.translatable("gui.yggdrasil_origins.customise.slider_tip"));

        if (y + 16 <= contentBottom - 16) {
            PanelSlider s = new PanelSlider(x, y, w, 16,
                part.minScale(), part.maxScale(), 0.05F, trim().scale(), 1.0F, RGB_ACCENT,
                value -> Component.translatable("gui.yggdrasil_origins.customise.size",
                    String.format(Locale.ROOT, "%d%%", Math.round(value * 100))),
                value -> edit(trim().withScale(value)));
            s.setTooltip(sliderTip);
            addRenderableWidget(s);
            y += 19;
        }
        if (y + 16 <= contentBottom - 16) {
            PanelSlider s = new PanelSlider(x, y, w, 16,
                -part.maxRoll(), part.maxRoll(), 0.03F, trim().roll(), 0.0F, RGB_ACCENT,
                value -> Component.translatable("gui.yggdrasil_origins.customise.tilt",
                    String.format(Locale.ROOT, "%+d°", Math.round(Math.toDegrees(value)))),
                value -> edit(trim().withRoll(value)));
            s.setTooltip(sliderTip);
            addRenderableWidget(s);
            y += 19;
        }
        if (part.glows() && y + 16 <= contentBottom - 16) {
            PanelSlider s = new PanelSlider(x, y, w, 16,
                VisualStyle.MIN_GLOW, VisualStyle.MAX_GLOW, 0.05F, trim().glow(), 1.0F, RGB_ACCENT2,
                value -> Component.translatable("gui.yggdrasil_origins.customise.glow",
                    String.format(Locale.ROOT, "%d%%", Math.round(value * 100))),
                value -> edit(trim().withGlow(value)));
            s.setTooltip(sliderTip);
            addRenderableWidget(s);
            y += 19;
        }

        // X / Y / Z shift sliders (inline 3-up if tight, stacked if spacious)
        int room = contentBottom - 30 - y;
        boolean stacked = room >= 56;
        y += 3;
        String[] axis = { "x", "y", "z" };
        for (int i = 0; i < 3; i++) {
            int which = i;
            float start = switch (i) {
                case 0 -> trim().dx();
                case 1 -> trim().dy();
                default -> trim().dz();
            };
            int sx = stacked ? x : x + i * ((w + 3) / 3);
            int sy = stacked ? y + i * 18 : y;
            int sw = stacked ? w : (w + 3) / 3 - 3;
            if (sy + 15 > contentBottom - 16) continue;
            PanelSlider s = new PanelSlider(sx, sy, sw, 15,
                -part.maxShift(), part.maxShift(), 0.25F, start, 0.0F, RGB_DIM,
                value -> stacked
                    ? Component.translatable("gui.yggdrasil_origins.customise.shift_" + axis[which],
                        String.format(Locale.ROOT, "%+.2f", value))
                    : Component.literal(axis[which].toUpperCase(Locale.ROOT)
                        + String.format(Locale.ROOT, " %+.1f", value)),
                value -> edit(shifted(which, value)));
            s.setTooltip(sliderTip);
            addRenderableWidget(s);
        }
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
            revertBtn.active = isPreviewingLocked() || !style.equals(savedStyle) || !style.isEmpty();
        }
        if (randomBtn != null) {
            randomBtn.active = !parts.isEmpty() || ownedSetCount() > 1;
        }
    }

    // ---------------------------------------------------------------- actions

    private void setCategory(Category next) {
        if (activeCategory == next) return;
        activeCategory = next;
        gridScroll = 0f;
        gridScrollTarget = 0f;
        ensureValidSelectedPart();
        relayout = true;
    }

    private void selectSkin(String skinId) {
        String clean = skinId == null ? "" : skinId;
        if (clean.isEmpty()) {
            previewLockedSkin = "";
            apply(style.withSkin(""));
            glideCameraTo(24.0F);
            relayout = true;
            return;
        }
        if (ClientClasses.hasSkinUnlocked(clean)) {
            previewLockedSkin = "";
            apply(style.withSkin(clean));
        } else {
            previewLockedSkin = clean;
            pushPreview();
        }
        CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(clean);
        if (part != null) {
            glideCameraTo(part.preferredPreviewYaw());
        }
        updateDockButtons();
        relayout = true;
    }

    private void glideCameraTo(float yawDeg) {
        targetYaw = ((yawDeg % 360.0F) + 360.0F) % 360.0F;
        glidingYaw = true;
        turnedByHandAt = Util.getMillis();
    }

    private void flipCamera180() {
        float base = glidingYaw ? targetYaw : viewYaw;
        glideCameraTo(base + 180.0F);
    }

    private void revertAction() {
        if (isPreviewingLocked()) {
            previewLockedSkin = "";
            pushPreview();
            relayout = true;
            return;
        }
        if (!history.isEmpty()) {
            style = history.removeLast();
            pushPreview();
            relayout = true;
            return;
        }
        if (!style.isEmpty()) {
            apply(VisualStyle.EMPTY);
            relayout = true;
        }
    }

    private boolean wearing(VisualPart part) {
        VisualStyle.Trim trim = style.of(part);
        if (trim.hidden()) return false;
        return !optional.contains(part) || trim.shown();
    }

    private void toggleWorn(VisualPart part) {
        VisualStyle.Trim trim = style.of(part);
        boolean on = wearing(part);
        apply(style.with(part, optional.contains(part)
            ? trim.withShown(!on).withHidden(false)
            : trim.withHidden(on)));
        relayout = true;
    }

    private VisualStyle.Trim trim() {
        return selectedPart == null ? VisualStyle.Trim.DEFAULT : style.of(selectedPart);
    }

    private void edit(VisualStyle.Trim updated) {
        if (selectedPart == null) return;
        apply(style.with(selectedPart, updated.clamped(selectedPart)));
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

    private VisualStyle.Trim shifted(int axis, float to) {
        VisualStyle.Trim t = trim();
        return switch (axis) {
            case 0 -> t.withShift(to, t.dy(), t.dz());
            case 1 -> t.withShift(t.dx(), to, t.dz());
            default -> t.withShift(t.dx(), t.dy(), to);
        };
    }

    private boolean wearingLook(VisualProfile.Look look) {
        if (parts.isEmpty() || style.hasSkin()) return false;
        for (VisualPart part : parts) {
            int tint = part.recolourable() ? look.tint() : VisualStyle.NO_TINT;
            VisualStyle.Trim wanted = new VisualStyle.Trim(
                tint, look.size(), 0.0F, 0.0F, 0.0F, look.shapes().getOrDefault(part, 0),
                0.0F, 1.0F).clamped(part);
            if (!style.of(part).equals(wanted)) return false;
        }
        return true;
    }

    private void applyLook(VisualProfile.Look look) {
        VisualStyle dressed = VisualStyle.EMPTY;
        for (VisualPart part : parts) {
            int tint = part.recolourable() ? look.tint() : VisualStyle.NO_TINT;
            dressed = dressed.with(part, new VisualStyle.Trim(
                tint, look.size(), 0.0F, 0.0F, 0.0F, look.shapes().getOrDefault(part, 0),
                0.0F, 1.0F).clamped(part));
        }
        previewLockedSkin = "";
        apply(dressed);
        relayout = true;
    }

    private void colourAll() {
        int tint = trim().tint();
        VisualStyle painted = style.withSkin("");
        for (VisualPart part : parts) {
            if (!part.recolourable()) continue;
            painted = painted.with(part, painted.of(part).withTint(tint).clamped(part));
        }
        previewLockedSkin = "";
        apply(painted);
        relayout = true;
    }

    private void randomise() {
        var rng = new java.util.Random();
        if (activeCategory == Category.FULL_SETS) {
            List<String> unlocked = new ArrayList<>();
            unlocked.add("");
            for (SkinCatalog.Entry e : originSkins) {
                if (ClientClasses.hasSkinUnlocked(e.id())) unlocked.add(e.id());
            }
            if (unlocked.size() > 1) {
                String pick = unlocked.get(rng.nextInt(unlocked.size()));
                selectSkin(pick);
                return;
            }
        }
        if (parts.isEmpty()) return;
        VisualStyle rolled = VisualStyle.EMPTY;
        for (VisualPart part : parts) {
            int variant = part.variants() <= 1 ? 0 : rng.nextInt(part.variants());
            float scale = part.minScale() + rng.nextFloat() * (part.maxScale() - part.minScale());
            float roll = (rng.nextFloat() - 0.5F) * 2.0F * part.maxRoll();
            int tint = VisualStyle.NO_TINT;
            if (part.recolourable() && rng.nextInt(3) > 0) {
                tint = !ownPalette.isEmpty() && rng.nextInt(3) > 0
                    ? ownPalette.get(rng.nextInt(ownPalette.size()))
                    : PALETTE[1 + rng.nextInt(PALETTE.length - 1)];
            }
            float glow = part.glows() ? 0.7F + rng.nextFloat() * 0.8F : 1.0F;
            rolled = rolled.with(part, new VisualStyle.Trim(
                tint, scale, 0.0F, 0.0F, 0.0F, variant, roll, glow).clamped(part));
        }
        previewLockedSkin = "";
        apply(rolled);
        relayout = true;
    }

    private void resetCamera() {
        CustomVisualModels.CustomPart part = displayedSkinId().isEmpty()
            ? null : CustomVisualModels.INSTANCE.get(displayedSkinId());
        viewYaw = part != null ? part.preferredPreviewYaw() : 24.0F;
        targetYaw = viewYaw;
        glidingYaw = false;
        viewPitch = 7.0F;
        viewZoom = 1.0F;
        viewPaused = false;
        turnedByHandAt = 0L;
    }

    private void confirm() {
        if (isPreviewingLocked()) return;
        JsonObject json = style.toJson();
        ClientPlayNetworking.send(new YggPackets.Style(json.toString()));
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        if (minecraft != null) minecraft.setScreen(parent);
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
        // Subtle atmospheric top-left origin tint wash
        graphics.fillGradient(0, 0, width, 68, withAlpha(auraRgb, 0.08f * in), withAlpha(RGB_BG, 0f));

        renderHeader(graphics, in);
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
        if (randomBtn != null) randomBtn.fade(in);
        if (applyBtn != null) applyBtn.fade(in);
        if (revertBtn != null) revertBtn.fade(in);
        if (closeBtn != null) closeBtn.fade(in);

        super.render(graphics, mouseX, mouseY, partialTick);

        // Hover tooltip for Full Set cards, bottom quick-slot icons, or studio mini controls
        if (hoveredSetCard != null) {
            renderSetCardTooltip(graphics, hoveredSetCard, mouseX, mouseY);
        } else if (hoveredQuickCat != null) {
            graphics.renderTooltip(font, hoveredQuickCat.label(), mouseX, mouseY);
        } else if (hoveredStudioBtn > 0) {
            Component tip = studioBtnTooltip(hoveredStudioBtn);
            if (tip != null) graphics.renderTooltip(font, tip, mouseX, mouseY);
        }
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

    private void renderHeader(GuiGraphics graphics, float in) {
        int margin = 10;
        // Prominent 28x28 Origin Emblem Crest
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

        // Dota-style "ORIGIN [· PATH]  —  CATEGORY" heading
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

        // Right-side header pills (Onboarding 3-step breadcrumbs OR Unlocked skins progress)
        int pillsRight = width - margin - 28;
        if (onboarding) {
            renderOnboardingSteps(graphics, tx + font.width(clippedCat) + 10, pillsRight, in);
        } else if (!originSkins.isEmpty()) {
            int unlocked = ownedSetCount() - 1;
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

        // Hairline header separator
        graphics.fillGradient(margin, headerH, width - margin, headerH + 1,
            withAlpha(RGB_ACCENT, 0.55f * in), withAlpha(RGB_EDGE, 0.15f * in));
    }

    private void renderOnboardingSteps(GuiGraphics graphics, int minLeftX, int rightEdge, float in) {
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
            // Compact step badge when window is narrow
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
            int accent = active ? RGB_ACCENT : RGB_OK;
            rounded(graphics, x, y, x + w, y + 16,
                withAlpha(active ? RGB_ACCENT : RGB_PANEL, (active ? 0.18f : 0.85f) * in));
            frame(graphics, x, y, x + w, y + 16, withAlpha(accent, (active ? 0.85f : 0.55f) * in));
            graphics.drawString(font, lbl, x + 5, y + 4, withAlpha(accent, in), false);
            x += w;
        }
    }

    // ---------------------------------------------------------------- Left column (3D Studio + Dock)

    private void renderLeftColumn(GuiGraphics graphics, float in, int mouseX, int mouseY, int auraRgb) {
        studioHits.clear();
        quickSlotHits.clear();
        hoveredQuickCat = null;
        hoveredStudioBtn = 0;

        // Main 3D studio panel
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
        // Atmospheric studio backdrop + radial origin aura
        graphics.fillGradient(x0, y0, x1, y1, withAlpha(0x0F1220, in), withAlpha(0x090B14, in));
        for (int ring = 5; ring >= 1; ring--) {
            int halfW = Math.round(size * (0.28f + ring * 0.18f));
            int halfH = Math.round(size * (0.42f + ring * 0.22f));
            int cy = bottomY - Math.round(size * 0.95f);
            rounded(graphics, Math.max(x0 + 1, centerX - halfW), Math.max(y0 + 1, cy - halfH),
                Math.min(x1 - 1, centerX + halfW), Math.min(y1 - 1, cy + halfH),
                withAlpha(auraRgb, 0.036f * in));
        }
        // Subtle pedestal rim & floor shadow
        int floorW = Math.round(size * 0.68f);
        graphics.fill(centerX - floorW, bottomY - 1, centerX + floorW, bottomY + 1,
            withAlpha(auraRgb, 0.14f * in));
        for (int step = 0; step < 3; step++) {
            int half = Math.round(size * (0.56f - step * 0.14f));
            graphics.fill(centerX - half, bottomY - 2 + step, centerX + half, bottomY + step,
                withAlpha(0x04050A, (0.42f - step * 0.10f) * in));
        }

        // Depth-safe, FPS-independent 3D mannequin render
        stageStand = PreviewStudio.ensureMannequin(stageStand);
        if (stageStand != null) {
            PreviewStudio.applyPose(stageStand, viewPose, frameDt);
            ClientVisuals.preview(originProfile);
            ClientVisuals.previewStyle(effectivePreviewStyle());
            try {
                PreviewStudio.renderEntity(graphics, centerX, bottomY, size, viewYaw, viewPitch, stageStand);
            } finally {
                ClientVisuals.preview(null);
            }
        }

        // Top overlay inside studio: Locked preview banner OR subtle drag hint + height badge
        if (isPreviewingLocked()) {
            Component banner = Component.translatable("gui.yggdrasil_origins.customise.locked_banner");
            int bw = Math.min(x1 - x0 - 8, font.width(banner) + 26);
            int bx = centerX - bw / 2;
            int by = y0 + 4;
            rounded(graphics, bx, by, bx + bw, by + 18, withAlpha(RGB_LOCK_BG, 0.94f * in));
            frame(graphics, bx, by, bx + bw, by + 18, withAlpha(RGB_LOCK, 0.85f * in));
            GuiIcons.lock(graphics, bx + 5, by + 3, withAlpha(RGB_LOCK, in));
            graphics.drawString(font, trimToWidth(banner.getString(), bw - 22), bx + 19, by + 5,
                withAlpha(RGB_LOCK, in), false);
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

        // Dota-style active set nameplate floating cleanly along the bottom of the 3D viewport
        String activeName = activeSkinDisplayName();
        if (!activeName.isEmpty() && y1 - y0 >= 86) {
            String clipped = trimToWidth(activeName, x1 - x0 - 14);
            int nw = font.width(clipped) + 10;
            int nx = centerX - nw / 2;
            int ny = y1 - 15;
            int plateAccent = isPreviewingLocked() ? RGB_LOCK : (displayedSkinId().isEmpty() ? RGB_EDGE : RGB_ACCENT);
            rounded(graphics, nx, ny, nx + nw, ny + 13, withAlpha(RGB_PANEL, 0.82f * in));
            frame(graphics, nx, ny, nx + nw, ny + 13, withAlpha(plateAccent, 0.72f * in));
            graphics.drawString(font, clipped, nx + 5, ny + 3,
                withAlpha(isPreviewingLocked() ? RGB_LOCK : RGB_TEXT, in), false);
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

        // Quick-slot icon bar to the left of the Revert button (enlarged 22x22 slots with 16x16 icons)
        int revertW = Mth.clamp(stageW / 3, 46, 68);
        int barW = stageW - revertW - 4;
        int slotY = bodyBottom - 48;
        int slotH = 22;
        Category[] quickCats = { Category.FULL_SETS, Category.HEAD, Category.BODY, Category.ARMS, Category.COLOURS };
        int slotSize = Math.min(22, Math.max(16, (barW - (quickCats.length - 1) * 2) / quickCats.length));
        int totalSlotsW = quickCats.length * slotSize + (quickCats.length - 1) * 2;
        int sx = stageX + Math.max(0, (barW - totalSlotsW) / 2);
        float iconScale = slotSize >= 20 ? 1.0f : (slotSize - 4) / 16.0f;
        int scaledPx = Math.round(16f * iconScale);
        for (int i = 0; i < quickCats.length; i++) {
            Category cat = quickCats[i];
            int bx = sx + i * (slotSize + 2);
            if (bx + slotSize > stageX + barW) break;
            HitRect hit = new HitRect(bx, slotY, slotSize, slotH, i, cat.name());
            quickSlotHits.add(hit);
            boolean active = activeCategory == cat;
            boolean over = hit.contains(mouseX, mouseY);
            if (over) hoveredQuickCat = cat;
            boolean hasActivity = isCategoryActiveOrModified(cat);
            int border = active ? RGB_ACCENT : (over ? RGB_ACCENT2 : (hasActivity ? RGB_OK : RGB_EDGE));
            rounded(graphics, bx, slotY, bx + slotSize, slotY + slotH,
                withAlpha(active ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_CARD), (active ? 0.20f : 0.90f) * in));
            frame(graphics, bx, slotY, bx + slotSize, slotY + slotH, withAlpha(border, in));
            GuiIcons.drawScaled(graphics, bx + (slotSize - scaledPx) / 2, slotY + (slotH - scaledPx) / 2,
                iconScale, cat.icon, withAlpha(active ? RGB_ACCENT : (over ? RGB_TEXT : RGB_DIM), in));
        }
    }

    private boolean isCategoryActiveOrModified(Category cat) {
        return switch (cat) {
            case FULL_SETS -> !displayedSkinId().isEmpty();
            case HEAD, BODY, ARMS -> !partsForCategory(cat).isEmpty();
            case COLOURS -> parts.stream().anyMatch(p -> style.of(p).tint() != VisualStyle.NO_TINT);
            case AURA -> YggdrasilOrigins.config().enableParticles;
            case POSES -> viewPose != PreviewStudio.POSE_STAND;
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

    private String activeSkinDisplayName() {
        String id = displayedSkinId();
        if (id.isEmpty()) {
            return Component.translatable("gui.yggdrasil_origins.customise.skin_standard").getString();
        }
        for (SkinCatalog.Entry e : originSkins) {
            if (e.id().equals(id)) {
                return "#" + e.index() + " · " + Component.translatable(e.translationKey()).getString();
            }
        }
        return id;
    }

    // ---------------------------------------------------------------- Middle column (Category Rail)

    private void renderMiddleRail(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        railHits.clear();
        panel(graphics, railX, bodyTop, railW, bodyH, in);

        Category[] cats = Category.values();
        int pad = 4;
        int gap = 3;
        int availH = bodyH - pad * 2;
        int rowH = Mth.clamp((availH - gap * (cats.length - 1)) / cats.length, 22, 36);
        int rx = railX + pad;
        int rw = railW - pad * 2;
        int y = bodyTop + pad;

        for (int i = 0; i < cats.length; i++) {
            Category cat = cats[i];
            HitRect hit = new HitRect(rx, y, rw, rowH, i, cat.name());
            railHits.add(hit);

            boolean active = cat == activeCategory;
            boolean over = hit.contains(mouseX, mouseY);

            int bg = active ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_CARD);
            float bgAlpha = active ? 0.16f : (over ? 0.95f : 0.78f);
            int border = active ? RGB_ACCENT : (over ? RGB_ACCENT2 : RGB_EDGE);
            rounded(graphics, rx, y, rx + rw, y + rowH, withAlpha(bg, bgAlpha * in));
            frame(graphics, rx, y, rx + rw, y + rowH, withAlpha(border, (active ? 0.90f : 0.65f) * in));

            // Dota-style enlarged 24x24 square thumbnail box with crisp 16x16 category icon
            int iconBox = Math.min(24, rowH - 4);
            int ix = rx + 5;
            int iy = y + (rowH - iconBox) / 2;
            rounded(graphics, ix, iy, ix + iconBox, iy + iconBox,
                withAlpha(active ? 0x222638 : 0x0E1019, 0.94f * in));
            frame(graphics, ix, iy, ix + iconBox, iy + iconBox,
                withAlpha(active ? RGB_ACCENT : (over ? RGB_ACCENT2 : RGB_EDGE), 0.78f * in));
            float iconScale = iconBox >= 20 ? 1.0f : Math.max(0.75f, (iconBox - 4) / 16.0f);
            int scaledPx = Math.round(16f * iconScale);
            GuiIcons.drawScaled(graphics, ix + (iconBox - scaledPx) / 2, iy + (iconBox - scaledPx) / 2,
                iconScale, cat.icon, withAlpha(active ? RGB_ACCENT : (over ? RGB_TEXT : RGB_DIM), in));

            int tx = ix + iconBox + 6;
            int maxW = Math.max(20, rx + rw - tx - (active ? 9 : 4));
            String titleStr = trimToWidth(cat.label().getString(), maxW);
            boolean showSub = rowH >= 28;
            int titleY = showSub ? y + 5 : y + (rowH - 8) / 2;
            graphics.drawString(font, titleStr, tx, titleY,
                withAlpha(active ? RGB_ACCENT : RGB_TEXT, (active || over ? 1f : 0.88f) * in),
                false);

            if (showSub) {
                String sub = categorySubtitle(cat);
                int subColor = cat == Category.AURA ? RGB_SOON : (active ? RGB_ACCENT2 : RGB_DIM);
                graphics.drawString(font, trimToWidth(sub, maxW), tx, y + 17,
                    withAlpha(subColor, 0.80f * in), false);
            }

            if (active) {
                graphics.drawString(font, "▸", rx + rw - 7, y + (rowH - 8) / 2,
                    withAlpha(RGB_ACCENT, in), false);
            }

            y += rowH + gap;
        }

        // Gliding golden selection indicator bar along the left edge of the active category
        int glideY = bodyTop + pad + Math.round(railGlide * (rowH + gap));
        graphics.fill(rx + 1, glideY + 3, rx + 3, glideY + rowH - 3, withAlpha(RGB_ACCENT, in));
    }

    private String categorySubtitle(Category cat) {
        return switch (cat) {
            case FULL_SETS -> ownedSetCount() + "/" + (1 + originSkins.size());
            case HEAD, BODY, ARMS -> {
                int n = partsForCategory(cat).size();
                yield n > 0
                    ? Component.translatable("gui.yggdrasil_origins.customise.parts_count", n).getString()
                    : Component.translatable("gui.yggdrasil_origins.customise.coming_soon").getString();
            }
            case COLOURS -> !looks.isEmpty()
                ? Component.translatable("gui.yggdrasil_origins.customise.looks_count", looks.size()).getString()
                : String.valueOf(PALETTE.length);
            case AURA -> Component.translatable("gui.yggdrasil_origins.customise.coming_soon").getString();
            case POSES -> Component.translatable(PreviewStudio.poseTranslationKey(viewPose)).getString();
        };
    }

    // ---------------------------------------------------------------- Right column (Cosmetic Grid & Editors)

    private void renderRightPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        filterHits.clear();
        cardHits.clear();
        partTabHits.clear();
        actionHits.clear();
        hoveredSetCard = null;

        panel(graphics, gridX, bodyTop, gridW, bodyH, in);
        renderRightTopBar(graphics, in, mouseX, mouseY);
        graphics.fill(gridX + 5, bodyTop + 25, gridX + gridW - 5, bodyTop + 26,
            withAlpha(RGB_EDGE, 0.75f * in));

        switch (activeCategory) {
            case FULL_SETS -> renderFullSetsGrid(graphics, in, mouseX, mouseY);
            case HEAD, BODY, ARMS -> renderAnchorPartPanel(graphics, in, mouseX, mouseY);
            case COLOURS -> renderColoursPanel(graphics, in, mouseX, mouseY);
            case AURA -> renderAuraGrid(graphics, in, mouseX, mouseY);
            case POSES -> renderPosesGrid(graphics, in, mouseX, mouseY);
        }
    }

    private void renderRightTopBar(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        int x = gridX + 8;
        int y = bodyTop + 6;
        if (activeCategory == Category.FULL_SETS) {
            // Dota-style filter checkboxes: [✓] Owned (1)  [✓] Locked (5)  [ ] Glow
            x = drawFilterCheck(graphics, x, y,
                Component.translatable("gui.yggdrasil_origins.customise.filter.owned", ownedSetCount()).getString(),
                filterOwned, 1, in, mouseX, mouseY) + 8;
            x = drawFilterCheck(graphics, x, y,
                Component.translatable("gui.yggdrasil_origins.customise.filter.locked", lockedSetCount()).getString(),
                filterLocked, 2, in, mouseX, mouseY) + 8;
            if (x + 56 < gridX + gridW - 6) {
                drawFilterCheck(graphics, x, y,
                    Component.translatable("gui.yggdrasil_origins.customise.filter.glow").getString(),
                    filterGlowOnly, 3, in, mouseX, mouseY);
            }
            return;
        }

        if (activeCategory.anchor != null || activeCategory == Category.COLOURS) {
            List<VisualPart> scoped = partsForCategory(activeCategory);
            if (!scoped.isEmpty()) {
                for (int i = 0; i < scoped.size(); i++) {
                    VisualPart part = scoped.get(i);
                    String lbl = partName(part).getString();
                    int pw = Math.min(92, font.width(lbl) + 12);
                    if (x + pw > gridX + gridW - 76) break;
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

            // Right-side utility action in top bar ("One colour" in Colours, or "Use Standard" if skin active)
            if (activeCategory == Category.COLOURS && parts.size() > 1 && displayedSkinId().isEmpty()) {
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.colour_all").getString();
                int bw = font.width(lbl) + 12;
                int bx = gridX + gridW - 8 - bw;
                if (bx > x + 4) {
                    drawInlineAction(graphics, bx, y - 1, bw, 16, lbl, 10, RGB_ACCENT2, in, mouseX, mouseY);
                }
            } else if (!displayedSkinId().isEmpty()) {
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.switch_to_standard").getString();
                int bw = font.width(lbl) + 12;
                int bx = gridX + gridW - 8 - bw;
                if (bx > x + 4) {
                    drawInlineAction(graphics, bx, y - 1, bw, 16, lbl, 11, RGB_ACCENT, in, mouseX, mouseY);
                }
            }
            return;
        }

        // Aura / Poses header subtitle
        String hint = activeCategory == Category.AURA
            ? Component.translatable("gui.yggdrasil_origins.customise.coming_soon_desc").getString()
            : Component.translatable("gui.yggdrasil_origins.customise.pose.run_desc").getString();
        graphics.drawString(font, trimToWidth(hint, gridW - 16), x, y + 3, withAlpha(RGB_DIM, 0.9f * in), false);
    }

    private int drawFilterCheck(GuiGraphics graphics, int x, int y, String label, boolean checked,
                                int id, float in, int mouseX, int mouseY) {
        int box = 13;
        int w = box + 5 + font.width(label);
        HitRect hit = new HitRect(x, y, w, 15, id, "");
        filterHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);

        rounded(graphics, x, y + 1, x + box, y + 1 + box,
            withAlpha(checked ? RGB_ACCENT2 : RGB_CARD, (checked ? 0.22f : 0.90f) * in));
        frame(graphics, x, y + 1, x + box, y + 1 + box,
            withAlpha(over || checked ? RGB_ACCENT2 : RGB_EDGE, in));
        if (checked) {
            GuiIcons.check(graphics, x + 1, y + 2, withAlpha(RGB_ACCENT2, in));
        }
        graphics.drawString(font, label, x + box + 5, y + 3,
            withAlpha(checked || over ? RGB_TEXT : RGB_DIM, in), false);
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

    // ---------------------------------------------------------------- FULL SETS Grid (Dota red box!)

    private void renderFullSetsGrid(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        List<SetCardItem> items = filteredSetCards();
        int viewW = contentRight - contentLeft;
        int viewH = contentBottom - contentTop;

        if (items.isEmpty()) {
            gridScrollMax = 0f;
            Component empty = Component.translatable("gui.yggdrasil_origins.customise.filter.empty");
            graphics.drawString(font, empty,
                contentLeft + Math.max(4, (viewW - font.width(empty)) / 2),
                contentTop + viewH / 2 - 4, withAlpha(RGB_DIM, in), false);
            return;
        }

        int cols = viewW >= 246 ? 3 : 2;
        int cardGap = 6;
        int cardW = (viewW - cardGap * (cols - 1)) / cols;
        int cardH = Mth.clamp((int) (cardW * 1.15f), 84, 126);
        int rows = (items.size() + cols - 1) / cols;
        int totalH = rows * cardH + Math.max(0, rows - 1) * cardGap;

        gridScrollMax = Math.max(0f, totalH - viewH);
        gridScrollTarget = Mth.clamp(gridScrollTarget, 0f, gridScrollMax);
        gridScroll = Mth.clamp(gridScroll, 0f, gridScrollMax);

        String activeId = displayedSkinId();
        cardStand = PreviewStudio.ensureMannequin(cardStand);
        if (cardStand != null) {
            PreviewStudio.applyPose(cardStand, PreviewStudio.POSE_STAND, 0f);
        }

        graphics.enableScissor(contentLeft, contentTop, contentRight, contentBottom);
        for (int i = 0; i < items.size(); i++) {
            SetCardItem item = items.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = contentLeft + col * (cardW + cardGap);
            int cy = contentTop + row * (cardH + cardGap) - Math.round(gridScroll);
            if (cy + cardH < contentTop || cy > contentBottom) continue;

            boolean unlocked = item.unlocked();
            boolean equipped = style.skin().equals(item.id());
            boolean previewing = activeId.equals(item.id()) && !equipped;
            boolean selected = activeId.equals(item.id());

            HitRect hit = new HitRect(cx, cy, cardW, cardH, i, item.id());
            boolean over = hit.contains(mouseX, mouseY)
                && mouseY >= contentTop && mouseY <= contentBottom
                && mouseX >= contentLeft && mouseX <= contentRight;
            if (over) hoveredSetCard = item;
            cardHits.add(hit);

            // Card container
            int cardBg = selected ? (unlocked ? 0x1D2538 : 0x261E19) : (over ? RGB_CARD_HI : RGB_CARD);
            int border = selected ? (unlocked ? RGB_ACCENT : RGB_LOCK)
                : (equipped ? RGB_OK : (over ? RGB_ACCENT2 : RGB_EDGE));
            rounded(graphics, cx, cy, cx + cardW, cy + cardH, withAlpha(cardBg, 0.95f * in));
            frame(graphics, cx, cy, cx + cardW, cy + cardH, withAlpha(border, in));

            // Top rarity bar (Gold for Glowing / Standard, Cyan for Unlocked, Amber for Locked)
            int rarity = item.standard() ? RGB_ACCENT : (item.glow() ? RGB_LOOKS : (unlocked ? RGB_ACCENT2 : RGB_LOCK));
            graphics.fill(cx + 2, cy + 1, cx + cardW - 2, cy + 3, withAlpha(rarity, 0.88f * in));

            // 3D Live Preview Window inside the upper portion of the card
            int barH = 18;
            int titleH = 13;
            int vpX0 = cx + 2;
            int vpY0 = cy + 3;
            int vpX1 = cx + cardW - 2;
            int vpY1 = cy + cardH - barH - titleH;

            if (vpY1 > vpY0 + 18) {
                int scX0 = Math.max(vpX0, contentLeft);
                int scY0 = Math.max(vpY0, contentTop);
                int scX1 = Math.min(vpX1, contentRight);
                int scY1 = Math.min(vpY1, contentBottom);
                if (scX1 > scX0 && scY1 > scY0) {
                    graphics.fillGradient(vpX0, vpY0, vpX1, vpY1,
                        withAlpha(unlocked ? 0x111626 : 0x141219, in),
                        withAlpha(0x0A0C14, in));

                    // Soft origin/rarity spotlight behind mini figure
                    int midX = (vpX0 + vpX1) / 2;
                    int midY = (vpY0 + vpY1) / 2;
                    int spotR = Math.min((vpX1 - vpX0) / 2 - 2, (vpY1 - vpY0) / 2 - 2);
                    if (spotR > 4) {
                        rounded(graphics, midX - spotR, midY - spotR, midX + spotR, midY + spotR,
                            withAlpha(rarity, (unlocked ? (over ? 0.14f : 0.09f) : 0.05f) * in));
                    }

                    CustomVisualModels.CustomPart cardPart = item.standard()
                        ? null : CustomVisualModels.INSTANCE.get(item.id());

                    if (cardStand != null) {
                        graphics.enableScissor(scX0, scY0, scX1, scY1);
                        int baseMini = Math.max(15, Math.min((vpX1 - vpX0) * 38 / 100, (vpY1 - vpY0) * 47 / 100));
                        int miniSize = over ? Math.round(baseMini * 1.07f) : baseMini;
                        int footY = vpY0 + (int) ((vpY1 - vpY0) * 0.92f);
                        VisualStyle cardStyle = item.standard()
                            ? (style.hasSkin() ? VisualStyle.EMPTY : style)
                            : VisualStyle.EMPTY.withSkin(item.id());

                        float baseYaw = cardPart != null ? cardPart.preferredPreviewYaw() : 24.0F;
                        float cardYaw = baseYaw;
                        if (over) {
                            String key = item.standard() ? "__std__" : item.id();
                            if (!key.equals(hoverCardKey)) {
                                hoverCardKey = key;
                                hoverCardSince = Util.getMillis();
                            }
                            float elapsed = (Util.getMillis() - hoverCardSince) / 1000.0F;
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

                // Corner tag (#1..#10 / ★), subtle 3D body-zone dots, and animated 11x11 sparkle icon
                String cornerTag = item.standard() ? "★" : ("#" + item.entry().index());
                graphics.drawString(font, cornerTag, vpX0 + 3, vpY0 + 3,
                    withAlpha(rarity, 0.92f * in), false);
                if (!item.standard()) {
                    CustomVisualModels.CustomPart zPart = CustomVisualModels.INSTANCE.get(item.id());
                    if (zPart != null) {
                        int dx = vpX0 + 3;
                        int dy = vpY0 + 13;
                        if (zPart.hasHeadGroup()) {
                            graphics.fill(dx, dy, dx + 3, dy + 3, withAlpha(RGB_ACCENT, 0.85f * in));
                            dx += 5;
                        }
                        if (zPart.hasBodyGroup()) {
                            graphics.fill(dx, dy, dx + 3, dy + 3, withAlpha(RGB_ACCENT2, 0.85f * in));
                            dx += 5;
                        }
                        if (zPart.hasArmGroup()) {
                            graphics.fill(dx, dy, dx + 3, dy + 3, withAlpha(RGB_OK, 0.85f * in));
                        }
                    }
                }
                if (item.glow()) {
                    float sp = 0.72f + 0.28f * Mth.sin((Util.getMillis() % 2000L) / 2000f * (float) Math.PI * 2f);
                    GuiIcons.sparkle(graphics, vpX1 - 13, vpY0 + 2, withAlpha(RGB_ACCENT, sp * in));
                }
            }

            // Card title line
            String nameStr = trimToWidth(item.title().getString(), cardW - 8);
            int nameY = cy + cardH - barH - titleH + 2;
            graphics.drawString(font, nameStr, cx + (cardW - font.width(nameStr)) / 2, nameY,
                withAlpha(selected ? RGB_ACCENT : (unlocked ? RGB_TEXT : RGB_DIM), in), false);

            // Bottom Dota-style full-width action/status bar with enlarged icons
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
        graphics.disableScissor();
        if (hoveredSetCard == null) hoverCardKey = "";

        renderGridScrollbar(graphics, in);
    }

    // ---------------------------------------------------------------- HEAD / BODY / ARMS Part Editor

    private void renderAnchorPartPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        gridScrollMax = 0f;
        int x = contentLeft + 2;
        int w = contentRight - contentLeft - 4;
        int y = contentTop;

        if (!displayedSkinId().isEmpty()) {
            // Friendly callout when a Blockbench Full Set is currently worn
            rounded(graphics, x, y, x + w, y + 48, withAlpha(RGB_CARD, 0.92f * in));
            frame(graphics, x, y, x + w, y + 48, withAlpha(RGB_ACCENT, 0.6f * in));
            Component notice = Component.translatable("gui.yggdrasil_origins.customise.skin_active_notice");
            int ny = y + 6;
            for (FormattedCharSequence line : font.split(notice, w - 12)) {
                graphics.drawString(font, line, x + 6, ny, withAlpha(RGB_TEXT, in), false);
                ny += 10;
            }
            String btnLbl = Component.translatable("gui.yggdrasil_origins.customise.switch_to_standard").getString();
            int bw = Math.min(w - 12, font.width(btnLbl) + 18);
            drawInlineAction(graphics, x + 6, y + 28, bw, 16, btnLbl, 11, RGB_ACCENT, in, mouseX, mouseY);
            y += 56;
            renderFutureSlotBox(graphics, x, y, w, in);
            return;
        }

        List<VisualPart> scoped = partsForCategory(activeCategory);
        if (scoped.isEmpty() || selectedPart == null) {
            rounded(graphics, x, y, x + w, y + 36, withAlpha(RGB_CARD, 0.82f * in));
            frame(graphics, x, y, x + w, y + 36, withAlpha(RGB_EDGE, 0.8f * in));
            Component empty = Component.translatable("gui.yggdrasil_origins.customise.no_parts_in_slot");
            int ny = y + 8;
            for (FormattedCharSequence line : font.split(empty, w - 12)) {
                graphics.drawString(font, line, x + 6, ny, withAlpha(RGB_DIM, in), false);
                ny += 10;
            }
            renderFutureSlotBox(graphics, x, y + 44, w, in);
            return;
        }

        VisualPart part = selectedPart;
        // Row 1: Worn toggle + Reset part button
        boolean worn = wearing(part);
        String wornLbl = Component.translatable(worn
            ? "gui.yggdrasil_origins.customise.worn"
            : "gui.yggdrasil_origins.customise.put_away").getString();
        int toggleW = Math.min(w / 2 - 3, 110);
        drawInlineAction(graphics, x, y, toggleW, 18, wornLbl, 20, worn ? RGB_OK : RGB_DIM, in, mouseX, mouseY);

        String resetLbl = Component.translatable("gui.yggdrasil_origins.customise.reset").getString();
        int resetW = Math.min(w - toggleW - 6, font.width(resetLbl) + 16);
        drawInlineAction(graphics, x + w - resetW, y, resetW, 18, resetLbl, 21, RGB_ACCENT2, in, mouseX, mouseY);
        y += 22;

        // Row 2: Shape variant cards (Shape 1 / Shape 2 / Shape 3)
        if (part.variants() > 1) {
            int vCount = part.variants();
            int vGap = 4;
            int vw = (w - vGap * (vCount - 1)) / vCount;
            int activeVar = trim().variant();
            for (int v = 0; v < vCount; v++) {
                int vx = x + v * (vw + vGap);
                boolean sel = v == activeVar;
                HitRect hit = new HitRect(vx, y, vw, 20, 30 + v, String.valueOf(v));
                actionHits.add(hit);
                boolean over = hit.contains(mouseX, mouseY);
                rounded(graphics, vx, y, vx + vw, y + 20,
                    withAlpha(sel ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_CARD), (sel ? 0.22f : 0.90f) * in));
                frame(graphics, vx, y, vx + vw, y + 20,
                    withAlpha(sel ? RGB_ACCENT : (over ? RGB_ACCENT2 : RGB_EDGE), in));
                String vLbl = Component.translatable("gui.yggdrasil_origins.customise.variant_label", v + 1).getString();
                graphics.drawString(font, trimToWidth(vLbl, vw - 6),
                    vx + (vw - font.width(trimToWidth(vLbl, vw - 6))) / 2, y + 6,
                    withAlpha(sel ? RGB_ACCENT : RGB_TEXT, in), false);
            }
        }

        // Future standalone cosmetics teaser box pinned at bottom if space permits without colliding with sliders
        int slidersEnd = contentTop + (part.variants() > 1 ? 49 : 26) + (part.glows() ? 57 : 38) + 58;
        if (contentBottom - 40 >= slidersEnd + 6) {
            renderFutureSlotBox(graphics, x, contentBottom - 40, w, in);
        }
    }

    private void renderFutureSlotBox(GuiGraphics graphics, int x, int y, int w, float in) {
        if (y + 40 > contentBottom) return;
        int h = 40;
        rounded(graphics, x, y, x + w, y + h, withAlpha(0x131622, 0.85f * in));
        frame(graphics, x, y, x + w, y + h, withAlpha(RGB_EDGE, 0.7f * in));
        graphics.fill(x + 1, y + 3, x + 3, y + h - 3, withAlpha(RGB_SOON, 0.7f * in));

        int box = 24;
        int bx = x + 7;
        int by = y + (h - box) / 2;
        rounded(graphics, bx, by, bx + box, by + box, withAlpha(0x0D1019, 0.92f * in));
        frame(graphics, bx, by, bx + box, by + box, withAlpha(RGB_EDGE, 0.8f * in));
        activeCategory.icon.paint(graphics, bx + 4, by + 4, withAlpha(RGB_SOON, in));

        String titleStr = Component.translatable("gui.yggdrasil_origins.customise.future_slot_title").getString();
        String soonStr = Component.translatable("gui.yggdrasil_origins.customise.coming_soon").getString();
        int sw = font.width(soonStr) + 8;
        rounded(graphics, x + w - sw - 6, y + 6, x + w - 6, y + 17, withAlpha(RGB_SOON, 0.18f * in));
        frame(graphics, x + w - sw - 6, y + 6, x + w - 6, y + 17, withAlpha(RGB_SOON, 0.6f * in));
        graphics.drawString(font, soonStr, x + w - sw - 2, y + 8, withAlpha(RGB_SOON, in), false);

        graphics.drawString(font, titleStr, bx + box + 7, y + 7, withAlpha(RGB_TEXT, 0.85f * in), false);
        String sub = Component.translatable("gui.yggdrasil_origins.customise.future_slot_sub").getString();
        graphics.drawString(font, trimToWidth(sub, w - box - 20), bx + box + 7, y + 21, withAlpha(RGB_DIM, 0.78f * in), false);
    }

    // ---------------------------------------------------------------- COLOURS Panel (Presets + Palette)

    private void renderColoursPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        gridScrollMax = 0f;
        int x = contentLeft + 2;
        int w = contentRight - contentLeft - 4;
        int y = contentTop;

        // Preset Looks row (e.g. Ash / Ember / Night) styled as sleek Dota cards
        if (!looks.isEmpty()) {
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
                // Top color ribbon showing the preset's signature hue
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

        if (!displayedSkinId().isEmpty()) {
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

        VisualPart part = selectedPart;
        if (part == null || !part.recolourable()) {
            Component msg = Component.translatable(part == null
                ? "gui.yggdrasil_origins.customise.nothing"
                : "gui.yggdrasil_origins.customise.skin_colour");
            graphics.drawString(font, msg, x, y + 6, withAlpha(RGB_DIM, in), false);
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

    // ---------------------------------------------------------------- AURA & POSES Grids (Extensible!)

    private void renderAuraGrid(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        gridScrollMax = 0f;
        int viewW = contentRight - contentLeft;
        int cols = 2;
        int gap = 6;
        int cardW = (viewW - gap * (cols - 1)) / cols;
        int cardH = Mth.clamp((contentBottom - contentTop - gap) / 2, 56, 86);

        // Card 0: Functional Ambient Particles toggle
        boolean particlesOn = YggdrasilOrigins.config().enableParticles;
        renderFeatureCard(graphics, contentLeft, contentTop, cardW, cardH,
            Component.translatable("gui.yggdrasil_origins.customise.aura.particles").getString(),
            Component.translatable("gui.yggdrasil_origins.customise.aura.particles_desc").getString(),
            particlesOn
                ? Component.translatable("gui.yggdrasil_origins.customise.action_on").getString()
                : Component.translatable("gui.yggdrasil_origins.customise.action_off").getString(),
            particlesOn ? RGB_OK : RGB_ACCENT2, particlesOn, false, 60, GuiIcons::slotAura, in, mouseX, mouseY);

        // Cards 1..3: Extensible "Coming Soon" slots for future development
        for (int i = 0; i < AURA_FUTURE_CARDS.size(); i++) {
            FutureCard fc = AURA_FUTURE_CARDS.get(i);
            int idx = i + 1;
            int cx = contentLeft + (idx % cols) * (cardW + gap);
            int cy = contentTop + (idx / cols) * (cardH + gap);
            if (cy + cardH > contentBottom + 4) continue;
            renderFeatureCard(graphics, cx, cy, cardW, cardH,
                Component.translatable(fc.titleKey()).getString(),
                Component.translatable(fc.descKey()).getString(),
                Component.translatable("gui.yggdrasil_origins.customise.coming_soon").getString(),
                fc.accentRgb(), false, true, -1, fc.icon(), in, mouseX, mouseY);
        }
    }

    private void renderPosesGrid(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        gridScrollMax = 0f;
        int viewW = contentRight - contentLeft;
        int cols = 2;
        int gap = 6;
        int cardW = (viewW - gap * (cols - 1)) / cols;
        int cardH = Mth.clamp((contentBottom - contentTop - gap * 2) / 3, 46, 68);

        String[] descKeys = {
            "gui.yggdrasil_origins.customise.pose.stand_desc",
            "gui.yggdrasil_origins.customise.pose.sneak_desc",
            "gui.yggdrasil_origins.customise.pose.run_desc",
            "gui.yggdrasil_origins.customise.pose.fly_desc"
        };

        for (int p = 0; p < PreviewStudio.POSE_COUNT; p++) {
            int cx = contentLeft + (p % cols) * (cardW + gap);
            int cy = contentTop + (p / cols) * (cardH + gap);
            boolean active = viewPose == p;
            renderFeatureCard(graphics, cx, cy, cardW, cardH,
                Component.translatable(PreviewStudio.poseTranslationKey(p)).getString(),
                Component.translatable(descKeys[p]).getString(),
                Component.translatable(active
                    ? "gui.yggdrasil_origins.customise.action_active"
                    : "gui.yggdrasil_origins.customise.action_select").getString(),
                active ? RGB_ACCENT : RGB_ACCENT2, active, false, 70 + p, GuiIcons::slotPoses, in, mouseX, mouseY);
        }

        for (int i = 0; i < POSE_FUTURE_CARDS.size(); i++) {
            FutureCard fc = POSE_FUTURE_CARDS.get(i);
            int idx = PreviewStudio.POSE_COUNT + i;
            int cx = contentLeft + (idx % cols) * (cardW + gap);
            int cy = contentTop + (idx / cols) * (cardH + gap);
            if (cy + cardH > contentBottom + 4) continue;
            renderFeatureCard(graphics, cx, cy, cardW, cardH,
                Component.translatable(fc.titleKey()).getString(),
                Component.translatable(fc.descKey()).getString(),
                Component.translatable("gui.yggdrasil_origins.customise.coming_soon").getString(),
                fc.accentRgb(), false, true, -1, fc.icon(), in, mouseX, mouseY);
        }
    }

    private void renderFeatureCard(GuiGraphics graphics, int x, int y, int w, int h,
                                   String name, String desc, String actionText, int accent,
                                   boolean active, boolean comingSoon, int actionId,
                                   YggButton.IconPainter icon, float in, int mouseX, int mouseY) {
        HitRect hit = new HitRect(x, y, w, h, actionId, "");
        if (!comingSoon && actionId >= 0) actionHits.add(hit);
        boolean over = !comingSoon && hit.contains(mouseX, mouseY);

        int bg = comingSoon ? 0x131520 : (active ? 0x1C2536 : (over ? RGB_CARD_HI : RGB_CARD));
        int border = comingSoon ? RGB_EDGE : (active ? accent : (over ? RGB_ACCENT2 : RGB_EDGE));
        rounded(graphics, x, y, x + w, y + h, withAlpha(bg, (comingSoon ? 0.80f : 0.95f) * in));
        frame(graphics, x, y, x + w, y + h, withAlpha(border, (comingSoon ? 0.55f : 0.90f) * in));
        graphics.fill(x + 2, y + 1, x + w - 2, y + 3, withAlpha(comingSoon ? RGB_SOON : accent, 0.80f * in));

        // Enlarged 22x22 framed icon badge (with crisp 16x16 icon) + Title
        int badge = 22;
        int bx = x + 6;
        int by = y + 6;
        rounded(graphics, bx, by, bx + badge, by + badge, withAlpha(0x0E1019, 0.92f * in));
        frame(graphics, bx, by, bx + badge, by + badge, withAlpha(comingSoon ? RGB_EDGE : accent, 0.72f * in));
        icon.paint(graphics, bx + 3, by + 3, withAlpha(comingSoon ? RGB_SOON : accent, in));
        graphics.drawString(font, trimToWidth(name, w - badge - 18), bx + badge + 6, y + 13,
            withAlpha(comingSoon ? RGB_DIM : (active ? accent : RGB_TEXT), in), false);

        // Wrapped description if tall enough
        int barH = 16;
        int dy = y + 31;
        if (h >= 58) {
            for (FormattedCharSequence line : font.split(Component.literal(desc), w - 14)) {
                if (dy + 9 > y + h - barH - 3) break;
                graphics.drawString(font, line, x + 7, dy, withAlpha(RGB_DIM, 0.82f * in), false);
                dy += 9;
            }
        }

        // Bottom status strip
        int by0 = y + h - barH - 2;
        int by1 = y + h - 2;
        if (comingSoon) {
            graphics.fill(x + 2, by0, x + w - 2, by1, withAlpha(0x181B27, 0.9f * in));
            graphics.drawString(font, actionText, x + (w - font.width(actionText)) / 2, by0 + 3,
                withAlpha(RGB_SOON, 0.9f * in), false);
        } else if (active) {
            graphics.fill(x + 2, by0, x + w - 2, by1, withAlpha(RGB_OK_BG, 0.95f * in));
            graphics.fill(x + 2, by0, x + w - 2, by0 + 1, withAlpha(accent, 0.8f * in));
            graphics.drawString(font, actionText, x + (w - font.width(actionText)) / 2, by0 + 3,
                withAlpha(accent, in), false);
        } else {
            graphics.fill(x + 2, by0, x + w - 2, by1, withAlpha(over ? 0x243048 : 0x1A2030, 0.95f * in));
            graphics.fill(x + 2, by0, x + w - 2, by0 + 1, withAlpha(over ? RGB_ACCENT2 : RGB_EDGE, 0.7f * in));
            graphics.drawString(font, actionText, x + (w - font.width(actionText)) / 2, by0 + 3,
                withAlpha(over ? RGB_TEXT : RGB_DIM, in), false);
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

    private void renderSetCardTooltip(GuiGraphics graphics, SetCardItem item, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>();
        if (item.standard()) {
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.skin_standard_tip")
                .withStyle(ChatFormatting.GRAY));
        } else {
            SkinCatalog.Entry entry = item.entry();
            boolean unlocked = item.unlocked();
            lines.add(Component.literal("#" + entry.index() + " ")
                .append(Component.translatable(entry.translationKey()))
                .withStyle(unlocked ? ChatFormatting.AQUA : ChatFormatting.GOLD, ChatFormatting.BOLD));
            if (unlocked) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_unlocked")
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
                List<String> zones = new ArrayList<>(3);
                if (part.hasHeadGroup()) {
                    zones.add(Component.translatable("gui.yggdrasil_origins.customise.zone.head").getString());
                }
                if (part.hasBodyGroup()) {
                    zones.add(Component.translatable("gui.yggdrasil_origins.customise.zone.body").getString());
                }
                if (part.hasArmGroup()) {
                    zones.add(Component.translatable("gui.yggdrasil_origins.customise.zone.arms").getString());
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
        }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    // ---------------------------------------------------------------- input

    private boolean inStage(double mx, double my) {
        return mx >= stageX && mx <= stageX + stageW && my >= bodyTop && my <= stageBottom - 18;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && inStage(mouseX, mouseY)) {
            resetCamera();
            return true;
        }
        if (button == 0) {
            // Studio mini controls
            for (HitRect hit : studioHits) {
                if (hit.contains(mouseX, mouseY)) {
                    switch (hit.id()) {
                        case 1 -> { glidingYaw = false; viewYaw = (viewYaw - 28f + 360f) % 360f; turnedByHandAt = Util.getMillis(); }
                        case 2 -> viewPaused = !viewPaused;
                        case 3 -> { glidingYaw = false; viewYaw = (viewYaw + 28f) % 360f; turnedByHandAt = Util.getMillis(); }
                        case 4 -> resetCamera();
                        case 5 -> viewPose = (viewPose + 1) % PreviewStudio.POSE_COUNT;
                        case 6 -> flipCamera180();
                        default -> { }
                    }
                    return true;
                }
            }
            // Quick-slot bar below studio
            for (HitRect hit : quickSlotHits) {
                if (hit.contains(mouseX, mouseY)) {
                    setCategory(Category.valueOf(hit.payload()));
                    return true;
                }
            }
            // Middle category rail
            for (HitRect hit : railHits) {
                if (hit.contains(mouseX, mouseY)) {
                    setCategory(Category.valueOf(hit.payload()));
                    return true;
                }
            }
            // Filter checkboxes in Full Sets
            for (HitRect hit : filterHits) {
                if (hit.contains(mouseX, mouseY)) {
                    switch (hit.id()) {
                        case 1 -> filterOwned = !filterOwned;
                        case 2 -> filterLocked = !filterLocked;
                        case 3 -> filterGlowOnly = !filterGlowOnly;
                        default -> { }
                    }
                    gridScroll = 0f;
                    gridScrollTarget = 0f;
                    return true;
                }
            }
            // Part selector tabs in right top bar
            for (HitRect hit : partTabHits) {
                if (hit.contains(mouseX, mouseY)) {
                    VisualPart clicked = VisualPart.of(hit.payload());
                    if (clicked != null && clicked != selectedPart) {
                        selectedPart = clicked;
                        relayout = true;
                    }
                    return true;
                }
            }
            // Inline & card actions
            for (HitRect hit : actionHits) {
                if (hit.contains(mouseX, mouseY)) {
                    handleActionClick(hit.id());
                    return true;
                }
            }
            // Full Sets cards
            if (activeCategory == Category.FULL_SETS
                    && mouseX >= contentLeft && mouseX <= contentRight
                    && mouseY >= contentTop && mouseY <= contentBottom) {
                for (HitRect hit : cardHits) {
                    if (hit.contains(mouseX, mouseY)) {
                        selectSkin(hit.payload());
                        return true;
                    }
                }
            }
            // Colour swatches
            if (activeCategory == Category.COLOURS && displayedSkinId().isEmpty()
                    && clickedSwatch(mouseX, mouseY)) {
                return true;
            }
            // Right grid scrollbar grab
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
            // Begin stage drag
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
            selectSkin("");
        } else if (id == 20 && selectedPart != null) {
            toggleWorn(selectedPart);
        } else if (id == 21 && selectedPart != null) {
            apply(style.with(selectedPart, VisualStyle.Trim.DEFAULT));
            relayout = true;
        } else if (id >= 30 && id < 40 && selectedPart != null) {
            edit(trim().withVariant(id - 30));
            relayout = true;
        } else if (id >= 40 && id < 50) {
            int idx = id - 40;
            if (idx >= 0 && idx < looks.size()) applyLook(looks.get(idx));
        } else if (id == 60) {
            VisualToggle.toggleParticles();
        } else if (id >= 70 && id < 70 + PreviewStudio.POSE_COUNT) {
            viewPose = id - 70;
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
                    edit(trim().withTint(ownPalette.get(i)));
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
                edit(trim().withTint(PALETTE[i]));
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
        if (key == GLFW.GLFW_KEY_Z && hasControlDown()) {
            revertAction();
            return true;
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !isPreviewingLocked()) {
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

    /** Returns the chosen secondary layer (Path) display name, or null if none is chosen. */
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
