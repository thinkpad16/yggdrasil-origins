package org.origins_yggdrasil.yggdrasil_origins.menu;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * Lightweight slotless container menu backing Yggdrasil Origins' server-managed screens.
 * <p>
 * Registering each screen as a real {@link MenuType} in {@code BuiltInRegistries.MENU} lets
 * server-side and client-side mods (NPC dialogues, tutorials, quests, UI overlays) identify
 * which Yggdrasil screen is open and closed through standard Minecraft menu lifecycle hooks.
 */
public final class YggMenu extends AbstractContainerMenu {

    /** Synced data slot 0: 0 = unset (client default), 1 = standalone, 2 = onboarding Step 3. */
    private static final int DATA_ONBOARDING = 0;
    private static final int MODE_UNSET = 0;
    private static final int MODE_STANDALONE = 1;
    private static final int MODE_ONBOARDING = 2;

    private final ResourceLocation menuId;
    private final ContainerData data;

    /** Server-side constructor (initializes synced ContainerData). */
    public YggMenu(MenuType<YggMenu> type, int containerId, Inventory playerInventory,
                   ResourceLocation menuId, boolean onboarding) {
        this(type, containerId, menuId, makeServerData(onboarding));
    }

    /** Client-side constructor invoked by {@link MenuType#create(int, Inventory)}. */
    public YggMenu(MenuType<YggMenu> type, int containerId, Inventory playerInventory, ResourceLocation menuId) {
        this(type, containerId, menuId, new SimpleContainerData(1));
    }

    private YggMenu(MenuType<YggMenu> type, int containerId, ResourceLocation menuId, ContainerData data) {
        super(type, containerId);
        this.menuId = menuId;
        this.data = data;
        addDataSlots(this.data);
    }

    private static ContainerData makeServerData(boolean onboarding) {
        SimpleContainerData synced = new SimpleContainerData(1);
        synced.set(DATA_ONBOARDING, onboarding ? MODE_ONBOARDING : MODE_STANDALONE);
        return synced;
    }

    /** Registry ID of this screen's {@link MenuType} (e.g. {@code yggdrasil_origins:origin_select}). */
    public ResourceLocation menuId() {
        return menuId;
    }

    /**
     * Server-synced onboarding mode for {@code yggdrasil_origins:customise}.
     * Empty until the server's {@code ClientboundContainerSetDataPacket} arrives on the client.
     */
    public Optional<Boolean> syncedOnboarding() {
        int raw = data.get(DATA_ONBOARDING);
        if (raw == MODE_ONBOARDING) return Optional.of(true);
        if (raw == MODE_STANDALONE) return Optional.of(false);
        return Optional.empty();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    /**
     * On the server, a picker that closes ends the selection it belonged to: unless the server is
     * opening the next step, nothing picked in it is kept (Esc keeps the origin the player had).
     */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager.onMenuClosed(serverPlayer, menuId);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return player != null && player.isAlive();
    }
}
