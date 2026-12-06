package org.origins_yggdrasil.yggdrasil_origins.item;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollSeal;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;

/** Mod items: the Orb of Origins, which reopens the choice, and the Wardrobe Scroll, which unlocks skins. */
public final class YggItems {

    public static final ResourceLocation CLASS_ORB_ID = id("class_orb");
    public static final ResourceLocation SKIN_SCROLL_ID = id("skin_scroll");
    /** Item component (and the old name of the loot function): which skins a scroll gives. */
    public static final ResourceLocation SKIN_GRANT_ID = id("skin_grant");
    /** Item component: the seal of a scroll, which batch it belongs to (see {@link ScrollSeal}). */
    public static final ResourceLocation SCROLL_SEAL_ID = id("scroll_seal");
    /** The loot function that writes a scroll's grant, or gives it straight away. */
    public static final ResourceLocation SET_SKIN_GRANT_ID = id("set_skin_grant");
    /** The creative tab with a scroll for every skin (see {@link SkinGrant#creativeTabGrants}). */
    public static final ResourceKey<CreativeModeTab> SCROLLS_TAB =
        ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("wardrobe_scrolls"));

    public static final Item CLASS_ORB = new ClassOrbItem(
        new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.RARE));

    /**
     * What a Wardrobe Scroll gives (see {@link SkinGrantData}): a grant written like the arguments
     * of {@code /ygg skin give}, or the long form with a pool, filters and a fallback:
     * {@code /give @p yggdrasil_origins:skin_scroll[yggdrasil_origins:skin_grant="elf 3 next"]},
     * {@code /give @p yggdrasil_origins:skin_scroll[yggdrasil_origins:skin_grant={grant:"random_set",min_rarity:"epic"}]}.
     */
    public static final DataComponentType<SkinGrantData> SKIN_GRANT = DataComponentType.<SkinGrantData>builder()
        .persistent(SkinGrantData.CODEC)
        .networkSynchronized(ByteBufCodecs.fromCodec(SkinGrantData.CODEC))
        .build();

    /**
     * The seal every scroll the server makes carries: its serial in the {@code ScrollLedger}, so a
     * copied scroll can be told from the scroll it was copied from. Players never write it.
     */
    public static final DataComponentType<ScrollSeal> SCROLL_SEAL = DataComponentType.<ScrollSeal>builder()
        .persistent(ScrollSeal.CODEC)
        .networkSynchronized(ByteBufCodecs.fromCodec(ScrollSeal.CODEC))
        .build();

    public static final Item SKIN_SCROLL = new SkinScrollItem(new Item.Properties()
        .stacksTo(16)
        .rarity(net.minecraft.world.item.Rarity.EPIC)
        .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true));

    private YggItems() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, path);
    }

    /** A blank Wardrobe Scroll: a player writes one of their own skins onto it. */
    public static ItemStack blankScroll() {
        return new ItemStack(SKIN_SCROLL);
    }

    /** Whether {@code stack} is a blank Wardrobe Scroll (no grant written on it yet). */
    public static boolean isBlankScroll(ItemStack stack) {
        return stack.is(SKIN_SCROLL) && !stack.has(SKIN_GRANT);
    }

    /** A Wardrobe Scroll that gives {@code grant}. */
    public static ItemStack skinScroll(String grant) {
        return skinScroll(SkinGrantData.of(grant));
    }

    /** A Wardrobe Scroll that gives what {@code data} names, filters and all. */
    public static ItemStack skinScroll(SkinGrantData data) {
        ItemStack stack = new ItemStack(SKIN_SCROLL);
        stack.set(SKIN_GRANT, data);
        return stack;
    }

    public static void register() {
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, SKIN_GRANT_ID, SKIN_GRANT);
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, SCROLL_SEAL_ID, SCROLL_SEAL);
        Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE, SET_SKIN_GRANT_ID, SkinGrantFunction.TYPE);
        // the name the function had before: loot tables written for it keep working
        Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE, SKIN_GRANT_ID, SkinGrantFunction.LEGACY_TYPE);
        Registry.register(BuiltInRegistries.ITEM, CLASS_ORB_ID, CLASS_ORB);
        Registry.register(BuiltInRegistries.ITEM, SKIN_SCROLL_ID, SKIN_SCROLL);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register(entries -> {
            entries.accept(CLASS_ORB);
            entries.accept(blankScroll());
            entries.accept(skinScroll("current random_piece"));
            entries.accept(skinScroll("current random_set"));
            entries.accept(skinScroll(SkinGrant.RANDOM_PIECE));
            entries.accept(skinScroll(SkinGrant.RANDOM_SET));
            entries.accept(skinScroll("legendary random_set"));
        });
        // filled when a player opens the creative inventory: by then the server's catalog is synced,
        // so skins a datapack adds are listed too
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, SCROLLS_TAB, FabricItemGroup.builder()
            .title(Component.translatable("itemGroup.yggdrasil_origins.wardrobe_scrolls"))
            .icon(() -> skinScroll(SkinGrant.RANDOM_SET))
            .displayItems((parameters, output) -> {
                output.accept(CLASS_ORB);
                output.accept(blankScroll());
                for (String grant : SkinGrant.creativeTabGrants()) output.accept(skinScroll(grant));
            })
            .build());
    }
}
