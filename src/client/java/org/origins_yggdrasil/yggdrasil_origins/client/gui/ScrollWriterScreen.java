package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The writer a blank Wardrobe Scroll opens: every skin the player owns, by origin, with a search;
 * the one picked turns on a stand, and the player writes down the whole set or one piece of it.
 * <p>
 * Only shows and asks: the server checks everything again, takes the skin out of the wardrobe and
 * only then makes the scroll. The list is what the server sent when the writer opened.
 */
public final class ScrollWriterScreen extends Screen {

    private static final String KEY = "gui.yggdrasil_origins.scroll_writer.";

    private static final int RGB_PANEL = 0x10131C;
    private static final int RGB_CARD = 0x161926;
    private static final int RGB_ROW_HOVER = 0x1E2233;
    private static final int RGB_ROW_PICKED = 0x262B40;
    private static final int RGB_EDGE = 0x2A2F45;
    private static final int RGB_TEXT = 0xE8E6F0;
    private static final int RGB_DIM = 0x8A8FA8;
    private static final int RGB_ACCENT = 0xFFD479;
    private static final int RGB_ACCENT2 = 0x7FD1FF;
    private static final int RGB_WARN = 0xFF9A6B;
    private static final int RGB_OK = 0x6FBF8F;

    private static final int ROW_H = 22;
    private static final int HEAD_H = 15;
    private static final long CONFIRM_WINDOW_MS = 4000L;

    /** One line of the list: an origin's heading ({@code entry} null) or one of its skins. */
    private record Row(String origin, SkinCatalog.Entry entry) {
    }

    private final int hand;
    private final Set<String> tokens;
    private final List<SkinCatalog.Entry> skins = new ArrayList<>();
    private final List<Row> shown = new ArrayList<>();

    private String query = "";
    private SkinCatalog.Entry selected;
    /** The piece to write, or null for the whole set. */
    private CosmeticSlot piece;
    private long armedAt;

    private float listScroll;
    private float listScrollMax;
    private boolean draggingStage;
    private float yaw = 24.0F;
    private RemotePlayer stand;

    // layout
    private int listX0, listY0, listX1, listY1;
    private int stageX0, stageY0, stageX1, stageY1;
    private int sideX0, sideX1;
    private int optionsY;
    private int notesY;

    private YggSearchBox search;
    private YggButton writeBtn;
    private final List<YggButton> pieceButtons = new ArrayList<>();

    private ScrollWriterScreen(int hand, Set<String> tokens) {
        super(Component.translatable(KEY + "title"));
        this.hand = hand;
        this.tokens = tokens;
        Set<String> seen = new HashSet<>();
        for (String token : tokens) {
            String id = SkinUnlocks.baseSkinId(token);
            if (seen.add(id)) SkinCatalog.byId(id).ifPresent(skins::add);
        }
        String own = ClientClasses.currentOriginPath();
        skins.sort(Comparator.<SkinCatalog.Entry, Boolean>comparing(e -> !e.origin().equals(own))
            .thenComparing(e -> originName(e.origin()).getString().toLowerCase(Locale.ROOT))
            .thenComparingInt(SkinCatalog.Entry::index));
        if (!skins.isEmpty()) select(skins.get(0));
    }

    /** Opens the writer the server asked for: {@code hand} 0 main, 1 off hand; {@code tokens} the player's own skins. */
    public static void open(int hand, List<String> tokens) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || tokens == null || tokens.isEmpty()) return;
        UiSounds.tab();
        client.setScreen(new ScrollWriterScreen(hand, Set.copyOf(tokens)));
    }

    // ---------------------------------------------------------------- what is owned

    private boolean ownsWhole(SkinCatalog.Entry entry) {
        return SkinUnlocks.hasFullSet(tokens, entry.id());
    }

    private boolean ownsPiece(SkinCatalog.Entry entry, CosmeticSlot slot) {
        return SkinUnlocks.hasSlot(tokens, entry.id(), slot);
    }

    private int ownedPieces(SkinCatalog.Entry entry) {
        if (ownsWhole(entry)) return entry.slotCount();
        int count = 0;
        for (CosmeticSlot slot : entry.slots()) {
            if (ownsPiece(entry, slot)) count++;
        }
        return count;
    }

    /** Whether the player wears this skin (or this piece of it) right now: writing it takes it off. */
    private boolean worn(SkinCatalog.Entry entry, CosmeticSlot slot) {
        if (minecraft == null || minecraft.player == null) return false;
        VisualStyle style = ClientVisuals.storedStyleOf(minecraft.player.getUUID());
        if (slot != null) return entry.id().equals(style.slotSkin(slot));
        for (CosmeticSlot one : CosmeticSlot.values()) {
            if (entry.id().equals(style.slotSkin(one))) return true;
        }
        return false;
    }

    private void select(SkinCatalog.Entry entry) {
        selected = entry;
        armedAt = 0L;
        if (entry == null) {
            piece = null;
            return;
        }
        if (ownsWhole(entry)) {
            piece = null;
        } else {
            piece = null;
            for (CosmeticSlot slot : entry.slots()) {
                if (ownsPiece(entry, slot)) {
                    piece = slot;
                    break;
                }
            }
        }
    }

    private boolean canWrite() {
        if (selected == null) return false;
        if (piece == null) return ownsWhole(selected);
        return !selected.isWholeSetOnly() && ownsPiece(selected, piece);
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void init() {
        int margin = 12;
        int top = 40;
        int bottom = height - margin;
        int listW = Mth.clamp((width - margin * 3) * 42 / 100, 150, 260);
        listX0 = margin;
        listX1 = margin + listW;
        listY0 = top + 24;
        listY1 = bottom;
        sideX0 = listX1 + margin;
        sideX1 = width - margin;

        search = new YggSearchBox(font, listX0, top, listW, 18, Component.translatable(KEY + "search"));
        search.placeholder(Component.translatable(KEY + "search"));
        search.setValue(query);
        search.setResponder(value -> {
            if (!value.equals(query)) {
                query = value;
                listScroll = 0f;
                rebuildRows();
            }
        });
        addRenderableWidget(search);

        int buttonsY = bottom - 22;
        int half = (sideX1 - sideX0 - 6) / 2;
        addRenderableWidget(YggButton.ghost(sideX0, buttonsY, half, 22, Component.translatable(KEY + "cancel"),
            b -> onClose()));
        writeBtn = YggButton.primary(sideX0 + half + 6, buttonsY, sideX1 - sideX0 - half - 6, 22,
            Component.translatable(KEY + "write"), b -> pressWrite());
        writeBtn.icon(GuiIcons::check, 11);
        addRenderableWidget(writeBtn);

        notesY = buttonsY - 6 - 42;
        optionsY = notesY - 6 - 22;
        stageX0 = sideX0;
        stageX1 = sideX1;
        stageY0 = top + 24;
        stageY1 = Math.max(stageY0 + 60, optionsY - 22);
        rebuildRows();
        rebuildPieceButtons();
    }

    private void rebuildRows() {
        shown.clear();
        String q = YggSearchBox.fold(query.trim());
        Map<String, List<SkinCatalog.Entry>> byOrigin = new LinkedHashMap<>();
        for (SkinCatalog.Entry entry : skins) {
            if (!q.isEmpty() && !matches(entry, q)) continue;
            byOrigin.computeIfAbsent(entry.origin(), k -> new ArrayList<>()).add(entry);
        }
        for (Map.Entry<String, List<SkinCatalog.Entry>> group : byOrigin.entrySet()) {
            shown.add(new Row(group.getKey(), null));
            for (SkinCatalog.Entry entry : group.getValue()) shown.add(new Row(group.getKey(), entry));
        }
    }

    private boolean matches(SkinCatalog.Entry entry, String q) {
        return YggSearchBox.fold(Component.translatable(entry.translationKey()).getString()).contains(q)
            || entry.id().contains(q)
            || YggSearchBox.fold(originName(entry.origin()).getString()).contains(q)
            || YggSearchBox.fold(Component.translatable(entry.rarity().translationKey()).getString()).contains(q);
    }

    private void rebuildPieceButtons() {
        for (YggButton old : pieceButtons) removeWidget(old);
        pieceButtons.clear();
        if (selected == null) {
            updateWriteButton();
            return;
        }
        List<CosmeticSlot> slots = selected.isWholeSetOnly() ? List.of() : new ArrayList<>(selected.slots());
        int count = 1 + slots.size();
        int gap = 4;
        int w = Math.max(30, (sideX1 - sideX0 - gap * (count - 1)) / count);
        int x = sideX0;
        YggButton whole = YggButton.ghost(x, optionsY, w, 20, Component.translatable(KEY + "whole"), b -> {
            piece = null;
            armedAt = 0L;
            UiSounds.select();
            rebuildPieceButtons();
        });
        whole.selected(piece == null);
        whole.active = ownsWhole(selected);
        whole.setTooltip(Tooltip.create(ownsWhole(selected)
            ? Component.translatable(KEY + "whole_hint")
            : Component.translatable(KEY + "whole_missing", ownedPieces(selected), selected.slotCount())));
        pieceButtons.add(whole);
        addRenderableWidget(whole);
        for (CosmeticSlot slot : slots) {
            x += w + gap;
            YggButton one = YggButton.ghost(x, optionsY, w, 20,
                Component.translatable("gui.yggdrasil_origins.customise.zone." + slot.key()), b -> {
                    piece = slot;
                    armedAt = 0L;
                    UiSounds.select();
                    rebuildPieceButtons();
                });
            one.selected(piece == slot);
            one.active = ownsPiece(selected, slot);
            one.setTooltip(Tooltip.create(Component.translatable(one.active ? KEY + "piece_hint" : KEY + "piece_missing")));
            pieceButtons.add(one);
            addRenderableWidget(one);
        }
        updateWriteButton();
    }

    private void updateWriteButton() {
        if (writeBtn == null) return;
        boolean armed = armedAt != 0L && net.minecraft.Util.getMillis() - armedAt <= CONFIRM_WINDOW_MS;
        writeBtn.active = canWrite();
        writeBtn.setMessage(Component.translatable(armed ? KEY + "confirm" : KEY + "write"));
        writeBtn.setTooltip(Tooltip.create(Component.translatable(KEY + "write_hint")));
    }

    // ---------------------------------------------------------------- writing

    private void pressWrite() {
        if (!canWrite() || minecraft == null) return;
        long now = net.minecraft.Util.getMillis();
        if (armedAt == 0L || now - armedAt > CONFIRM_WINDOW_MS) {
            // the skin leaves the wardrobe for good: one press only arms the button
            armedAt = now;
            UiSounds.locked();
            updateWriteButton();
            return;
        }
        if (!ClientPlayNetworking.canSend(YggPackets.WriteScroll.TYPE)) return;
        ClientPlayNetworking.send(new YggPackets.WriteScroll(hand, selected.id(), piece == null ? "full" : piece.key()));
        UiSounds.confirm();
        onClose();
    }

    @Override
    public void tick() {
        super.tick();
        if (armedAt != 0L && net.minecraft.Util.getMillis() - armedAt > CONFIRM_WINDOW_MS) {
            armedAt = 0L;
            updateWriteButton();
        }
        if (minecraft != null && (minecraft.player == null || !minecraft.player.isAlive())) onClose();
    }

    @Override
    public void removed() {
        ClientVisuals.preview(null);
        ClientVisuals.previewStyle(null);
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, listX0, 12, withAlpha(RGB_ACCENT, 1f), true);
        Component sub = Component.translatable(KEY + "subtitle");
        graphics.drawString(font, trim(sub.getString(), width - listX0 - 12), listX0, 24, withAlpha(RGB_DIM, 1f), false);
        renderList(graphics, mouseX, mouseY);
        renderSide(graphics, mouseX, mouseY);
    }

    private void renderList(GuiGraphics graphics, int mouseX, int mouseY) {
        panel(graphics, listX0, listY0, listX1, listY1);
        int viewH = listY1 - listY0 - 4;
        int total = 0;
        for (Row row : shown) total += row.entry() == null ? HEAD_H : ROW_H;
        listScrollMax = Math.max(0, total - viewH);
        listScroll = Mth.clamp(listScroll, 0f, listScrollMax);
        if (shown.isEmpty()) {
            Component none = Component.translatable(skins.isEmpty() ? KEY + "nothing" : KEY + "none");
            graphics.drawString(font, none, listX0 + (listX1 - listX0 - font.width(none)) / 2,
                listY0 + 20, withAlpha(RGB_DIM, 1f), false);
            return;
        }
        graphics.enableScissor(listX0 + 1, listY0 + 2, listX1 - 1, listY1 - 2);
        int y = listY0 + 2 - Math.round(listScroll);
        for (Row row : shown) {
            int h = row.entry() == null ? HEAD_H : ROW_H;
            if (y + h >= listY0 && y <= listY1) {
                if (row.entry() == null) {
                    String head = originName(row.origin()).getString().toUpperCase(Locale.ROOT);
                    graphics.drawString(font, trim(head, listX1 - listX0 - 12), listX0 + 6, y + 4,
                        withAlpha(RGB_ACCENT2, 0.9f), false);
                } else {
                    renderRow(graphics, row.entry(), y, mouseX, mouseY);
                }
            }
            y += h;
        }
        graphics.disableScissor();
        if (listScrollMax > 0) {
            int trackH = listY1 - listY0 - 4;
            int thumbH = Math.max(14, Math.round(trackH * (trackH / (trackH + listScrollMax))));
            int thumbY = listY0 + 2 + Math.round((trackH - thumbH) * (listScroll / listScrollMax));
            graphics.fill(listX1 - 3, thumbY, listX1 - 1, thumbY + thumbH, withAlpha(RGB_EDGE, 1f));
        }
    }

    private void renderRow(GuiGraphics graphics, SkinCatalog.Entry entry, int y, int mouseX, int mouseY) {
        int x0 = listX0 + 3;
        int x1 = listX1 - 5;
        boolean over = mouseX >= x0 && mouseX < x1 && mouseY >= y && mouseY < y + ROW_H - 2
            && mouseY >= listY0 && mouseY <= listY1;
        boolean picked = entry == selected;
        if (picked || over) {
            graphics.fill(x0, y, x1, y + ROW_H - 2, withAlpha(picked ? RGB_ROW_PICKED : RGB_ROW_HOVER, 1f));
        }
        graphics.fill(x0, y + 2, x0 + 2, y + ROW_H - 4, withAlpha(entry.rarity().rgb(), 1f));
        int owned = ownedPieces(entry);
        boolean whole = ownsWhole(entry);
        String right = whole ? Component.translatable(KEY + "whole_owned").getString() : owned + "/" + entry.slotCount();
        int rightW = font.width(right);
        boolean wearing = worn(entry, null);
        String wornMark = wearing ? " ●" : "";
        String name = Component.translatable(entry.translationKey()).getString();
        int nameMax = x1 - x0 - 12 - rightW - font.width(wornMark) - 6;
        graphics.drawString(font, trim(name, nameMax), x0 + 7, y + 6,
            withAlpha(picked ? RGB_TEXT : 0xC9C7D6, 1f), false);
        if (wearing) {
            graphics.drawString(font, wornMark, x0 + 7 + font.width(trim(name, nameMax)), y + 6, withAlpha(RGB_OK, 1f), false);
        }
        graphics.drawString(font, right, x1 - 4 - rightW, y + 6, withAlpha(whole ? RGB_OK : RGB_DIM, 1f), false);
    }

    private void renderSide(GuiGraphics graphics, int mouseX, int mouseY) {
        panel(graphics, stageX0, stageY0, stageX1, stageY1);
        if (selected == null) return;
        // heading over the stage
        Component name = Component.translatable(selected.translationKey());
        graphics.drawString(font, trim(name.getString(), stageX1 - stageX0 - 12), stageX0 + 6, stageY0 + 6,
            withAlpha(selected.rarity().rgb(), 1f), true);
        String meta = Component.translatable(selected.rarity().translationKey()).getString() + " · "
            + originName(selected.origin()).getString();
        graphics.drawString(font, trim(meta, stageX1 - stageX0 - 12), stageX0 + 6, stageY0 + 17, withAlpha(RGB_DIM, 1f), false);

        // the stand, turning slowly unless dragged
        if (!draggingStage) yaw = (yaw + 0.25F) % 360.0F;
        int stageH = stageY1 - stageY0;
        int size = Math.max(20, Math.min((int) ((stageH - 34) / 2.2f), (stageX1 - stageX0) / 2));
        int centerX = (stageX0 + stageX1) / 2;
        int bottomY = stageY1 - 10;
        stand = PreviewStudio.ensureMannequin(stand);
        if (stand != null) {
            PreviewStudio.applyPose(stand, PreviewStudio.POSE_STAND, 0f);
            graphics.enableScissor(stageX0 + 1, stageY0 + 28, stageX1 - 1, stageY1 - 1);
            ClientVisuals.preview(profileFor(selected.origin()));
            ClientVisuals.previewStyle(styleFor(selected, piece));
            try {
                PreviewStudio.renderEntity(graphics, centerX, bottomY, size, yaw, 7.0F, stand);
            } finally {
                ClientVisuals.preview(null);
                ClientVisuals.previewStyle(null);
                graphics.disableScissor();
            }
        }
        Component drag = Component.translatable(KEY + "drag_hint");
        graphics.drawString(font, drag, stageX1 - 6 - font.width(drag), stageY1 - 12, withAlpha(RGB_DIM, 0.7f), false);

        // what is written, and what it means
        graphics.drawString(font, Component.translatable(KEY + "what"), sideX0, optionsY - 11, withAlpha(RGB_TEXT, 1f), false);
        if (selected.isWholeSetOnly()) {
            Component only = Component.translatable(KEY + "whole_only");
            graphics.drawString(font, only, sideX1 - font.width(only), optionsY - 11, withAlpha(RGB_DIM, 1f), false);
        }
        List<Component> notes = new ArrayList<>();
        notes.add(piece == null
            ? Component.translatable(KEY + "gives_whole", name)
            : Component.translatable(KEY + "gives_piece",
                Component.translatable("gui.yggdrasil_origins.customise.zone." + piece.key()), name));
        notes.add(Component.translatable(KEY + "leaves"));
        boolean warn = worn(selected, piece);
        if (warn) notes.add(Component.translatable(KEY + "worn_warning"));
        int y = notesY;
        for (int i = 0; i < notes.size(); i++) {
            int colour = i == 0 ? RGB_TEXT : (warn && i == notes.size() - 1 ? RGB_WARN : RGB_DIM);
            for (FormattedCharSequence line : font.split(notes.get(i), sideX1 - sideX0)) {
                if (y > notesY + 40) break;
                graphics.drawString(font, line, sideX0, y, withAlpha(colour, 1f), false);
                y += 10;
            }
        }
    }

    private static VisualStyle styleFor(SkinCatalog.Entry entry, CosmeticSlot piece) {
        VisualStyle style = VisualStyle.EMPTY;
        if (piece != null) return style.withSlot(piece, entry.id());
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            style = style.withSlot(slot, entry.hasSlot(slot) ? entry.id() : "");
        }
        return style;
    }

    /** The body of the skin's origin, as the pickers know it; the player's own when it is theirs. */
    private VisualProfile profileFor(String origin) {
        if (minecraft != null && minecraft.player != null && origin.equals(ClientClasses.currentOriginPath())) {
            VisualProfile own = ClientVisuals.raw(minecraft.player.getUUID());
            if (own != VisualProfile.NONE) return own;
        }
        for (var layer : ClientClasses.layers()) {
            for (var info : layer.classes()) {
                if (info.id().getPath().equals(origin)) return info.visual();
            }
        }
        return VisualProfile.NONE;
    }

    private static Component originName(String origin) {
        for (var layer : ClientClasses.layers()) {
            for (var info : layer.classes()) {
                if (info.id().getPath().equals(origin)) return info.name();
            }
        }
        return Component.translatable("origin.yggdrasil_origins." + origin + ".name");
    }

    private void panel(GuiGraphics graphics, int x0, int y0, int x1, int y1) {
        graphics.fill(x0 + 1, y0, x1 - 1, y1, withAlpha(RGB_PANEL, 0.92f));
        graphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, withAlpha(RGB_PANEL, 0.92f));
        graphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, withAlpha(RGB_PANEL, 0.92f));
        graphics.fill(x0 + 1, y0, x1 - 1, y0 + 1, withAlpha(RGB_EDGE, 1f));
        graphics.fill(x0 + 1, y1 - 1, x1 - 1, y1, withAlpha(RGB_EDGE, 1f));
        graphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, withAlpha(RGB_EDGE, 1f));
        graphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, withAlpha(RGB_EDGE, 1f));
    }

    private String trim(String text, int maxW) {
        if (font.width(text) <= maxW) return text;
        return font.plainSubstrByWidth(text, Math.max(8, maxW - font.width("…"))) + "…";
    }

    private static int withAlpha(int rgb, float alpha) {
        return (Mth.clamp((int) (alpha * 255f), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0 && mouseX >= listX0 && mouseX < listX1 && mouseY >= listY0 && mouseY < listY1) {
            int y = listY0 + 2 - Math.round(listScroll);
            for (Row row : shown) {
                int h = row.entry() == null ? HEAD_H : ROW_H;
                if (row.entry() != null && mouseY >= y && mouseY < y + h - 2) {
                    if (row.entry() != selected) {
                        select(row.entry());
                        UiSounds.select();
                        rebuildPieceButtons();
                    }
                    return true;
                }
                y += h;
            }
        }
        if (button == 0 && mouseX >= stageX0 && mouseX < stageX1 && mouseY >= stageY0 && mouseY < stageY1) {
            draggingStage = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingStage) {
            yaw = (yaw + (float) dragX * 1.6F) % 360.0F;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingStage = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= listX0 && mouseX < listX1 && mouseY >= listY0 && mouseY < listY1) {
            listScroll = Mth.clamp(listScroll - (float) scrollY * 24f, 0f, listScrollMax);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
