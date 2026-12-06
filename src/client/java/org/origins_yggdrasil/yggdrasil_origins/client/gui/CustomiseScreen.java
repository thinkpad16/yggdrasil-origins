package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.client.render.CustomVisualModels;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.Hsv;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dota 2 Armory–inspired 3-column character wardrobe for Yggdrasil Origins.
 * <p>
 * Opens automatically as Step 3 right after choosing an origin (and path), and is also reachable
 * anytime via {@code /ygg customise}, {@code /ygg look}, {@code J}, or {@code I → Customise}.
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
public final class CustomiseScreen extends YggContainerScreen {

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
    private static final int RGB_LOCK       = 0xE8A054;
    private static final int RGB_LOCK_BG    = 0x2B2016;
    private static final int RGB_WHOLE      = 0xC993FF;
    private static final int RGB_WHOLE_BG   = 0x241936;
    private static final int RGB_PARTIAL    = 0x5AD2E8;
    private static final int RGB_PARTIAL_BG = 0x163847;

    /** A colour the dice can give: any hue, never washed out to white nor sunk into black. */
    private static int randomTint(java.util.Random rng) {
        return Hsv.toRgb(rng.nextFloat(), 0.35F + rng.nextFloat() * 0.55F, 0.45F + rng.nextFloat() * 0.55F);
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

    /** The card payload of "take off": no origin parts and no skin in the slot (every slot in Full Sets). */
    private static final String BARE_ID = "-";
    /** Width of the take-a-scroll button an admin sees at the end of a card's bar. */
    private static final int SCROLL_BUTTON_W = 18;
    private static final ItemStack SCROLL_ICON = new ItemStack(YggItems.SKIN_SCROLL);

    /**
     * One card of a grid: a custom skin, the origin's standard look ({@code standard}), or the
     * slot taken off ({@code bare}, a standard card too: always there, never locked).
     */
    private record SkinCardItem(boolean standard, SkinCatalog.Entry entry, boolean bare) {
        String id() {
            return bare ? BARE_ID : standard ? "" : entry.id();
        }

        boolean unlockedFor(Category cat) {
            if (standard) return true;
            if (cat != null && cat.slot != null) {
                return ClientClasses.hasSkinSlotUnlocked(entry.id(), cat.slot);
            }
            return ClientClasses.hasSkinUnlocked(entry.id());
        }

        int ownedPieces() {
            return standard ? 0 : ClientClasses.ownedSlotsForSkin(entry.id()).size();
        }

        int totalPieces() {
            return standard ? 0 : entry.slotCount();
        }

        boolean partialIn(Category cat) {
            if (standard || cat != Category.FULL_SETS) return false;
            if (wholeSetOnly()) return false;
            int owned = ownedPieces();
            return owned > 0 && owned < totalPieces();
        }

        boolean wholeSetOnly() {
            return !standard && ClientClasses.isWholeSetOnly(entry.id());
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

        Component title(Category cat) {
            if (bare) {
                return Component.translatable(cat == Category.FULL_SETS
                    ? "gui.yggdrasil_origins.customise.skin_bare_all"
                    : "gui.yggdrasil_origins.customise.skin_bare");
            }
            return standard
                ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                : Component.translatable(entry.translationKey());
        }
    }

    // ---------------------------------------------------------------- state

    private boolean onboarding;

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
    private final ArrayDeque<VisualStyle> redoStack = new ArrayDeque<>();

    private Category activeCategory = Category.FULL_SETS;
    private VisualPart selectedPart;
    /** The custom skin the Colours tab paints, or null when it paints {@link #selectedPart}; the arms are one tab, RIGHT_ARM. */
    private CosmeticSlot selectedSkinSlot;
    private boolean filterOwned = true;
    private boolean filterLocked = true;
    private boolean filterLegendaryOnly = false;
    private boolean filterGlowOnly = false;
    private boolean sortByRarity = false;
    private String searchQuery = "";
    private boolean compareSaved = false;
    /**
     * When the first Esc (or ✕) landed on unsaved changes. Within {@link #DISCARD_WINDOW_MS} a second
     * press discards them; after that the next press warns again. Minutes of colouring used to vanish
     * on one reflexive Esc.
     */
    private long discardArmedAt = 0L;
    private static final long DISCARD_WINDOW_MS = 4000L;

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
    private long zoomChangedAt = 0L;
    private long lastStageClickAt = 0L;
    private boolean viewPaused = false;
    private int viewPose = PreviewStudio.POSE_STAND;
    private int viewArmour = PreviewStudio.ARMOUR_NONE;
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
    /** Hue, saturation and brightness sliders in place of a fixed set of colours. */
    private final HsvPicker picker = new HsvPicker();
    /** Where the "no colour" swatch beside the palette was drawn; off screen when it was not. */
    private int defaultSwatchX = -1000;
    private int defaultSwatchY = -1000;

    // Interactive widgets & hitboxes
    private YggSearchBox skinSearch;
    private YggButton backBtn;
    private YggButton randomBtn;
    private YggButton applyBtn;
    private YggButton revertBtn;
    private YggButton closeBtn;
    /** A showcase's arrows: the skins of the origin before or after the one shown. */
    private YggButton prevOriginBtn;
    private YggButton nextOriginBtn;
    private final List<HitRect> stepHits = new ArrayList<>();
    private final List<HitRect> studioHits = new ArrayList<>();
    private final List<HitRect> quickSlotHits = new ArrayList<>();
    private final List<HitRect> railHits = new ArrayList<>();
    private final List<HitRect> railClearHits = new ArrayList<>();
    private final List<HitRect> filterHits = new ArrayList<>();
    private final List<HitRect> cardHits = new ArrayList<>();
    /** Admins only: the take-a-scroll button of each card; the payload is the skin id. */
    private final List<HitRect> scrollHits = new ArrayList<>();
    private final List<HitRect> partTabHits = new ArrayList<>();
    private final List<HitRect> actionHits = new ArrayList<>();
    private HitRect lockedDismissHit;
    private boolean hoveredLockedDismiss;
    private boolean hoveredSortBtn;
    private boolean hoveredRailClear;
    private boolean hoveredDefaultSwatch;
    private SkinCardItem hoveredSkinCard;
    /** The card whose take-a-scroll button is under the mouse. */
    private SkinCardItem hoveredScrollCard;
    /** Admins only: the menu of random scrolls is open over the grid. */
    private boolean scrollMenuOpen;
    /** The menu's buttons; the payload is the grant. */
    private final List<HitRect> scrollMenuHits = new ArrayList<>();
    /** Where the menu was last drawn (x0, y0, x1, y1), for clicks and tooltips. */
    private final int[] scrollMenuBox = new int[4];
    /** The grant of the menu button under the mouse. */
    private String hoveredMenuGrant;
    private Category hoveredQuickCat;
    private Category hoveredRailCat;
    private String hoveredStepLabel;

    // ---------------------------------------------------------------- factories

    private CustomiseScreen(YggMenu menu, Inventory inv, Component title, boolean onboarding) {
        super(menu, inv, title != null ? title : Component.translatable("gui.yggdrasil_origins.customise.title"));
        this.onboarding = onboarding;
    }

    /** Factory registered with {@code MenuScreens} for {@code yggdrasil_origins:customise}. */
    public static CustomiseScreen fromMenu(YggMenu menu, Inventory inv, Component title, boolean onboarding) {
        return fromMenu(menu, inv, title, onboarding, "");
    }

    /**
     * @param startStyle the look to start from when this wardrobe is the last step of a selection
     *                   (JSON from the server), or empty for the look the player wears
     */
    public static CustomiseScreen fromMenu(YggMenu menu, Inventory inv, Component title, boolean onboarding,
                                           String startStyle) {
        boolean resolved = menu.syncedOnboarding().orElse(onboarding);
        CustomiseScreen screen = new CustomiseScreen(menu, inv, title, resolved);
        // a scroll's preview or a chat link asked for this wardrobe: it opens on that skin
        var focus = org.origins_yggdrasil.yggdrasil_origins.client.ClientMenuState.consumeWardrobeFocus();
        if (focus != null && !resolved) {
            screen.focusSkin = focus.skinId();
            screen.focusSlot = focus.slot();
        }
        if (resolved && startStyle != null && !startStyle.isEmpty()) {
            try {
                var json = com.google.gson.JsonParser.parseString(startStyle);
                screen.selectionStart = VisualStyle.fromJson(json.isJsonObject() ? json.getAsJsonObject() : null);
            } catch (RuntimeException broken) {
                screen.selectionStart = VisualStyle.EMPTY;
            }
        }
        return screen;
    }

    /**
     * Set when this wardrobe is the last step of a selection: the origin shown is the one being
     * picked (not the player's yet), the look starts from this, and leaving discards the selection.
     */
    private VisualStyle selectionStart;

    // ---------------------------------------------------------------- showcase & focus

    /** The container id of a showcase's menu: never one the server hands out. */
    private static final int SHOWCASE_CONTAINER_ID = -7301;

    /** A look-only wardrobe built on the client (a scroll's preview): nothing in it is saved or sent. */
    private boolean showcase;
    /** The origin a showcase shows when it is not the player's own: its skins and its body; else null. */
    private String showcaseOrigin;
    /** Where a showcase goes back to: the inventory or chest it was opened from, or null for the world. */
    private net.minecraft.client.gui.screens.Screen returnTo;
    /** What a showcase was opened on, for its "open in the wardrobe" button. */
    private String shownSkin;
    private CosmeticSlot shownSlot;
    /** The skin (and its piece, or null for the whole set) to put on as soon as the wardrobe is built. */
    private String focusSkin;
    private CosmeticSlot focusSlot;
    /** The card the grid scrolls to once it is drawn. */
    private String focusScrollTo;
    /** The look right after the focus was put on: leaving it as it is needs no warning. */
    private VisualStyle focusBaseline;

    /**
     * A wardrobe that only shows, opened on the client on any origin's skin ({@code slot}: one
     * piece of it, or null for the whole set). Nothing in it is saved or sent; Esc goes back to
     * {@code parent}. null when there is no player or the catalog does not know the skin.
     */
    public static CustomiseScreen showcase(String skinId, CosmeticSlot slot, net.minecraft.client.gui.screens.Screen parent) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null || skinId == null) return null;
        var entry = SkinCatalog.byId(skinId);
        if (entry.isEmpty()) return null;
        YggMenu menu = org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.CUSTOMISE
            .create(SHOWCASE_CONTAINER_ID, mc.player.getInventory());
        CustomiseScreen screen = new CustomiseScreen(menu, mc.player.getInventory(),
            Component.translatable("gui.yggdrasil_origins.customise.showcase.title"), false);
        screen.showcase = true;
        String own = ClientClasses.currentOriginPath();
        screen.showcaseOrigin = entry.get().origin().equals(own) ? null : entry.get().origin();
        screen.returnTo = parent;
        screen.shownSkin = skinId;
        screen.shownSlot = slot;
        screen.focusSkin = skinId;
        screen.focusSlot = slot;
        return screen;
    }

    /** Whether this wardrobe is a look-only showcase (see {@link #showcase}). */
    public boolean isShowcase() {
        return showcase;
    }

    /** The origin a showcase of another origin shows, as the pickers know it; null for the player's own. */
    private ClientClasses.ClassInfo showcaseInfo() {
        if (showcaseOrigin == null) return null;
        for (var layer : ClientClasses.layers()) {
            for (var info : layer.classes()) {
                if (info.id().getPath().equals(showcaseOrigin)) return info;
            }
        }
        for (var layer : ClientClasses.layers()) {
            for (var info : layer.classes()) {
                if (SkinCatalog.originPathOf(info.id().getPath()).equals(showcaseOrigin)) return info;
            }
        }
        return null;
    }

    /** Every origin a showcase can turn to: the ones with skins of their own, in the picker's order. */
    private static List<ClientClasses.ClassInfo> showcaseOrigins() {
        List<ClientClasses.ClassInfo> out = new ArrayList<>();
        Set<String> seen = new java.util.HashSet<>();
        for (var layer : ClientClasses.layers()) {
            for (var info : layer.classes()) {
                String path = info.id().getPath();
                if (seen.add(path) && !SkinCatalog.forOrigin(path).isEmpty()) out.add(info);
            }
        }
        return out;
    }

    /** The origin {@code step} places away from the one shown (1 the next, -1 the one before); null if none. */
    private ClientClasses.ClassInfo showcaseNeighbour(int step) {
        List<ClientClasses.ClassInfo> all = showcaseOrigins();
        if (all.size() < 2) return null;
        String current = showcaseOrigin != null ? showcaseOrigin : ClientClasses.currentOriginPath();
        int at = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().getPath().equals(current)) at = i;
        }
        return all.get(Math.floorMod(at + step, all.size()));
    }

    /**
     * A showcase turns to another origin: its body, its skins and nothing tried on. The player's own
     * origin is shown as their own again (and can hand over to the real wardrobe); nothing is saved.
     */
    private void turnShowcase(int step) {
        ClientClasses.ClassInfo next = showcaseNeighbour(step);
        if (!showcase || next == null) return;
        String path = next.id().getPath();
        showcaseOrigin = path.equals(ClientClasses.currentOriginPath()) ? null : path;
        lockedPreview.clear();
        history.clear();
        redoStack.clear();
        focusSkin = null;
        focusSlot = null;
        focusScrollTo = null;
        focusBaseline = null;
        shownSkin = null;
        shownSlot = null;
        activeCategory = Category.FULL_SETS;
        searchQuery = "";
        gridScroll = 0f;
        gridScrollTarget = 0f;
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        reloadData(true);
        UiSounds.tab();
        relayout = true;
    }

    private boolean overShowcaseArrow(double mouseX, double mouseY) {
        return prevOriginBtn != null && prevOriginBtn.isMouseOver(mouseX, mouseY)
            || nextOriginBtn != null && nextOriginBtn.isMouseOver(mouseX, mouseY);
    }

    /** A showcase of the player's own origin can hand over to the real wardrobe, on the same skin. */
    private boolean showcaseCanOpenWardrobe() {
        return showcase && showcaseOrigin == null && VisualStyle.EDITABLE
            && org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.wardrobeEnabled
            && !ClientClasses.currentOriginPath().isEmpty()
            && ClientPlayNetworking.canSend(YggPackets.RequestMenu.TYPE);
    }

    /** Leaves a showcase: back where it was opened, or on to the real wardrobe on the same skin. */
    private void leaveShowcase(boolean toWardrobe) {
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        if (minecraft == null) return;
        if (toWardrobe && showcaseCanOpenWardrobe()) {
            org.origins_yggdrasil.yggdrasil_origins.client.ClientMenuState.setWardrobeFocus(shownSkin, shownSlot);
            org.origins_yggdrasil.yggdrasil_origins.client.ClassScreenKey.requestWardrobe(minecraft);
            return;
        }
        UiSounds.back();
        net.minecraft.client.gui.screens.Screen back = returnTo;
        // the chest it came from may have been closed meanwhile: then back to the world
        if (back instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> container
                && !(back instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen)
                && (minecraft.player == null || minecraft.player.containerMenu != container.getMenu())) {
            back = null;
        }
        minecraft.setScreen(back);
    }

    /**
     * Puts the focused skin on: a skin the player owns is worn as a click on its card would wear
     * it (Done keeps it), any other is tried on. The grid opens on its tab and scrolls to its card.
     */
    private void applyFocus() {
        String id = focusSkin;
        CosmeticSlot slot = focusSlot;
        focusSkin = null;
        focusSlot = null;
        if (id == null) return;
        boolean known = false;
        for (SkinCatalog.Entry entry : originSkins) {
            if (entry.id().equals(id)) {
                known = true;
                break;
            }
        }
        if (!known) return;
        filterOwned = true;
        filterLocked = true;
        filterLegendaryOnly = false;
        filterGlowOnly = false;
        searchQuery = "";
        if (skinSearch != null) skinSearch.setValue("");
        gridScroll = 0f;
        gridScrollTarget = 0f;
        boolean whole = slot == null || ClientClasses.isWholeSetOnly(id);
        if (whole) {
            activeCategory = Category.FULL_SETS;
            if (ClientClasses.hasSkinUnlocked(id)) selectCard(Category.FULL_SETS, id);
            else previewFullSet(id);
        } else {
            Category cat = Category.FULL_SETS;
            for (Category one : Category.values()) {
                if (one.slot == slot) cat = one;
            }
            activeCategory = cat;
            if (ClientClasses.hasSkinSlotUnlocked(id, slot) && !isWholeSetLocked(effectivePreviewStyle())) {
                selectCard(cat, id);
            } else {
                lockedPreview.put(slot, id);
                pushPreview();
                CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(id);
                glideCameraTo(part != null ? part.preferredPreviewYaw(slot) : defaultYawForSlot(slot));
                updateDockButtons();
            }
        }
        ensureValidSelectedPart();
        focusScrollTo = id;
        focusBaseline = style;
        relayout = true;
    }

    @Override
    protected void containerTick() {
        var syncedMode = menu.syncedOnboarding();
        if (syncedMode.isPresent() && syncedMode.get() != onboarding) {
            onboarding = syncedMode.get();
            relayout = true;
        }
    }

    /** Called by network receivers whenever skins, origin choices, or visuals sync from server. */
    public void synced() {
        if (!lockedPreview.isEmpty()) {
            VisualStyle next = style;
            var it = lockedPreview.entrySet().iterator();
            boolean promoted = false;
            while (it.hasNext()) {
                var e = it.next();
                String sid = e.getValue();
                CosmeticSlot slot = e.getKey();
                if (!sid.isEmpty() && ClientClasses.hasSkinSlotUnlocked(sid, slot)) {
                    if (ClientClasses.isWholeSetOnly(sid)) {
                        if (ClientClasses.hasSkinUnlocked(sid)) {
                            next = buildWholeSetStyle(sid);
                            lockedPreview.clear();
                            promoted = true;
                            break;
                        }
                    } else if (!isWholeSetLocked(next)) {
                        next = next.withSlot(slot, sid);
                        it.remove();
                        promoted = true;
                    }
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
        originPath = showcaseOrigin != null ? showcaseOrigin : ClientClasses.currentOriginPath();
        if (!originPath.isEmpty()) {
            originSkins.addAll(SkinCatalog.forOrigin(originPath));
        }

        originProfile = resolveOriginProfile();
        parts.addAll(originProfile.parts());
        ownPalette = originProfile.palette();
        looks = originProfile.looks();

        if (resetStyleFromServer && minecraft != null && minecraft.player != null) {
            // a showcase of another origin starts bare: the player's own skins are not that origin's
            VisualStyle worn = selectionStart != null ? selectionStart
                : showcaseOrigin != null ? VisualStyle.EMPTY : ClientVisuals.storedStyleOf(minecraft.player.getUUID());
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
            if (id.isEmpty()) continue;
            boolean matchesOrigin = !originPath.isEmpty()
                && SkinCatalog.byId(id).map(e -> e.origin().equals(originPath)).orElse(false);
            if (!matchesOrigin || !ClientClasses.hasSkinSlotUnlocked(id, slot)) {
                clean = clean.withSlot(slot, "");
            }
        }
        String wholeId = activeWholeSetId(clean);
        if (!wholeId.isEmpty()) {
            if (ClientClasses.hasSkinUnlocked(wholeId) && matchesFullSet(clean, wholeId)) {
                return buildWholeSetStyle(wholeId);
            }
            for (CosmeticSlot slot : CosmeticSlot.values()) {
                if (ClientClasses.isWholeSetOnly(clean.slotSkin(slot))) {
                    clean = clean.withSlot(slot, "");
                }
            }
        }
        return clean;
    }

    /** Returns the active Whole-Only set ID in {@code st}, or {@code ""} if none. */
    private static String activeWholeSetId(VisualStyle st) {
        if (st == null) return "";
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            String id = effectiveSlotSkin(st, slot);
            if (!id.isEmpty() && ClientClasses.isWholeSetOnly(id)) return id;
        }
        return "";
    }

    private static boolean isWholeSetLocked(VisualStyle st) {
        return !activeWholeSetId(st).isEmpty();
    }

    /** Builds a clean indivisible style for a Whole-Only set (zero leftover tints or other slots). */
    private static VisualStyle buildWholeSetStyle(String skinId) {
        CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(skinId);
        VisualStyle next = VisualStyle.EMPTY;
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            next = next.withSlot(slot, (part == null || part.hasSlot(slot)) ? skinId : "");
        }
        return next;
    }

    private VisualProfile resolveOriginProfile() {
        if (showcaseOrigin != null) {
            ClientClasses.ClassInfo info = showcaseInfo();
            return info == null ? VisualProfile.NONE : info.visual();
        }
        // in a selection the server still sends the old origin's looks: build the picked one here
        if (selectionStart == null && minecraft != null && minecraft.player != null) {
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
            // Skip unrendered optional parts so Colours only shows elements actually visible on the character
            if (part.recolourable() && !originProfile.optionalPart(part)) out.add(part);
        }
        return out;
    }

    private boolean hasAnyUncoveredRecolourable(VisualStyle st) {
        for (VisualPart part : recolourableParts()) {
            if (!isPartOverriddenByCustom(st, part)) return true;
        }
        return false;
    }

    /** Keeps the Colours selection on a tab that exists: a worn custom skin first, else a visible part. */
    private void ensureValidSelectedPart() {
        VisualStyle shown = effectivePreviewStyle();
        List<CosmeticSlot> skins = skinColourSlots(shown);
        List<VisualPart> visible = uncoveredParts(shown);
        if (selectedSkinSlot != null ? skins.contains(selectedSkinSlot)
                : selectedPart != null && visible.contains(selectedPart)) {
            return;
        }
        selectedSkinSlot = skins.isEmpty() ? null : skins.get(0);
        selectedPart = selectedSkinSlot == null && !visible.isEmpty() ? visible.get(0) : null;
    }

    /** Standard parts the Colours tab can paint: recolourable and not hidden under a custom skin. */
    private List<VisualPart> uncoveredParts(VisualStyle st) {
        List<VisualPart> out = new ArrayList<>();
        for (VisualPart part : recolourableParts()) {
            if (!isPartOverriddenByCustom(st, part)) out.add(part);
        }
        return out;
    }

    /**
     * Slots whose custom skin the Colours tab can paint, in body order: head, body, back, and the
     * arms as one tab ({@code RIGHT_ARM}). None while a Whole-Only set is worn: it is shown as made.
     */
    private static List<CosmeticSlot> skinColourSlots(VisualStyle st) {
        List<CosmeticSlot> out = new ArrayList<>();
        if (st == null || isWholeSetLocked(st)) return out;
        for (CosmeticSlot slot : List.of(CosmeticSlot.HEAD, CosmeticSlot.TORSO, CosmeticSlot.BACK)) {
            if (!effectiveSlotSkin(st, slot).isEmpty()) out.add(slot);
        }
        if (!effectiveSlotSkin(st, CosmeticSlot.RIGHT_ARM).isEmpty()
                || !effectiveSlotSkin(st, CosmeticSlot.LEFT_ARM).isEmpty()) {
            out.add(CosmeticSlot.RIGHT_ARM);
        }
        return out;
    }

    /** The slots one skin colour tab paints: both arms for the arms tab. */
    private static List<CosmeticSlot> paintedSlots(CosmeticSlot tab) {
        return tab.isArm() ? List.of(CosmeticSlot.RIGHT_ARM, CosmeticSlot.LEFT_ARM) : List.of(tab);
    }

    /** A skin tab's colour: that of the first of its slots that wears a skin and has one. */
    private static int skinTintOf(VisualStyle st, CosmeticSlot tab) {
        for (CosmeticSlot slot : paintedSlots(tab)) {
            if (effectiveSlotSkin(st, slot).isEmpty()) continue;
            int tint = st.skinTint(slot);
            if (tint != VisualStyle.NO_TINT) return tint;
        }
        return VisualStyle.NO_TINT;
    }

    /** {@code base} with the skin(s) of one tab painted {@code tint}, in the slots {@code shown} wears skins in. */
    private static VisualStyle paintSkin(VisualStyle base, VisualStyle shown, CosmeticSlot tab, int tint) {
        VisualStyle out = base;
        for (CosmeticSlot slot : paintedSlots(tab)) {
            if (!effectiveSlotSkin(shown, slot).isEmpty()) out = out.withSkinTint(slot, tint);
        }
        return out;
    }

    /** Whether any worn custom skin wears a colour of the player's. */
    private static boolean anySkinTinted(VisualStyle st) {
        for (CosmeticSlot tab : skinColourSlots(st)) {
            if (skinTintOf(st, tab) != VisualStyle.NO_TINT) return true;
        }
        return false;
    }

    private static final String SKIN_TAB_PREFIX = "skin:";

    /** A Colours tab: a standard part, or the custom skin worn in a slot. */
    private record ColourTab(VisualPart part, CosmeticSlot slot) {
        String key() {
            return part != null ? part.key() : SKIN_TAB_PREFIX + slot.key();
        }
    }

    /** The Colours tabs: worn custom skins first, then the standard parts still in sight. */
    private List<ColourTab> colourTabs(VisualStyle shown) {
        List<ColourTab> out = new ArrayList<>();
        for (CosmeticSlot slot : skinColourSlots(shown)) out.add(new ColourTab(null, slot));
        for (VisualPart part : uncoveredParts(shown)) out.add(new ColourTab(part, null));
        return out;
    }

    private boolean isSelected(ColourTab tab) {
        return tab.slot() != null ? tab.slot() == selectedSkinSlot
            : selectedSkinSlot == null && tab.part() == selectedPart;
    }

    private static Component colourTabName(ColourTab tab) {
        if (tab.part() != null) return partName(tab.part());
        return Component.translatable("gui.yggdrasil_origins.customise.colour_zone."
            + (tab.slot().isArm() ? "arms" : tab.slot().key()));
    }

    private static int colourTabTint(VisualStyle st, ColourTab tab) {
        return tab.part() != null ? st.of(tab.part()).tint() : skinTintOf(st, tab.slot());
    }

    private boolean isPreviewingLocked() {
        for (var entry : lockedPreview.entrySet()) {
            String id = entry.getValue();
            if (!id.isEmpty() && !ClientClasses.hasSkinSlotUnlocked(id, entry.getKey())) return true;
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

    /**
     * Ensures no global preview style persists between frames — preview styles are scoped strictly
     * inside {@code try/finally} around each 3D mannequin render so they can never bleed into the
     * world or into {@link ClassSelectScreen}.
     */
    private void pushPreview() {
        ClientVisuals.previewStyle(null);
    }

    /** Returns all skin cards (Standard + matching origin skins) for Full Sets or a specific granular slot. */
    private List<SkinCardItem> allCardsFor(Category category) {
        List<SkinCardItem> all = new ArrayList<>();
        all.add(new SkinCardItem(true, null, false));
        // any slot can be taken off, and in Full Sets every slot at once
        all.add(new SkinCardItem(true, null, true));
        for (SkinCatalog.Entry entry : originSkins) {
            if (category == Category.FULL_SETS) {
                all.add(new SkinCardItem(false, entry, false));
            } else if (category.slot != null) {
                // Whole-Only (indivisible) sets cannot be split into individual slot pieces
                if (ClientClasses.isWholeSetOnly(entry.id())) continue;
                CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(entry.id());
                if (part != null && part.hasSlot(category.slot)) {
                    all.add(new SkinCardItem(false, entry, false));
                }
            }
        }
        return all;
    }

    private List<SkinCardItem> filteredCardsFor(Category category) {
        String q = searchQuery == null ? "" : YggSearchBox.fold(searchQuery.trim());
        List<SkinCardItem> out = new ArrayList<>();
        for (SkinCardItem item : allCardsFor(category)) {
            boolean fullOwned = item.unlockedFor(category);
            boolean partial = item.partialIn(category);
            boolean matchOwned = fullOwned || partial;
            boolean matchLocked = !fullOwned;
            if (!(matchOwned && filterOwned) && !(matchLocked && filterLocked)) continue;
            if (filterLegendaryOnly && !item.legendary()) continue;
            if (filterGlowOnly && !item.glow()) continue;
            if (!q.isEmpty() && !matchesSearch(item, q)) continue;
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

    private boolean matchesSearch(SkinCardItem item, String q) {
        // q is already folded (YggSearchBox.fold): fold every text it is compared with the same way
        if (YggSearchBox.fold(item.title(activeCategory).getString()).contains(q)) return true;
        if (item.standard()) return false;
        SkinCatalog.Entry e = item.entry();
        if (("#" + e.index()).contains(q) || Integer.toString(e.index()).equals(q)) return true;
        if (e.id().contains(q) || e.rarity().key().contains(q)) return true;
        if (item.wholeSetOnly()) {
            String wholeLocalized = YggSearchBox.fold(
                Component.translatable("gui.yggdrasil_origins.customise.whole_tag").getString());
            if ("whole".contains(q) || wholeLocalized.contains(q)) return true;
        }
        return YggSearchBox.fold(Component.translatable(e.rarity().translationKey()).getString()).contains(q);
    }

    private boolean hasActiveFilters() {
        return !filterOwned || !filterLocked || filterLegendaryOnly || filterGlowOnly
            || (searchQuery != null && !searchQuery.isBlank());
    }

    // the counts are of looks to own: taking a slot off is not one of them
    private int ownedCountFor(Category category) {
        int count = 0;
        for (SkinCardItem item : allCardsFor(category)) {
            if (!item.bare() && (item.unlockedFor(category) || item.partialIn(category))) count++;
        }
        return count;
    }

    private int totalCountFor(Category category) {
        int count = 0;
        for (SkinCardItem item : allCardsFor(category)) {
            if (!item.bare()) count++;
        }
        return count;
    }

    private int lockedCountFor(Category category) {
        int count = 0;
        for (SkinCardItem item : allCardsFor(category)) {
            if (!item.unlockedFor(category)) count++;
        }
        return count;
    }

    /** True when every currently owned piece of a partially-owned set is equipped in {@link #style}. */
    private boolean areOwnedPiecesEquipped(SkinCardItem item) {
        if (item == null || item.standard() || item.wholeSetOnly()) return false;
        EnumSet<CosmeticSlot> owned = ClientClasses.ownedSlotsForSkin(item.id());
        if (owned.isEmpty()) return false;
        for (CosmeticSlot slot : owned) {
            if (!item.id().equals(effectiveSlotSkin(style, slot))) return false;
        }
        return true;
    }

    /** Checks whether a card in {@code category} is currently equipped in {@link #style}. */
    private boolean isCardEquipped(Category category, String skinId) {
        if (category == Category.FULL_SETS) {
            return matchesFullSet(style, skinId);
        }
        if (category.slot != null) {
            return slotCardId(style, category.slot).equals(skinId);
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
            return slotCardId(shown, category.slot).equals(skinId);
        }
        return false;
    }

    /** The card a slot shows as worn: its skin, {@link #BARE_ID} when taken off, {@code ""} for standard. */
    private static String slotCardId(VisualStyle st, CosmeticSlot slot) {
        return st != null && st.isBare(slot) ? BARE_ID : effectiveSlotSkin(st, slot);
    }

    private static boolean matchesFullSet(VisualStyle st, String skinId) {
        if (BARE_ID.equals(skinId)) return st.isAllBare();
        // a set (or the standard look) is worn whole only where no slot is taken off
        if (!st.bare().isEmpty()) return false;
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

    /**
     * Whether a built-in recolourable part is not drawn at all: hidden behind custom Blockbench
     * slot skin(s), or its slot(s) taken off.
     */
    private static boolean isPartOverriddenByCustom(VisualStyle st, VisualPart part) {
        if (st == null || part == null) return false;
        if (part.anchor() == VisualPart.Anchor.ARM) {
            return slotCovered(st, CosmeticSlot.RIGHT_ARM) && slotCovered(st, CosmeticSlot.LEFT_ARM);
        }
        return slotCovered(st, part.cosmeticSlot());
    }

    /** A slot that shows none of the origin's own parts: it wears a custom skin or is taken off. */
    private static boolean slotCovered(VisualStyle st, CosmeticSlot slot) {
        return st.isBare(slot) || !effectiveSlotSkin(st, slot).isEmpty();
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
        super.init();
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
        boolean skinGrid = activeCategory.isSkinGrid();
        contentLeft = gridX + 6;
        contentTop = bodyTop + (skinGrid ? 48 : 30);
        contentRight = gridX + gridW - 10;
        contentBottom = bodyBottom - 5;

        swatchSize = gridW >= 240 ? 14 : 12;
        swatchCols = Math.max(8, (contentRight - contentLeft - 4) / swatchSize);

        // Live instant search box inside the Armory header (visible on all skin grid tabs)
        String sortSample = Component.translatable(sortByRarity
            ? "gui.yggdrasil_origins.customise.sort_rarity"
            : "gui.yggdrasil_origins.customise.sort_index").getString();
        int sortReserve = Math.max(46, font.width(sortSample) + 18);
        int searchW = Math.max(64, gridW - 16 - sortReserve);
        skinSearch = new YggSearchBox(font, gridX + 8, bodyTop + 4, searchW, 18,
            Component.translatable("gui.yggdrasil_origins.customise.search"));
        skinSearch.placeholder(Component.translatable("gui.yggdrasil_origins.customise.search"));
        skinSearch.setValue(searchQuery);
        skinSearch.setResponder(val -> {
            if (!val.equals(searchQuery)) {
                searchQuery = val;
                gridScroll = 0f;
                gridScrollTarget = 0f;
            }
        });
        skinSearch.setVisible(skinGrid);
        addRenderableWidget(skinSearch);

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

        prevOriginBtn = null;
        nextOriginBtn = null;
        ClientClasses.ClassInfo before = showcase ? showcaseNeighbour(-1) : null;
        ClientClasses.ClassInfo after = showcase ? showcaseNeighbour(1) : null;
        if (before != null && after != null) {
            // a showcase is a look at any origin: the arrows on the stage's sides turn to the
            // next one's skins (the row under the stage belongs to the quick slots)
            int arrowY = bodyTop + (stageBottom - 18 - bodyTop) / 2 - 11;
            prevOriginBtn = YggButton.ghost(stageX + 5, arrowY, 22, 22, Component.empty(), b -> turnShowcase(-1));
            prevOriginBtn.icon(GuiIcons::arrowLeft, 9);
            prevOriginBtn.setTooltip(Tooltip.create(Component.translatable(
                "gui.yggdrasil_origins.customise.showcase.prev_origin", before.name())));
            addRenderableWidget(prevOriginBtn);
            nextOriginBtn = YggButton.ghost(stageX + stageW - 27, arrowY, 22, 22, Component.empty(), b -> turnShowcase(1));
            nextOriginBtn.icon(GuiIcons::arrowRight, 9);
            nextOriginBtn.setTooltip(Tooltip.create(Component.translatable(
                "gui.yggdrasil_origins.customise.showcase.next_origin", after.name())));
            addRenderableWidget(nextOriginBtn);
        }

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
        if (focusSkin != null) applyFocus();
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
            randomBtn.active = !recolourableParts().isEmpty() || !skinColourSlots(effectivePreviewStyle()).isEmpty()
                || ownedCountFor(Category.FULL_SETS) > 1;
            randomBtn.setTooltip(Tooltip.create(
                Component.translatable("gui.yggdrasil_origins.customise.random_hint")));
        }
        if (showcase && applyBtn != null) {
            // a showcase saves nothing: Done goes on to the real wardrobe, or just closes
            boolean onward = showcaseCanOpenWardrobe();
            applyBtn.active = true;
            applyBtn.setMessage(Component.translatable(onward
                ? "gui.yggdrasil_origins.customise.showcase.open" : "gui.yggdrasil_origins.customise.showcase.close"));
            applyBtn.setTooltip(Tooltip.create(Component.translatable(onward
                ? "gui.yggdrasil_origins.customise.showcase.open_hint"
                : "gui.yggdrasil_origins.customise.showcase.close_hint")));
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
        if (BARE_ID.equals(clean)) {
            takeOff(cat);
            return;
        }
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
            boolean wholeOnly = ClientClasses.isWholeSetOnly(clean);
            if (ClientClasses.hasSkinUnlocked(clean)) {
                lockedPreview.clear();
                VisualStyle next = wholeOnly ? VisualStyle.EMPTY : style;
                for (CosmeticSlot slot : CosmeticSlot.values()) {
                    next = next.withSlot(slot, (part == null || part.hasSlot(slot)) ? clean : "");
                }
                apply(next);
                if (rarityOfSkin(clean) == SkinCatalog.Rarity.LEGENDARY) UiSounds.equipLegendary();
                else UiSounds.equip();
            } else if (!wholeOnly && ClientClasses.hasAnyPieceUnlocked(clean)) {
                // Partially owned Dota set: left-click immediately equips all owned pieces of this set!
                lockedPreview.clear();
                VisualStyle next = isWholeSetLocked(style) ? VisualStyle.EMPTY : style;
                EnumSet<CosmeticSlot> owned = ClientClasses.ownedSlotsForSkin(clean);
                for (CosmeticSlot slot : CosmeticSlot.values()) {
                    next = next.withSlot(slot, owned.contains(slot) ? clean : "");
                }
                apply(next);
                if (rarityOfSkin(clean) == SkinCatalog.Rarity.LEGENDARY) UiSounds.equipLegendary();
                else UiSounds.equip();
            } else {
                previewFullSet(clean);
                return;
            }
            if (part != null) glideCameraTo(part.preferredPreviewYaw());
            updateDockButtons();
            relayout = true;
            return;
        }

        if (cat.slot != null) {
            // Whole-Only set active: individual slot overrides are locked until the Whole Set is unequipped
            if (isWholeSetLocked(effectivePreviewStyle())) {
                UiSounds.locked();
                return;
            }
            CosmeticSlot slot = cat.slot;
            if (clean.isEmpty()) {
                lockedPreview.remove(slot);
                apply(style.withSlot(slot, ""));
                UiSounds.resetSlot();
                glideCameraTo(defaultYawForSlot(slot));
                relayout = true;
                return;
            }
            if (ClientClasses.hasSkinSlotUnlocked(clean, slot)) {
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

    /**
     * Takes a slot off (every slot, from Full Sets): the player's own skin shows there, without
     * the origin's parts or a custom skin. Needs no unlock, so it is worn at once.
     */
    private void takeOff(Category cat) {
        if (cat == Category.FULL_SETS) {
            lockedPreview.clear();
            apply(style.withAllBare());
            glideCameraTo(24.0F);
        } else if (cat.slot != null) {
            // Whole-Only set active: individual slots are locked until the Whole Set is unequipped
            if (isWholeSetLocked(effectivePreviewStyle())) {
                UiSounds.locked();
                return;
            }
            lockedPreview.remove(cat.slot);
            apply(style.withBare(cat.slot));
            glideCameraTo(defaultYawForSlot(cat.slot));
        } else {
            return;
        }
        UiSounds.resetSlot();
        updateDockButtons();
        relayout = true;
    }

    /** Enters 3D dressing-room try-on preview of the complete set (including locked pieces). */
    private void previewFullSet(String skinId) {
        if (skinId == null || skinId.isEmpty()) return;
        CustomVisualModels.CustomPart part = CustomVisualModels.INSTANCE.get(skinId);
        lockedPreview.clear();
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            lockedPreview.put(slot, (part == null || part.hasSlot(slot)) ? skinId : "");
        }
        pushPreview();
        UiSounds.locked();
        if (part != null) glideCameraTo(part.preferredPreviewYaw());
        updateDockButtons();
        relayout = true;
    }

    /** Unequips an active Whole-Only set (both equipped and locked-preview) so individual slots unlock. */
    private void unequipWholeSet() {
        lockedPreview.clear();
        if (isWholeSetLocked(style)) {
            apply(style.withSkin(""));
        }
        UiSounds.resetSlot();
        updateDockButtons();
        relayout = true;
    }

    /** Right-click quick-clear on any slot in the middle rail or quick-slot bar. */
    private void clearCategorySlot(Category cat) {
        if (cat == Category.FULL_SETS) {
            boolean hadAnything = !lockedPreview.isEmpty() || style.hasSkin() || !style.bare().isEmpty();
            lockedPreview.clear();
            apply(style.withSkin(""));
            if (hadAnything) UiSounds.resetSlot();
            glideCameraTo(24.0F);
            updateDockButtons();
            relayout = true;
            return;
        }
        if (cat.slot != null) {
            if (isWholeSetLocked(effectivePreviewStyle())) {
                UiSounds.locked();
                return;
            }
            CosmeticSlot slot = cat.slot;
            boolean hadAnything = lockedPreview.containsKey(slot) || !style.slotSkin(slot).isEmpty()
                || style.isBare(slot);
            lockedPreview.remove(slot);
            apply(style.withSlot(slot, ""));
            if (hadAnything) UiSounds.resetSlot();
            glideCameraTo(defaultYawForSlot(slot));
            updateDockButtons();
            relayout = true;
            return;
        }
        // COLOURS: reset tints on all recolourable parts and worn skins
        if (isWholeSetLocked(effectivePreviewStyle())) {
            UiSounds.locked();
            return;
        }
        VisualStyle cleared = style;
        boolean changed = false;
        for (VisualPart part : recolourableParts()) {
            if (cleared.of(part).tint() != VisualStyle.NO_TINT) {
                cleared = cleared.with(part, VisualStyle.Trim.DEFAULT);
                changed = true;
            }
        }
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            if (cleared.skinTint(slot) != VisualStyle.NO_TINT) {
                cleared = cleared.withSkinTint(slot, VisualStyle.NO_TINT);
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
        compareSaved = false;
        if (!lockedPreview.isEmpty()) {
            lockedPreview.clear();
            pushPreview();
            UiSounds.resetSlot();
            updateDockButtons();
            relayout = true;
            return;
        }
        if (!history.isEmpty()) {
            redoStack.addLast(style);
            while (redoStack.size() > 24) redoStack.removeFirst();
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

    private void redoAction() {
        if (redoStack.isEmpty()) return;
        compareSaved = false;
        lockedPreview.clear();
        history.addLast(style);
        while (history.size() > 24) history.removeFirst();
        style = redoStack.removeLast();
        pushPreview();
        UiSounds.equip();
        updateDockButtons();
        relayout = true;
    }

    /** The colour the selected Colours tab wears now. */
    private int selectedTint() {
        if (selectedSkinSlot != null) return skinTintOf(effectivePreviewStyle(), selectedSkinSlot);
        return selectedPart == null ? VisualStyle.NO_TINT : style.of(selectedPart).tint();
    }

    /**
     * Changes ONLY the colour of the selected tab: a visible built-in part, or the custom skin worn
     * in a slot - never part shapes, sizes, or which skins are equipped.
     */
    private void paintSelectedPart(int tint) {
        VisualStyle next = paintedSelected(tint);
        if (next == null) return;
        apply(next);
        UiSounds.swatch();
    }

    /**
     * {@link #paintSelectedPart} while a palette slider is pulled: the preview follows every step,
     * but the whole pull is one undo step (taken when it was pressed) and makes no sound.
     */
    private void paintSelectedPartLive(int tint) {
        VisualStyle next = paintedSelected(tint);
        if (next == null || next.equals(style)) return;
        compareSaved = false;
        style = next;
        pushPreview();
        updateDockButtons();
    }

    /** The look with ONLY the selected tab in {@code tint}, or null when that tab cannot be painted now. */
    private VisualStyle paintedSelected(int tint) {
        VisualStyle shown = effectivePreviewStyle();
        if (isWholeSetLocked(shown)) return null;
        if (selectedSkinSlot != null) {
            if (!skinColourSlots(shown).contains(selectedSkinSlot)) return null;
            return paintSkin(style, shown, selectedSkinSlot, tint);
        }
        if (selectedPart == null || !selectedPart.recolourable()) return null;
        if (isPartOverriddenByCustom(shown, selectedPart)) return null;
        return style.with(selectedPart, VisualStyle.Trim.DEFAULT.withTint(tint).clamped(selectedPart));
    }

    private void apply(VisualStyle next) {
        compareSaved = false;
        if (next.equals(style)) {
            pushPreview();
            updateDockButtons();
            return;
        }
        history.addLast(style);
        while (history.size() > 24) history.removeFirst();
        redoStack.clear();
        style = next;
        pushPreview();
        updateDockButtons();
    }

    /** Checks ONLY whether every uncovered built-in recolourable part wears this preset's colour tint. */
    private boolean wearingLook(VisualProfile.Look look) {
        List<VisualPart> recolour = recolourableParts();
        if (recolour.isEmpty()) return false;
        VisualStyle shown = effectivePreviewStyle();
        boolean anyUncovered = false;
        for (VisualPart part : recolour) {
            if (isPartOverriddenByCustom(shown, part)) continue;
            anyUncovered = true;
            if (shown.of(part).tint() != look.tint()) return false;
        }
        return anyUncovered;
    }

    /**
     * Applies ONLY the preset's colour tint to uncovered built-in recolourable parts — never changes
     * part shapes, sizes, or strips equipped/previewed custom skin slots.
     */
    private void applyLook(VisualProfile.Look look) {
        VisualStyle shown = effectivePreviewStyle();
        VisualStyle painted = style;
        boolean anyUpdated = false;
        for (VisualPart part : recolourableParts()) {
            if (isPartOverriddenByCustom(shown, part)) continue;
            painted = painted.with(part, VisualStyle.Trim.DEFAULT.withTint(look.tint()).clamped(part));
            anyUpdated = true;
        }
        if (!anyUpdated) {
            UiSounds.locked();
            return;
        }
        apply(painted);
        UiSounds.swatch();
        relayout = true;
    }

    /** Paints every tab - visible parts and worn skins - the selected tab's colour. */
    private void colourAll() {
        VisualStyle shown = effectivePreviewStyle();
        int tint = selectedTint();
        VisualStyle painted = style;
        boolean anyUpdated = false;
        for (VisualPart part : uncoveredParts(shown)) {
            painted = painted.with(part, VisualStyle.Trim.DEFAULT.withTint(tint).clamped(part));
            anyUpdated = true;
        }
        for (CosmeticSlot tab : skinColourSlots(shown)) {
            painted = paintSkin(painted, shown, tab, tint);
            anyUpdated = true;
        }
        if (!anyUpdated) {
            UiSounds.locked();
            return;
        }
        apply(painted);
        UiSounds.swatch();
        relayout = true;
    }

    private void randomise() {
        compareSaved = false;
        var rng = new java.util.Random();
        if (activeCategory.isSkinGrid()) {
            if (activeCategory.slot != null && isWholeSetLocked(effectivePreviewStyle())) {
                UiSounds.locked();
                return;
            }
            List<String> unlocked = new ArrayList<>();
            for (SkinCardItem item : allCardsFor(activeCategory)) {
                if (item.bare()) continue;
                if (item.unlockedFor(activeCategory) || item.partialIn(activeCategory)) {
                    unlocked.add(item.id());
                }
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
        VisualStyle shown = effectivePreviewStyle();
        if (isWholeSetLocked(shown)) {
            UiSounds.locked();
            return;
        }
        VisualStyle rolled = style;
        boolean anyRolled = false;
        for (VisualPart part : recolourableParts()) {
            if (isPartOverriddenByCustom(shown, part)) continue;
            int tint = !ownPalette.isEmpty() && rng.nextInt(3) > 0
                ? ownPalette.get(rng.nextInt(ownPalette.size()))
                : randomTint(rng);
            rolled = rolled.with(part, VisualStyle.Trim.DEFAULT.withTint(tint).clamped(part));
            anyRolled = true;
        }
        for (CosmeticSlot tab : skinColourSlots(shown)) {
            int tint = !ownPalette.isEmpty() && rng.nextInt(3) > 0
                ? ownPalette.get(rng.nextInt(ownPalette.size()))
                : randomTint(rng);
            rolled = paintSkin(rolled, shown, tab, tint);
            anyRolled = true;
        }
        if (!anyRolled) {
            UiSounds.locked();
            return;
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
        if (showcase) {
            leaveShowcase(true);
            return;
        }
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
            closeContainerScreen();
        }
    }

    @Override
    public void removed() {
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        super.removed();
    }

    @Override
    public void onClose() {
        if (showcase) {
            leaveShowcase(false);
            return;
        }
        // try-ons of locked skins are free to drop; a changed look is not, so the first press only warns.
        // As the last step of a selection, leaving throws the whole selection away: always warn first.
        // A skin a scroll's preview put on and nothing else is dropped without a warning too.
        long now = Util.getMillis();
        boolean worthWarning = selectionStart != null
            || (!style.equals(savedStyle) && (focusBaseline == null || !style.equals(focusBaseline)));
        if (worthWarning && (discardArmedAt == 0L || now - discardArmedAt > DISCARD_WINDOW_MS)) {
            discardArmedAt = now;
            UiSounds.locked();
            return;
        }
        discardArmedAt = 0L;
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        closeContainerScreen();
    }

    /** The note after a first Esc on unsaved changes: a short-lived banner above everything else. */
    private void renderDiscardWarning(GuiGraphics graphics) {
        if (discardArmedAt == 0L) return;
        long since = Util.getMillis() - discardArmedAt;
        if (since > DISCARD_WINDOW_MS) return;
        float a = Mth.clamp(Math.min(since / 120f, (DISCARD_WINDOW_MS - since) / 350f), 0f, 1f);
        if (a < 0.05f) return;
        Component text = Component.translatable(selectionStart != null
            ? "gui.yggdrasil_origins.customise.selection_warning"
            : "gui.yggdrasil_origins.customise.unsaved_warning");
        int boxW = Math.min(width - 20, Math.max(stageW, 230));
        List<FormattedCharSequence> lines = font.split(text, boxW - 16);
        int boxH = 10 + lines.size() * 10;
        int x0 = (width - boxW) / 2;
        int y0 = headerH + 10;
        var pose = graphics.pose();
        pose.pushPose();
        // over the 3D studio and the card models, which draw with depth
        pose.translate(0.0F, 0.0F, 400.0F);
        rounded(graphics, x0, y0, x0 + boxW, y0 + boxH, withAlpha(RGB_LOCK_BG, 0.96f * a));
        frame(graphics, x0, y0, x0 + boxW, y0 + boxH, withAlpha(RGB_LOCK, 0.95f * a));
        int ty = y0 + 6;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, x0 + (boxW - font.width(line)) / 2, ty, withAlpha(RGB_TEXT, a), false);
            ty += 10;
        }
        pose.popPose();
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
        if (in < 0.035f) return;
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
        if (prevOriginBtn != null) prevOriginBtn.fade(in);
        if (nextOriginBtn != null) nextOriginBtn.fade(in);

        super.render(graphics, mouseX, mouseY, partialTick);
        renderScrollMenu(graphics, mouseX, mouseY);

        if (scrollMenuOpen && inScrollMenu(mouseX, mouseY)) {
            if (hoveredMenuGrant != null) {
                graphics.renderTooltip(font, YggItems.skinScroll(hoveredMenuGrant), mouseX, mouseY);
            }
        } else if (hoveredLockedDismiss) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.clear_locked_tip"), mouseX, mouseY);
        } else if (hoveredRailClear) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.slot_clear_tip"), mouseX, mouseY);
        } else if (hoveredSortBtn) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.sort_tip"), mouseX, mouseY);
        } else if (hoveredDefaultSwatch) {
            graphics.renderTooltip(font, Component.translatable(selectedSkinSlot != null
                ? "gui.yggdrasil_origins.customise.swatch_skin_default_tip"
                : "gui.yggdrasil_origins.customise.swatch_default_tip"), mouseX, mouseY);
        } else if (hoveredScrollCard != null) {
            renderTakeScrollTooltip(graphics, hoveredScrollCard, mouseX, mouseY);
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
        renderDiscardWarning(graphics);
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
            boolean lockedSlot = lockedPreview.containsKey(cat.slot) && !sid.isEmpty()
                && !ClientClasses.hasSkinSlotUnlocked(sid, cat.slot);
            boolean wholeLocked = isWholeSetLocked(shown);
            SkinCatalog.Rarity r = rarityOfSkin(sid);
            ChatFormatting col = lockedSlot ? ChatFormatting.GOLD
                : (wholeLocked ? ChatFormatting.LIGHT_PURPLE
                : (sid.isEmpty() ? ChatFormatting.GRAY : (r != null ? r.chatColor() : ChatFormatting.GREEN)));
            lines.add((shown.isBare(cat.slot)
                ? Component.translatable("gui.yggdrasil_origins.customise.slot_bare")
                : Component.literal(slotDisplayName(sid))).withStyle(col));
            if (wholeLocked) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.whole_slot_locked_tip")
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            if (r != null) {
                lines.add(Component.literal("★ ")
                    .append(Component.translatable(r.translationKey()))
                    .withStyle(r.chatColor()));
            }
        } else {
            boolean tinted = recolourableParts().stream().anyMatch(p -> style.of(p).tint() != VisualStyle.NO_TINT)
                || anySkinTinted(shown);
            lines.add(Component.translatable(tinted
                    ? "gui.yggdrasil_origins.customise.colours_custom"
                    : "gui.yggdrasil_origins.customise.skin_standard")
                .withStyle(tinted ? ChatFormatting.AQUA : ChatFormatting.GRAY));
            if (isWholeSetLocked(shown)) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.whole_slot_locked_tip")
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
        if (isCategoryActiveOrModified(cat) && (cat == Category.FULL_SETS || !isWholeSetLocked(shown))) {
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
            case 7 -> Component.translatable("gui.yggdrasil_origins.customise.studio.compare");
            case 8 -> Component.translatable("gui.yggdrasil_origins.customise.studio.armour",
                Component.translatable(PreviewStudio.armourTranslationKey(viewArmour)));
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
        } else if (showcase) {
            Component badge = Component.translatable(showcaseOrigin != null
                ? "gui.yggdrasil_origins.customise.showcase.badge_other" : "gui.yggdrasil_origins.customise.showcase.badge");
            int bw = font.width(badge) + 14;
            int bx = pillsRight - bw;
            if (bx > tx + font.width(clippedCat) + 8) {
                rounded(graphics, bx, 10, bx + bw, 26, withAlpha(RGB_CARD, 0.9f * in));
                frame(graphics, bx, 10, bx + bw, 26, withAlpha(RGB_ACCENT2, 0.75f * in));
                graphics.drawString(font, badge, bx + 7, 14, withAlpha(RGB_ACCENT2, in), false);
            }
        } else if (!originSkins.isEmpty()) {
            Set<String> tokens = ClientClasses.unlockedSkins();
            int completedSets = SkinUnlocks.countCompletedSets(tokens, originSkins);
            int ownedPieces = SkinUnlocks.countOwnedPieces(tokens, originSkins);
            int totalPieces = SkinUnlocks.countTotalPieces(originSkins);
            boolean hasPartial = SkinUnlocks.countTouchedSets(tokens, originSkins) > completedSets;
            Component badge = hasPartial
                ? Component.translatable("gui.yggdrasil_origins.customise.skins_progress_pieces",
                    completedSets, originSkins.size(), ownedPieces, totalPieces)
                : Component.translatable("gui.yggdrasil_origins.customise.skins_progress",
                    completedSets, originSkins.size());
            int bw = font.width(badge) + 14;
            int bx = pillsRight - bw;
            if (bx > tx + font.width(clippedCat) + 8) {
                int pillRgb = completedSets > 0 ? RGB_OK : (ownedPieces > 0 ? RGB_PARTIAL : RGB_LOCK);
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
        boolean canCompare = !style.equals(savedStyle) || !lockedPreview.isEmpty();
        if (!canCompare) compareSaved = false;
        VisualStyle shownStage = compareSaved ? savedStyle : effectivePreviewStyle();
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
        // Subtle floating molten-gold ambient motes when showcasing any Legendary piece
        if (stageLegendary) {
            long ms = Util.getMillis();
            int spanW = Math.max(20, x1 - x0 - 10);
            int spanH = Math.max(30, y1 - y0 - 16);
            for (int m = 0; m < 10; m++) {
                float cycle = ((ms * (0.00014f + (m % 3) * 0.00004f)) + m * 0.173f) % 1.0f;
                int mx = x0 + 5 + Math.round((((m * 37 + 13) % 100) / 100f) * spanW
                    + Mth.sin(cycle * 6.283f + m) * 4.0f);
                int my = y1 - 8 - Math.round(cycle * spanH);
                float ma = Mth.sin(cycle * (float) Math.PI) * 0.55f * in;
                int msSz = (m % 3 == 0) ? 2 : 1;
                graphics.fill(mx, my, mx + msSz, my + msSz,
                    withAlpha((m % 2 == 0) ? 0xFFE48A : SkinCatalog.Rarity.LEGENDARY.rgb(), ma));
            }
        }
        int floorW = Math.round(size * 0.68f);
        graphics.fill(centerX - floorW, bottomY - 1, centerX + floorW, bottomY + 1,
            withAlpha(stageAura, (stageLegendary ? 0.28f : 0.15f) * in));
        graphics.fill(centerX - Math.round(floorW * 0.55f), bottomY, centerX + Math.round(floorW * 0.55f), bottomY + 1,
            withAlpha(stageAura, (stageLegendary ? 0.45f : 0.22f) * in));
        for (int step = 0; step < 3; step++) {
            int half = Math.round(size * (0.56f - step * 0.14f));
            graphics.fill(centerX - half, bottomY - 2 + step, centerX + half, bottomY + step,
                withAlpha(0x04050A, (0.42f - step * 0.10f) * in));
        }

        stageStand = PreviewStudio.ensureMannequin(stageStand);
        if (stageStand != null) {
            PreviewStudio.applyPose(stageStand, viewPose, frameDt);
            PreviewStudio.applyArmourPreview(stageStand, viewArmour);
            ClientVisuals.preview(originProfile);
            ClientVisuals.previewStyle(shownStage);
            try {
                PreviewStudio.renderEntity(graphics, centerX, bottomY, size, viewYaw, viewPitch, stageStand);
            } finally {
                ClientVisuals.preview(null);
                ClientVisuals.previewStyle(null);
            }
        }

        if (compareSaved) {
            Component banner = Component.translatable("gui.yggdrasil_origins.customise.comparing_banner");
            int bw = Math.min(x1 - x0 - 8, font.width(banner) + 24);
            int bx = centerX - bw / 2;
            int by = y0 + 4;
            rounded(graphics, bx, by, bx + bw, by + 18, withAlpha(0x112433, 0.94f * in));
            frame(graphics, bx, by, bx + bw, by + 18, withAlpha(RGB_ACCENT2, 0.88f * in));
            GuiIcons.eye(graphics, bx + 5, by + 3, withAlpha(RGB_ACCENT2, in));
            graphics.drawString(font, trimToWidth(banner.getString(), Math.max(16, bw - 22)),
                bx + 19, by + 5, withAlpha(RGB_ACCENT2, in), false);
        } else if (isPreviewingLocked()) {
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

        // Top-right 3D viewport Armour / Elytra preview toggle + scale/zoom pills
        boolean hasTopBanner = compareSaved || isPreviewingLocked();
        int armourBtnW = 16;
        int armourBtnH = 15;
        int armourBtnX = x1 - armourBtnW - 2;
        int armourBtnY = hasTopBanner ? y0 + 24 : y0 + 2;
        boolean armourOn = viewArmour != PreviewStudio.ARMOUR_NONE;
        YggButton.IconPainter armourIcon = viewArmour == PreviewStudio.ARMOUR_ELYTRA
            ? GuiIcons::slotBack : GuiIcons::slotTorso;
        drawMiniScaledIconBtn(graphics, armourBtnX, armourBtnY, armourBtnW, armourBtnH,
            armourIcon, 16, 8, armourOn, in, mouseX, mouseY);

        // Smooth fading zoom badge & scale badge tucked cleanly to the left of the Armour toggle
        float zoomFade = Mth.clamp(1.0f - (Util.getMillis() - zoomChangedAt) / 1300f, 0f, 1f);
        int badgeRight = armourBtnX - 3;
        int topRightY = hasTopBanner ? y0 + 26 : y0 + 3;
        if (Math.abs(originProfile.height() - 1.0F) > 0.015F || Math.abs(originProfile.width() - 1.0F) > 0.015F) {
            String badge = String.format(Locale.ROOT, "%.2f×", originProfile.height());
            int bw = font.width(badge) + 6;
            rounded(graphics, badgeRight - bw, topRightY, badgeRight, topRightY + 11, withAlpha(RGB_PANEL, 0.85f * in));
            frame(graphics, badgeRight - bw, topRightY, badgeRight, topRightY + 11, withAlpha(RGB_EDGE, 0.8f * in));
            graphics.drawString(font, badge, badgeRight - bw + 3, topRightY + 2, withAlpha(RGB_ACCENT2, in), false);
            topRightY += 13;
        }
        if (zoomFade > 0.04f) {
            String zLbl = Math.round(viewZoom * 100f) + "%";
            int zw = font.width(zLbl) + 6;
            rounded(graphics, badgeRight - zw, topRightY, badgeRight, topRightY + 11, withAlpha(RGB_PANEL, 0.85f * zoomFade * in));
            frame(graphics, badgeRight - zw, topRightY, badgeRight, topRightY + 11, withAlpha(RGB_ACCENT, 0.72f * zoomFade * in));
            graphics.drawString(font, zLbl, badgeRight - zw + 3, topRightY + 2, withAlpha(RGB_ACCENT, zoomFade * in), false);
        }

        String activeName = activeLoadoutDisplayName(shownStage);
        if (!activeName.isEmpty() && y1 - y0 >= 86) {
            boolean fullLeg = isFullLegendarySet(shownStage);
            int crownW = fullLeg ? 14 : 0;
            String clipped = trimToWidth(activeName, x1 - x0 - 14 - crownW);
            int nw = font.width(clipped) + 10 + crownW;
            int nx = centerX - nw / 2;
            int ny = y1 - 15;
            int legRgb = SkinCatalog.Rarity.LEGENDARY.rgb();
            int plateAccent = compareSaved ? RGB_ACCENT2
                : (fullLeg ? legRgb : (isPreviewingLocked() ? RGB_LOCK : (!shownStage.hasSkin() ? RGB_EDGE : RGB_ACCENT)));
            rounded(graphics, nx, ny, nx + nw, ny + 13,
                withAlpha(fullLeg && !compareSaved ? 0x261B0A : RGB_PANEL, 0.88f * in));
            frame(graphics, nx, ny, nx + nw, ny + 13, withAlpha(plateAccent, (fullLeg ? 0.92f : 0.72f) * in));
            if (fullLeg) {
                GuiIcons.rarityCrown(graphics, nx + 4, ny + 2, withAlpha(legRgb, in));
            }
            graphics.drawString(font, clipped, nx + 5 + crownW, ny + 3,
                withAlpha(compareSaved ? RGB_ACCENT2
                    : (fullLeg ? legRgb : (isPreviewingLocked() ? RGB_LOCK : RGB_TEXT)), in), false);
        }
        graphics.disableScissor();

        // Compact interactive studio controls bar along the bottom of the 3D stage
        int cy = stageBottom - 18;
        int btnH = 15;
        boolean showCompare = canCompare && (x1 - x0) >= 136;
        int btnW = stageW >= 198 ? 17 : (showCompare && stageW < 176 ? 14 : 15);
        String poseText = Component.translatable(PreviewStudio.poseTranslationKey(viewPose)).getString();
        int iconCount = showCompare ? 6 : 5;
        int iconsW = btnW * iconCount + (iconCount - 1) * 2;
        int poseW = Math.min(x1 - x0 - iconsW - 4, Math.max(24, font.width(poseText) + 8));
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
        cx += btnW + 2;
        if (showCompare) {
            drawMiniScaledIconBtn(graphics, cx, cy, btnW, btnH, GuiIcons::eye, 11, 7, compareSaved, in, mouseX, mouseY);
            cx += btnW + 2;
        }
        cx += 1;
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
        } else if (showcase) {
            // a showcase saves nothing, so "not saved" would only worry the player
            statusComp = Component.translatable("gui.yggdrasil_origins.customise.previewing");
            statusColor = RGB_ACCENT2;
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
        boolean quickWholeLocked = isWholeSetLocked(shownStage);
        for (int i = 0; i < quickCats.length; i++) {
            Category cat = quickCats[i];
            int bx = sx + i * (slotSize + slotGap);
            if (bx + slotSize > stageX + barW + 1) break;
            HitRect hit = new HitRect(bx, slotY, slotSize, slotH, i, cat.name());
            quickSlotHits.add(hit);
            boolean active = activeCategory == cat;
            boolean over = hit.contains(mouseX, mouseY);
            if (over) hoveredQuickCat = cat;
            boolean lockedByWhole = quickWholeLocked && cat != Category.FULL_SETS;
            boolean hasActivity = isCategoryActiveOrModified(cat);
            SkinCatalog.Rarity catRarity = categoryEquippedRarity(cat, shownStage);
            int activeBorder = catRarity == SkinCatalog.Rarity.LEGENDARY
                ? SkinCatalog.Rarity.LEGENDARY.rgb() : RGB_OK;
            int border = active ? RGB_ACCENT : (lockedByWhole ? RGB_WHOLE
                : (over ? RGB_ACCENT2 : (hasActivity ? activeBorder : RGB_EDGE)));
            rounded(graphics, bx, slotY, bx + slotSize, slotY + slotH,
                withAlpha(active ? RGB_ACCENT : (lockedByWhole ? RGB_WHOLE_BG : (over ? RGB_CARD_HI : RGB_CARD)),
                    (active ? 0.20f : 0.90f) * in));
            frame(graphics, bx, slotY, bx + slotSize, slotY + slotH, withAlpha(border, in));
            GuiIcons.drawScaled(graphics, bx + (slotSize - scaledPx) / 2, slotY + (slotH - scaledPx) / 2,
                iconScale, cat.icon, withAlpha(active ? RGB_ACCENT
                    : (lockedByWhole ? RGB_WHOLE
                    : (catRarity == SkinCatalog.Rarity.LEGENDARY ? SkinCatalog.Rarity.LEGENDARY.rgb()
                    : (over ? RGB_TEXT : RGB_DIM))), in));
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
            case FULL_SETS -> shown.hasSkin() || !shown.bare().isEmpty();
            case HEAD, TORSO, BACK, RIGHT_ARM, LEFT_ARM -> slotCovered(shown, cat.slot);
            case COLOURS -> recolourableParts().stream().anyMatch(p -> style.of(p).tint() != VisualStyle.NO_TINT)
                || anySkinTinted(shown);
        };
    }

    private void drawMiniIconBtn(GuiGraphics graphics, int x, int y, int w, int h, YggButton.IconPainter icon,
                                 int id, boolean active, float in, int mouseX, int mouseY) {
        drawMiniScaledIconBtn(graphics, x, y, w, h, icon, 7, id, active, in, mouseX, mouseY);
    }

    private void drawMiniScaledIconBtn(GuiGraphics graphics, int x, int y, int w, int h, YggButton.IconPainter icon,
                                       int iconPx, int id, boolean active, float in, int mouseX, int mouseY) {
        HitRect hit = new HitRect(x, y, w, h, id, "");
        studioHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);
        if (over) hoveredStudioBtn = id;
        int accent = active ? RGB_ACCENT : RGB_ACCENT2;
        rounded(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_CARD, (over ? 0.26f : active ? 0.16f : 0.85f) * in));
        frame(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_EDGE, (over || active ? 0.85f : 0.65f) * in));
        float scale = iconPx > 9 ? (9f / iconPx) : 1.0f;
        int drawn = Math.round(iconPx * scale);
        int ix = x + (w - drawn) / 2;
        int iy = y + (h - drawn) / 2;
        int col = withAlpha(over || active ? RGB_TEXT : RGB_DIM, in);
        if (scale < 0.99f) GuiIcons.drawScaled(graphics, ix, iy, scale, icon, col);
        else icon.paint(graphics, ix, iy, col);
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
        return activeLoadoutDisplayName(effectivePreviewStyle());
    }

    private String activeLoadoutDisplayName(VisualStyle shown) {
        if (shown.isAllBare()) {
            return Component.translatable("gui.yggdrasil_origins.customise.slot_bare").getString();
        }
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
        railClearHits.clear();
        hoveredRailCat = null;
        hoveredRailClear = false;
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
        boolean wholeLocked = isWholeSetLocked(shown);
        for (int i = 0; i < cats.length; i++) {
            Category cat = cats[i];
            HitRect hit = new HitRect(rx, y, rw, rowH, i, cat.name());
            railHits.add(hit);

            boolean active = cat == activeCategory;
            boolean over = hit.contains(mouseX, mouseY);
            if (over) hoveredRailCat = cat;
            boolean modified = isCategoryActiveOrModified(cat);
            boolean lockedByWhole = wholeLocked && cat != Category.FULL_SETS;
            boolean slotLocked = cat.slot != null
                && lockedPreview.containsKey(cat.slot)
                && !effectiveSlotSkin(shown, cat.slot).isEmpty()
                && !ClientClasses.hasSkinSlotUnlocked(effectiveSlotSkin(shown, cat.slot), cat.slot);
            SkinCatalog.Rarity catRarity = categoryEquippedRarity(cat, shown);
            boolean catLeg = catRarity == SkinCatalog.Rarity.LEGENDARY;

            int bg = active ? RGB_ACCENT : (over ? RGB_CARD_HI : (lockedByWhole ? RGB_WHOLE_BG : (catLeg ? 0x1F1810 : RGB_CARD)));
            float bgAlpha = active ? 0.16f : (over ? 0.95f : (lockedByWhole ? 0.65f : 0.80f));
            int border = active ? RGB_ACCENT
                : (slotLocked ? RGB_LOCK : (lockedByWhole ? RGB_WHOLE
                : (catLeg ? SkinCatalog.Rarity.LEGENDARY.rgb() : (over ? RGB_ACCENT2 : RGB_EDGE))));
            rounded(graphics, rx, y, rx + rw, y + rowH, withAlpha(bg, bgAlpha * in));
            frame(graphics, rx, y, rx + rw, y + rowH, withAlpha(border, (active || catLeg ? 0.90f : 0.65f) * in));

            int iconBox = Math.min(20, Math.max(14, rowH - 4));
            int ix = rx + 4;
            int iy = y + (rowH - iconBox) / 2;
            rounded(graphics, ix, iy, ix + iconBox, iy + iconBox,
                withAlpha(active ? 0x222638 : (lockedByWhole ? 0x1E152E : (catLeg ? 0x261B0D : 0x0E1019)), 0.94f * in));
            int iconBorder = active ? RGB_ACCENT
                : (slotLocked ? RGB_LOCK : (lockedByWhole ? RGB_WHOLE
                    : (catRarity != null ? catRarity.rgb()
                    : (modified ? RGB_OK : (over ? RGB_ACCENT2 : RGB_EDGE)))));
            frame(graphics, ix, iy, ix + iconBox, iy + iconBox, withAlpha(iconBorder, 0.80f * in));
            float iconScale = iconBox >= 20 ? 1.0f : Math.max(0.68f, (iconBox - 3) / 16.0f);
            int scaledPx = Math.round(16f * iconScale);
            GuiIcons.drawScaled(graphics, ix + (iconBox - scaledPx) / 2, iy + (iconBox - scaledPx) / 2,
                iconScale, cat.icon, withAlpha(active ? RGB_ACCENT
                    : (lockedByWhole ? RGB_WHOLE
                    : (catLeg ? SkinCatalog.Rarity.LEGENDARY.rgb() : (over ? RGB_TEXT : RGB_DIM))), in));

            // Hover [x] quick-clear button on any modified/equipped slot row (disabled on slots locked by Whole Set)
            boolean showClearBtn = over && modified && !lockedByWhole && rw >= 82;
            int tx = ix + iconBox + 5;
            int rightReserve = showClearBtn ? 16 : (lockedByWhole ? 14 : (active ? 8 : 4));
            String countTag = (!showClearBtn && !lockedByWhole && cat.isSkinGrid() && totalCountFor(cat) > 1)
                ? ownedCountFor(cat) + "/" + totalCountFor(cat)
                : "";
            int countW = !countTag.isEmpty() ? font.width(countTag) + 4 : 0;
            boolean showCount = !countTag.isEmpty() && (rx + rw - rightReserve - tx - countW) >= 34;

            int titleMaxW = Math.max(20, rx + rw - tx - rightReserve - (showCount ? countW : 0));
            String titleStr = trimToWidth(cat.label().getString(), titleMaxW);
            boolean showSub = rowH >= 26;
            int titleY = showSub ? y + (rowH - 19) / 2 : y + (rowH - 8) / 2;
            graphics.drawString(font, titleStr, tx, titleY,
                withAlpha(active ? RGB_ACCENT : (lockedByWhole ? RGB_DIM : RGB_TEXT),
                    (active || over ? 1f : 0.88f) * in),
                false);
            if (showCount) {
                graphics.drawString(font, countTag, rx + rw - rightReserve - font.width(countTag), titleY,
                    withAlpha(RGB_DIM, 0.72f * in), false);
            }

            if (showSub) {
                String sub = lockedByWhole
                    ? Component.translatable("gui.yggdrasil_origins.customise.whole_tag").getString()
                    : categorySubtitle(cat, shown);
                int subColor = slotLocked ? RGB_LOCK
                    : (lockedByWhole ? RGB_WHOLE
                    : (catRarity != null ? catRarity.rgb()
                    : (modified ? RGB_OK : (active ? RGB_ACCENT2 : RGB_DIM))));
                int subMaxW = Math.max(20, rx + rw - tx - rightReserve);
                graphics.drawString(font, trimToWidth(sub, subMaxW), tx, titleY + 11,
                    withAlpha(subColor, 0.88f * in), false);
            }

            if (showClearBtn) {
                int cx0 = rx + rw - 15;
                int cy0 = y + (rowH - 13) / 2;
                HitRect cHit = new HitRect(cx0, cy0, 13, 13, i, cat.name());
                railClearHits.add(cHit);
                boolean overClr = cHit.contains(mouseX, mouseY);
                if (overClr) hoveredRailClear = true;
                rounded(graphics, cx0, cy0, cx0 + 13, cy0 + 13,
                    withAlpha(overClr ? RGB_LOCK : RGB_PANEL, (overClr ? 0.34f : 0.85f) * in));
                frame(graphics, cx0, cy0, cx0 + 13, cy0 + 13,
                    withAlpha(overClr ? RGB_LOCK : RGB_EDGE, 0.85f * in));
                GuiIcons.closeX(graphics, cx0 + 2, cy0 + 2,
                    withAlpha(overClr ? RGB_TEXT : RGB_DIM, in));
            } else if (lockedByWhole) {
                GuiIcons.wholeSet(graphics, rx + rw - 13, y + (rowH - 10) / 2, withAlpha(RGB_WHOLE, 0.85f * in));
            } else if (active) {
                graphics.drawString(font, "▸", rx + rw - 7, y + (rowH - 8) / 2,
                    withAlpha(RGB_ACCENT, in), false);
            } else if (over && rw >= 104) {
                String num = Integer.toString(i + 1);
                graphics.drawString(font, num, rx + rw - 3 - font.width(num), y + (rowH - 8) / 2,
                    withAlpha(RGB_DIM, 0.50f * in), false);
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
                if (shown.isBare(cat.slot)) {
                    yield Component.translatable("gui.yggdrasil_origins.customise.slot_bare").getString();
                }
                String sid = effectiveSlotSkin(shown, cat.slot);
                if (!sid.isEmpty()) yield slotDisplayName(sid);
                int total = totalCountFor(cat);
                yield total > 1
                    ? Component.translatable("gui.yggdrasil_origins.customise.skin_standard").getString()
                    : Component.translatable("gui.yggdrasil_origins.customise.slot_standard_only").getString();
            }
            case COLOURS -> !looks.isEmpty()
                ? Component.translatable("gui.yggdrasil_origins.customise.looks_count", looks.size()).getString()
                : Component.translatable("gui.yggdrasil_origins.customise.palette.subtitle").getString();
        };
    }

    // ---------------------------------------------------------------- Right column (Dota Card Grids & Colours)

    private void renderRightPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        filterHits.clear();
        cardHits.clear();
        scrollHits.clear();
        partTabHits.clear();
        actionHits.clear();
        hoveredSkinCard = null;
        hoveredScrollCard = null;
        hoveredDefaultSwatch = false;

        panel(graphics, gridX, bodyTop, gridW, bodyH, in);
        renderRightTopBar(graphics, in, mouseX, mouseY);
        int divY = bodyTop + (activeCategory.isSkinGrid() ? 44 : 25);
        graphics.fill(gridX + 5, divY, gridX + gridW - 5, divY + 1,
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
        if (activeCategory.isSkinGrid()) {
            // Row 1 right side: Sort toggle (#1..11 <-> Rarity ★) aligned beside YggSearchBox
            String sortLbl = Component.translatable(sortByRarity
                ? "gui.yggdrasil_origins.customise.sort_rarity"
                : "gui.yggdrasil_origins.customise.sort_index").getString();
            int sortW = Math.max(38, font.width(sortLbl) + 10);
            int sortX = gridX + gridW - 8 - sortW;
            int sortAccent = sortByRarity ? SkinCatalog.Rarity.LEGENDARY.rgb() : RGB_DIM;
            drawInlineAction(graphics, sortX, bodyTop + 4, sortW, 18, sortLbl, 13, sortAccent, in, mouseX, mouseY);
            if (mouseX >= sortX && mouseX <= sortX + sortW && mouseY >= bodyTop + 4 && mouseY <= bodyTop + 22) {
                hoveredSortBtn = true;
            }

            // Row 2: Dota-style filter checkboxes + live match count pill when filtered
            int y = bodyTop + 26;
            int rightEdge = gridX + gridW - 8;
            if (canTakeScrolls()) {
                // admins only: the menu of random scrolls, at the end of the filter row
                String menuLbl = Component.translatable("gui.yggdrasil_origins.customise.scroll_menu").getString();
                int menuW = font.width(menuLbl) + 12;
                drawInlineAction(graphics, rightEdge - menuW, y, menuW, 15, menuLbl, 15,
                    scrollMenuOpen ? RGB_TEXT : 0xB48CFF, in, mouseX, mouseY);
                rightEdge -= menuW + 4;
            }
            int total = totalCountFor(activeCategory);
            int shownCount = filteredCardsFor(activeCategory).size();
            boolean showCountPill = hasActiveFilters();
            String countPill = shownCount + "/" + total;
            int pillW = showCountPill ? font.width(countPill) + 8 : 0;
            int filterLimit = rightEdge - (showCountPill ? pillW + 4 : 0);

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
                x = drawFilterCheck(graphics, x, y, glowLbl, filterGlowOnly, 3, RGB_ACCENT, in, mouseX, mouseY) + 6;
            }
            if (showCountPill && rightEdge - pillW > x) {
                int px = rightEdge - pillW;
                rounded(graphics, px, y + 1, px + pillW, y + 14, withAlpha(RGB_CARD, 0.90f * in));
                frame(graphics, px, y + 1, px + pillW, y + 14, withAlpha(RGB_ACCENT2, 0.55f * in));
                graphics.drawString(font, countPill, px + 4, y + 3, withAlpha(RGB_ACCENT2, in), false);
            }
            return;
        }

        // Colours top bar: a tab per worn custom skin and per visible standard part, each with a
        // live swatch dot, plus "colour all"
        int y = bodyTop + 6;
        ensureValidSelectedPart();
        VisualStyle shown = effectivePreviewStyle();
        List<ColourTab> tabs = colourTabs(shown);
        if (!tabs.isEmpty()) {
            for (int i = 0; i < tabs.size(); i++) {
                ColourTab tab = tabs.get(i);
                String lbl = colourTabName(tab).getString();
                int pw = Math.min(102, font.width(lbl) + 20);
                if (x + pw > gridX + gridW - 86) break;
                boolean sel = isSelected(tab);
                HitRect hit = new HitRect(x, y - 1, pw, 16, i, tab.key());
                partTabHits.add(hit);
                boolean over = hit.contains(mouseX, mouseY);
                rounded(graphics, x, y - 1, x + pw, y + 15,
                    withAlpha(sel ? RGB_ACCENT : (over ? RGB_CARD_HI : RGB_CARD), (sel ? 0.20f : 0.88f) * in));
                frame(graphics, x, y - 1, x + pw, y + 15,
                    withAlpha(sel ? RGB_ACCENT : (over ? RGB_ACCENT2 : RGB_EDGE), in));
                // Live 6x6 swatch chip: the chosen colour; a skin in its own colours shows white
                int pTint = colourTabTint(shown, tab);
                int dotRgb = pTint != VisualStyle.NO_TINT ? pTint : (tab.slot() != null ? RGB_TEXT : RGB_DIM);
                graphics.fill(x + 4, y + 4, x + 10, y + 10, withAlpha(dotRgb, in));
                graphics.renderOutline(x + 4, y + 4, 6, 6, withAlpha(0x0A0C14, 0.7f * in));
                graphics.drawString(font, trimToWidth(lbl, pw - 16), x + 13, y + 3,
                    withAlpha(sel ? RGB_ACCENT : RGB_TEXT, in), false);
                x += pw + 4;
            }
        } else {
            graphics.drawString(font, trimToWidth(activeCategory.label().getString(), gridW - 16),
                x, y + 3, withAlpha(RGB_DIM, in), false);
        }

        if (isWholeSetLocked(shown)) return;
        if (tabs.size() > 1) {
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
        VisualStyle currentShown = effectivePreviewStyle();
        String wholeLockId = activeCategory.slot != null ? activeWholeSetId(currentShown) : "";
        int gridTop = contentTop;
        if (!wholeLockId.isEmpty()) {
            gridTop += renderWholeSetLockBanner(graphics, contentLeft, contentTop, viewW,
                wholeLockId, in, mouseX, mouseY) + 5;
        }
        int viewH = Math.max(32, contentBottom - gridTop);

        if (items.isEmpty()) {
            gridScrollMax = 0f;
            Component empty = Component.translatable("gui.yggdrasil_origins.customise.filter.empty");
            int cy = gridTop + viewH / 2 - 14;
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
        if (focusScrollTo != null) {
            for (int i = 0; i < items.size(); i++) {
                SkinCardItem item = items.get(i);
                if (!item.standard() && item.entry() != null && item.entry().id().equals(focusScrollTo)) {
                    float want = (i / cols) * (cardH + cardGap) - (viewH - cardH) / 2f;
                    gridScrollTarget = Mth.clamp(want, 0f, gridScrollMax);
                    break;
                }
            }
            focusScrollTo = null;
        }

        cardStand = PreviewStudio.ensureMannequin(cardStand);
        if (cardStand != null) {
            PreviewStudio.applyPose(cardStand, PreviewStudio.POSE_STAND, 0f);
        }

        float lockDim = wholeLockId.isEmpty() ? 1.0f : 0.48f;
        float effIn = in * lockDim;
        long nowMs = Util.getMillis();
        boolean takeScrolls = canTakeScrolls();
        graphics.enableScissor(contentLeft, gridTop, contentRight, contentBottom);
        for (int i = 0; i < items.size(); i++) {
            SkinCardItem item = items.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = contentLeft + col * (cardW + cardGap);
            int cy = gridTop + row * (cardH + cardGap) - Math.round(gridScroll);
            if (cy + cardH < gridTop || cy > contentBottom) continue;

            boolean unlocked = item.unlockedFor(activeCategory);
            boolean partial = item.partialIn(activeCategory);
            boolean wholeOnly = item.wholeSetOnly();
            boolean equipped = isCardEquipped(activeCategory, item.id());
            boolean partialEquipped = partial && areOwnedPiecesEquipped(item);
            boolean selected = isCardDisplayed(activeCategory, item.id());
            boolean previewing = selected && !equipped;
            SkinCatalog.Rarity itemRarity = item.rarity();
            boolean isLeg = item.legendary();
            int rarityRgb = item.standard() ? RGB_ACCENT : itemRarity.rgb();
            int rarityBgRgb = item.standard() ? 0x111626 : itemRarity.bgRgb();

            HitRect hit = new HitRect(cx, cy, cardW, cardH, i, item.id());
            boolean over = wholeLockId.isEmpty()
                && hit.contains(mouseX, mouseY)
                && mouseY >= gridTop && mouseY <= contentBottom
                && mouseX >= contentLeft && mouseX <= contentRight;
            if (over) hoveredSkinCard = item;
            if (wholeLockId.isEmpty()) cardHits.add(hit);

            float legPulse = isLeg
                ? (0.74f + 0.26f * Mth.sin(((nowMs + i * 210L) % 2400L) / 2400f * (float) Math.PI * 2f))
                : 1.0f;

            int cardBg = selected
                ? (unlocked ? (isLeg ? 0x2B2010 : 0x1D2538) : 0x261E19)
                : (partialEquipped ? 0x142A36
                : (over ? (isLeg ? 0x281F12 : RGB_CARD_HI) : (isLeg ? 0x1D1710 : RGB_CARD)));
            int border = selected ? (unlocked ? (isLeg ? rarityRgb : RGB_ACCENT) : RGB_LOCK)
                : (equipped ? RGB_OK : (partialEquipped ? RGB_PARTIAL
                : (partial ? RGB_PARTIAL : (isLeg ? rarityRgb : (over ? RGB_ACCENT2 : RGB_EDGE)))));
            float borderAlpha = (isLeg && !selected && !equipped) ? (0.78f * legPulse) : 1.0f;
            rounded(graphics, cx, cy, cx + cardW, cy + cardH, withAlpha(cardBg, 0.96f * effIn));
            frame(graphics, cx, cy, cx + cardW, cy + cardH, withAlpha(border, borderAlpha * effIn));

            int stripH = isLeg ? 3 : 2;
            graphics.fill(cx + 2, cy + 1, cx + cardW - 2, cy + 1 + stripH,
                withAlpha(rarityRgb, (isLeg ? 0.98f : 0.88f) * effIn));
            if (isLeg) {
                // Smooth molten-gold traveling shimmer across the top rarity strip
                float sweep = ((nowMs + i * 370L) % 2600L) / 2600f;
                int bandW = Math.max(12, cardW / 4);
                int sx0 = cx + 2 + Math.round((cardW - 4 - bandW) * sweep);
                graphics.fill(sx0, cy + 1, Math.min(cx + cardW - 2, sx0 + bandW), cy + 3,
                    withAlpha(0xFFF3B0, 0.72f * effIn));
            }

            int barH = 18;
            int titleH = 13;
            int vpX0 = cx + 2;
            int vpY0 = cy + 1 + stripH;
            int vpX1 = cx + cardW - 2;
            int vpY1 = cy + cardH - barH - titleH;

            if (vpY1 > vpY0 + 18) {
                int scX0 = Math.max(vpX0, contentLeft);
                int scY0 = Math.max(vpY0, gridTop);
                int scX1 = Math.min(vpX1, contentRight);
                int scY1 = Math.min(vpY1, contentBottom);
                if (scX1 > scX0 && scY1 > scY0) {
                    int vpTopRgb = (unlocked || partial) ? rarityBgRgb : darkenRgb(rarityBgRgb, 0.65f);
                    graphics.fillGradient(vpX0, vpY0, vpX1, vpY1,
                        withAlpha(vpTopRgb, effIn),
                        withAlpha(0x0A0C14, effIn));

                    int midX = (vpX0 + vpX1) / 2;
                    int midY = (vpY0 + vpY1) / 2;
                    int spotR = Math.min((vpX1 - vpX0) / 2 - 2, (vpY1 - vpY0) / 2 - 2);
                    if (spotR > 4) {
                        float spotA = isLeg
                            ? (over ? 0.22f : 0.14f * legPulse)
                            : (unlocked || partial ? (over ? 0.15f : 0.09f) : 0.06f);
                        rounded(graphics, midX - spotR, midY - spotR, midX + spotR, midY + spotR,
                            withAlpha(rarityRgb, spotA * effIn));
                    }

                    CustomVisualModels.CustomPart cardPart = item.standard()
                        ? null : CustomVisualModels.INSTANCE.get(item.id());

                    if (cardStand != null) {
                        graphics.enableScissor(scX0, scY0, scX1, scY1);
                        int baseMini = Math.max(15, Math.min((vpX1 - vpX0) * 38 / 100, (vpY1 - vpY0) * 47 / 100));
                        int miniSize = over ? Math.round(baseMini * 1.07f) : baseMini;
                        int footY = vpY0 + (int) ((vpY1 - vpY0) * 0.92f);

                        VisualStyle cardStyle;
                        if (item.bare()) {
                            cardStyle = activeCategory == Category.FULL_SETS
                                ? style.withAllBare() : style.withSkin("").withBare(activeCategory.slot);
                        } else if (item.standard()) {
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
                            String key = activeCategory.key + ":" + (item.bare() ? "__bare__"
                                : item.standard() ? "__std__" : item.id());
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
                            ClientVisuals.previewStyle(null);
                        }
                        graphics.disableScissor();
                    }
                }

                String cornerTag = item.bare() ? "✕" : item.standard() ? "★" : ("◆ #" + item.entry().index());
                graphics.drawString(font, cornerTag, vpX0 + 3, vpY0 + 3,
                    withAlpha(rarityRgb, 0.96f * effIn), false);

                // Per-zone ownership pips on mixable Full Set cards (green=worn, zone hue=owned, outlined=locked)
                if (!item.standard() && activeCategory == Category.FULL_SETS && !wholeOnly) {
                    EnumSet<CosmeticSlot> ownedSet = ClientClasses.ownedSlotsForSkin(item.id());
                    int dx = vpX0 + 3;
                    int dy = vpY0 + 13;
                    for (CosmeticSlot slot : item.entry().slots()) {
                        boolean hasSlot = ownedSet.contains(slot);
                        boolean worn = item.id().equals(effectiveSlotSkin(currentShown, slot));
                        if (worn) {
                            graphics.fill(dx, dy, dx + 4, dy + 4, withAlpha(RGB_OK, effIn));
                        } else if (hasSlot) {
                            graphics.fill(dx, dy, dx + 4, dy + 4, withAlpha(zoneDotRgb(slot), 0.92f * effIn));
                        } else {
                            graphics.fill(dx, dy, dx + 4, dy + 4, withAlpha(0x161926, 0.9f * effIn));
                            graphics.renderOutline(dx, dy, 4, 4, withAlpha(0x4E5570, 0.85f * effIn));
                        }
                        dx += 6;
                    }
                }

                // Top-right icons: Legendary Crown, Whole-Only Crest, Glow Sparkle
                int topRightX = vpX1 - 2;
                if (isLeg) {
                    topRightX -= 11;
                    GuiIcons.rarityCrown(graphics, topRightX, vpY0 + 2, withAlpha(rarityRgb, legPulse * effIn));
                    topRightX -= 2;
                }
                if (wholeOnly) {
                    topRightX -= 10;
                    GuiIcons.wholeSet(graphics, topRightX, vpY0 + 2, withAlpha(RGB_WHOLE, 0.96f * effIn));
                    topRightX -= 2;
                }
                if (item.glow()) {
                    float sp = 0.72f + 0.28f * Mth.sin((nowMs % 2000L) / 2000f * (float) Math.PI * 2f);
                    topRightX -= 10;
                    GuiIcons.sparkle(graphics, topRightX, vpY0 + 2, withAlpha(RGB_ACCENT, sp * effIn));
                }

                // Bottom-left rarity micro-pill + bottom-right Whole-Only or Partial (2/4) micro-pill
                if (!item.standard() && (vpY1 - vpY0) >= 48) {
                    int rightUsedX = vpX1 - 3;
                    if (wholeOnly) {
                        String wLbl = Component.translatable("gui.yggdrasil_origins.customise.whole_tag").getString();
                        String wClip = trimToWidth(wLbl, Math.max(22, (vpX1 - vpX0) / 2));
                        int ww = font.width(wClip) + 6;
                        int wx0 = vpX1 - 3 - ww;
                        int wy0 = vpY1 - 12;
                        rounded(graphics, wx0, wy0, wx0 + ww, wy0 + 10, withAlpha(RGB_WHOLE_BG, 0.90f * effIn));
                        frame(graphics, wx0, wy0, wx0 + ww, wy0 + 10, withAlpha(RGB_WHOLE, 0.85f * effIn));
                        graphics.drawString(font, wClip, wx0 + 3, wy0 + 1, withAlpha(RGB_WHOLE, effIn), false);
                        rightUsedX = wx0 - 3;
                    } else if (partial) {
                        String pLbl = item.ownedPieces() + "/" + item.totalPieces();
                        int pw = font.width(pLbl) + 6;
                        int px0 = vpX1 - 3 - pw;
                        int py0 = vpY1 - 12;
                        rounded(graphics, px0, py0, px0 + pw, py0 + 10, withAlpha(RGB_PARTIAL_BG, 0.92f * effIn));
                        frame(graphics, px0, py0, px0 + pw, py0 + 10, withAlpha(RGB_PARTIAL, 0.88f * effIn));
                        graphics.drawString(font, pLbl, px0 + 3, py0 + 1, withAlpha(RGB_PARTIAL, effIn), false);
                        rightUsedX = px0 - 3;
                    }

                    if (itemRarity.tier() >= SkinCatalog.Rarity.RARE.tier() && rightUsedX - (vpX0 + 3) >= 28) {
                        String rLbl = Component.translatable(itemRarity.translationKey()).getString();
                        String rClip = trimToWidth(rLbl, Math.max(20, rightUsedX - (vpX0 + 3) - 6));
                        int rw = font.width(rClip) + 6;
                        int rx0 = vpX0 + 3;
                        int ry0 = vpY1 - 12;
                        rounded(graphics, rx0, ry0, rx0 + rw, ry0 + 10, withAlpha(0x0B0D16, 0.80f * effIn));
                        frame(graphics, rx0, ry0, rx0 + rw, ry0 + 10, withAlpha(rarityRgb, (isLeg ? 0.82f : 0.50f) * effIn));
                        graphics.drawString(font, rClip, rx0 + 3, ry0 + 1, withAlpha(rarityRgb, 0.96f * effIn), false);
                    }
                }
            }

            String nameStr = trimToWidth(item.title(activeCategory).getString(), cardW - 8);
            int nameY = cy + cardH - barH - titleH + 2;
            int nameRgb = selected ? RGB_ACCENT
                : (isLeg ? rarityRgb : (unlocked || partial ? RGB_TEXT : RGB_DIM));
            graphics.drawString(font, nameStr, cx + (cardW - font.width(nameStr)) / 2, nameY,
                withAlpha(nameRgb, effIn), false);

            boolean scrollButton = takeScrolls && !item.standard() && !item.bare();
            int bx0 = cx + 2;
            int by0 = cy + cardH - barH - 2;
            int bx1 = cx + cardW - 2 - (scrollButton ? SCROLL_BUTTON_W + 1 : 0);
            int by1 = cy + cardH - 2;
            if (scrollButton) {
                int sx0 = bx1 + 1;
                int sx1 = cx + cardW - 2;
                HitRect scrollHit = new HitRect(sx0, by0, sx1 - sx0, by1 - by0, i, item.id());
                boolean overScroll = over && scrollHit.contains(mouseX, mouseY);
                if (wholeLockId.isEmpty()) scrollHits.add(scrollHit);
                if (overScroll) hoveredScrollCard = item;
                graphics.fill(sx0, by0, sx1, by1, withAlpha(overScroll ? 0x3C2C66 : 0x241B40, 0.95f * effIn));
                graphics.fill(sx0, by0, sx1, by0 + 1, withAlpha(0xB48CFF, (overScroll ? 1.0f : 0.7f) * effIn));
                if (effIn > 0.5f) {
                    graphics.renderItem(SCROLL_ICON, sx0 + (sx1 - sx0 - 16) / 2, by0 + (by1 - by0 - 16) / 2);
                }
            }
            if (equipped) {
                graphics.fill(bx0, by0, bx1, by1, withAlpha(RGB_OK_BG, 0.95f * effIn));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_OK, 0.75f * effIn));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_equipped").getString();
                int totalW = 14 + font.width(lbl);
                int lx = bx0 + (bx1 - bx0 - totalW) / 2;
                GuiIcons.check(graphics, lx, by0 + (barH - 11) / 2, withAlpha(RGB_OK, effIn));
                graphics.drawString(font, lbl, lx + 14, by0 + (barH - 8) / 2, withAlpha(RGB_OK, effIn), false);
            } else if (unlocked) {
                int fill = over ? 0x266B4F : 0x1D533D;
                graphics.fill(bx0, by0, bx1, by1, withAlpha(fill, 0.95f * effIn));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_OK, 0.85f * effIn));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_equip").getString();
                graphics.drawString(font, lbl, bx0 + (bx1 - bx0 - font.width(lbl)) / 2, by0 + (barH - 8) / 2,
                    withAlpha(RGB_TEXT, effIn), false);
            } else if (previewing) {
                graphics.fill(bx0, by0, bx1, by1, withAlpha(0x473318, 0.95f * effIn));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_ACCENT, 0.9f * effIn));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_preview").getString();
                graphics.drawString(font, lbl, bx0 + (bx1 - bx0 - font.width(lbl)) / 2, by0 + (barH - 8) / 2,
                    withAlpha(RGB_ACCENT, effIn), false);
            } else if (partial) {
                int fill = partialEquipped ? 0x18424D : (over ? 0x21586E : RGB_PARTIAL_BG);
                graphics.fill(bx0, by0, bx1, by1, withAlpha(fill, 0.95f * effIn));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(partialEquipped ? RGB_OK : RGB_PARTIAL, 0.88f * effIn));
                String lbl = Component.translatable(partialEquipped
                        ? "gui.yggdrasil_origins.customise.action_partial_equipped"
                        : "gui.yggdrasil_origins.customise.action_equip_owned",
                    item.ownedPieces(), item.totalPieces()).getString();
                lbl = trimToWidth(lbl, bx1 - bx0 - 6);
                graphics.drawString(font, lbl, bx0 + (bx1 - bx0 - font.width(lbl)) / 2, by0 + (barH - 8) / 2,
                    withAlpha(partialEquipped ? RGB_OK : RGB_TEXT, effIn), false);
            } else {
                graphics.fill(bx0, by0, bx1, by1, withAlpha(over ? 0x31251B : RGB_LOCK_BG, 0.92f * effIn));
                graphics.fill(bx0, by0, bx1, by0 + 1, withAlpha(RGB_LOCK, 0.45f * effIn));
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.action_locked").getString();
                int totalW = 14 + font.width(lbl);
                int lx = bx0 + (bx1 - bx0 - totalW) / 2;
                GuiIcons.lock(graphics, lx, by0 + (barH - 12) / 2, withAlpha(RGB_LOCK, 0.92f * effIn));
                graphics.drawString(font, lbl, lx + 14, by0 + (barH - 8) / 2, withAlpha(RGB_LOCK, 0.92f * effIn), false);
            }
        }

        if (emptySlotNote) {
            int ny = gridTop + rows * (cardH + cardGap) - Math.round(gridScroll) + 4;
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

    /** Draws a prominent notice banner when an indivisible Whole-Only set locks individual slots or colours. */
    private int renderWholeSetLockBanner(GuiGraphics graphics, int x, int y, int w,
                                         String wholeId, float in, int mouseX, int mouseY) {
        String setName = slotDisplayName(wholeId);
        Component desc = Component.translatable("gui.yggdrasil_origins.customise.whole_active_desc", setName);
        String btnLbl = Component.translatable("gui.yggdrasil_origins.customise.unequip_whole").getString();
        int btnW = Math.min(w - 14, font.width(btnLbl) + 14);
        int textW = Math.max(60, w - 24);
        List<FormattedCharSequence> lines = font.split(desc, textW);
        int h = 18 + lines.size() * 10 + 22;

        rounded(graphics, x, y, x + w, y + h, withAlpha(RGB_WHOLE_BG, 0.96f * in));
        frame(graphics, x, y, x + w, y + h, withAlpha(RGB_WHOLE, 0.85f * in));
        GuiIcons.wholeSet(graphics, x + 6, y + 5, withAlpha(RGB_WHOLE, in));
        Component head = Component.translatable("gui.yggdrasil_origins.customise.whole_active_title");
        graphics.drawString(font, trimToWidth(head.getString(), w - 24), x + 20, y + 6,
            withAlpha(RGB_WHOLE, in), true);
        int ly = y + 18;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, x + 7, ly, withAlpha(RGB_DIM, in), false);
            ly += 10;
        }
        drawInlineAction(graphics, x + 7, ly + 3, btnW, 16, btnLbl, 14, RGB_WHOLE, in, mouseX, mouseY);
        return h;
    }

    // ---------------------------------------------------------------- COLOURS Panel (Tint-only Presets + Palette)

    private void renderColoursPanel(GuiGraphics graphics, float in, int mouseX, int mouseY) {
        gridScrollMax = 0f;
        // drawn again below only when the selected tab can take a colour
        if (!picker.dragging()) picker.hide();
        defaultSwatchX = -1000;
        defaultSwatchY = -1000;
        int x = contentLeft + 2;
        int w = contentRight - contentLeft - 4;
        int y = contentTop;
        VisualStyle shown = effectivePreviewStyle();
        String wholeLockId = activeWholeSetId(shown);
        if (!wholeLockId.isEmpty()) {
            renderWholeSetLockBanner(graphics, x, y, w, wholeLockId, in, mouseX, mouseY);
            return;
        }
        boolean anyUncovered = hasAnyUncoveredRecolourable(shown);

        // Colour-only presets row (ONLY tints uncovered standard parts — never alters shapes or custom skins!)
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
                boolean active = anyUncovered && wearingLook(look);
                HitRect hit = new HitRect(cx, y, cw, ch, 40 + i, look.id());
                if (anyUncovered) actionHits.add(hit);
                boolean over = anyUncovered && hit.contains(mouseX, mouseY);
                int swatchRgb = look.tint() == VisualStyle.NO_TINT ? RGB_ACCENT : look.tint();
                float dimMul = anyUncovered ? 1.0f : 0.45f;

                rounded(graphics, cx, y, cx + cw, y + ch,
                    withAlpha(active ? RGB_LOOKS : (over ? RGB_CARD_HI : RGB_CARD), (active ? 0.18f : 0.92f) * dimMul * in));
                frame(graphics, cx, y, cx + cw, y + ch,
                    withAlpha(active ? RGB_LOOKS : (over ? RGB_ACCENT2 : RGB_EDGE), dimMul * in));
                graphics.fill(cx + 2, y + 2, cx + cw - 2, y + 6, withAlpha(swatchRgb, dimMul * in));

                String lName = Component.translatable("look.yggdrasil_origins." + look.id()).getString();
                String trimmed = trimToWidth(lName, cw - 8);
                graphics.drawString(font, trimmed, cx + (cw - font.width(trimmed)) / 2, y + 11,
                    withAlpha(active ? RGB_ACCENT : (anyUncovered ? RGB_TEXT : RGB_DIM), dimMul * in), false);
                if (active) {
                    String eq = Component.translatable("gui.yggdrasil_origins.customise.action_equipped").getString();
                    graphics.drawString(font, trimToWidth(eq, cw - 6),
                        cx + (cw - font.width(trimToWidth(eq, cw - 6))) / 2, y + 21,
                        withAlpha(RGB_OK, in), false);
                }
            }
            y += ch + 9;
        }

        ensureValidSelectedPart();
        VisualPart part = selectedPart;
        if (selectedSkinSlot != null) {
            // which skin is painted, and how: its pattern and shading stay, the hue changes
            String worn = effectiveSlotSkin(shown, selectedSkinSlot);
            if (worn.isEmpty() && selectedSkinSlot.isArm()) worn = effectiveSlotSkin(shown, CosmeticSlot.LEFT_ARM);
            String skinId = worn;
            Component name = SkinCatalog.byId(skinId)
                .<Component>map(entry -> Component.translatable(entry.translationKey()))
                .orElse(Component.literal(skinId));
            List<FormattedCharSequence> lines = font.split(
                Component.translatable("gui.yggdrasil_origins.customise.skin_colour_hint", name), w);
            for (int i = 0; i < lines.size() && i < 2; i++) {
                graphics.drawString(font, lines.get(i), x, y, withAlpha(RGB_DIM, in), false);
                y += 10;
            }
            y += 4;
        } else if (part == null || !part.recolourable()) {
            Component msg = Component.translatable("gui.yggdrasil_origins.colour.nothing");
            graphics.drawString(font, msg, x, y + 6, withAlpha(RGB_DIM, in), false);
            return;
        } else if (isPartOverriddenByCustom(shown, part)) {
            Component notice = Component.translatable("gui.yggdrasil_origins.customise.skin_active_notice");
            List<FormattedCharSequence> lines = font.split(notice, w - 14);
            int cardH = Math.max(46, lines.size() * 10 + 32);
            rounded(graphics, x, y, x + w, y + cardH, withAlpha(RGB_CARD, 0.92f * in));
            frame(graphics, x, y, x + w, y + cardH, withAlpha(RGB_ACCENT, 0.65f * in));
            int ny = y + 7;
            for (FormattedCharSequence line : lines) {
                graphics.drawString(font, line, x + 7, ny, withAlpha(RGB_DIM, in), false);
                ny += 10;
            }
            String swLbl = Component.translatable("gui.yggdrasil_origins.customise.switch_to_standard").getString();
            int swW = Math.min(w - 14, font.width(swLbl) + 16);
            drawInlineAction(graphics, x + 7, ny + 4, swW, 17, swLbl, 11, RGB_ACCENT, in, mouseX, mouseY);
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
        // "no colour", then the colour worn now and its code, then the sliders
        int tint = selectedTint();
        int s = swatchSize - 2;
        defaultSwatchX = x;
        defaultSwatchY = y;
        drawSwatch(graphics, x, y, VisualStyle.NO_TINT, in, mouseX, mouseY);
        int chipX = x + swatchSize + 3;
        int chipW = s * 2;
        graphics.fill(chipX, y, chipX + chipW, y + s,
            withAlpha(tint == VisualStyle.NO_TINT ? RGB_CARD : tint, in));
        graphics.renderOutline(chipX - 1, y - 1, chipW + 2, s + 2, withAlpha(RGB_EDGE, in));
        String code = tint == VisualStyle.NO_TINT
            ? Component.translatable(selectedSkinSlot != null
                ? "gui.yggdrasil_origins.customise.swatch_skin_default_tip"
                : "gui.yggdrasil_origins.customise.swatch_default_tip").getString()
            : String.format(Locale.ROOT, "#%06X", tint);
        int codeX = chipX + chipW + 6;
        graphics.drawString(font, trimToWidth(code, x + w - codeX), codeX, y + (s - 8) / 2 + 1,
            withAlpha(tint == VisualStyle.NO_TINT ? RGB_DIM : RGB_TEXT, in), false);
        y += swatchSize + 4;
        picker.follow(tint);
        picker.render(graphics, font, x, y, w, contentBottom, in, RGB_DIM, mouseX, mouseY);
    }

    private void drawSwatch(GuiGraphics graphics, int x, int y, int colour, float in, int mouseX, int mouseY) {
        int s = swatchSize - 2;
        boolean chosen = selectedTint() == colour;
        boolean over = mouseX >= x && mouseX <= x + s && mouseY >= y && mouseY <= y + s;
        if (colour == VisualStyle.NO_TINT) {
            if (over) hoveredDefaultSwatch = true;
            graphics.fill(x, y, x + s, y + s, withAlpha(chosen ? RGB_ACCENT : 0x2A2E3C, in));
            graphics.drawString(font, "×", x + (s - font.width("×")) / 2, y + (s - 8) / 2,
                withAlpha(chosen ? RGB_PANEL : RGB_TEXT, in), false);
        } else {
            graphics.fill(x, y, x + s, y + s, withAlpha(colour, in));
        }
        if (chosen) {
            graphics.renderOutline(x - 1, y - 1, s + 2, s + 2, withAlpha(RGB_ACCENT, in));
        } else if (over) {
            graphics.renderOutline(x - 1, y - 1, s + 2, s + 2, withAlpha(RGB_TEXT, 0.85f * in));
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

    /** The grant of the scroll an admin takes from {@code skinId}'s card in the open category. */
    private String scrollGrantFor(String skinId) {
        return SkinGrant.forWardrobe(skinId, activeCategory == Category.FULL_SETS ? null : activeCategory.slot);
    }

    /** Whether the take-a-scroll buttons show: to an admin, on a server that takes the request. */
    private static boolean canTakeScrolls() {
        return ClientClasses.isAdmin() && ClientPlayNetworking.canSend(YggPackets.TakeScroll.TYPE);
    }

    /** A random piece of {@code skinId} where it comes in pieces, otherwise the card's own scroll. */
    private String randomScrollGrantFor(String skinId) {
        String piece = SkinGrant.randomPieceOf(skinId);
        return piece != null ? piece : scrollGrantFor(skinId);
    }

    /** Admins only: asks the server for a scroll that gives {@code grant}; the server checks both. */
    private void takeGrant(String grant) {
        if (!canTakeScrolls() || grant == null || grant.isBlank()) return;
        ClientPlayNetworking.send(new YggPackets.TakeScroll(grant));
        UiSounds.confirm();
    }

    private boolean inScrollMenu(double mouseX, double mouseY) {
        return mouseX >= scrollMenuBox[0] && mouseX <= scrollMenuBox[2]
            && mouseY >= scrollMenuBox[1] && mouseY <= scrollMenuBox[3];
    }

    /** "Elf", "Any origin", "Legendary", "Epic": what a row of random scrolls is about. */
    private Component scopeName(String scope) {
        if (scope.isEmpty()) return Component.translatable("gui.yggdrasil_origins.customise.scroll_menu.any_origin");
        if (scope.equals(SkinCatalog.originPathOf(originPath))) return originName();
        for (SkinCatalog.Rarity rarity : SkinCatalog.Rarity.values()) {
            if (rarity.key().equals(scope)) return Component.translatable(rarity.translationKey());
        }
        return Component.translatable("origin.yggdrasil_origins." + scope + ".name");
    }

    private int scopeRgb(String scope) {
        for (SkinCatalog.Rarity rarity : SkinCatalog.Rarity.values()) {
            if (rarity.key().equals(scope)) return rarity.rgb();
        }
        return scope.isEmpty() ? RGB_TEXT : RGB_ACCENT;
    }

    /**
     * Admins only: the menu of random scrolls under its button. A row per scope (this origin, any
     * origin, Legendary, each rarity) with a random whole skin and a random piece to take.
     */
    private void renderScrollMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        scrollMenuHits.clear();
        hoveredMenuGrant = null;
        if (!scrollMenuOpen) return;
        if (!activeCategory.isSkinGrid() || !canTakeScrolls()) {
            scrollMenuOpen = false;
            return;
        }
        List<String> scopes = SkinGrant.randomScopes(originPath);
        Component title = Component.translatable("gui.yggdrasil_origins.customise.scroll_menu.title");
        Component skinLbl = Component.translatable("gui.yggdrasil_origins.customise.scroll_menu.skin");
        Component pieceLbl = Component.translatable("gui.yggdrasil_origins.customise.scroll_menu.piece");
        int btnW = Math.max(font.width(skinLbl), font.width(pieceLbl)) + 12;
        int labelW = 0;
        for (String scope : scopes) labelW = Math.max(labelW, font.width(scopeName(scope)));
        int pad = 6;
        int rowH = 16;
        int w = Math.max(font.width(title), labelW + 8 + btnW * 2 + 4) + pad * 2;
        int h = pad + 13 + scopes.size() * rowH + pad - 2;
        int x1 = gridX + gridW - 8;
        int x0 = x1 - w;
        int y0 = bodyTop + 43;
        int y1 = y0 + h;
        scrollMenuBox[0] = x0;
        scrollMenuBox[1] = y0;
        scrollMenuBox[2] = x1;
        scrollMenuBox[3] = y1;

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 300.0F);
        rounded(graphics, x0, y0, x1, y1, withAlpha(0x110E1C, 0.97f));
        frame(graphics, x0, y0, x1, y1, withAlpha(0xB48CFF, 0.85f));
        graphics.drawString(font, title, x0 + pad, y0 + pad, withAlpha(0xB48CFF, 1.0f), false);
        int y = y0 + pad + 13;
        for (int r = 0; r < scopes.size(); r++) {
            String scope = scopes.get(r);
            graphics.drawString(font, scopeName(scope), x0 + pad, y + 3, withAlpha(scopeRgb(scope), 1.0f), false);
            int bx = x1 - pad - btnW * 2 - 4;
            for (int c = 0; c < 2; c++) {
                String grant = SkinGrant.randomGrant(scope, c == 1);
                HitRect hit = new HitRect(bx, y, btnW, rowH - 2, r * 2 + c, grant);
                scrollMenuHits.add(hit);
                boolean over = hit.contains(mouseX, mouseY);
                if (over) hoveredMenuGrant = grant;
                rounded(graphics, bx, y, bx + btnW, y + rowH - 2, withAlpha(over ? 0x3C2C66 : 0x241B40, 0.95f));
                frame(graphics, bx, y, bx + btnW, y + rowH - 2, withAlpha(0xB48CFF, over ? 1.0f : 0.45f));
                Component lbl = c == 0 ? skinLbl : pieceLbl;
                graphics.drawString(font, lbl, bx + (btnW - font.width(lbl)) / 2, y + 3,
                    withAlpha(over ? RGB_TEXT : 0xD9C8FF, 1.0f), false);
                bx += btnW + 4;
            }
            y += rowH;
        }
        graphics.pose().popPose();
    }

    private void renderTakeScrollTooltip(GuiGraphics graphics, SkinCardItem item, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("gui.yggdrasil_origins.customise.take_scroll")
            .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        lines.add(Component.translatable("gui.yggdrasil_origins.customise.take_scroll_left",
                YggItems.skinScroll(scrollGrantFor(item.id())).getHoverName())
            .withStyle(ChatFormatting.WHITE));
        String randomPiece = SkinGrant.randomPieceOf(item.id());
        if (randomPiece != null) {
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.take_scroll_right",
                    YggItems.skinScroll(randomPiece).getHoverName())
                .withStyle(ChatFormatting.WHITE));
        }
        lines.add(Component.translatable("gui.yggdrasil_origins.customise.take_scroll_tip")
            .withStyle(ChatFormatting.GRAY));
        List<FormattedCharSequence> wrapped = new ArrayList<>();
        for (Component line : lines) wrapped.addAll(font.split(line, 220));
        graphics.renderTooltip(font, wrapped, mouseX, mouseY);
    }

    private void renderSkinCardTooltip(GuiGraphics graphics, SkinCardItem item, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>();
        if (item.bare()) {
            lines.add(item.title(activeCategory).copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            lines.add(Component.translatable(activeCategory == Category.FULL_SETS
                    ? "gui.yggdrasil_origins.customise.skin_bare_all_tip"
                    : "gui.yggdrasil_origins.customise.slot_bare_tip")
                .withStyle(ChatFormatting.GRAY));
        } else if (item.standard()) {
            lines.add(Component.translatable("gui.yggdrasil_origins.customise.skin_standard")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            lines.add(Component.translatable(activeCategory == Category.FULL_SETS
                    ? "gui.yggdrasil_origins.customise.skin_standard_tip"
                    : "gui.yggdrasil_origins.customise.slot_standard_tip")
                .withStyle(ChatFormatting.GRAY));
        } else {
            SkinCatalog.Entry entry = item.entry();
            SkinCatalog.Rarity rarity = entry.rarity();
            boolean unlocked = item.unlockedFor(activeCategory);
            boolean partial = item.partialIn(activeCategory);
            boolean wholeOnly = item.wholeSetOnly();
            lines.add(Component.literal("#" + entry.index() + " ")
                .append(Component.translatable(entry.translationKey()))
                .withStyle(rarity.chatColor(), ChatFormatting.BOLD));
            lines.add(Component.literal("★ ")
                .append(Component.translatable(rarity.translationKey()))
                .withStyle(rarity.isLegendary()
                    ? new ChatFormatting[]{ChatFormatting.GOLD, ChatFormatting.BOLD}
                    : new ChatFormatting[]{rarity.chatColor()}));
            if (wholeOnly) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_whole_only")
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            if (unlocked) {
                lines.add(Component.translatable(activeCategory == Category.FULL_SETS
                        ? (wholeOnly ? "gui.yggdrasil_origins.customise.tip_whole_equip"
                                     : "gui.yggdrasil_origins.customise.tip_unlocked")
                        : "gui.yggdrasil_origins.customise.tip_slot_equip")
                    .withStyle(ChatFormatting.GREEN));
            } else if (partial) {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_partial_progress",
                        item.ownedPieces(), item.totalPieces())
                    .withStyle(ChatFormatting.AQUA));
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_partial_controls")
                    .withStyle(ChatFormatting.GRAY));
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_unlock_piece_cmd",
                        originPath, entry.index())
                    .withStyle(ChatFormatting.DARK_GRAY));
            } else {
                lines.add(Component.translatable("gui.yggdrasil_origins.customise.tip_locked")
                    .withStyle(ChatFormatting.GOLD));
                lines.add(Component.translatable(wholeOnly
                        ? "gui.yggdrasil_origins.customise.tip_unlock_cmd"
                        : "gui.yggdrasil_origins.customise.tip_unlock_piece_cmd",
                        originPath, entry.index())
                    .withStyle(ChatFormatting.DARK_GRAY));
            }
            if (!entry.slots().isEmpty()) {
                EnumSet<CosmeticSlot> ownedSet = ClientClasses.ownedSlotsForSkin(entry.id());
                MutableComponent zonesLine = Component.translatable("gui.yggdrasil_origins.customise.tip_zones_label")
                    .withStyle(ChatFormatting.GRAY);
                boolean first = true;
                for (CosmeticSlot slot : entry.slots()) {
                    if (!first) zonesLine.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
                    first = false;
                    boolean hasSlot = ownedSet.contains(slot);
                    zonesLine.append(Component.literal(hasSlot ? "✓ " : "🔒 ")
                        .append(Component.translatable(zoneTranslationKey(slot)))
                        .withStyle(hasSlot ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
                }
                lines.add(zonesLine);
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
        if (skinSearch != null && skinSearch.isFocused()
                && !(mouseX >= gridX + 8 && mouseX <= gridX + gridW - 8
                    && mouseY >= bodyTop + 3 && mouseY <= bodyTop + 23)) {
            skinSearch.setFocused(false);
            if (getFocused() == skinSearch) setFocused(null);
        }
        if (scrollMenuOpen) {
            if (inScrollMenu(mouseX, mouseY)) {
                if (button == 0) {
                    for (HitRect hit : scrollMenuHits) {
                        if (hit.contains(mouseX, mouseY)) {
                            takeGrant(hit.payload());
                            break;
                        }
                    }
                }
                return true;
            }
            // a click anywhere else (its own button included) only closes the menu
            scrollMenuOpen = false;
            return true;
        }
        if (button == 1 && activeCategory.isSkinGrid()
                && mouseX >= contentLeft && mouseX <= contentRight
                && mouseY >= contentTop && mouseY <= contentBottom) {
            for (HitRect hit : scrollHits) {
                if (hit.contains(mouseX, mouseY)) {
                    takeGrant(randomScrollGrantFor(hit.payload()));
                    return true;
                }
            }
        }
        if (button == 1) {
            if (inStage(mouseX, mouseY)) {
                resetCamera();
                return true;
            }
            // Right-click a Full Set card to preview the complete set in the 3D dressing room (handy for partial sets!)
            if (activeCategory == Category.FULL_SETS
                    && mouseX >= contentLeft && mouseX <= contentRight
                    && mouseY >= contentTop && mouseY <= contentBottom) {
                for (HitRect hit : cardHits) {
                    if (hit.contains(mouseX, mouseY) && hit.payload() != null && !hit.payload().isEmpty()) {
                        if (ClientClasses.hasSkinUnlocked(hit.payload())) {
                            selectCard(Category.FULL_SETS, hit.payload());
                        } else {
                            previewFullSet(hit.payload());
                        }
                        return true;
                    }
                }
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
                        case 7 -> { compareSaved = !compareSaved; UiSounds.tab(); }
                        case 8 -> cycleArmourPreview();
                        default -> { }
                    }
                    return true;
                }
            }
            for (HitRect hit : railClearHits) {
                if (hit.contains(mouseX, mouseY)) {
                    clearCategorySlot(Category.valueOf(hit.payload()));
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
                    String key = hit.payload();
                    if (key.startsWith(SKIN_TAB_PREFIX)) {
                        CosmeticSlot slot = CosmeticSlot.parse(key.substring(SKIN_TAB_PREFIX.length()));
                        if (slot != null && slot != selectedSkinSlot) {
                            selectedSkinSlot = slot;
                            glideCameraTo(defaultYawForSlot(slot));
                            UiSounds.tab();
                            relayout = true;
                        }
                        return true;
                    }
                    VisualPart clicked = VisualPart.of(key);
                    if (clicked != null && (clicked != selectedPart || selectedSkinSlot != null)) {
                        selectedSkinSlot = null;
                        selectedPart = clicked;
                        glideCameraTo(defaultYawForSlot(clicked.cosmeticSlot()));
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
                for (HitRect hit : scrollHits) {
                    if (hit.contains(mouseX, mouseY)) {
                        takeGrant(scrollGrantFor(hit.payload()));
                        return true;
                    }
                }
                for (HitRect hit : cardHits) {
                    if (hit.contains(mouseX, mouseY)) {
                        selectCard(activeCategory, hit.payload());
                        return true;
                    }
                }
            }
            if (activeCategory == Category.COLOURS
                    && (selectedSkinSlot != null
                        || selectedPart != null && !isPartOverriddenByCustom(effectivePreviewStyle(), selectedPart))
                    && !isWholeSetLocked(effectivePreviewStyle())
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
            // the showcase arrows sit on the stage: they take the click before it turns the model
            if (overShowcaseArrow(mouseX, mouseY)) return dispatchWidgetMouseClicked(mouseX, mouseY, button);
            if (inStage(mouseX, mouseY)) {
                long now = Util.getMillis();
                if (now - lastStageClickAt <= 280L) {
                    lastStageClickAt = 0L;
                    resetCamera();
                    return true;
                }
                lastStageClickAt = now;
                draggingStage = true;
                return true;
            }
        }
        return dispatchWidgetMouseClicked(mouseX, mouseY, button);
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
            searchQuery = "";
            if (skinSearch != null) skinSearch.setValue("");
            gridScroll = 0f;
            gridScrollTarget = 0f;
            UiSounds.resetSlot();
        } else if (id == 13) {
            sortByRarity = !sortByRarity;
            gridScroll = 0f;
            gridScrollTarget = 0f;
            UiSounds.tab();
            relayout = true;
        } else if (id == 14) {
            unequipWholeSet();
        } else if (id == 15) {
            scrollMenuOpen = !scrollMenuOpen;
            UiSounds.tab();
        } else if (id >= 40 && id < 50) {
            int idx = id - 40;
            if (idx >= 0 && idx < looks.size()) applyLook(looks.get(idx));
        }
    }

    private boolean clickedSwatch(double mouseX, double mouseY) {
        if (selectedSkinSlot == null && (selectedPart == null || !selectedPart.recolourable())) return false;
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
        if (mouseX >= defaultSwatchX && mouseX <= defaultSwatchX + s
                && mouseY >= defaultSwatchY && mouseY <= defaultSwatchY + s) {
            paintSelectedPart(VisualStyle.NO_TINT);
            return true;
        }
        if (picker.press(mouseX, mouseY)) {
            // one undo step and one click for the whole pull; the drag repaints without either
            paintSelectedPart(picker.rgb());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && picker.dragging()) {
            picker.drag(mouseX);
            paintSelectedPartLive(picker.rgb());
            return true;
        }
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
        return dispatchWidgetMouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            draggingStage = false;
            draggingScroll = false;
            picker.release();
        }
        return dispatchWidgetMouseReleased(mouseX, mouseY, button);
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
            zoomChangedAt = Util.getMillis();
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
        if (scrollMenuOpen && key == GLFW.GLFW_KEY_ESCAPE) {
            scrollMenuOpen = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && hasControlDown() && activeCategory.isSkinGrid() && skinSearch != null) {
            setFocused(skinSearch);
            skinSearch.setFocused(true);
            return true;
        }
        if (skinSearch != null && skinSearch.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (!skinSearch.getValue().isEmpty()) {
                    skinSearch.setValue("");
                }
                skinSearch.setFocused(false);
                setFocused(null);
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                // Enter finishes the search and gives the keys back to the studio; the query stays
                skinSearch.setFocused(false);
                setFocused(null);
                return true;
            }
            if (skinSearch.keyPressed(key, scan, modifiers)) return true;
            return true;
        }
        if (dispatchWidgetKeyPressed(key, scan, modifiers)) return true;
        if (key == GLFW.GLFW_KEY_BACKSPACE && onboarding) {
            goBack();
            return true;
        }
        if (key == GLFW.GLFW_KEY_Z && hasControlDown() && hasShiftDown()) {
            redoAction();
            return true;
        }
        if (key == GLFW.GLFW_KEY_Y && hasControlDown()) {
            redoAction();
            return true;
        }
        if (key == GLFW.GLFW_KEY_Z && hasControlDown()) {
            revertAction();
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB && (!style.equals(savedStyle) || !lockedPreview.isEmpty())) {
            compareSaved = !compareSaved;
            UiSounds.tab();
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
        if (key == GLFW.GLFW_KEY_A) {
            cycleArmourPreview();
            return true;
        }
        // the key that opened the wardrobe closes it again (through the unsaved-changes check);
        // onboarding is a step to finish, so it keeps Esc and the buttons only
        if (!onboarding && org.origins_yggdrasil.yggdrasil_origins.client.ClassScreenKey.isWardrobeKey(key, scan)) {
            onClose();
            return true;
        }
        return false;
    }

    private void cycleArmourPreview() {
        viewArmour = (viewArmour + 1) % PreviewStudio.ARMOUR_COUNT;
        UiSounds.tab();
        if (viewArmour == PreviewStudio.ARMOUR_ELYTRA) {
            glideCameraTo(205.0F);
        } else if (viewArmour == PreviewStudio.ARMOUR_IRON) {
            glideCameraTo(24.0F);
        }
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
        if (showcaseOrigin != null) {
            ClientClasses.ClassInfo shown = showcaseInfo();
            return shown != null ? shown.name()
                : Component.translatable("origin.yggdrasil_origins." + showcaseOrigin + ".name");
        }
        for (var layer : ClientClasses.layers()) {
            var chosen = ClientClasses.chosen(layer.id());
            if (chosen.isEmpty()) continue;
            for (var info : layer.classes()) {
                if (info.id().equals(chosen.get())) return info.name();
            }
        }
        if (!originPath.isEmpty()) {
            return Component.translatable("origin.yggdrasil_origins." + originPath + ".name");
        }
        return null;
    }

    private Component pathName() {
        if (showcaseOrigin != null) return null;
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
        if (showcaseOrigin != null) {
            ClientClasses.ClassInfo shown = showcaseInfo();
            return shown != null ? shown.icon() : ItemStack.EMPTY;
        }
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
