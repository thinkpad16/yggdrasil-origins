package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.ClassScreenKey;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientHud;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.client.VisualToggle;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The origin picker, "My Origin" hub, and read-only All-Origins encyclopedia.
 * <p>
 * Everything is animated by time (panels entering, gliding selection frame, smooth scrolling,
 * ability cards, and an interactive 3D portrait studio with pose/zoom/spin controls).
 */
public class ClassSelectScreen extends YggContainerScreen {

    private enum Mode { PICKER, MINE, BROWSE }

    private static final int MARGIN = 14;
    private static final int HEADER = 56;
    private static final int FOOTER = 52;
    private static final int ROW = 32;
    /** Inner panel padding - the same on every side. */
    private static final int PAD = 5;
    private static final int SCROLL_W = 3;
    private static final int SCROLL_GAP = 4;

    static final int RGB_PANEL   = 0x11131C;
    static final int RGB_CARD    = 0x161926;
    static final int RGB_EDGE    = 0x2E3344;
    static final int RGB_TEXT    = 0xF2F3F7;
    static final int RGB_DIM     = 0x9AA0B4;
    static final int RGB_ACCENT  = 0xFFD479;
    static final int RGB_ACCENT2 = 0x7FD1FF;
    /** A gain, a cost, and everything that is neither. */
    static final int RGB_GAIN    = 0x7BE08A;
    static final int RGB_COST    = 0xF2807E;
    static final int RGB_MIXED   = 0xF2D06B;
    /** The quoted flavour after an ability is drawn this much smaller than its rules. */
    private static final float FLAVOUR_SCALE = 0.8f;

    private static final ResourceLocation[] IMPACT_ICONS = {
        null,
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "textures/gui/impact/low.png"),
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "textures/gui/impact/medium.png"),
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "textures/gui/impact/high.png"),
    };
    /** Row tint by impact: calm -> amber -> crimson. */
    private static final int[] IMPACT_TINTS = { 0x8A93A8, 0x6FBF8F, 0xE6B422, 0xD1603D };

    private static final long IN_MS = 260L;
    private static final long FADE_MS = 120L;

    private Mode mode;
    private ClientClasses.LayerInfo layer;
    private final List<ClientClasses.ClassInfo> shown = new ArrayList<>();

    private YggSearchBox search;
    private YggButton confirm;
    private YggButton back;
    private YggButton random;
    private YggButton switchViewBtn;
    private YggButton customiseBtn;
    private YggButton toggleVisualsBtn;
    private YggButton toggleParticlesBtn;
    private final List<YggButton> filters = new ArrayList<>();
    /** -1 - every impact tier; 1..3 - only the selected one. */
    private int impactFilter = -1;

    private int picked = 0;
    private int listScrollTarget = 0;
    private float listScroll = 0f;
    private int detailScrollTarget = 0;
    private float detailScroll = 0f;
    private int hovered = -1;
    private float hoverAlpha = 0f;
    /** Selection frame position in rows: it glides after {@link #picked} instead of jumping. */
    private float selectionGlide = -1f;
    /** A short "breath" of the portrait when the choice changes. */
    private float portraitPop = 0f;
    /** When the list was last rebuilt - drives the short row fade-in. */
    private long listChangedAt = Util.getMillis();
    private long openedAt = Util.getMillis();
    private long selectedAt = Util.getMillis();
    private long lastFrame = Util.getMillis();
    private float frameDt = 0f;
    private long lastClickTime = 0L;
    private long scrolledAt = 0L;
    private long closingAt = 0L;
    private static final long CLOSE_MS = 140L;
    /**
     * A choice (or "back") was sent and the screen stays open for the answer: the server
     * either opens the next step ({@link #switchTo}) or has nothing left ({@link #synced}).
     */
    private boolean waiting;
    private boolean waitingForBack;
    private long waitingSince;
    /** No answer this long - recover buttons (or close if waiting for a final choice without customisation). */
    private static final long WAIT_MS = 3000L;

    /** A scroll bar as last drawn: where it is and how far its content scrolls. */
    private record Bar(int x, int top, int track, int barY, int barH, float max) {
        boolean hit(double mouseX, double mouseY) {
            return mouseX >= x - 3 && mouseX <= x + SCROLL_W + 3 && mouseY >= top && mouseY <= top + track;
        }
    }
    private Bar listBar;
    private Bar detailBar;
    /** 0 - nothing, 1 - the list bar, 2 - the details bar, 3 - the portrait. */
    private int dragging;
    /** Where on the thumb it was grabbed, so it does not jump under the cursor. */
    private double grabOffset;
    private int lastClickIndex = -1;

    private int listX, listY, listW, listH, detailX, detailY, detailW, detailH;
    private int portraitX, portraitY, portraitW, portraitH;
    /** Portrait turn in degrees: it turns slowly by itself, and the player can drag it round. */
    private float portraitSpin;
    private float portraitPitch = 8.0f;
    private float portraitZoom = 1.0f;
    private long portraitZoomAt = 0L;
    private long lastPortraitClickAt = 0L;
    private boolean portraitPaused = false;
    /** 0 = Stand, 1 = Sneak, 2 = Run, 3 = Airborne (wings spread). */
    private int portraitPose = 0;
    /** When the player last turned it by hand: it holds still for {@link #HOLD_MS} after. */
    private long turnedByHandAt;
    private static final long HOLD_MS = 5000L;
    /** The bare figure the portrait draws, built once from the player's own profile. */
    private net.minecraft.client.player.RemotePlayer stand;

    /** Portrait mini-control hitboxes (updated every frame in renderPortrait). */
    private record MiniHit(int x, int y, int w, int h, int id) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }
    private final List<MiniHit> portraitHits = new ArrayList<>();
    private final List<MiniHit> stepHits = new ArrayList<>();
    private int hoveredPortraitBtn = 0;
    private int hoveredStepIdx = -1;
    private MiniHit emptyResetHit;
    private boolean awaitingLayerSync;
    private boolean awaitingMyOriginSync;
    /** Which layer the encyclopedia shows: 0 origins, 1 paths (of {@link #browseOrigin}), ... */
    private int browseLayerIndex;
    /**
     * The origin whose paths the encyclopedia shows: the one selected in its list of origins when
     * the paths were opened, so only the paths that origin can take are listed (and the ones any
     * origin can take). Null lists the paths of every origin.
     */
    private ResourceLocation browseOrigin;
    /** The list was just swapped for another one: select the row that belongs to it. */
    private boolean freshList = true;

    private ClassSelectScreen(YggMenu menu, Inventory inv, ClientClasses.LayerInfo layer,
                              Component title, Mode mode) {
        super(menu, inv, title);
        this.layer = layer;
        this.mode = mode;
    }

    /** Factory registered with {@code MenuScreens} for origin, path, and custom layer picker menus. */
    public static ClassSelectScreen fromPickerMenu(YggMenu menu, Inventory inv, Component title,
                                                   ResourceLocation layerId) {
        var resolved = layerId == null ? java.util.Optional.<ClientClasses.LayerInfo>empty() : ClientClasses.layer(layerId);
        if (resolved.isPresent() && !resolved.get().classes().isEmpty()) {
            ClientClasses.LayerInfo info = resolved.get();
            return new ClassSelectScreen(menu, inv, info, info.title(), Mode.PICKER);
        }
        ResourceLocation fallbackId = layerId != null
            ? layerId
            : org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.ORIGIN_LAYER_ID;
        ClientClasses.LayerInfo placeholder = new ClientClasses.LayerInfo(fallbackId, false, List.of());
        ClassSelectScreen screen = new ClassSelectScreen(menu, inv, placeholder,
            title != null ? title : placeholder.title(), Mode.PICKER);
        screen.awaitingLayerSync = true;
        return screen;
    }

    /** Factory registered with {@code MenuScreens} for {@code yggdrasil_origins:my_origin}. */
    public static ClassSelectScreen fromMyOriginMenu(YggMenu menu, Inventory inv, Component title) {
        ClientClasses.LayerInfo mine = buildMineLayer();
        if (mine != null) {
            return new ClassSelectScreen(menu, inv, mine,
                Component.translatable("gui.yggdrasil_origins.picker.mine"), Mode.MINE);
        }
        ClientClasses.LayerInfo all = buildBrowseLayer();
        if (all != null) {
            return new ClassSelectScreen(menu, inv, all,
                Component.translatable("gui.yggdrasil_origins.picker.encyclopedia"), Mode.BROWSE);
        }
        ClientClasses.LayerInfo placeholder = new ClientClasses.LayerInfo(
            org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.ORIGIN_LAYER_ID, false, List.of());
        ClassSelectScreen screen = new ClassSelectScreen(menu, inv, placeholder,
            title != null ? title : Component.translatable("gui.yggdrasil_origins.picker.mine"), Mode.BROWSE);
        screen.awaitingMyOriginSync = true;
        return screen;
    }

    private static ClientClasses.LayerInfo buildMineLayer() {
        List<ClientClasses.LayerInfo> layers = ClientClasses.layers();
        if (layers.isEmpty()) return null;
        List<ClientClasses.ClassInfo> chosen = new ArrayList<>();
        // every layer the player has chosen in: the origin, then its path, then any custom layers
        for (ClientClasses.LayerInfo info : layers) {
            ClientClasses.chosen(info.id())
                .flatMap(id -> ClientClasses.catalog(info.id()).stream()
                    .filter(entry -> entry.id().equals(id)).findFirst())
                .ifPresent(chosen::add);
        }
        if (chosen.isEmpty()) return null;
        return new ClientClasses.LayerInfo(layers.get(0).id(), false, List.copyOf(chosen));
    }

    private static ClientClasses.LayerInfo buildBrowseLayer() {
        return buildBrowseLayer(0);
    }

    /** The encyclopedia list of one layer: all its classes, also those of other origins (paths). */
    private static ClientClasses.LayerInfo buildBrowseLayer(int index) {
        return buildBrowseLayer(index, null);
    }

    /**
     * The encyclopedia list of one layer. Past the origins only the classes {@code origin} can
     * take are listed: its own paths and those of any origin; a null origin lists them all.
     */
    private static ClientClasses.LayerInfo buildBrowseLayer(int index, ResourceLocation origin) {
        List<ClientClasses.LayerInfo> layers = ClientClasses.layers();
        if (index < 0 || index >= layers.size()) return null;
        ClientClasses.LayerInfo shown = layers.get(index);
        List<ClientClasses.ClassInfo> all = ClientClasses.catalog(shown.id());
        if (index > 0 && origin != null) {
            all = all.stream()
                .filter(info -> ClientClasses.requires(info.id()).map(origin::equals).orElse(true))
                .toList();
        }
        return all.isEmpty() ? null : new ClientClasses.LayerInfo(shown.id(), shown.required(), all);
    }

    /** The origin this player has chosen, if any. */
    private static ResourceLocation ownOrigin() {
        List<ClientClasses.LayerInfo> layers = ClientClasses.layers();
        return layers.isEmpty() ? null : ClientClasses.chosen(layers.get(0).id()).orElse(null);
    }

    /** The next layer the encyclopedia can show after the current one (wrapping), or -1. */
    private int nextBrowseLayer() {
        int count = ClientClasses.layers().size();
        for (int step = 1; step < count; step++) {
            int index = (browseLayerIndex + step) % count;
            if (buildBrowseLayer(index) != null) return index;
        }
        return -1;
    }

    private void browseLayer(int index) {
        // coming from My Origin, the encyclopedia starts again from the player's own origin
        if (mode != Mode.BROWSE) browseOrigin = null;
        if (index > 0) {
            // the paths of the origin being looked at: the one selected among the origins
            if (mode == Mode.BROWSE && browseLayerIndex == 0 && !shown.isEmpty()) {
                browseOrigin = shown.get(Mth.clamp(picked, 0, shown.size() - 1)).id();
            } else if (browseOrigin == null) {
                browseOrigin = ownOrigin();
            }
            // an origin no path is for: show them all rather than nothing
            if (buildBrowseLayer(index, browseOrigin) == null) browseOrigin = null;
        }
        if (buildBrowseLayer(index, browseOrigin) == null) return;
        browseLayerIndex = index;
        switchReadOnlyMode(Mode.BROWSE);
    }

    /**
     * The small second line of a list row: in My Origin which layer the row is (origin or path),
     * in the encyclopedia of paths which origin the path belongs to.
     */
    private Component rowSubtitle(ClientClasses.ClassInfo info) {
        if (mode == Mode.MINE) {
            return ClientClasses.layerOf(info.id()).map(ClientClasses.LayerInfo::title).orElse(null);
        }
        if (mode == Mode.BROWSE && browseLayerIndex > 0) {
            var needs = ClientClasses.requires(info.id());
            if (needs.isEmpty()) return Component.translatable("gui.yggdrasil_origins.picker.path_any");
            // the heading already names the origin whose paths these are
            if (needs.get().equals(browseOrigin)) return null;
            return Component.translatable("gui.yggdrasil_origins.picker.path_of", originName(needs.get()));
        }
        return null;
    }

    private static Component originName(ResourceLocation origin) {
        return Component.translatable("origin." + origin.getNamespace() + "." + origin.getPath() + ".name");
    }

    private boolean isReadOnly() {
        return mode != Mode.PICKER;
    }

    private boolean hasSearchAndFilters() {
        return mode == Mode.PICKER || mode == Mode.BROWSE;
    }

    // ---------------------------------------------------------------- data

    private void applyFilter() {
        String query = (search == null || !hasSearchAndFilters())
            ? "" : YggSearchBox.fold(search.getValue().trim());
        ClientClasses.ClassInfo previous = shown.isEmpty() ? null : shown.get(Mth.clamp(picked, 0, shown.size() - 1));
        boolean fresh = freshList;
        freshList = false;
        shown.clear();
        listChangedAt = Util.getMillis();
        for (ClientClasses.ClassInfo info : layer.classes()) {
            if (hasSearchAndFilters() && impactFilter > 0 && tierOf(info.impact()) != impactFilter) continue;
            if (query.isEmpty() || matches(info, query)) shown.add(info);
        }
        picked = 0;
        int previousAt = previous == null ? -1 : shown.indexOf(previous);
        if (previousAt >= 0) {
            picked = previousAt;
        } else if (mode == Mode.BROWSE && browseLayerIndex == 0 && (previous == null || fresh)) {
            // the encyclopedia's origins open on the one whose paths were just looked at, else the player's own
            ResourceLocation wanted = browseOrigin != null ? browseOrigin : ownOrigin();
            for (int i = 0; wanted != null && i < shown.size(); i++) {
                if (shown.get(i).id().equals(wanted)) {
                    picked = i;
                    break;
                }
            }
        } else if (previous == null && mode == Mode.PICKER) {
            // Pre-select the player's currently chosen origin/path when reopening /ygg gui or stepping back.
            var current = ClientClasses.chosen(layer.id());
            if (current.isPresent()) {
                for (int i = 0; i < shown.size(); i++) {
                    if (shown.get(i).id().equals(current.get())) {
                        picked = i;
                        break;
                    }
                }
            }
        }
        int visible = visibleRows();
        listScrollTarget = Mth.clamp(picked - visible / 2, 0, Math.max(0, shown.size() - visible));
        detailScrollTarget = 0;
        selectedAt = Util.getMillis();
        updateButtons();
        selectionGlide = picked;
    }

    /** The languages the pack is written in: a search matches any of them, whatever the game shows. */
    private static final List<String> SEARCH_LANGUAGES = List.of("en_us", "uk_ua");

    /**
     * Searches across origin name, description, gives/pays summaries, id, AND every ability's
     * name and description — in both English and Ukrainian regardless of game language.
     */
    private static boolean matches(ClientClasses.ClassInfo info, String query) {
        // query and text are both folded (YggSearchBox.fold): case and apostrophes never decide a match
        if (YggSearchBox.fold(info.name().getString()).contains(query)) return true;
        if (YggSearchBox.fold(info.description().getString()).contains(query)) return true;
        if (YggSearchBox.fold(info.gives().getString()).contains(query)) return true;
        if (YggSearchBox.fold(info.pays().getString()).contains(query)) return true;
        if (info.id().getPath().replace('_', ' ').contains(query)) return true;
        // a path is found by its origin's name too: "elf" lists every elven path
        var needs = ClientClasses.requires(info.id());
        if (needs.isPresent() && YggSearchBox.fold(Component.translatable("origin." + needs.get().getNamespace()
                + "." + needs.get().getPath() + ".name").getString()).contains(query)) {
            return true;
        }
        for (ClientClasses.PowerInfo power : info.powers()) {
            if (YggSearchBox.fold(power.name().getString()).contains(query)) return true;
            if (YggSearchBox.fold(power.description().getString()).contains(query)) return true;
        }
        for (net.minecraft.locale.Language other : otherLanguages()) {
            if (YggSearchBox.fold(other.getOrDefault(info.key("name"), "")).contains(query)
                || YggSearchBox.fold(other.getOrDefault(info.key("description"), "")).contains(query)
                || YggSearchBox.fold(other.getOrDefault(info.key("gives"), "")).contains(query)
                || YggSearchBox.fold(other.getOrDefault(info.key("pays"), "")).contains(query)) {
                return true;
            }
            for (ClientClasses.PowerInfo power : info.powers()) {
                String pKey = "power." + power.id().getNamespace() + "." + power.id().getPath();
                if (YggSearchBox.fold(other.getOrDefault(pKey + ".name", "")).contains(query)
                    || YggSearchBox.fold(other.getOrDefault(pKey + ".description", "")).contains(query)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<net.minecraft.locale.Language> otherTexts = List.of();
    private static Object otherFrom;
    private static String otherFor;

    /** The pack languages other than the one the game shows, read once per resource reload. */
    private static List<net.minecraft.locale.Language> otherLanguages() {
        var client = net.minecraft.client.Minecraft.getInstance();
        String selected = client.getLanguageManager().getSelected();
        var resources = client.getResourceManager();
        if (otherFrom != resources || !selected.equals(otherFor)) {
            List<net.minecraft.locale.Language> read = new ArrayList<>();
            for (String code : SEARCH_LANGUAGES) {
                if (code.equals(selected)) continue;
                read.add(net.minecraft.client.resources.language.ClientLanguage.loadFrom(
                    resources, code.equals("en_us") ? List.of("en_us") : List.of("en_us", code), false));
            }
            otherTexts = List.copyOf(read);
            otherFrom = resources;
            otherFor = selected;
        }
        return otherTexts;
    }

    /** Zero impact counts together with low - it has no icon of its own. */
    private static int tierOf(int impact) {
        return Mth.clamp(impact, 1, 3);
    }

    private ClientClasses.ClassInfo selected() {
        if (shown.isEmpty()) return null;
        return shown.get(Mth.clamp(picked, 0, shown.size() - 1));
    }

    private void updateButtons() {
        if (confirm != null) {
            ClientClasses.ClassInfo info = selected();
            confirm.active = info != null;
            confirm.setMessage(info == null
                ? Component.translatable("gui.yggdrasil_origins.picker.nothing")
                : Component.translatable("gui.yggdrasil_origins.picker.confirm", info.name()));
        }
        updateQuickToggleStates();
    }

    private void updateQuickToggleStates() {
        var cfg = YggdrasilOrigins.config();
        if (toggleVisualsBtn != null) toggleVisualsBtn.selected(cfg.showVisuals);
        if (toggleParticlesBtn != null) toggleParticlesBtn.selected(cfg.enableParticles);
    }

    private int layerIndex() {
        List<ClientClasses.LayerInfo> all = ClientClasses.layers();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().equals(layer.id())) return i;
        }
        return -1;
    }

    /** The names chosen on the steps before this one ("Geonite"), or null on the first step. */
    private Component chosenBefore() {
        net.minecraft.network.chat.MutableComponent names = null;
        for (ClientClasses.LayerInfo other : ClientClasses.layers()) {
            if (other.id().equals(layer.id())) break;
            var chosenId = ClientClasses.chosen(other.id());
            if (chosenId.isEmpty()) continue;
            for (ClientClasses.ClassInfo info : other.classes()) {
                if (!info.id().equals(chosenId.get())) continue;
                names = names == null ? info.name().copy() : names.append(" · ").append(info.name());
                break;
            }
        }
        return names;
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void init() {
        super.init();
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        YggdrasilOrigins.LOGGER.debug("Picker screen: mode {}, layer {}, classes {}",
            mode, layer.id(), layer.classes().size());

        boolean showSearch = hasSearchAndFilters();
        int bodyTop = MARGIN + (showSearch ? HEADER : 26);
        int bodyBottom = height - MARGIN - FOOTER;
        listX = MARGIN;
        listY = bodyTop;
        listW = Mth.clamp((int) (width * 0.26f), 136, 212);
        int fits = Math.max(1, (bodyBottom - bodyTop - PAD * 2) / ROW);
        listH = fits * ROW + PAD * 2;
        listY = bodyTop + (bodyBottom - bodyTop - listH) / 2;
        detailX = listX + listW + 10;
        detailY = listY;
        detailW = Math.max(140, width - MARGIN - detailX);
        detailH = listH;

        // portrait on the right when the screen is wide enough
        portraitW = width >= 420 ? Mth.clamp((int) (width * 0.21f), 96, 158) : 0;
        if (portraitW > 0) {
            detailW -= portraitW + 10;
            portraitX = detailX + detailW + 10;
            portraitY = detailY;
            portraitH = detailH;
        }

        String previousQuery = search == null ? "" : search.getValue();
        search = new YggSearchBox(font, listX, MARGIN + 24, listW, 22,
            Component.translatable("gui.yggdrasil_origins.picker.search"));
        search.placeholder(Component.translatable("gui.yggdrasil_origins.picker.search"));
        search.setMaxLength(48);
        if (showSearch) {
            search.setValue(previousQuery);
            search.setResponder(value -> applyFilter());
            addRenderableWidget(search);
            setInitialFocus(search);
        }

        filters.clear();
        int filterY = MARGIN + 24;
        int filterX = detailX;
        YggButton all = YggButton.ghost(filterX, filterY, 40, 22,
            Component.translatable("gui.yggdrasil_origins.picker.filter.all"), button -> setImpactFilter(-1));
        all.setTooltip(Tooltip.create(Component.translatable("gui.yggdrasil_origins.picker.filter.all.tip")));
        filters.add(all);
        filterX += 40 + 4;
        for (int tier = 1; tier <= 3; tier++) {
            int value = tier;
            YggButton button = YggButton.ghost(filterX, filterY, 34, 22, Component.empty(),
                b -> setImpactFilter(value));
            button.icon((graphics, x, y, color) ->
                drawImpact(graphics, value, x, y, 18, ((color >>> 24) & 0xFF) / 255f), 18);
            button.setTooltip(Tooltip.create(
                Component.translatable("gui.yggdrasil_origins.picker.impact")
                    .copy().append(" ").append(impactLabel(value))));
            filters.add(button);
            filterX += 34 + 4;
        }
        if (showSearch) filters.forEach(this::addRenderableWidget);
        updateFilterButtons();

        confirm = null;
        back = null;
        random = null;
        switchViewBtn = null;
        customiseBtn = null;
        toggleVisualsBtn = null;
        toggleParticlesBtn = null;

        int footerY = height - MARGIN - 22;
        if (isReadOnly()) {
            // Read-only hub toolbar: My Origin <-> All Origins + Customise Wardrobe + quick toggles
            int fx = MARGIN;
            if (mode == Mode.MINE && buildBrowseLayer() != null) {
                switchViewBtn = YggButton.primary(fx, footerY, 118, 22,
                    Component.translatable("gui.yggdrasil_origins.picker.all_origins"),
                    b -> browseLayer(0));
                switchViewBtn.icon(GuiIcons::book, 11);
                switchViewBtn.setTooltip(Tooltip.create(
                    Component.translatable("gui.yggdrasil_origins.picker.all_origins.tip")));
                addRenderableWidget(switchViewBtn);
                fx += 118 + 6;
            } else if (mode == Mode.BROWSE && buildMineLayer() != null) {
                switchViewBtn = YggButton.primary(fx, footerY, 118, 22,
                    Component.translatable("gui.yggdrasil_origins.picker.mine"),
                    b -> switchReadOnlyMode(Mode.MINE));
                switchViewBtn.icon(GuiIcons::book, 11);
                addRenderableWidget(switchViewBtn);
                fx += 118 + 6;
            }
            // the encyclopedia turns between its layers: origins <-> paths (all of them)
            int otherLayer = mode == Mode.BROWSE ? nextBrowseLayer() : -1;
            if (otherLayer >= 0) {
                Component label = Component.translatable("gui.yggdrasil_origins.picker.browse_layer",
                    ClientClasses.layers().get(otherLayer).title());
                int layerW = Math.min(150, Math.max(96, font.width(label) + 28));
                YggButton layerBtn = YggButton.ghost(fx, footerY, layerW, 22, label, b -> browseLayer(otherLayer));
                layerBtn.icon(GuiIcons::book, 11);
                layerBtn.setTooltip(Tooltip.create(
                    Component.translatable("gui.yggdrasil_origins.picker.browse_layer.tip")));
                addRenderableWidget(layerBtn);
                fx += layerW + 6;
            }

            if (wardrobeActive()
                    && !ClientClasses.currentOriginPath().isEmpty()) {
                String curOrigin = ClientClasses.currentOriginPath();
                var originSkins = org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.forOrigin(curOrigin);
                int ownedSkins = 0;
                for (var e : originSkins) {
                    if (ClientClasses.hasAnyPieceUnlocked(e.id())) ownedSkins++;
                }
                Component custLabel = originSkins.isEmpty()
                    ? Component.translatable("gui.yggdrasil_origins.picker.customise")
                    : Component.translatable("gui.yggdrasil_origins.picker.customise_count",
                        ownedSkins, originSkins.size());
                int custW = Math.min(148, Math.max(114, font.width(custLabel) + 28));
                customiseBtn = YggButton.ghost(fx, footerY, custW, 22, custLabel,
                    b -> ClassScreenKey.requestWardrobe(minecraft));
                customiseBtn.icon(GuiIcons::wardrobe, 11);
                customiseBtn.setTooltip(Tooltip.create(
                    Component.translatable("gui.yggdrasil_origins.picker.customise.tip")));
                addRenderableWidget(customiseBtn);
                fx += custW + 6;
            }

            // Right-aligned quick client preference toggles (looks and particles; the bars HUD is gone)
            int btnW = Math.min(84, Math.max(52, (width - MARGIN - fx - 12) / 2));
            int rx = width - MARGIN - (btnW * 2 + 4);
            if (rx >= fx) {
                toggleVisualsBtn = YggButton.ghost(rx, footerY, btnW, 22,
                    Component.translatable("gui.yggdrasil_origins.picker.toggle_looks"), b -> {
                        VisualToggle.toggleVisuals();
                        updateQuickToggleStates();
                    });
                if (btnW >= 62) toggleVisualsBtn.icon(GuiIcons::eye, 11);
                toggleVisualsBtn.setTooltip(Tooltip.create(
                    Component.translatable("gui.yggdrasil_origins.picker.toggle_looks.tip")));
                addRenderableWidget(toggleVisualsBtn);

                toggleParticlesBtn = YggButton.ghost(rx + btnW + 4, footerY, btnW, 22,
                    Component.translatable("gui.yggdrasil_origins.picker.toggle_particles"), b -> {
                        VisualToggle.toggleParticles();
                        updateQuickToggleStates();
                    });
                if (btnW >= 62) toggleParticlesBtn.icon(GuiIcons::sparkle, 11);
                toggleParticlesBtn.setTooltip(Tooltip.create(
                    Component.translatable("gui.yggdrasil_origins.picker.toggle_particles.tip")));
                addRenderableWidget(toggleParticlesBtn);
            }

            applyFilter();
            return;
        }

        int confirmW = Mth.clamp((int) (width * 0.3f), 170, 240);
        confirm = YggButton.primary(width - MARGIN - confirmW, footerY, confirmW, 22,
            Component.empty(), button -> choose());
        addRenderableWidget(confirm);

        int footerX = MARGIN;
        if (layerIndex() > 0) {
            back = YggButton.ghost(footerX, footerY, 96, 22,
                Component.translatable("gui.yggdrasil_origins.picker.back"), button -> goBack());
            addRenderableWidget(back);
            footerX += 96 + 6;
        }
        if (layer.classes().size() > 1) {
            random = YggButton.ghost(footerX, footerY, 118, 22,
                Component.translatable("gui.yggdrasil_origins.picker.random"), button -> pickRandom());
            random.icon(GuiIcons::shuffle, 11);
            addRenderableWidget(random);
        }

        applyFilter();
    }

    private void switchReadOnlyMode(Mode nextMode) {
        ClientClasses.LayerInfo nextLayer = nextMode == Mode.MINE
            ? buildMineLayer() : buildBrowseLayer(browseLayerIndex, browseOrigin);
        if (nextLayer == null) return;
        mode = nextMode;
        layer = nextLayer;
        picked = 0;
        freshList = true;
        impactFilter = -1;
        if (search != null) search.setValue("");
        listScrollTarget = 0;
        listScroll = 0f;
        detailScrollTarget = 0;
        detailScroll = 0f;
        selectionGlide = -1f;
        dragging = 0;
        long now = Util.getMillis();
        listChangedAt = now;
        selectedAt = now;
        rebuildWidgets();
    }

    private void setImpactFilter(int tier) {
        impactFilter = impactFilter == tier ? -1 : tier;
        updateFilterButtons();
        applyFilter();
    }

    private void updateFilterButtons() {
        if (filters.isEmpty()) return;
        filters.get(0).selected(impactFilter < 0);
        for (int tier = 1; tier <= 3; tier++) {
            filters.get(tier).selected(impactFilter == tier);
        }
    }

    /** How many list rows are fully visible. */
    private int visibleRows() {
        return Math.max(1, (listH - PAD * 2) / ROW);
    }

    private void pickRandom() {
        if (shown.size() < 2) return;
        int next = picked;
        while (next == picked) next = (int) (Math.random() * shown.size());
        select(next);
        int visible = visibleRows();
        listScrollTarget = Mth.clamp(picked - visible / 2, 0, Math.max(0, shown.size() - visible));
    }

    private void choose() {
        ClientClasses.ClassInfo info = selected();
        if (isReadOnly() || info == null || minecraft == null || waiting || closingAt > 0L) return;
        waitingForBack = false;
        ClientPlayNetworking.send(new YggPackets.Choose(layer.id().toString(), info.id().toString()));
        startWaiting();
    }

    private void goBack() {
        if (minecraft == null || waiting || closingAt > 0L) return;
        waitingForBack = true;
        ClientPlayNetworking.send(new YggPackets.Back(layer.id().toString()));
        startWaiting();
    }

    private void goBackTo(ResourceLocation targetLayerId) {
        if (minecraft == null || targetLayerId == null || waiting || closingAt > 0L) return;
        waitingForBack = true;
        ClientPlayNetworking.send(new YggPackets.Back(
            org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager.OPEN_LAYER_PREFIX + targetLayerId));
        startWaiting();
    }

    private void startWaiting() {
        waiting = true;
        waitingSince = Util.getMillis();
        if (confirm != null) confirm.active = false;
        if (back != null) back.active = false;
    }

    /** A picker that chooses, as opposed to the read-only "my origin" / encyclopedia view. */
    public boolean isPicker() {
        return mode == Mode.PICKER;
    }

    /** The server opened the next step (or the previous one): show it in this same screen. */
    public void switchTo(ClientClasses.LayerInfo next) {
        mode = Mode.PICKER;
        layer = next;
        waiting = false;
        waitingForBack = false;
        closingAt = 0L;
        shown.clear();
        picked = 0;
        impactFilter = -1;
        if (search != null) search.setValue("");
        listScrollTarget = 0;
        listScroll = 0f;
        detailScrollTarget = 0;
        detailScroll = 0f;
        selectionGlide = -1f;
        dragging = 0;
        long now = Util.getMillis();
        listChangedAt = now;
        selectedAt = now;
        rebuildWidgets();
    }

    /** New data arrived; if this screen was waiting and nothing is left to choose, it closes or hands off to Customise. */
    private static boolean wardrobeActive() {
        return org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EDITABLE
            && org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.wardrobeEnabled;
    }

    public void synced() {
        if (awaitingLayerSync && mode == Mode.PICKER) {
            ClientClasses.layer(layer.id()).filter(info -> !info.classes().isEmpty()).ifPresent(info -> {
                awaitingLayerSync = false;
                switchTo(info);
            });
        } else if (mode == Mode.PICKER && !waiting && closingAt == 0L) {
            // the options of this step depend on the earlier ones: if they changed under an open
            // picker (a snapshot that landed after the screen was built), show the new list
            ClientClasses.layer(layer.id())
                .filter(info -> !info.classes().isEmpty() && !sameOptions(info, layer))
                .ifPresent(this::switchTo);
        } else if (awaitingMyOriginSync && isReadOnly()) {
            ClientClasses.LayerInfo mine = buildMineLayer();
            if (mine != null) {
                awaitingMyOriginSync = false;
                switchReadOnlyMode(Mode.MINE);
            } else if (buildBrowseLayer() != null) {
                awaitingMyOriginSync = false;
                switchReadOnlyMode(Mode.BROWSE);
            }
        }
        if (waiting && !waitingForBack && ClientClasses.pending().isEmpty()
                && !wardrobeActive()) {
            beginClose();
        }
    }

    private static boolean sameOptions(ClientClasses.LayerInfo a, ClientClasses.LayerInfo b) {
        if (a.classes().size() != b.classes().size()) return false;
        for (int i = 0; i < a.classes().size(); i++) {
            if (!a.classes().get(i).id().equals(b.classes().get(i).id())) return false;
        }
        return true;
    }

    private void beginClose() {
        waiting = false;
        waitingForBack = false;
        if (closingAt == 0L) closingAt = Util.getMillis();
    }

    /** A short fade to the world, then the screen goes. */
    private void finishClosing(GuiGraphics graphics) {
        if (waiting && Util.getMillis() - waitingSince > WAIT_MS) {
            if (waitingForBack || wardrobeActive()) {
                // Recover controls gracefully instead of kicking the player out of the menu on a delayed packet
                waiting = false;
                waitingForBack = false;
                if (confirm != null) confirm.active = selected() != null;
                if (back != null) back.active = true;
            } else {
                beginClose();
            }
        }
        if (closingAt == 0L) return;
        float progress = Mth.clamp((Util.getMillis() - closingAt) / (float) CLOSE_MS, 0f, 1f);
        graphics.fill(0, 0, width, height, withAlpha(0x05060C, progress));
        if (progress < 1f) return;
        closingAt = 0L;
        closeContainerScreen();
    }

    // ---------------------------------------------------------------- animation

    /** 0..1 - eased progress of the screen appearing. */
    private float in() {
        float raw = Mth.clamp((Util.getMillis() - openedAt) / (float) IN_MS, 0f, 1f);
        return 1f - (1f - raw) * (1f - raw) * (1f - raw);
    }

    private float detailsFade() {
        float raw = Mth.clamp((Util.getMillis() - selectedAt) / (float) FADE_MS, 0f, 1f);
        return 1f - (1f - raw) * (1f - raw);
    }

    private static int withAlpha(int rgb, float alpha) {
        int a = Mth.clamp((int) (alpha * 255f), 8, 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** ARGB for fills/frames where 0 is genuinely transparent (unlike Font.drawString where alpha < 4 forces opaque). */
    private static int fillAlpha(int rgb, float alpha) {
        int a = Mth.clamp(Math.round(alpha * 255f), 0, 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private void advance() {
        long now = Util.getMillis();
        float dt = Mth.clamp((now - lastFrame) / 1000f, 0f, 0.1f);
        lastFrame = now;
        frameDt = dt;
        float speed = Math.min(1f, dt * 14f);
        listScroll = Mth.lerp(speed, listScroll, listScrollTarget * (float) ROW);
        detailScroll = Mth.lerp(speed, detailScroll, detailScrollTarget);
        hoverAlpha = Mth.lerp(Math.min(1f, dt * 10f), hoverAlpha, hovered >= 0 ? 1f : 0f);
        if (selectionGlide < 0f) {
            selectionGlide = picked;
        } else {
            selectionGlide = Mth.lerp(Math.min(1f, dt * 16f), selectionGlide, picked);
            if (Math.abs(selectionGlide - picked) < 0.004f) selectionGlide = picked;
        }
        portraitPop = Math.max(0f, portraitPop - dt * 5f);
        if (!portraitPaused && dragging != 3 && now - turnedByHandAt > HOLD_MS) {
            portraitSpin = (portraitSpin + dt * 22f) % 360f;
        }
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xFB0D0F1A);
    }

    /** A fill with clipped corners - the frame reads as rounded. */
    private void rounded(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0 + 2, y0, x1 - 2, y1, color);
        graphics.fill(x0, y0 + 2, x0 + 2, y1 - 2, color);
        graphics.fill(x1 - 2, y0 + 2, x1, y1 - 2, color);
        graphics.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, color);
        graphics.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, color);
        graphics.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, color);
        graphics.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, color);
    }

    private void frame(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0 + 2, y0, x1 - 2, y0 + 1, color);
        graphics.fill(x0 + 2, y1 - 1, x1 - 2, y1, color);
        graphics.fill(x0, y0 + 2, x0 + 1, y1 - 2, color);
        graphics.fill(x1 - 1, y0 + 2, x1, y1 - 2, color);
        graphics.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, color);
        graphics.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, color);
        graphics.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, color);
        graphics.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, color);
    }

    private void panel(GuiGraphics graphics, int x, int y, int w, int h, float alpha) {
        int x1 = x + w;
        int y1 = y + h;
        rounded(graphics, x, y, x1, y1, withAlpha(RGB_PANEL, 0.90f * alpha));
        graphics.fill(x + 2, y + 1, x1 - 2, y + 3, withAlpha(0xFFFFFF, 0.045f * alpha));
        frame(graphics, x, y, x1, y1, withAlpha(RGB_EDGE, alpha));
        int tick = withAlpha(RGB_ACCENT, 0.55f * alpha);
        graphics.fill(x + 2, y + 1, x + 10, y + 2, tick);
        graphics.fill(x + 1, y + 2, x + 2, y + 10, tick);
        graphics.fill(x1 - 10, y1 - 2, x1 - 2, y1 - 1, tick);
        graphics.fill(x1 - 2, y1 - 10, x1 - 1, y1 - 2, tick);
    }

    /** A scrollbar with a track; brighter right after scrolling, then it dims. */
    private void scrollbar(GuiGraphics graphics, int x, int top, int height, int barY, int barH, float alpha) {
        float active = Mth.clamp(1f - (Util.getMillis() - scrolledAt) / 900f, 0f, 1f);
        alpha *= 0.45f + 0.55f * active;
        graphics.fill(x, top, x + SCROLL_W, top + height, withAlpha(0xFFFFFF, 0.06f * alpha));
        graphics.fill(x, barY, x + SCROLL_W, barY + barH, withAlpha(RGB_ACCENT2, 0.55f * alpha));
        graphics.fill(x, barY + 1, x + 1, barY + barH - 1, withAlpha(0xFFFFFF, 0.25f * alpha));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        advance();
        float in = in();
        int slide = (int) ((1f - in) * 14f);
        if (confirm != null) confirm.fade(in);
        if (back != null) back.fade(in);
        if (random != null) random.fade(in);
        if (switchViewBtn != null) switchViewBtn.fade(in);
        if (customiseBtn != null) customiseBtn.fade(in);
        if (toggleVisualsBtn != null) toggleVisualsBtn.fade(in);
        if (toggleParticlesBtn != null) toggleParticlesBtn.fade(in);
        for (YggButton button : filters) button.fade(in);

        hovered = -1;
        if (mouseX >= listX + PAD && mouseX <= listX + listW - PAD
            && mouseY >= listY + PAD && mouseY <= listY + listH - PAD) {
            int index = (int) ((mouseY - listY - PAD + listScroll) / ROW);
            if (index >= 0 && index < shown.size()) hovered = index;
        }

        super.render(graphics, mouseX, mouseY, delta);

        // Header title
        var titlePose = graphics.pose();
        titlePose.pushPose();
        titlePose.translate(MARGIN + 2, MARGIN + 1 - slide / 2f, 0);
        titlePose.scale(1.5f, 1.5f, 1f);
        Component heading = switch (mode) {
            case MINE -> Component.translatable("gui.yggdrasil_origins.picker.mine");
            case BROWSE -> browseLayerIndex == 0
                ? Component.translatable("gui.yggdrasil_origins.picker.encyclopedia")
                : browseOrigin != null
                    ? Component.translatable("gui.yggdrasil_origins.picker.encyclopedia_of_origin",
                        layer.title(), originName(browseOrigin))
                    : Component.translatable("gui.yggdrasil_origins.picker.encyclopedia_of", layer.title());
            case PICKER -> layer.title();
        };
        graphics.drawString(font, heading, 1, 1, withAlpha(0x000000, 0.55f * in), false);
        graphics.drawString(font, heading, 0, 0, withAlpha(RGB_ACCENT, in), false);
        Component before = mode == Mode.PICKER ? chosenBefore() : null;
        if (before != null) {
            int at = font.width(heading) + 6;
            Component lead = Component.translatable("gui.yggdrasil_origins.picker.for_origin");
            graphics.drawString(font, lead, at, 0, withAlpha(RGB_DIM, 0.8f * in), false);
            at += font.width(lead) + 4;
            graphics.drawString(font, before, at + 1, 1, withAlpha(0x000000, 0.55f * in), false);
            graphics.drawString(font, before, at, 0, withAlpha(RGB_TEXT, 0.9f * in), false);
        }
        titlePose.popPose();

        int underline = (int) ((listW + 40) * in);
        graphics.fillGradient(MARGIN + 2, MARGIN + 17, MARGIN + 2 + underline, MARGIN + 18,
            withAlpha(RGB_ACCENT, 0.75f * in), withAlpha(RGB_ACCENT, 0.05f * in));

        // Step progress pills in the picker header
        stepHits.clear();
        hoveredStepIdx = -1;
        List<ClientClasses.LayerInfo> all = ClientClasses.layers();
        if (all.size() > 1 && mode == Mode.PICKER) {
            renderStepPills(graphics, all, in, mouseX, mouseY);
        }

        // Match count badge next to impact filters
        if (hasSearchAndFilters()) {
            String countText = shown.size() + " / " + layer.classes().size();
            int filterEndX = detailX + 40 + 4 + 3 * (34 + 4) + 6;
            int pillW = font.width(countText) + 10;
            if (filterEndX + pillW < detailX + detailW) {
                int py = MARGIN + 28;
                rounded(graphics, filterEndX, py, filterEndX + pillW, py + 14, withAlpha(RGB_CARD, 0.85f * in));
                frame(graphics, filterEndX, py, filterEndX + pillW, py + 14, withAlpha(RGB_EDGE, 0.75f * in));
                graphics.drawString(font, countText, filterEndX + 5, py + 3, withAlpha(RGB_DIM, in), false);
            }
        }

        // Main panels
        panel(graphics, listX - slide, listY, listW, listH, in);
        renderList(graphics, -slide, in);
        panel(graphics, detailX + slide, detailY, detailW, detailH, in);
        renderDetails(graphics, slide, in, mouseX, mouseY);

        if (portraitW > 0) {
            panel(graphics, portraitX + slide, portraitY, portraitW, portraitH, in);
            renderPortrait(graphics, slide, in, mouseX, mouseY);
        }

        int dividerY = height - MARGIN - 30;
        graphics.fillGradient(MARGIN, dividerY, width - MARGIN, dividerY + 1,
            withAlpha(RGB_EDGE, 0.9f * in), withAlpha(RGB_EDGE, 0.1f * in));
        String hint = Component.translatable(isReadOnly()
            ? "gui.yggdrasil_origins.picker.hint_mine"
            : "gui.yggdrasil_origins.picker.hint").getString();
        // on a narrow window the end of the line used to run off the screen: cut it cleanly instead
        int hintRoom = width - MARGIN * 2 - 4;
        if (font.width(hint) > hintRoom) {
            hint = font.plainSubstrByWidth(hint, Math.max(8, hintRoom - font.width("…"))) + "…";
        }
        graphics.drawString(font, hint, MARGIN + 2, dividerY - 12, withAlpha(RGB_DIM, 0.75f * in), false);

        if (hoveredStepIdx >= 0 && hoveredStepIdx < all.size()) {
            graphics.renderTooltip(font,
                Component.translatable("gui.yggdrasil_origins.customise.step_back_tip",
                    all.get(hoveredStepIdx).title()),
                mouseX, mouseY);
        } else if (hoveredPortraitBtn > 0) {
            Component tip = portraitBtnTooltip(hoveredPortraitBtn);
            if (tip != null) graphics.renderTooltip(font, tip, mouseX, mouseY);
        }

        finishClosing(graphics);
    }

    private Component portraitBtnTooltip(int id) {
        return switch (id) {
            case 2 -> Component.translatable("gui.yggdrasil_origins.customise.studio.pause");
            case 4 -> Component.translatable("gui.yggdrasil_origins.customise.studio.pose");
            case 5 -> Component.translatable("gui.yggdrasil_origins.customise.studio.flip");
            default -> null;
        };
    }

    private void renderStepPills(GuiGraphics graphics, List<ClientClasses.LayerInfo> all, float in,
                                 int mouseX, int mouseY) {
        int cur = layerIndex();
        boolean withCustomise = wardrobeActive();
        int totalSteps = all.size() + (withCustomise ? 1 : 0);
        List<String> labels = new ArrayList<>();
        int totalW = 0;
        for (int i = 0; i < totalSteps; i++) {
            String prefix = i < cur ? "✓ " : (i + 1) + ". ";
            String name = i < all.size()
                ? all.get(i).title().getString()
                : Component.translatable("gui.yggdrasil_origins.customise.title").getString();
            String label = prefix + name;
            labels.add(label);
            totalW += font.width(label) + 12 + (i > 0 ? 12 : 0);
        }
        int x = width - MARGIN - totalW;
        int y = MARGIN + 1;
        for (int i = 0; i < totalSteps; i++) {
            if (i > 0) {
                graphics.drawString(font, "›", x + 3, y + 3, withAlpha(RGB_DIM, 0.65f * in), false);
                x += 12;
            }
            String label = labels.get(i);
            int w = font.width(label) + 12;
            boolean active = i == cur;
            boolean done = i < cur;
            boolean clickable = done && i < all.size();
            boolean over = clickable && mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 14;
            if (clickable) {
                stepHits.add(new MiniHit(x, y, w, 14, i));
                if (over) hoveredStepIdx = i;
            }
            int accent = active ? RGB_ACCENT : done ? (over ? RGB_ACCENT : RGB_GAIN) : RGB_EDGE;
            rounded(graphics, x, y, x + w, y + 14,
                withAlpha(active ? RGB_ACCENT : (over ? RGB_GAIN : RGB_PANEL),
                    (active ? 0.16f : over ? 0.18f : 0.85f) * in));
            frame(graphics, x, y, x + w, y + 14, withAlpha(accent, (active || over ? 0.88f : 0.55f) * in));
            graphics.drawString(font, label, x + 6, y + 3,
                withAlpha(active ? RGB_ACCENT : done ? (over ? RGB_TEXT : RGB_GAIN) : RGB_DIM, in), false);
            x += w;
        }
    }

    /**
     * The portrait look:
     * <ul>
     *   <li>In {@link Mode#BROWSE}: shows the highlighted origin cleanly on its own.</li>
     *   <li>In {@link Mode#PICKER}: merges only layers strictly before the current step so Step 1
     *       (Origin) never inherits visuals from a previously chosen Step 2 (Path), while Step 2
     *       (Path) combines the chosen Origin with the highlighted Path.</li>
     *   <li>In {@link Mode#MINE}: merges all chosen layers for the player's own active build.</li>
     * </ul>
     */
    private org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile previewProfile(
            ClientClasses.ClassInfo info) {
        if (mode == Mode.BROWSE) return info.visual();
        var profile = org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile.NONE;
        for (ClientClasses.LayerInfo other : ClientClasses.layers()) {
            if (other.id().equals(layer.id())) {
                if (mode == Mode.PICKER) break;
                continue;
            }
            var chosenId = ClientClasses.chosen(other.id());
            if (chosenId.isEmpty()) continue;
            for (ClientClasses.ClassInfo candidate : other.classes()) {
                if (candidate.id().equals(chosenId.get())) {
                    profile = profile.merge(candidate.visual());
                    break;
                }
            }
        }
        return profile.merge(info.visual());
    }

    /** Drops any custom skin slot that does not belong to {@code originPath}. */
    private static org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle sanitizeWornForOrigin(
            org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle raw, String originPath) {
        if (raw == null || raw.isEmpty()) {
            return org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY;
        }
        var clean = raw;
        for (var slot : org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot.values()) {
            String sid = clean.slotSkin(slot);
            if (sid.isEmpty()) continue;
            boolean valid = originPath != null && !originPath.isEmpty()
                && org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.byId(sid)
                    .map(e -> e.origin().equals(originPath)).orElse(false);
            if (!valid) clean = clean.withSlot(slot, "");
        }
        return clean;
    }

    /** Stand-in figure for the portrait studio with FPS-independent pose preview. */
    private net.minecraft.world.entity.LivingEntity portraitStand() {
        stand = PreviewStudio.ensureMannequin(stand);
        if (stand == null) return null;
        PreviewStudio.applyPose(stand, portraitPose, frameDt);
        return stand;
    }

    /** Interactive 3D portrait studio with ambient halo, pedestal shadow, zoom and pose buttons. */
    private void renderPortrait(GuiGraphics graphics, int dx, float in, int mouseX, int mouseY) {
        portraitHits.clear();
        hoveredPortraitBtn = 0;
        ClientClasses.ClassInfo info = selected();
        var player = portraitStand();
        if (info == null || player == null) return;

        int x0 = portraitX + dx + PAD;
        int x1 = portraitX + dx + portraitW - PAD;
        int y0 = portraitY + PAD;
        int y1 = portraitY + portraitH - PAD;
        int controlsH = 30;
        int stageBottom = y1 - controlsH;

        var profile = previewProfile(info);
        var wornStyle = (mode == Mode.MINE && minecraft != null && minecraft.player != null)
            ? sanitizeWornForOrigin(ClientVisuals.storedStyleOf(minecraft.player.getUUID()),
                ClientClasses.currentOriginPath())
            : null;
        boolean wearingLegendary = false;
        if (wornStyle != null && wornStyle.hasSkin()) {
            for (var slot : org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot.values()) {
                String sid = wornStyle.slotSkin(slot);
                if (!sid.isEmpty() && org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.byId(sid)
                        .map(org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.Entry::isLegendary)
                        .orElse(false)) {
                    wearingLegendary = true;
                    break;
                }
            }
        }
        int auraRgb = wearingLegendary
            ? org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.Rarity.LEGENDARY.rgb()
            : (profile.tint() == 0xFFFFFF ? RGB_ACCENT2 : profile.tint());

        int centerX = (x0 + x1) / 2;
        int bottomY = y0 + (int) ((stageBottom - y0) * 0.86f);
        int baseSize = Math.max(18, Math.min((int) ((x1 - x0) * 0.60f), (int) ((bottomY - y0) / 3.05f)));
        int size = Math.max(12, Math.round(baseSize * portraitZoom * (1f - 0.12f * portraitPop * portraitPop)));

        graphics.enableScissor(x0, y0, x1, stageBottom);
        // Layered ambient studio glow tinted softly with the origin's signature hue (or Legendary gold)
        graphics.fill(x0, y0, x1, stageBottom, withAlpha(auraRgb, (wearingLegendary ? 0.065f : 0.045f) * in));
        for (int ring = 4; ring >= 1; ring--) {
            int halfW = Math.round(size * (0.28f + ring * 0.18f));
            int halfH = Math.round(size * (0.45f + ring * 0.24f));
            int cy = bottomY - Math.round(size * 0.95f);
            rounded(graphics, Math.max(x0 + 2, centerX - halfW), Math.max(y0 + 2, cy - halfH),
                Math.min(x1 - 2, centerX + halfW), Math.min(stageBottom - 2, cy + halfH),
                withAlpha(auraRgb, (wearingLegendary ? 0.042f : 0.032f) * in));
        }
        // Subtle floating molten-gold motes when wearing any Legendary cosmetic piece
        if (wearingLegendary) {
            long ms = Util.getMillis();
            int spanW = Math.max(18, x1 - x0 - 10);
            int spanH = Math.max(24, stageBottom - y0 - 14);
            for (int m = 0; m < 8; m++) {
                float cycle = ((ms * (0.00014f + (m % 3) * 0.00004f)) + m * 0.191f) % 1.0f;
                int mx = x0 + 5 + Math.round((((m * 41 + 11) % 100) / 100f) * spanW
                    + Mth.sin(cycle * 6.283f + m) * 3.5f);
                int my = stageBottom - 6 - Math.round(cycle * spanH);
                float ma = Mth.sin(cycle * (float) Math.PI) * 0.50f * in;
                graphics.fill(mx, my, mx + 1, my + ((m % 3 == 0) ? 2 : 1),
                    withAlpha((m % 2 == 0) ? 0xFFE48A : auraRgb, ma));
            }
        }
        // Grounded pedestal shadow under feet
        for (int step = 0; step < 3; step++) {
            int half = Math.round(size * (0.58f - step * 0.14f));
            graphics.fill(centerX - half, bottomY - 2 + step, centerX + half, bottomY + step,
                withAlpha(0x04050A, (0.38f - step * 0.09f) * in));
        }

        ClientVisuals.preview(profile);
        ClientVisuals.previewStyle(wornStyle != null
            ? wornStyle
            : org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle.EMPTY);
        try {
            PreviewStudio.renderEntity(graphics, centerX, bottomY, size, portraitSpin, portraitPitch, player);
        } finally {
            ClientVisuals.preview(null);
            ClientVisuals.previewStyle(null);
        }

        // Subtle height/size badge and fading zoom pill in top-right
        int badgeY = y0 + 2;
        if (Math.abs(profile.height() - 1.0F) > 0.015F || Math.abs(profile.width() - 1.0F) > 0.015F) {
            String badge = String.format(Locale.ROOT, "%.2f×", profile.height());
            int bw = font.width(badge) + 6;
            rounded(graphics, x1 - bw - 2, badgeY, x1 - 2, badgeY + 11, withAlpha(RGB_PANEL, 0.85f * in));
            frame(graphics, x1 - bw - 2, badgeY, x1 - 2, badgeY + 11, withAlpha(RGB_EDGE, 0.8f * in));
            graphics.drawString(font, badge, x1 - bw + 1, badgeY + 2, withAlpha(RGB_ACCENT2, in), false);
            badgeY += 13;
        }
        float pZoomFade = Mth.clamp(1.0f - (Util.getMillis() - portraitZoomAt) / 1300f, 0f, 1f);
        if (pZoomFade > 0.04f) {
            String zLbl = Math.round(portraitZoom * 100f) + "%";
            int zw = font.width(zLbl) + 6;
            rounded(graphics, x1 - zw - 2, badgeY, x1 - 2, badgeY + 11, withAlpha(RGB_PANEL, 0.85f * pZoomFade * in));
            frame(graphics, x1 - zw - 2, badgeY, x1 - 2, badgeY + 11, withAlpha(RGB_ACCENT, 0.72f * pZoomFade * in));
            graphics.drawString(font, zLbl, x1 - zw + 1, badgeY + 2, withAlpha(RGB_ACCENT, pZoomFade * in), false);
        }
        graphics.disableScissor();

        // Compact interactive studio controls: < | pause/play | > | flip | pose
        int cy = stageBottom + 1;
        int btnH = 15;
        boolean showFlip = (x1 - x0) >= 106;
        int btnW = showFlip && (x1 - x0) < 126 ? 14 : 16;
        int iconCount = showFlip ? 4 : 3;
        int iconsW = iconCount * btnW + (iconCount - 1) * 2;
        String poseText = Component.translatable(PreviewStudio.poseTranslationKey(portraitPose)).getString();
        int poseW = Math.min(x1 - x0 - iconsW - 4, Math.max(26, font.width(poseText) + 8));
        boolean showPose = poseW >= 24;
        int groupW = iconsW + (showPose ? 3 + poseW : 0);
        int cx = centerX - groupW / 2;

        drawMiniIconControl(graphics, cx, cy, btnW, btnH, GuiIcons::arrowLeft, 1, false, in, mouseX, mouseY);
        cx += btnW + 2;
        drawMiniIconControl(graphics, cx, cy, btnW, btnH,
            portraitPaused ? GuiIcons::play : GuiIcons::pause, 2, portraitPaused, in, mouseX, mouseY);
        cx += btnW + 2;
        drawMiniIconControl(graphics, cx, cy, btnW, btnH, GuiIcons::arrowRight, 3, false, in, mouseX, mouseY);
        cx += btnW + 2;
        if (showFlip) {
            drawMiniIconControl(graphics, cx, cy, btnW, btnH, GuiIcons::flipView, 5, false, in, mouseX, mouseY);
            cx += btnW + 2;
        }
        cx += 1;
        if (showPose) {
            String trimmedPose = font.width(poseText) > poseW - 4
                ? font.plainSubstrByWidth(poseText, Math.max(8, poseW - 8)) + "…" : poseText;
            drawMiniControl(graphics, cx, cy, poseW, btnH, trimmedPose, 4, portraitPose != 0, in, mouseX, mouseY);
        }

        // Origin name caption at bottom
        String label = info.name().getString();
        int maxLabel = x1 - x0 - 4;
        if (font.width(label) > maxLabel) label = font.plainSubstrByWidth(label, Math.max(8, maxLabel - 6)) + "…";
        int labelX = centerX - font.width(label) / 2;
        graphics.drawString(font, label, labelX, y1 - 10, withAlpha(RGB_ACCENT, in), false);
    }

    private void drawMiniIconControl(GuiGraphics graphics, int x, int y, int w, int h,
                                     YggButton.IconPainter icon, int id, boolean active,
                                     float in, int mouseX, int mouseY) {
        MiniHit hit = new MiniHit(x, y, w, h, id);
        portraitHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);
        if (over) hoveredPortraitBtn = id;
        int accent = active ? RGB_ACCENT : RGB_ACCENT2;
        rounded(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_CARD, (over ? 0.24f : active ? 0.16f : 0.85f) * in));
        frame(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_EDGE, (over || active ? 0.85f : 0.65f) * in));
        icon.paint(graphics, x + (w - 7) / 2, y + (h - 7) / 2,
            withAlpha(over || active ? RGB_TEXT : RGB_DIM, in));
    }

    private void drawMiniControl(GuiGraphics graphics, int x, int y, int w, int h, String label,
                                 int id, boolean active, float in, int mouseX, int mouseY) {
        MiniHit hit = new MiniHit(x, y, w, h, id);
        portraitHits.add(hit);
        boolean over = hit.contains(mouseX, mouseY);
        if (over) hoveredPortraitBtn = id;
        int accent = active ? RGB_ACCENT : RGB_ACCENT2;
        rounded(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_CARD, (over ? 0.24f : active ? 0.16f : 0.85f) * in));
        frame(graphics, x, y, x + w, y + h,
            withAlpha(over || active ? accent : RGB_EDGE, (over || active ? 0.85f : 0.65f) * in));
        int tx = x + (w - font.width(label)) / 2;
        graphics.drawString(font, label, tx, y + (h - 8) / 2,
            withAlpha(over || active ? RGB_TEXT : RGB_DIM, in), false);
    }

    private void renderList(GuiGraphics graphics, int dx, float in) {
        int visible = visibleRows();
        listScrollTarget = Mth.clamp(listScrollTarget, 0, Math.max(0, shown.size() - visible));
        boolean scrolls = shown.size() > visible;

        int top = listY + PAD;
        int bottom = listY + listH - PAD;
        int x0 = listX + dx + PAD;
        int x1 = listX + dx + listW - PAD - (scrolls ? SCROLL_W + SCROLL_GAP : 0);

        long sinceList = Util.getMillis() - listChangedAt;
        ResourceLocation currentChosenId = mode != Mode.MINE
            ? ClientClasses.chosen(layer.id()).orElse(null) : null;
        graphics.enableScissor(x0, top, x1, bottom);
        int visibleIdx = 0;
        for (int index = 0; index < shown.size(); index++) {
            int rowY = (int) (top + index * ROW - listScroll);
            if (rowY + ROW < top || rowY > bottom) continue;
            long staggerDelay = Math.min(visibleIdx++, 8) * 10L;
            float rowIn = in * Mth.clamp((sinceList - staggerDelay) / 100f, 0f, 1f);
            if (rowIn < 0.035f) continue;

            ClientClasses.ClassInfo info = shown.get(index);
            boolean isPicked = index == picked;
            boolean isHovered = index == hovered;
            boolean isCurrent = currentChosenId != null && currentChosenId.equals(info.id());
            int rowBottom = rowY + ROW - 3;
            int tint = IMPACT_TINTS[Mth.clamp(info.impact(), 0, 3)];

            rounded(graphics, x0, rowY, x1, rowBottom,
                withAlpha(tint, (isPicked ? 0.13f : isHovered ? 0.10f : 0.06f) * rowIn));
            if (isHovered && !isPicked) {
                rounded(graphics, x0, rowY, x1, rowBottom, withAlpha(0xFFFFFF, 0.09f * hoverAlpha * rowIn));
            } else if (!isPicked && index > 0) {
                graphics.fill(x0 + 8, rowY - 1, x1 - 8, rowY, withAlpha(RGB_EDGE, 0.45f * rowIn));
            }

            int slotX = x0 + 5;
            int slotY = rowY + 3;
            int slotSize = 23;
            rounded(graphics, slotX, slotY, slotX + slotSize, slotY + slotSize, withAlpha(0x090B12, 0.55f * rowIn));
            frame(graphics, slotX, slotY, slotX + slotSize, slotY + slotSize,
                withAlpha(isPicked ? RGB_ACCENT : (isCurrent ? RGB_GAIN : tint), (isPicked ? 0.72f : isCurrent ? 0.65f : 0.35f) * rowIn));
            float hoverLift = isHovered && !isPicked ? hoverAlpha * 1.5f : 0f;
            float scale = isPicked
                ? 1.12f + Mth.sin((Util.getMillis() % 2400L) / 2400f * (float) Math.PI * 2f) * 0.04f
                : 1.02f + hoverLift * 0.05f;
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(slotX + slotSize / 2f + hoverLift, slotY + slotSize / 2f, 0f);
            pose.scale(scale, scale, 1f);
            pose.translate(-8f, -8f, 0f);
            graphics.renderItem(info.icon(), 0, 0);
            pose.popPose();

            int iconSize = 18;
            int iconX = x1 - 4 - iconSize;
            int rightLimitX = iconX - 4;
            if (isCurrent) {
                int checkX = (info.impact() > 0 ? iconX - 13 : x1 - 15);
                int checkY = rowY + (ROW - 3 - 11) / 2;
                GuiIcons.check(graphics, checkX, checkY, withAlpha(RGB_GAIN, rowIn));
                rightLimitX = checkX - 3;
            }
            int nameX = slotX + slotSize + 6;
            int nameMax = Math.max(10, rightLimitX - nameX);
            String name = info.name().getString();
            if (font.width(name) > nameMax) name = font.plainSubstrByWidth(name, nameMax - 6) + "…";
            Component subtitle = rowSubtitle(info);
            graphics.drawString(font, name, nameX + (int) hoverLift, rowY + (subtitle == null ? 11 : 5),
                withAlpha(isPicked ? RGB_ACCENT : (isCurrent ? RGB_GAIN : RGB_TEXT), rowIn), false);
            if (subtitle != null) {
                String sub = subtitle.getString();
                if (font.width(sub) > nameMax) sub = font.plainSubstrByWidth(sub, nameMax - 6) + "…";
                graphics.drawString(font, sub, nameX + (int) hoverLift, rowY + 16,
                    withAlpha(RGB_DIM, 0.85f * rowIn), false);
            }
            drawImpact(graphics, info.impact(), iconX, rowY + (ROW - 3 - iconSize) / 2, iconSize,
                (isPicked ? 1f : 0.86f) * rowIn);
        }
        if (!shown.isEmpty()) {
            int glideY = (int) (top + selectionGlide * ROW - listScroll);
            int glideBottom = glideY + ROW - 3;
            float pulse = 0.5f + 0.5f * Mth.sin((Util.getMillis() % 2400L) / 2400f * (float) Math.PI * 2f);
            rounded(graphics, x0, glideY, x1, glideBottom,
                withAlpha(RGB_ACCENT, (0.14f + 0.05f * pulse) * in));
            frame(graphics, x0, glideY, x1, glideBottom,
                withAlpha(RGB_ACCENT, (0.35f + 0.2f * pulse) * in));
            graphics.fill(x0 + 1, glideY + 4, x0 + 3, glideBottom - 4, withAlpha(RGB_ACCENT, in));
        }
        graphics.disableScissor();

        if (scrolls) {
            int track = bottom - top;
            int barH = Math.max(16, track * visible / Math.max(1, shown.size()));
            float ratio = listScroll / Math.max(1f, (shown.size() - visible) * (float) ROW);
            int barY = top + (int) ((track - barH) * Mth.clamp(ratio, 0f, 1f));
            scrollbar(graphics, listX + dx + listW - PAD - SCROLL_W, top, track, barY, barH, in);
            listBar = new Bar(listX + listW - PAD - SCROLL_W, top, track, barY, barH, shown.size() - visible);
        } else {
            listBar = null;
        }
    }

    /** Impact icon (32x32 textures): silver skull -> gold horned -> crimson spiked. Zero impact has no icon. */
    private void drawImpact(GuiGraphics graphics, int impact, int x, int y, int size, float in) {
        ResourceLocation icon = IMPACT_ICONS[Mth.clamp(impact, 0, 3)];
        float alpha = Mth.clamp(in, 0f, 1f);
        if (icon == null || alpha <= 0.01f) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.setColor(1f, 1f, 1f, alpha);
        graphics.blit(icon, x, y, size, size, 0f, 0f, 32, 32, 32, 32);
        graphics.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    private Component impactLabel(int impact) {
        return Component.translatable("gui.yggdrasil_origins.picker.impact." + Mth.clamp(impact, 0, 3));
    }

    private record Row(Component text, FormattedCharSequence seq, boolean impact, int rgb, int height,
                       FormattedCharSequence tail, int tailX, int tailRgb, int indent, int senseBadge,
                       boolean activeNow, String conditionTag) {
        Row(Component text, FormattedCharSequence seq, boolean impact, int rgb, int height) {
            this(text, seq, impact, rgb, height, null, 0, 0, 0, Integer.MIN_VALUE, false, "");
        }

        Row(Component text, FormattedCharSequence seq, boolean impact, int rgb, int height,
            FormattedCharSequence tail, int tailX, int tailRgb, int indent) {
            this(text, seq, impact, rgb, height, tail, tailX, tailRgb, indent, Integer.MIN_VALUE, false, "");
        }
    }

    private record CardSpan(int startY, int endY, int rgb, boolean activeNow) { }

    /** The flavour colour: the ability's own hue, pulled most of the way into the panel. */
    private static int muted(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        int pr = (RGB_PANEL >> 16) & 0xFF, pg = (RGB_PANEL >> 8) & 0xFF, pb = RGB_PANEL & 0xFF;
        return ((r + pr) / 2 << 16) | ((g + pg) / 2 << 8) | (b + pb) / 2;
    }

    static int senseColour(int sense) {
        return sense > 0 ? RGB_GAIN : sense < 0 ? RGB_COST : RGB_MIXED;
    }

    static String senseMark(int sense) {
        return sense > 0 ? "+" : sense < 0 ? "-" : "~";
    }

    private static final java.util.regex.Pattern NUMBER =
        java.util.regex.Pattern.compile("[+\\-−]?\\d+(?:[.,]\\d+)?%?");

    static Component highlightNumbers(String text) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        java.util.regex.Matcher m = NUMBER.matcher(text);
        int from = 0;
        while (m.find()) {
            if (m.start() > from) out.append(Component.literal(text.substring(from, m.start())));
            out.append(Component.literal(m.group()).withColor(RGB_TEXT));
            from = m.end();
        }
        if (from < text.length()) out.append(Component.literal(text.substring(from)));
        return out;
    }

    private static int dim(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return ((r * 3 / 4) << 16) | ((g * 3 / 4) << 8) | (b * 3 / 4);
    }

    private void block(List<Row> rows, Component body, String headingKey, int rgb, int innerW) {
        String text = body.getString();
        if (text.isEmpty() || text.startsWith("origin.")) return;
        rows.add(new Row(null, null, false, 0, 5));
        rows.add(new Row(Component.translatable(headingKey), null, false, rgb, 11));
        for (FormattedCharSequence line : font.split(body, innerW - 6)) {
            rows.add(new Row(null, line, false, dim(rgb), 10));
        }
    }

    private void renderDetails(GuiGraphics graphics, int dx, float in, int mouseX, int mouseY) {
        emptyResetHit = null;
        ClientClasses.ClassInfo info = selected();
        int top = detailY + PAD;
        int bottom = detailY + detailH - PAD;
        int x0 = detailX + dx + PAD;
        int x1 = detailX + dx + detailW - PAD - SCROLL_W - SCROLL_GAP;
        int innerX = x0 + 6;
        int innerW = x1 - innerX;
        float fade = detailsFade() * in;

        if (info == null) {
            Component empty = Component.translatable("gui.yggdrasil_origins.picker.empty");
            int cy = top + Math.max(20, (bottom - top) / 2 - 16);
            graphics.drawString(font, empty, x0 + Math.max(6, (x1 - x0 - font.width(empty)) / 2),
                cy, withAlpha(RGB_DIM, in), false);
            boolean canReset = hasSearchAndFilters()
                && (impactFilter > 0 || (search != null && !search.getValue().isEmpty()));
            if (canReset) {
                String lbl = Component.translatable("gui.yggdrasil_origins.customise.filter.reset").getString();
                int rw = font.width(lbl) + 16;
                int rx = x0 + Math.max(6, (x1 - x0 - rw) / 2);
                int ry = cy + 16;
                emptyResetHit = new MiniHit(rx, ry, rw, 18, 99);
                boolean over = emptyResetHit.contains(mouseX, mouseY);
                rounded(graphics, rx, ry, rx + rw, ry + 18,
                    withAlpha(RGB_ACCENT2, (over ? 0.26f : 0.14f) * in));
                frame(graphics, rx, ry, rx + rw, ry + 18,
                    withAlpha(RGB_ACCENT2, (over ? 0.95f : 0.65f) * in));
                graphics.drawString(font, lbl, rx + (rw - font.width(lbl)) / 2, ry + 5,
                    withAlpha(over ? RGB_TEXT : RGB_ACCENT2, in), false);
            }
            return;
        }

        boolean isCurrentChosen = mode != Mode.MINE
            && ClientClasses.chosen(layer.id()).map(id -> id.equals(info.id())).orElse(false);

        int gains = 0, costs = 0, mixed = 0;
        for (ClientClasses.PowerInfo p : info.powers()) {
            if (p.sense() > 0) gains++;
            else if (p.sense() < 0) costs++;
            else mixed++;
        }

        List<Row> rows = new ArrayList<>();
        List<CardSpan> cards = new ArrayList<>();
        int cursorY = 0;

        boolean hasCrest = !info.icon().isEmpty();
        int headerIndent = hasCrest ? 34 : 0;
        rows.add(new Row(info.name().copy().withStyle(ChatFormatting.BOLD), null, false, RGB_ACCENT, 15,
            null, 0, 0, headerIndent));
        cursorY += 15;
        rows.add(new Row(Component.translatable("gui.yggdrasil_origins.picker.impact"), null, true, RGB_DIM, 21,
            null, 0, 0, headerIndent));
        cursorY += 21;
        for (FormattedCharSequence line : font.split(info.description(), innerW)) {
            rows.add(new Row(null, line, false, RGB_TEXT, 10));
            cursorY += 10;
        }
        int beforeBlocks = rows.size();
        block(rows, info.gives(), "gui.yggdrasil_origins.picker.gives", RGB_GAIN, innerW);
        block(rows, info.pays(), "gui.yggdrasil_origins.picker.pays", RGB_COST, innerW);
        for (int i = beforeBlocks; i < rows.size(); i++) cursorY += rows.get(i).height();

        if (!info.powers().isEmpty()) {
            rows.add(new Row(null, null, false, 0, 7));
            cursorY += 7;
            rows.add(new Row(Component.translatable("gui.yggdrasil_origins.picker.powers"),
                null, false, RGB_ACCENT2, 14));
            cursorY += 14;
        }

        List<ClientClasses.PowerInfo> ordered = new ArrayList<>(info.powers());
        ordered.sort(java.util.Comparator.comparingInt(ClientClasses.PowerInfo::sense).reversed());
        int cardPadX = 6;
        for (ClientClasses.PowerInfo power : ordered) {
            int rgb = senseColour(power.sense());
            boolean activeNow = mode == Mode.MINE && ClientHud.isMarkActive(power.id());
            int cardTop = cursorY;
            rows.add(new Row(null, null, false, 0, 4));
            cursorY += 4;
            rows.add(new Row(power.name(), null, false, rgb, 12, null, 0, 0, cardPadX + 12,
                power.sense(), activeNow, power.conditionTag()));
            cursorY += 12;

            String text = power.description().getString();
            int cut = text.lastIndexOf('\n');
            String effect = cut < 0 ? text : text.substring(0, cut);
            String flavour = cut < 0 ? "" : text.substring(cut + 1).trim();
            int textW = Math.max(40, innerW - cardPadX - 8);
            List<FormattedCharSequence> lines = font.split(highlightNumbers(effect), textW);
            for (FormattedCharSequence line : lines) {
                rows.add(new Row(null, line, false, dim(rgb), 10, null, 0, 0, cardPadX));
                cursorY += 10;
            }
            if (!flavour.isEmpty()) {
                Component quote = Component.translatable("gui.yggdrasil_origins.picker.flavor", flavour)
                    .withStyle(ChatFormatting.ITALIC);
                int tailRgb = muted(rgb);
                int gap = 4;
                int lastW = lines.isEmpty() ? -gap : font.width(lines.get(lines.size() - 1));
                if (!lines.isEmpty() && lastW + gap + font.width(quote) * FLAVOUR_SCALE <= textW) {
                    Row last = rows.remove(rows.size() - 1);
                    rows.add(new Row(null, last.seq(), false, last.rgb(), last.height(),
                        quote.getVisualOrderText(), lastW + gap, tailRgb, cardPadX));
                } else {
                    for (FormattedCharSequence line : font.split(quote, (int) (textW / FLAVOUR_SCALE))) {
                        rows.add(new Row(null, null, false, 0, 8, line, 0, tailRgb, cardPadX));
                        cursorY += 8;
                    }
                }
            }
            rows.add(new Row(null, null, false, 0, 4));
            cursorY += 4;
            cards.add(new CardSpan(cardTop, cursorY, rgb, activeNow));
            rows.add(new Row(null, null, false, 0, 4));
            cursorY += 4;
        }

        int total = cursorY;
        int track = bottom - top;
        int maxScroll = Math.max(0, total - track);
        detailScrollTarget = Mth.clamp(detailScrollTarget, 0, maxScroll);
        detailScroll = Mth.clamp(detailScroll, 0f, maxScroll);

        graphics.enableScissor(x0, top, x1, bottom);
        // Prominent 28x28 framed origin crest at top-left of details dossier
        if (hasCrest) {
            int crestY = (int) (top - detailScroll + 2);
            int crestSize = 28;
            if (crestY + crestSize > top && crestY < bottom) {
                int crestAura = info.visual().tint() == 0xFFFFFF ? RGB_ACCENT : info.visual().tint();
                rounded(graphics, innerX, crestY, innerX + crestSize, crestY + crestSize,
                    withAlpha(RGB_CARD, 0.94f * in));
                graphics.fill(innerX + 2, crestY + 2, innerX + crestSize - 2, crestY + crestSize - 2,
                    withAlpha(crestAura, 0.12f * in));
                frame(graphics, innerX, crestY, innerX + crestSize, crestY + crestSize,
                    withAlpha(RGB_ACCENT, 0.78f * in));
                var pose = graphics.pose();
                pose.pushPose();
                pose.translate(innerX + crestSize / 2f, crestY + crestSize / 2f, 0f);
                pose.scale(1.35f, 1.35f, 1f);
                pose.translate(-8f, -8f, 0f);
                graphics.renderItem(info.icon(), 0, 0);
                pose.popPose();
            }
        }

        // Draw subtle tinted ability cards behind ability text — locked to the exact same fade as their content
        float activePulse = 0.60f + 0.40f * Mth.sin((Util.getMillis() % 1800L) / 1800f * (float) Math.PI * 2f);
        if (fade >= 0.035f) {
            for (CardSpan card : cards) {
                int cy0 = (int) (top + card.startY() - detailScroll);
                int cy1 = (int) (top + card.endY() - detailScroll);
                if (cy1 <= top || cy0 >= bottom) continue;
                rounded(graphics, x0 + 2, cy0, x1 - 2, cy1, fillAlpha(RGB_CARD, 0.78f * fade));
                graphics.fill(x0 + 3, cy0 + 1, x1 - 3, cy1 - 1,
                    fillAlpha(card.rgb(), (card.activeNow() ? 0.11f : 0.05f) * fade));
                frame(graphics, x0 + 2, cy0, x1 - 2, cy1,
                    fillAlpha(card.rgb(), (card.activeNow() ? 0.48f + 0.30f * activePulse : 0.28f) * fade));
                graphics.fill(x0 + 2, cy0 + 2, x0 + 4, cy1 - 2, fillAlpha(card.rgb(), 0.92f * fade));
            }
        }

        int y = (int) (top - detailScroll);
        int index = 0;
        for (Row row : rows) {
            if (y + row.height() > top && y < bottom) {
                float alpha = (index == 0 && row.rgb() == RGB_ACCENT) ? in : fade;
                if (alpha >= 0.035f) {
                    int rx = innerX + row.indent();
                    if (row.impact()) {
                        graphics.drawString(font, row.text(), rx, y + 4, withAlpha(row.rgb(), alpha), false);
                        int iconX = rx + font.width(row.text()) + 5;
                        drawImpact(graphics, info.impact(), iconX, y - 2, 20, alpha);
                        Component impLbl = impactLabel(info.impact());
                        int impLblX = iconX + (info.impact() > 0 ? 23 : 0);
                        graphics.drawString(font, impLbl, impLblX, y + 4,
                            withAlpha(IMPACT_TINTS[Mth.clamp(info.impact(), 0, 3)], alpha), false);

                        // Compact +gains / ~mixed / -costs balance chips right-aligned on the impact line
                        if (!info.powers().isEmpty()) {
                            int chipX = x1 - 4;
                            int lblEnd = impLblX + font.width(impLbl) + 6;
                            if (costs > 0 && chipX - 24 > lblEnd) {
                                chipX = drawStatChip(graphics, chipX, y + 2, "-" + costs, RGB_COST, alpha) - 4;
                            }
                            if (mixed > 0 && chipX - 24 > lblEnd) {
                                chipX = drawStatChip(graphics, chipX, y + 2, "~" + mixed, RGB_MIXED, alpha) - 4;
                            }
                            if (gains > 0 && chipX - 24 > lblEnd) {
                                drawStatChip(graphics, chipX, y + 2, "+" + gains, RGB_GAIN, alpha);
                            }
                        }
                    } else if (row.text() != null) {
                        if (row.senseBadge() != Integer.MIN_VALUE) {
                            int badgeCol = fillAlpha(row.rgb(), alpha);
                            int bx = rx - 12;
                            if (row.senseBadge() > 0) GuiIcons.badgeGain(graphics, bx, y, badgeCol);
                            else if (row.senseBadge() < 0) GuiIcons.badgeCost(graphics, bx, y, badgeCol);
                            else GuiIcons.badgeMixed(graphics, bx, y, badgeCol);
                        } else if (row.rgb() == RGB_ACCENT2) {
                            graphics.fill(x0 + 1, y - 1, x0 + 3, y + 9, fillAlpha(RGB_ACCENT2, 0.8f * alpha));
                        }
                        if (index == 0 && row.rgb() == RGB_ACCENT) {
                            var titlePose = graphics.pose();
                            titlePose.pushPose();
                            titlePose.translate(rx, y + 1, 0f);
                            titlePose.scale(1.15f, 1.15f, 1f);
                            graphics.drawString(font, row.text(), 0, 0, withAlpha(row.rgb(), alpha), true);
                            titlePose.popPose();
                            if (isCurrentChosen) {
                                String curText = "✓ " + Component.translatable("gui.yggdrasil_origins.picker.current_badge").getString();
                                int titleEnd = rx + Math.round(font.width(row.text()) * 1.15f) + 6;
                                if (x1 - 4 - (font.width(curText) + 8) > titleEnd) {
                                    drawStatChip(graphics, x1 - 4, y, curText, RGB_GAIN, alpha);
                                }
                            }
                        } else {
                            graphics.drawString(font, row.text(), rx, y, withAlpha(row.rgb(), alpha), false);
                            int chipRight = x1 - 6;
                            int nameEnd = rx + font.width(row.text()) + 6;
                            if (row.conditionTag() != null && !row.conditionTag().isEmpty()
                                    && YggdrasilOrigins.config().showConditionBadges) {
                                String condText = Component.translatable("gui.yggdrasil_origins.cond." + row.conditionTag())
                                    .getString();
                                if (chipRight - (font.width(condText) + 8) > nameEnd) {
                                    chipRight = drawStatChip(graphics, chipRight, y - 2, condText,
                                        conditionColour(row.conditionTag()), alpha * 0.94f) - 4;
                                }
                            }
                            if (row.activeNow()) {
                                String liveText = Component.translatable("gui.yggdrasil_origins.picker.power_active").getString();
                                if (chipRight - (font.width(liveText) + 8) > nameEnd) {
                                    drawStatChip(graphics, chipRight, y - 2, liveText, row.rgb(), alpha * (0.78f + 0.22f * activePulse));
                                }
                            }
                        }
                    } else if (row.seq() != null) {
                        graphics.drawString(font, row.seq(), rx, y, withAlpha(row.rgb(), alpha), false);
                    }
                    if (row.tail() != null) {
                        graphics.pose().pushPose();
                        graphics.pose().translate(rx + row.tailX(), y + 9 * (1f - FLAVOUR_SCALE), 0f);
                        graphics.pose().scale(FLAVOUR_SCALE, FLAVOUR_SCALE, 1f);
                        graphics.drawString(font, row.tail(), 0, 0, withAlpha(row.tailRgb(), alpha), false);
                        graphics.pose().popPose();
                    }
                }
            }
            y += row.height();
            index++;
        }
        if (maxScroll > 0) {
            graphics.fillGradient(x0, bottom - 7, x1, bottom,
                fillAlpha(0x000000, 0f), fillAlpha(0x05060C, 0.6f * in));
        }
        graphics.disableScissor();

        if (maxScroll > 0) {
            int barH = Math.max(16, track * track / Math.max(1, total));
            int barY = top + (int) ((track - barH) * Mth.clamp(detailScroll / (float) maxScroll, 0f, 1f));
            scrollbar(graphics, detailX + dx + detailW - PAD - SCROLL_W, top, track, barY, barH, in);
            detailBar = new Bar(detailX + detailW - PAD - SCROLL_W, top, track, barY, barH, maxScroll);
        } else {
            detailBar = null;
        }
    }

    /** Distinct, readable tint for each automatic condition badge category. */
    private static int conditionColour(String tag) {
        return switch (tag) {
            case "night", "dark" -> 0x9B8CFF;
            case "sun", "bright" -> 0xF5C257;
            case "water" -> 0x5CC8FF;
            case "snow", "storm" -> 0x9CE6FF;
            case "lava", "fire", "nether" -> 0xFF8C52;
            case "dry" -> 0xE8B468;
            case "pack", "high_hp", "terrain" -> 0x6ED49B;
            case "alone", "low_hp" -> 0xF08080;
            case "shield", "gear", "combat" -> 0x8CB8E8;
            default -> 0xB8C4D8;
        };
    }

    /** Draws a compact right-aligned badge chip and returns its left edge X. */
    private int drawStatChip(GuiGraphics graphics, int rightX, int y, String text, int rgb, float alpha) {
        int w = font.width(text) + 8;
        int x0 = rightX - w;
        rounded(graphics, x0, y, rightX, y + 12, fillAlpha(rgb, 0.14f * alpha));
        frame(graphics, x0, y, rightX, y + 12, fillAlpha(rgb, 0.55f * alpha));
        graphics.drawString(font, text, x0 + 4, y + 2, withAlpha(rgb, alpha), false);
        return x0;
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // A click anywhere but the search box hands the keys back to the screen: with the box still
        // focused, F, R, Space and K went on typing into it instead of turning, rolling or opening.
        // The box shows its Ctrl+F hint again, and a click on it (or Ctrl+F) brings the typing back.
        if (search != null && search.isFocused() && !search.overFrame(mouseX, mouseY)) {
            search.setFocused(false);
            if (getFocused() == search) setFocused(null);
        }
        // Right-click portrait to reset spin, pitch, zoom and pose
        if (button == 1 && portraitW > 0 && mouseX >= portraitX && mouseX <= portraitX + portraitW
                && mouseY >= portraitY && mouseY <= portraitY + portraitH) {
            portraitSpin = 0f;
            portraitPitch = 8.0f;
            portraitZoom = 1.0f;
            portraitPose = 0;
            portraitPaused = false;
            turnedByHandAt = 0L;
            UiSounds.camera();
            return true;
        }
        if (button == 0) {
            if (mode == Mode.PICKER && !stepHits.isEmpty()) {
                List<ClientClasses.LayerInfo> all = ClientClasses.layers();
                for (MiniHit hit : stepHits) {
                    if (hit.contains(mouseX, mouseY) && hit.id() >= 0 && hit.id() < all.size()) {
                        UiSounds.back();
                        goBackTo(all.get(hit.id()).id());
                        return true;
                    }
                }
            }
            if (emptyResetHit != null && emptyResetHit.contains(mouseX, mouseY)) {
                impactFilter = -1;
                updateFilterButtons();
                if (search != null) search.setValue("");
                applyFilter();
                UiSounds.resetSlot();
                return true;
            }
            // Portrait mini studio buttons
            for (MiniHit hit : portraitHits) {
                if (hit.contains(mouseX, mouseY)) {
                    switch (hit.id()) {
                        case 1 -> { portraitSpin = (portraitSpin - 30f + 360f) % 360f; turnedByHandAt = Util.getMillis(); }
                        case 2 -> portraitPaused = !portraitPaused;
                        case 3 -> { portraitSpin = (portraitSpin + 30f) % 360f; turnedByHandAt = Util.getMillis(); }
                        case 4 -> portraitPose = (portraitPose + 1) % 4;
                        case 5 -> { portraitSpin = (portraitSpin + 180f) % 360f; turnedByHandAt = Util.getMillis(); }
                        default -> { }
                    }
                    UiSounds.camera();
                    return true;
                }
            }
            // Scrollbar grab
            Bar bar = listBar != null && listBar.hit(mouseX, mouseY) ? listBar
                : detailBar != null && detailBar.hit(mouseX, mouseY) ? detailBar : null;
            if (bar != null) {
                dragging = bar == listBar ? 1 : 2;
                boolean onThumb = mouseY >= bar.barY() && mouseY <= bar.barY() + bar.barH();
                grabOffset = onThumb ? mouseY - bar.barY() : bar.barH() / 2.0;
                dragBar(mouseY);
                return true;
            }
            if (portraitW > 0 && mouseX >= portraitX && mouseX <= portraitX + portraitW
                && mouseY >= portraitY && mouseY <= portraitY + portraitH) {
                long now = Util.getMillis();
                if (now - lastPortraitClickAt <= 280L) {
                    lastPortraitClickAt = 0L;
                    portraitSpin = 0f;
                    portraitPitch = 8.0f;
                    portraitZoom = 1.0f;
                    portraitPaused = false;
                    turnedByHandAt = 0L;
                    UiSounds.camera();
                    return true;
                }
                lastPortraitClickAt = now;
                dragging = 3;
                return true;
            }
        }
        if (button == 0 && mouseX >= listX + PAD && mouseX <= listX + listW - PAD
            && mouseY >= listY + PAD && mouseY <= listY + listH - PAD) {
            int index = (int) ((mouseY - listY - PAD + listScroll) / ROW);
            if (index >= 0 && index < shown.size()) {
                long now = Util.getMillis();
                boolean doubleClick = index == lastClickIndex && now - lastClickTime < 350L;
                select(index);
                lastClickIndex = index;
                lastClickTime = now;
                if (doubleClick && mode == Mode.PICKER) {
                    UiSounds.confirm();
                    choose();
                }
                return true;
            }
        }
        return dispatchWidgetMouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && (dragging == 1 || dragging == 2)) {
            dragBar(mouseY);
            return true;
        }
        if (button == 0 && dragging == 3) {
            portraitSpin = (portraitSpin + (float) dragX * 1.2f) % 360f;
            portraitPitch = Mth.clamp(portraitPitch + (float) dragY * 0.65f, -24.0f, 28.0f);
            turnedByHandAt = Util.getMillis();
            return true;
        }
        return dispatchWidgetMouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging != 0) {
            dragging = 0;
            return true;
        }
        return dispatchWidgetMouseReleased(mouseX, mouseY, button);
    }

    private void dragBar(double mouseY) {
        Bar bar = dragging == 1 ? listBar : dragging == 2 ? detailBar : null;
        if (bar == null) return;
        scrolledAt = Util.getMillis();
        float room = Math.max(1, bar.track() - bar.barH());
        float ratio = Mth.clamp((float) (mouseY - grabOffset - bar.top()) / room, 0f, 1f);
        if (dragging == 1) {
            listScrollTarget = Math.round(ratio * bar.max());
            listScroll = listScrollTarget * (float) ROW;
        } else {
            detailScrollTarget = Math.round(ratio * bar.max());
            detailScroll = detailScrollTarget;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (portraitW > 0 && mouseX >= portraitX && mouseX <= portraitX + portraitW
                && mouseY >= portraitY && mouseY <= portraitY + portraitH) {
            portraitZoom = Mth.clamp(portraitZoom + (float) vertical * 0.08f, 0.78f, 1.45f);
            portraitZoomAt = Util.getMillis();
            return true;
        }
        scrolledAt = Util.getMillis();
        if (mouseX >= detailX && mouseX <= detailX + detailW) {
            detailScrollTarget -= (int) (vertical * 18);
            return true;
        }
        listScrollTarget -= (int) Math.signum(vertical);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_F && hasControlDown() && hasSearchAndFilters() && search != null) {
            setFocused(search);
            search.setFocused(true);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && hasSearchAndFilters() && search != null && !search.getValue().isEmpty()) {
            search.setValue("");
            return true;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_DOWN -> { move(1); return true; }
            case GLFW.GLFW_KEY_UP -> { move(-1); return true; }
            case GLFW.GLFW_KEY_PAGE_DOWN -> { move(5); return true; }
            case GLFW.GLFW_KEY_PAGE_UP -> { move(-5); return true; }
            // first and last row - unless they are moving the cursor through a typed search
            case GLFW.GLFW_KEY_HOME -> {
                if (search == null || !search.isFocused() || search.getValue().isEmpty()) {
                    move(-shown.size());
                    return true;
                }
            }
            case GLFW.GLFW_KEY_END -> {
                if (search == null || !search.isFocused() || search.getValue().isEmpty()) {
                    move(shown.size());
                    return true;
                }
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (mode == Mode.PICKER) {
                    UiSounds.confirm();
                    choose();
                    return true;
                }
            }
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (back != null && (search == null || search.getValue().isEmpty())) {
                    UiSounds.back();
                    goBack();
                    return true;
                }
            }
            case GLFW.GLFW_KEY_SPACE -> {
                if (search == null || !search.isFocused()) {
                    portraitPaused = !portraitPaused;
                    UiSounds.camera();
                    return true;
                }
            }
            case GLFW.GLFW_KEY_F -> {
                if (!hasControlDown() && (search == null || !search.isFocused())) {
                    portraitSpin = (portraitSpin + 180f) % 360f;
                    turnedByHandAt = Util.getMillis();
                    UiSounds.camera();
                    return true;
                }
            }
            case GLFW.GLFW_KEY_R -> {
                if (random != null && (search == null || !search.isFocused())) {
                    pickRandom();
                    return true;
                }
            }
            default -> { }
        }
        if (isReadOnly() && customiseBtn != null && (search == null || !search.isFocused())
                && minecraft != null && ClassScreenKey.isWardrobeKey(keyCode, scanCode)) {
            ClassScreenKey.requestWardrobe(minecraft);
            return true;
        }
        // the key that opened "My Origin" closes it again, as the inventory key does; never the
        // picker itself, which is a step to finish rather than a page to glance at
        if (isReadOnly() && (search == null || !search.isFocused())
                && ClassScreenKey.isMyOriginKey(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return dispatchWidgetKeyPressed(keyCode, scanCode, modifiers);
    }

    private void select(int index) {
        int previous = picked;
        picked = Mth.clamp(index, 0, Math.max(0, shown.size() - 1));
        if (picked != previous) {
            portraitPop = 1f;
            detailScrollTarget = 0;
            detailScroll = 0f;
            selectedAt = Util.getMillis();
            UiSounds.select();
        }
        updateButtons();
    }

    private void move(int delta) {
        if (shown.isEmpty()) return;
        select(picked + delta);
        int visible = visibleRows();
        if (picked < listScrollTarget) listScrollTarget = picked;
        if (picked >= listScrollTarget + visible) listScrollTarget = picked - visible + 1;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public void removed() {
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        super.removed();
    }

    @Override
    public void onClose() {
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        // what closing the picker left the player with is said by the server, which knows
        // whether a choice is still missing or the old origin (and the Orb) were simply kept
        closeContainerScreen();
    }
}
