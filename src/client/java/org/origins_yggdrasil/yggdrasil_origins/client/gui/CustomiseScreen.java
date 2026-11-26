package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Character customisation wardrobe & live 3D studio.
 * <p>
 * Left panel: Origin Skins — Standard (always unlocked for every player) plus the 5 bespoke
 * Blockbench skins for the player's current origin. Locked skins show a lock badge and can be
 * previewed live on the 3D character, while equipping/saving requires unlocking them via server
 * command ({@code /ygg skin unlock ...}).
 * <p>
 * Center stage: interactive 3D turntable (drag to spin, scroll to zoom, right-click to reset).
 * <p>
 * Right panel: when Standard is selected, full per-part Shape & Colour fine-tuning + preset looks;
 * when one of the 5 Blockbench skins is selected, a skin showcase card with lock/unlock status.
 */
public final class CustomiseScreen extends Screen {

    private static final int RGB_TEXT = 0xF2F3F7;
    private static final int RGB_DIM = 0x9AA0B4;
    private static final int RGB_ACCENT = 0xFFD479;
    private static final int RGB_ACCENT2 = 0x7FD1FF;
    private static final int RGB_LOOKS = 0xC9A7FF;
    private static final int RGB_OK = 0x7CE6A2;
    private static final int RGB_LOCK = 0xE8A054;
    private static final int RGB_PANEL = 0x12141C;
    private static final int RGB_CARD = 0x171B27;
    private static final int RGB_EDGE = 0x262C3C;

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

    private final Screen parent;
    private final List<VisualPart> parts = new ArrayList<>();
    private final List<SkinCatalog.Entry> originSkins = new ArrayList<>();
    private List<Integer> ownPalette = List.of();
    private List<VisualProfile.Look> looks = List.of();
    private List<VisualPart> optional = List.of();

    /** Authoritative editable style (always holds an unlocked skin or Standard ""). */
    private VisualStyle style = VisualStyle.EMPTY;
    /** Non-empty when the player clicked a locked skin to inspect it live on the 3D mannequin. */
    private String previewLockedSkin = "";
    private String originPath = "";

    private int pickedPart;
    private int skinScroll;
    private boolean colourTab;
    private boolean relayout;
    private final ArrayDeque<VisualStyle> history = new ArrayDeque<>();
    private final long opened = Util.getMillis();

    private int listX, listY, listW, listH;
    private int sideX, sideY, sideW, sideH;
    private int viewLeft, viewRight, viewTop, viewBottom;
    private int swatchCols;

    private float viewYaw;
    private float viewPitch;
    private float zoom = 54.0F;
    private boolean orbited;

    private static final int SKIN_CARD_H = 26;
    private static final int SKIN_CARD_GAP = 4;
    private static final int SWATCH = 11;

    private CustomiseScreen(Screen parent) {
        super(Component.translatable("gui.yggdrasil_origins.customise.title"));
        this.parent = parent;
    }

    public static CustomiseScreen create() {
        return new CustomiseScreen(null);
    }

    public static CustomiseScreen create(Screen parent) {
        return new CustomiseScreen(parent);
    }

    /** Called by the network receiver whenever unlocked skins or choices update from the server. */
    public void synced() {
        if (!previewLockedSkin.isEmpty() && ClientClasses.hasSkinUnlocked(previewLockedSkin)) {
            apply(style.withSkin(previewLockedSkin));
            previewLockedSkin = "";
        }
        reloadData(false);
        relayout = true;
    }

    private void reloadData(boolean resetStyleFromServer) {
        parts.clear();
        originSkins.clear();
        originPath = ClientClasses.currentOriginPath();
        if (!originPath.isEmpty()) {
            originSkins.addAll(SkinCatalog.forOrigin(originPath));
        }
        if (minecraft != null && minecraft.player != null) {
            VisualProfile profile = ClientVisuals.of(minecraft.player.getUUID());
            parts.addAll(profile.parts());
            ownPalette = profile.palette();
            looks = profile.looks();
            optional = profile.optional();
            if (resetStyleFromServer) {
                VisualStyle worn = ClientVisuals.styleOf(minecraft.player.getUUID());
                style = worn == null ? VisualStyle.EMPTY : worn;
                if (style.hasSkin() && !ClientClasses.hasSkinUnlocked(style.skin())) {
                    style = style.withSkin("");
                }
            }
        }
        pickedPart = Mth.clamp(pickedPart, 0, Math.max(0, parts.size() - 1));
        pushPreview();
    }

    private boolean isPreviewingLocked() {
        return !previewLockedSkin.isEmpty();
    }

    /** The skin ID currently displayed in the 3D studio (Standard = "", or a skin ID). */
    private String displayedSkinId() {
        return isPreviewingLocked() ? previewLockedSkin : style.skin();
    }

    private VisualStyle effectivePreviewStyle() {
        return isPreviewingLocked() ? style.withSkin(previewLockedSkin) : style;
    }

    private void pushPreview() {
        ClientVisuals.previewStyle(effectivePreviewStyle());
    }

    @Override
    protected void init() {
        reloadData(style == VisualStyle.EMPTY && history.isEmpty() && previewLockedSkin.isEmpty());

        int margin = 12;
        int top = 44;
        int bottom = height - 30;
        listW = Mth.clamp(width / 4 + 8, 126, 178);
        sideW = Mth.clamp(width / 4 + 4, 132, 168);
        listX = margin;
        listY = top;
        listH = Math.max(70, bottom - top);
        sideX = width - margin - sideW;
        sideY = top;
        sideH = listH;
        viewLeft = listX + listW + 8;
        viewRight = sideX - 8;
        viewTop = top;
        viewBottom = bottom;
        swatchCols = Math.max(8, (sideW - 4) / SWATCH);

        skinScroll = Mth.clamp(skinScroll, 0, Math.max(0, totalSkinRows() - visibleSkinRows()));
        buildViewControls();
        buildSide();
        buildBottomBar(margin, bottom);
    }

    private int totalSkinRows() {
        return 1 + originSkins.size();
    }

    private int visibleSkinRows() {
        return Math.max(1, (listH - 18) / (SKIN_CARD_H + SKIN_CARD_GAP));
    }

    private int unlockedCountForOrigin() {
        int count = 0;
        for (SkinCatalog.Entry e : originSkins) {
            if (ClientClasses.hasSkinUnlocked(e.id())) count++;
        }
        return count;
    }

    private void buildViewControls() {
        if (viewRight - viewLeft < 96) return;
        int y = viewBottom - 18;
        int middle = (viewLeft + viewRight) / 2;
        addRenderableWidget(new PanelButton(middle - 42, y, 24, 16,
            Component.literal("◄"), RGB_ACCENT2, () -> turn(-24.0F)));
        addRenderableWidget(new PanelButton(middle - 14, y, 28, 16,
            Component.literal("↻"), RGB_ACCENT2, this::resetView));
        addRenderableWidget(new PanelButton(middle + 18, y, 24, 16,
            Component.literal("►"), RGB_ACCENT2, () -> turn(24.0F)));
    }

    private void buildSide() {
        String activeSkin = displayedSkinId();
        int x = sideX + 4;
        int w = sideW - 8;

        // When a Blockbench skin (#1..#5) is selected, show its showcase & quick actions
        if (!activeSkin.isEmpty()) {
            int btnY = sideY + sideH - 22;
            PanelButton backToStd = new PanelButton(x, btnY, w, 18,
                Component.translatable("gui.yggdrasil_origins.customise.use_standard"),
                RGB_ACCENT2, () -> selectSkin(""));
            addRenderableWidget(backToStd);

            if (isPreviewingLocked()) {
                PanelButton backToPrev = new PanelButton(x, btnY - 22, w, 18,
                    Component.translatable("gui.yggdrasil_origins.customise.cancel_preview"),
                    RGB_ACCENT, () -> {
                        previewLockedSkin = "";
                        pushPreview();
                        relayout = true;
                    });
                addRenderableWidget(backToPrev);
            }
            return;
        }

        // Standard skin mode: full per-part shape/colour editor
        VisualPart part = currentPart();
        if (part == null) return;
        int y = sideY + 14;

        // Element stepper when origin has >1 built-in parts
        if (parts.size() > 1) {
            addRenderableWidget(new PanelButton(x, y, 16, 15,
                Component.literal("◄"), RGB_ACCENT2, () -> stepPart(-1)));
            addRenderableWidget(new PanelButton(x + w - 16, y, 16, 15,
                Component.literal("►"), RGB_ACCENT2, () -> stepPart(1)));
            y += 19;
        } else {
            y += 12;
        }

        // Shape / Colour tabs
        addRenderableWidget(new PanelButton(x, y, w / 2 - 2, 16,
            Component.translatable("gui.yggdrasil_origins.customise.tab_shape"), RGB_ACCENT,
            () -> swapTab(false)).marking(() -> !colourTab));
        addRenderableWidget(new PanelButton(x + w / 2 + 2, y, w - w / 2 - 2, 16,
            Component.translatable("gui.yggdrasil_origins.customise.tab_colour"), RGB_ACCENT,
            () -> swapTab(true)).marking(() -> colourTab));
        y += 22;

        // Preset looks strip at bottom of right panel when room permits
        int bottomReserve = 4;
        if (!looks.isEmpty() && !colourTab) {
            PanelButton.Entry[] entries = new PanelButton.Entry[Math.min(3, looks.size())];
            for (int i = 0; i < entries.length; i++) {
                VisualProfile.Look look = looks.get(i);
                entries[i] = new PanelButton.Entry(
                    Component.translatable("look.yggdrasil_origins." + look.id()),
                    () -> applyLook(look), () -> wearing(look));
            }
            int lookY = sideY + sideH - 20;
            PanelButton.row(this, button -> {
                button.setTooltip(Tooltip.create(
                    Component.translatable("gui.yggdrasil_origins.customise.look_hint")));
                addRenderableWidget(button);
            }, x, lookY, w, 16, 3, RGB_LOOKS, entries);
            bottomReserve = 24;
        }

        if (colourTab) return;

        addRenderableWidget(new PanelButton(x, y, w, 15,
            Component.translatable(wearing(part)
                ? "gui.yggdrasil_origins.customise.worn"
                : "gui.yggdrasil_origins.customise.put_away"),
            RGB_ACCENT2, () -> toggleWorn(part)).marking(() -> wearing(part)));
        y += 19;

        if (part.variants() > 1) {
            y += 9;
            PanelButton.Entry[] chips = new PanelButton.Entry[part.variants()];
            for (int i = 0; i < chips.length; i++) {
                int shape = i;
                chips[i] = new PanelButton.Entry(Component.literal(String.valueOf(i + 1)),
                    () -> edit(trim().withVariant(shape)), () -> trim().variant() == shape);
            }
            PanelButton.row(this, this::addRenderableWidget, x, y, w, 15, 3, RGB_ACCENT, chips);
            y += 19;
        }

        addRenderableWidget(new PanelSlider(x, y, w, 13,
            part.minScale(), part.maxScale(), 0.05F, trim().scale(), RGB_ACCENT,
            value -> Component.translatable("gui.yggdrasil_origins.customise.size",
                String.format("%d%%", Math.round(value * 100))),
            value -> edit(trim().withScale(value))));
        y += 16;

        addRenderableWidget(new PanelSlider(x, y, w, 13,
            -part.maxRoll(), part.maxRoll(), 0.03F, trim().roll(), RGB_ACCENT,
            value -> Component.translatable("gui.yggdrasil_origins.customise.tilt",
                String.format("%+d°", Math.round(Math.toDegrees(value)))),
            value -> edit(trim().withRoll(value))));
        y += 16;

        if (part.glows()) {
            addRenderableWidget(new PanelSlider(x, y, w, 13,
                VisualStyle.MIN_GLOW, VisualStyle.MAX_GLOW, 0.05F, trim().glow(), RGB_ACCENT2,
                value -> Component.translatable("gui.yggdrasil_origins.customise.glow",
                    String.format("%d%%", Math.round(value * 100))),
                value -> edit(trim().withGlow(value))));
            y += 16;
        }

        int availBottom = sideY + sideH - bottomReserve;
        int room = availBottom - y;
        boolean stacked = room >= 52;
        y += stacked ? 8 : 3;
        String[] axis = { "x", "y", "z" };
        for (int i = 0; i < 3; i++) {
            int which = i;
            float start = switch (i) {
                case 0 -> trim().dx();
                case 1 -> trim().dy();
                default -> trim().dz();
            };
            int sx = stacked ? x : x + i * ((w + 2) / 3);
            int sy = stacked ? y + i * 15 : Math.min(y, availBottom - 13);
            int sw = stacked ? w : (w + 2) / 3 - 2;
            if (sy + 12 > availBottom) continue;
            addRenderableWidget(new PanelSlider(sx, sy, sw, stacked ? 13 : 12,
                -part.maxShift(), part.maxShift(), 0.25F, start, RGB_DIM,
                value -> stacked
                    ? Component.translatable(
                        "gui.yggdrasil_origins.customise.shift_" + axis[which],
                        String.format("%+.2f", value))
                    : Component.literal(axis[which] + String.format(" %+.1f", value)),
                value -> edit(shifted(which, value))));
        }
    }

    private void buildBottomBar(int margin, int bottom) {
        int y = bottom + 6;
        int rightW = Math.min(sideW, 164);
        int rightX = width - margin - rightW;
        int leftSpan = Mth.clamp(Math.min(viewRight - listX, 290), 120,
            Math.max(120, rightX - listX - 8));

        if (displayedSkinId().isEmpty()) {
            PanelButton.row(this, this::addRenderableWidget, listX, y, leftSpan, 20, 5, RGB_ACCENT2,
                new PanelButton.Entry(Component.translatable("gui.yggdrasil_origins.customise.random"),
                    this::randomise, null, () -> !parts.isEmpty()),
                new PanelButton.Entry(Component.translatable("gui.yggdrasil_origins.customise.colour_all"),
                    this::colourAll, null, () -> parts.size() > 1),
                new PanelButton.Entry(Component.translatable("gui.yggdrasil_origins.customise.reset_all"),
                    this::resetAll, null, () -> !style.isEmpty()));
        } else {
            PanelButton.row(this, this::addRenderableWidget, listX, y, Math.min(leftSpan, 180), 20, 5, RGB_ACCENT2,
                new PanelButton.Entry(Component.translatable("gui.yggdrasil_origins.customise.reset_all"),
                    this::resetAll, null, () -> !style.isEmpty() || isPreviewingLocked()));
        }

        int before = children().size();
        PanelButton.row(this, this::addRenderableWidget, rightX, y, rightW, 20, 4,
            RGB_ACCENT,
            new PanelButton.Entry(Component.literal("↶"), this::undo, null,
                () -> !history.isEmpty()),
            new PanelButton.Entry(Component.translatable("gui.yggdrasil_origins.customise.reset"),
                this::resetCurrent, null, () -> !displayedSkinId().isEmpty() || !trim().isDefault()),
            new PanelButton.Entry(Component.translatable("gui.yggdrasil_origins.customise.done"),
                this::confirm, null, () -> !isPreviewingLocked()));

        String[] hints = {
            "gui.yggdrasil_origins.customise.undo_hint",
            "gui.yggdrasil_origins.customise.reset_hint",
            isPreviewingLocked()
                ? "gui.yggdrasil_origins.customise.locked_done_hint"
                : "gui.yggdrasil_origins.customise.done_hint",
        };
        int at = 0;
        for (int i = before; i < children().size() && at < hints.length; i++) {
            if (children().get(i) instanceof PanelButton button) {
                button.setTooltip(Tooltip.create(Component.translatable(hints[at++])));
            }
        }
    }

    // ---------------------------------------------------------------- actions

    private void selectSkin(String skinId) {
        String clean = skinId == null ? "" : skinId;
        if (clean.isEmpty()) {
            previewLockedSkin = "";
            apply(style.withSkin(""));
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
        relayout = true;
    }

    private void stepPart(int delta) {
        if (parts.isEmpty()) return;
        pickedPart = Math.floorMod(pickedPart + delta, parts.size());
        relayout = true;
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

    private void swapTab(boolean colours) {
        colourTab = colours;
        relayout = true;
    }

    private void turn(float by) {
        if (!orbited) {
            viewYaw = idleYaw();
            orbited = true;
        }
        viewYaw += by;
    }

    private void resetView() {
        viewPitch = 0.0F;
        zoom = 54.0F;
        orbited = false;
    }

    private VisualPart currentPart() {
        return parts.isEmpty() ? null : parts.get(Mth.clamp(pickedPart, 0, parts.size() - 1));
    }

    private VisualStyle.Trim trim() {
        VisualPart part = currentPart();
        return part == null ? VisualStyle.Trim.DEFAULT : style.of(part);
    }

    private void edit(VisualStyle.Trim updated) {
        VisualPart part = currentPart();
        if (part == null) return;
        apply(style.with(part, updated.clamped(part)));
    }

    private void apply(VisualStyle next) {
        if (next.equals(style)) {
            pushPreview();
            return;
        }
        history.addLast(style);
        while (history.size() > 24) history.removeFirst();
        style = next;
        pushPreview();
    }

    private void undo() {
        if (history.isEmpty()) return;
        previewLockedSkin = "";
        style = history.removeLast();
        pushPreview();
        relayout = true;
    }

    private VisualStyle.Trim shifted(int axis, float to) {
        VisualStyle.Trim t = trim();
        return switch (axis) {
            case 0 -> t.withShift(to, t.dy(), t.dz());
            case 1 -> t.withShift(t.dx(), to, t.dz());
            default -> t.withShift(t.dx(), t.dy(), to);
        };
    }

    private boolean wearing(VisualProfile.Look look) {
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

    private void randomise() {
        var random = new java.util.Random();
        VisualStyle rolled = VisualStyle.EMPTY;
        for (VisualPart part : parts) {
            int variant = part.variants() <= 1 ? 0 : random.nextInt(part.variants());
            float scale = part.minScale()
                + random.nextFloat() * (part.maxScale() - part.minScale());
            float roll = (random.nextFloat() - 0.5F) * 2.0F * part.maxRoll();
            int tint = VisualStyle.NO_TINT;
            if (part.recolourable() && random.nextInt(3) > 0) {
                tint = !ownPalette.isEmpty() && random.nextInt(3) > 0
                    ? ownPalette.get(random.nextInt(ownPalette.size()))
                    : PALETTE[1 + random.nextInt(PALETTE.length - 1)];
            }
            float glow = part.glows() ? 0.7F + random.nextFloat() * 0.8F : 1.0F;
            rolled = rolled.with(part, new VisualStyle.Trim(
                tint, scale, 0.0F, 0.0F, 0.0F, variant, roll, glow).clamped(part));
        }
        previewLockedSkin = "";
        apply(rolled);
        relayout = true;
    }

    private void resetCurrent() {
        if (!displayedSkinId().isEmpty()) {
            selectSkin("");
            return;
        }
        VisualPart part = currentPart();
        if (part == null) return;
        apply(style.with(part, VisualStyle.Trim.DEFAULT));
        relayout = true;
    }

    private void colourAll() {
        int tint = trim().tint();
        VisualStyle painted = style;
        for (VisualPart part : parts) {
            if (!part.recolourable()) continue;
            painted = painted.with(part, painted.of(part).withTint(tint).clamped(part));
        }
        apply(painted);
    }

    private void resetAll() {
        previewLockedSkin = "";
        apply(VisualStyle.EMPTY);
        relayout = true;
    }

    private void confirm() {
        if (isPreviewingLocked()) return;
        JsonObject json = style.toJson();
        ClientPlayNetworking.send(new YggPackets.Style(json.toString()));
        ClientVisuals.previewStyle(null);
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void onClose() {
        ClientVisuals.previewStyle(null);
        if (minecraft != null) minecraft.setScreen(parent);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (super.keyPressed(key, scan, modifiers)) return true;
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_Z && hasControlDown()) {
            undo();
            return true;
        }
        if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)
                && !isPreviewingLocked()) {
            confirm();
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP || key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
            stepSkinSelection(key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP ? -1 : 1);
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB && displayedSkinId().isEmpty()) {
            swapTab(!colourTab);
            return true;
        }
        return false;
    }

    private void stepSkinSelection(int delta) {
        int total = totalSkinRows();
        if (total <= 1) return;
        int curIdx = currentSkinRowIndex();
        int next = Mth.clamp(curIdx + delta, 0, total - 1);
        if (next == curIdx) return;
        if (next == 0) selectSkin("");
        else selectSkin(originSkins.get(next - 1).id());
    }

    private int currentSkinRowIndex() {
        String active = displayedSkinId();
        if (active.isEmpty()) return 0;
        for (int i = 0; i < originSkins.size(); i++) {
            if (originSkins.get(i).id().equals(active)) return i + 1;
        }
        return 0;
    }

    private boolean inView(double mouseX, double mouseY) {
        return mouseX >= viewLeft && mouseX <= viewRight
            && mouseY >= viewTop && mouseY <= viewBottom - 20;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && inView(mouseX, mouseY)) {
            if (!orbited) {
                viewYaw = idleYaw();
                orbited = true;
            }
            viewYaw += (float) dragX;
            viewPitch = Mth.clamp(viewPitch + (float) dragY, -28.0F, 28.0F);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (inView(mouseX, mouseY)) {
            zoom = Mth.clamp(zoom + (float) deltaY * 5.0F, 30.0F, 112.0F);
            return true;
        }
        if (mouseX >= listX && mouseX <= listX + listW) {
            skinScroll = Mth.clamp(skinScroll - (int) Math.signum(deltaY), 0,
                Math.max(0, totalSkinRows() - visibleSkinRows()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && inView(mouseX, mouseY)) {
            resetView();
            return true;
        }
        // Skin card click in left panel
        if (button == 0 && mouseX >= listX + 2 && mouseX <= listX + listW - 2 && mouseY >= listY + 14) {
            int relY = (int) (mouseY - (listY + 14));
            int step = SKIN_CARD_H + SKIN_CARD_GAP;
            int slot = relY / step;
            int inside = relY % step;
            int idx = slot + skinScroll;
            if (inside <= SKIN_CARD_H && idx >= 0 && idx < totalSkinRows() && slot < visibleSkinRows()) {
                if (idx == 0) selectSkin("");
                else selectSkin(originSkins.get(idx - 1).id());
                return true;
            }
        }
        if (displayedSkinId().isEmpty() && colourTab && clickedSwatch(mouseX, mouseY)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean clickedSwatch(double mouseX, double mouseY) {
        VisualPart part = currentPart();
        if (part == null || !part.recolourable()) return false;
        int x = sideX + 4;
        int y = colourTop();
        if (!ownPalette.isEmpty()) {
            for (int i = 0; i < ownPalette.size() && i < swatchCols; i++) {
                if (hit(mouseX, mouseY, x + i * SWATCH, y, SWATCH - 2, SWATCH - 2)) {
                    edit(trim().withTint(ownPalette.get(i)));
                    return true;
                }
            }
            y += SWATCH + 12;
        }
        for (int i = 0; i < PALETTE.length; i++) {
            int sx = x + (i % swatchCols) * SWATCH;
            int sy = y + (i / swatchCols) * SWATCH;
            if (hit(mouseX, mouseY, sx, sy, SWATCH - 2, SWATCH - 2)) {
                edit(trim().withTint(PALETTE[i]));
                return true;
            }
        }
        return false;
    }

    private int colourTop() {
        int header = parts.size() > 1 ? 19 : 12;
        return sideY + 14 + header + 22 + (ownPalette.isEmpty() ? 0 : 11);
    }

    private static boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float in = Mth.clamp((Util.getMillis() - opened) / 180f, 0f, 1f);
        graphics.fill(0, 0, width, height, 0xFB0D0F1A);

        // Header bar: Title + Origin badge + Unlocked skin counter pill
        int tx = listX;
        graphics.drawString(font, title, tx, 14, withAlpha(RGB_ACCENT, in), false);
        tx += font.width(title) + 8;
        Component origin = originName();
        if (origin != null) {
            graphics.drawString(font, origin, tx, 14, withAlpha(RGB_ACCENT2, 0.92f * in), false);
        }

        if (!originSkins.isEmpty()) {
            int unlocked = unlockedCountForOrigin();
            Component badge = Component.translatable("gui.yggdrasil_origins.customise.skins_progress",
                unlocked, originSkins.size());
            int bw = font.width(badge) + 12;
            int bx = width - listX - bw;
            int by = 11;
            int pillColor = unlocked > 0 ? RGB_OK : RGB_LOCK;
            graphics.fill(bx, by, bx + bw, by + 13, withAlpha(0x181E2B, in));
            graphics.renderOutline(bx, by, bw, 13, withAlpha(pillColor, 0.65f * in));
            graphics.drawString(font, badge, bx + 6, by + 3, withAlpha(pillColor, in), false);
        }

        graphics.drawString(font, font.plainSubstrByWidth(
                Component.translatable("gui.yggdrasil_origins.customise.hint_skins").getString(),
                width - listX * 2),
            listX, 27, withAlpha(RGB_DIM, 0.85f * in), false);
        graphics.fill(listX, 39, width - listX, 40, withAlpha(RGB_EDGE, 0.85f * in));

        renderSkinsList(graphics, in, mouseX, mouseY);
        renderView(graphics, in);
        renderSide(graphics, in, mouseX, mouseY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (relayout) {
            relayout = false;
            rebuildWidgets();
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        renderSkinTooltip(graphics, mouseX, mouseY);
    }

    private void renderSkinsList(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        frame(graphics, listX - 2, listY - 2, listX + listW + 2, listY + listH + 2, in);
        panelHeader(graphics, listX - 1, listY - 1, listX + listW + 1,
            "gui.yggdrasil_origins.customise.group_skins", in);

        int rows = visibleSkinRows();
        int total = totalSkinRows();
        String activeId = displayedSkinId();

        for (int i = 0; i < rows && i + skinScroll < total; i++) {
            int idx = i + skinScroll;
            int cy = listY + 14 + i * (SKIN_CARD_H + SKIN_CARD_GAP);
            int cx = listX + 3;
            int cw = listW - 6;
            boolean isStd = idx == 0;
            SkinCatalog.Entry entry = isStd ? null : originSkins.get(idx - 1);
            String rowId = isStd ? "" : entry.id();
            boolean unlocked = isStd || ClientClasses.hasSkinUnlocked(rowId);
            boolean selected = activeId.equals(rowId);
            boolean equipped = style.skin().equals(rowId);
            boolean over = hit(mouseX, mouseY, cx, cy, cw, SKIN_CARD_H);

            int bg = selected ? (unlocked ? 0x242A3A : 0x29211C) : (over ? 0x1D2230 : RGB_CARD);
            int border = selected ? (unlocked ? RGB_ACCENT : RGB_LOCK)
                : (over ? 0x455068 : (unlocked ? 0x2C3448 : 0x222633));
            graphics.fill(cx, cy, cx + cw, cy + SKIN_CARD_H, withAlpha(bg, in));
            graphics.renderOutline(cx, cy, cw, SKIN_CARD_H, withAlpha(border, in));

            // Left accent stripe
            int stripe = selected ? (unlocked ? RGB_ACCENT : RGB_LOCK)
                : (equipped ? RGB_OK : (unlocked ? RGB_ACCENT2 : 0x3A3F52));
            graphics.fill(cx, cy, cx + 2, cy + SKIN_CARD_H, withAlpha(stripe, in));

            // Index/status badge on the left
            String tag = isStd ? "★" : ("#" + entry.index());
            int tagColor = isStd ? RGB_ACCENT : (unlocked ? RGB_ACCENT2 : RGB_LOCK);
            graphics.drawString(font, tag, cx + 6, cy + 4, withAlpha(tagColor, unlocked ? in : 0.8f * in), false);

            // Right-side icon: checkmark (equipped), glow star, or lock
            String rightMark = equipped ? "✓" : (!unlocked ? "🔒" : (entry != null && entry.glow() ? "✦" : ""));
            int rightColor = equipped ? RGB_OK : (!unlocked ? RGB_LOCK : RGB_ACCENT);
            int markW = rightMark.isEmpty() ? 0 : font.width(rightMark) + 5;
            if (!rightMark.isEmpty()) {
                graphics.drawString(font, rightMark, cx + cw - markW, cy + 4, withAlpha(rightColor, in), false);
            }

            // Skin name (line 1)
            Component label = isStd
                ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                : Component.translatable(entry.translationKey());
            int nameX = cx + (isStd ? 18 : 22);
            int nameMaxW = Math.max(24, cw - (nameX - cx) - markW - 3);
            String clipped = trimToWidth(label.getString(), nameMaxW);
            int nameColor = selected ? (unlocked ? RGB_ACCENT : RGB_LOCK) : (unlocked ? RGB_TEXT : RGB_DIM);
            graphics.drawString(font, clipped, nameX, cy + 4,
                withAlpha(nameColor, unlocked ? in : 0.75f * in), false);

            // Subtitle status line (line 2)
            Component sub = isStd
                ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard_sub")
                : (equipped
                    ? Component.translatable("gui.yggdrasil_origins.customise.status_equipped")
                    : (unlocked
                        ? Component.translatable("gui.yggdrasil_origins.customise.status_unlocked")
                        : Component.translatable("gui.yggdrasil_origins.customise.status_locked")));
            int subColor = equipped ? RGB_OK : (unlocked ? RGB_DIM : RGB_LOCK);
            graphics.drawString(font, trimToWidth(sub.getString(), cw - 12), cx + 6, cy + 15,
                withAlpha(subColor, 0.85f * in), false);
        }
    }

    private void renderSkinTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (mouseX < listX + 2 || mouseX > listX + listW - 2 || mouseY < listY + 14) return;
        int relY = mouseY - (listY + 14);
        int step = SKIN_CARD_H + SKIN_CARD_GAP;
        int slot = relY / step;
        int inside = relY % step;
        int idx = slot + skinScroll;
        if (inside > SKIN_CARD_H || idx < 0 || idx >= totalSkinRows() || slot >= visibleSkinRows()) return;

        List<Component> lines = new ArrayList<>();
        if (idx == 0) {
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.skin_standard_tip")
                .withStyle(ChatFormatting.GRAY));
        } else {
            SkinCatalog.Entry entry = originSkins.get(idx - 1);
            boolean unlocked = ClientClasses.hasSkinUnlocked(entry.id());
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
            if (entry.glow()) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.has_glow")
                    .withStyle(ChatFormatting.YELLOW));
            }
        }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private float idleYaw() {
        return (Util.getMillis() - opened) * 0.03F;
    }

    private void renderView(GuiGraphics graphics, float in) {
        if (minecraft == null || minecraft.player == null) return;
        frame(graphics, viewLeft, viewTop - 2, viewRight, viewBottom + 2, in);
        int x = (viewLeft + viewRight) / 2;
        int y = (viewTop + viewBottom) / 2 + Math.round(zoom * 0.62F);

        for (int ring = 5; ring >= 1; ring--) {
            int half = Math.round(zoom * (0.22F + ring * 0.16F));
            graphics.fill(Math.max(viewLeft + 1, x - half), Math.max(viewTop + 1, y - half * 2),
                Math.min(viewRight - 1, x + half), Math.min(viewBottom - 1, y + 2),
                withAlpha(0x1A2030, 0.16f * in));
        }
        for (int step = 0; step < 3; step++) {
            int half = Math.round(zoom * (0.34F - step * 0.09F));
            graphics.fill(x - half, y - 1 + step, x + half, y + step,
                withAlpha(0x05070C, (0.30f - step * 0.07f) * in));
        }

        org.joml.Quaternionf spin = new org.joml.Quaternionf()
            .rotateY((float) Math.toRadians(orbited ? viewYaw : idleYaw()))
            .rotateX((float) Math.toRadians(viewPitch));
        org.joml.Quaternionf tilt = new org.joml.Quaternionf().rotateZ((float) Math.PI);
        tilt.mul(spin);
        boolean names = minecraft.options.hideGui;
        minecraft.options.hideGui = true;
        try {
            net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(
                graphics, x, y, Math.round(zoom), new org.joml.Vector3f(), tilt, null,
                minecraft.player);
        } finally {
            minecraft.options.hideGui = names;
        }

        if (isPreviewingLocked()) {
            Component banner = Component.translatable("gui.yggdrasil_origins.customise.locked_banner");
            int bw = Math.min(viewRight - viewLeft - 12, font.width(banner) + 14);
            int bx = (viewLeft + viewRight - bw) / 2;
            int by = viewTop + 6;
            graphics.fill(bx, by, bx + bw, by + 15, withAlpha(0x302114, 0.92f * in));
            graphics.renderOutline(bx, by, bw, 15, withAlpha(RGB_LOCK, 0.85f * in));
            graphics.drawString(font, trimToWidth(banner.getString(), bw - 8), bx + 5, by + 4,
                withAlpha(RGB_LOCK, in), false);
        } else {
            String turn = font.plainSubstrByWidth(
                Component.translatable("gui.yggdrasil_origins.customise.turn").getString(),
                viewRight - viewLeft - 8);
            graphics.drawString(font, turn, viewLeft + 5, viewTop + 3,
                withAlpha(RGB_DIM, 0.6f * in), false);
        }
    }

    private void renderSide(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        frame(graphics, sideX - 2, sideY - 2, sideX + sideW + 2, sideY + sideH + 2, in);
        int x = sideX + 4;
        int w = sideW - 8;

        String activeSkin = displayedSkinId();
        if (!activeSkin.isEmpty()) {
            panelHeader(graphics, sideX - 1, sideY - 1, sideX + sideW + 1,
                "gui.yggdrasil_origins.customise.group_skin_info", in);
            SkinCatalog.Entry entry = SkinCatalog.byId(activeSkin).orElse(null);
            int y = sideY + 18;
            if (entry != null) {
                boolean unlocked = ClientClasses.hasSkinUnlocked(entry.id());
                graphics.drawString(font,
                    Component.translatable("gui.yggdrasil_origins.customise.variant_num",
                        entry.index(), originSkins.size()),
                    x, y, withAlpha(RGB_DIM, in), false);
                y += 12;

                // Wrapped skin title
                for (FormattedCharSequence line : font.split(
                        Component.translatable(entry.translationKey()).withStyle(ChatFormatting.BOLD), w)) {
                    graphics.drawString(font, line, x, y,
                        withAlpha(unlocked ? RGB_ACCENT : RGB_LOCK, in), false);
                    y += 10;
                }
                y += 6;

                // Status badge
                Component status = unlocked
                    ? Component.translatable("gui.yggdrasil_origins.customise.badge_unlocked")
                    : Component.translatable("gui.yggdrasil_origins.customise.badge_locked");
                int sc = unlocked ? RGB_OK : RGB_LOCK;
                graphics.fill(x, y, x + w, y + 15, withAlpha(unlocked ? 0x162920 : 0x2B1E14, in));
                graphics.renderOutline(x, y, w, 15, withAlpha(sc, 0.8f * in));
                graphics.drawString(font, status, x + 5, y + 4, withAlpha(sc, in), false);
                y += 21;

                if (entry.glow()) {
                    graphics.drawString(font,
                        Component.translatable("gui.yggdrasil_origins.customise.has_glow"),
                        x, y, withAlpha(RGB_ACCENT, 0.9f * in), false);
                    y += 12;
                }

                Component desc = unlocked
                    ? Component.translatable("gui.yggdrasil_origins.customise.skin_desc_unlocked")
                    : Component.translatable("gui.yggdrasil_origins.customise.skin_desc_locked");
                for (FormattedCharSequence line : font.split(desc, w)) {
                    if (y > sideY + sideH - 48) break;
                    graphics.drawString(font, line, x, y, withAlpha(RGB_DIM, 0.9f * in), false);
                    y += 10;
                }
            }
            return;
        }

        // Standard skin mode: detail panel
        panelHeader(graphics, sideX - 1, sideY - 1, sideX + sideW + 1,
            "gui.yggdrasil_origins.customise.group_parts", in);
        VisualPart part = currentPart();
        if (part == null) {
            for (FormattedCharSequence line : font.split(
                    Component.translatable("gui.yggdrasil_origins.customise.nothing"), w)) {
                graphics.drawString(font, line, x, sideY + 18, withAlpha(RGB_DIM, in), false);
            }
            return;
        }

        int labelY = sideY + 17;
        Component pName = partName(part).copy().withStyle(ChatFormatting.BOLD);
        if (parts.size() > 1) {
            String text = trimToWidth(pName.getString(), w - 38);
            graphics.drawString(font, text, x + (w - font.width(text)) / 2, labelY,
                withAlpha(RGB_ACCENT, in), false);
        } else {
            graphics.drawString(font, pName, x, sideY + 14, withAlpha(RGB_ACCENT, in), false);
        }

        if (!colourTab) return;

        if (!part.recolourable()) {
            graphics.drawString(font,
                Component.translatable("gui.yggdrasil_origins.customise.skin_colour"),
                x, colourTop() + 4, withAlpha(RGB_DIM, 0.75f * in), false);
            return;
        }
        int y = colourTop();
        if (!ownPalette.isEmpty()) {
            heading(graphics, x, y - 10, x + w, "gui.yggdrasil_origins.customise.group_own", in);
            for (int i = 0; i < ownPalette.size() && i < swatchCols; i++) {
                swatch(graphics, x + i * SWATCH, y, ownPalette.get(i), in, mouseX, mouseY);
            }
            y += SWATCH + 12;
            heading(graphics, x, y - 10, x + w, "gui.yggdrasil_origins.customise.group_colour", in);
        }
        for (int i = 0; i < PALETTE.length; i++) {
            int sy = y + (i / swatchCols) * SWATCH;
            if (sy + SWATCH > sideY + sideH - 4) break;
            swatch(graphics, x + (i % swatchCols) * SWATCH, sy, PALETTE[i], in, mouseX, mouseY);
        }
    }

    private void swatch(GuiGraphics graphics, int x, int y, int colour, float in,
                        int mouseX, int mouseY) {
        boolean chosen = trim().tint() == colour;
        boolean over = hit(mouseX, mouseY, x, y, SWATCH - 2, SWATCH - 2);
        if (colour == VisualStyle.NO_TINT) {
            graphics.fill(x, y, x + SWATCH - 1, y + SWATCH - 1,
                withAlpha(chosen ? RGB_ACCENT : 0x2A2E3C, in));
            graphics.drawString(font, "×", x + 2, y + 1,
                withAlpha(chosen ? RGB_PANEL : RGB_TEXT, in), false);
        } else {
            graphics.fill(x, y, x + SWATCH - 1, y + SWATCH - 1, withAlpha(colour, in));
        }
        if (chosen) {
            graphics.renderOutline(x - 1, y - 1, SWATCH + 1, SWATCH + 1, withAlpha(RGB_ACCENT, in));
        } else if (over) {
            graphics.renderOutline(x - 1, y - 1, SWATCH + 1, SWATCH + 1, withAlpha(RGB_TEXT, 0.7f * in));
        }
    }

    // ---------------------------------------------------------------- helpers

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

    private void frame(GuiGraphics graphics, int x, int y, int right, int bottom, float in) {
        int body = withAlpha(RGB_PANEL, in);
        graphics.fill(x + 2, y, right - 2, y + 2, body);
        graphics.fill(x, y + 2, right, bottom - 2, body);
        graphics.fill(x + 2, bottom - 2, right - 2, bottom, body);
        int edge = withAlpha(RGB_EDGE, in);
        graphics.fill(x + 2, y, right - 2, y + 1, edge);
        graphics.fill(x + 2, bottom - 1, right - 2, bottom, edge);
        graphics.fill(x, y + 2, x + 1, bottom - 2, edge);
        graphics.fill(right - 1, y + 2, right, bottom - 2, edge);
        graphics.fill(x + 1, y + 1, x + 2, y + 2, edge);
        graphics.fill(right - 2, y + 1, right - 1, y + 2, edge);
        graphics.fill(x + 1, bottom - 2, x + 2, bottom - 1, edge);
        graphics.fill(right - 2, bottom - 2, right - 1, bottom - 1, edge);
    }

    private void panelHeader(GuiGraphics graphics, int x, int y, int right, String key, float in) {
        graphics.fill(x, y, right, y + 11, withAlpha(0x1A1F2B, in));
        graphics.fill(x, y + 11, right, y + 12, withAlpha(RGB_EDGE, in));
        graphics.drawString(font, Component.translatable(key), x + 5, y + 2,
            withAlpha(RGB_DIM, 0.9f * in), false);
    }

    private void heading(GuiGraphics graphics, int x, int y, int to, String key, float in) {
        Component label = Component.translatable(key);
        graphics.drawString(font, label, x, y, withAlpha(RGB_DIM, 0.75f * in), false);
        int from = x + font.width(label) + 4;
        if (to > from) graphics.fill(from, y + 3, to, y + 4, withAlpha(RGB_EDGE, in));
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
