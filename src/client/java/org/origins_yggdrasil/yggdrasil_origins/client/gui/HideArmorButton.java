package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.origins_yggdrasil.yggdrasil_origins.client.render.ArmorVisibility;
import org.origins_yggdrasil.yggdrasil_origins.mixin.client.ContainerScreenAccess;
import org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor;

/**
 * The small button in the corner of the player picture in the inventory (and in the creative
 * inventory tab) that switches whose armour this client hides: everyone's, then only your own,
 * then nobody's again. Only this client draws differently; origin parts and skins always show.
 */
public final class HideArmorButton extends AbstractWidget {

    private static final int SIZE = 10;
    private static final ItemStack ICON = new ItemStack(Items.IRON_CHESTPLATE);
    private static final int CROSS_EVERYONE = 0xFFE5484D;
    private static final int SLASH_SELF = 0xFFF2C14E;
    /** The button's own depth; its item lands at {@code BASE_Z + 150} = 350. */
    private static final float BASE_Z = 200.0F;
    /** The cross, a little over the item: {@code BASE_Z + CROSS_Z} = 360, still under 382 and 400. */
    private static final float CROSS_Z = 160.0F;

    private final AbstractContainerScreen<?> screen;
    private final int offsetX;
    private final int offsetY;
    private HiddenArmor described;

    private HideArmorButton(AbstractContainerScreen<?> screen, int offsetX, int offsetY) {
        super(0, 0, SIZE, SIZE, Component.translatable("gui.yggdrasil_origins.hide_armor.button"));
        this.screen = screen;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        place();
    }

    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            // the bottom-right corner of the player picture: (26, 8)-(75, 78) in the inventory,
            // (73, 6)-(105, 49) in the creative inventory tab
            if (screen instanceof InventoryScreen inventory) {
                attach(inventory, 75 - SIZE - 1, 78 - SIZE - 1);
            } else if (screen instanceof CreativeModeInventoryScreen creative) {
                attach(creative, 105 - SIZE - 1, 49 - SIZE - 1);
            }
        });
    }

    private static void attach(AbstractContainerScreen<?> screen, int offsetX, int offsetY) {
        HideArmorButton button = new HideArmorButton(screen, offsetX, offsetY);
        Screens.getButtons(screen).add(button);
        // the recipe book moves the panel and the creative tabs hide the picture, without a new init
        ScreenEvents.beforeRender(screen).register((s, graphics, mouseX, mouseY, partialTick) -> button.place());
    }

    private void place() {
        ContainerScreenAccess access = (ContainerScreenAccess) screen;
        setPosition(access.yggdrasil$leftPos() + offsetX, access.yggdrasil$topPos() + offsetY);
        visible = !(screen instanceof CreativeModeInventoryScreen creative) || creative.isInventoryOpen();
        HiddenArmor mode = ArmorVisibility.mode();
        if (mode != described) describe(mode);
    }

    private void describe(HiddenArmor mode) {
        described = mode;
        Component state = Component.translatable("gui.yggdrasil_origins.hide_armor." + mode.key());
        setMessage(state);
        setTooltip(Tooltip.create(Component.empty()
            .append(state.copy().withStyle(ChatFormatting.WHITE))
            .append("\n")
            .append(Component.translatable("gui.yggdrasil_origins.hide_armor.note").withStyle(ChatFormatting.GRAY))
            .append("\n")
            .append(Component.translatable("gui.yggdrasil_origins.hide_armor.next",
                    Component.translatable("gui.yggdrasil_origins.hide_armor.short." + mode.next().key()))
                .withStyle(ChatFormatting.YELLOW))));
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        ArmorVisibility.set(ArmorVisibility.mode().next());
        describe(ArmorVisibility.mode());
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        HiddenArmor mode = ArmorVisibility.mode();
        int x = getX();
        int y = getY();
        var pose = graphics.pose();
        pose.pushPose();
        // Above the player picture (drawn around z 50), but everything here, the item at +150
        // and the cross over it included, has to stay under item tooltips (z 400) and the item
        // held on the cursor (z 382), or it shows through them.
        pose.translate(0.0F, 0.0F, BASE_Z);
        graphics.fill(x, y, x + SIZE, y + SIZE, 0xC0101010);
        graphics.renderOutline(x, y, SIZE, SIZE, isHoveredOrFocused() ? 0xFFFFFFFF : 0xFF8B8B8B);
        pose.pushPose();
        pose.translate(x + 1.0F, y + 1.0F, 0.0F);
        pose.scale(0.5F, 0.5F, 1.0F);
        graphics.renderFakeItem(ICON, 0, 0);
        pose.popPose();
        if (mode != HiddenArmor.NONE) {
            // just over the item, which is drawn 150 up: hidden on you is one stroke, on everyone a cross
            pose.translate(0.0F, 0.0F, CROSS_Z);
            int colour = mode == HiddenArmor.EVERYONE ? CROSS_EVERYONE : SLASH_SELF;
            for (int i = 1; i < SIZE - 1; i++) {
                graphics.fill(x + SIZE - 1 - i, y + i, x + SIZE - i, y + i + 1, colour);
                if (mode == HiddenArmor.EVERYONE) graphics.fill(x + i, y + i, x + i + 1, y + i + 1, colour);
            }
        }
        pose.popPose();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
