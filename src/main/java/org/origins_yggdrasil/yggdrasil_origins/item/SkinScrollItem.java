package org.origins_yggdrasil.yggdrasil_origins.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCommands;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService;

import java.util.List;
import java.util.Optional;

/**
 * Wardrobe Scroll: carries a skin grant ({@link YggItems#SKIN_GRANT}, see {@link SkinGrantData}) and
 * unlocks it for whoever reads it, through the same {@link SkinGrantService} as the loot function
 * and the commands. Loot tables fill it in with {@code yggdrasil_origins:set_skin_grant};
 * {@code /give} and {@code /ygg skin scroll} can write it directly.
 * <p>
 * It is used up only when it actually unlocked something: a scroll whose skins the player already
 * owns, that cannot work yet (a "current" grant before an origin is chosen) or that is bound to
 * someone else stays in hand. Random choices are made when it is read, not when it is made.
 */
public class SkinScrollItem extends Item {

    public SkinScrollItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (level.isClientSide) {
            return data == null ? InteractionResultHolder.pass(stack) : InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResultHolder.pass(stack);
        if (data == null) {
            serverPlayer.displayClientMessage(Component.translatable("item.yggdrasil_origins.skin_scroll.empty")
                .withStyle(ChatFormatting.GRAY), true);
            return InteractionResultHolder.fail(stack);
        }

        SkinGrant.Result result = SkinGrantService.use(serverPlayer, data, "scroll");
        if (result.problem() != null) {
            serverPlayer.displayClientMessage(Component.translatable(
                    "message.yggdrasil_origins.skin_scroll.broken", result.problem())
                .withStyle(ChatFormatting.RED), false);
            return InteractionResultHolder.fail(stack);
        }
        if (result.unlocked() <= 0) {
            serverPlayer.displayClientMessage(Component.translatable(
                    "message.yggdrasil_origins.skin_scroll.nothing_new")
                .withStyle(ChatFormatting.GRAY), false);
            return InteractionResultHolder.fail(stack);
        }

        serverPlayer.awardStat(Stats.ITEM_USED.get(this));
        level.playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1.0F, 0.9F);
        serverPlayer.getCooldowns().addCooldown(this, 10);
        ItemStack remaining = player.hasInfiniteMaterials()
            ? stack
            : (stack.getCount() <= 1 ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - 1));
        return InteractionResultHolder.sidedSuccess(remaining, false);
    }

    /**
     * A scroll for one named skin says which set and which piece: "Wardrobe Scroll: Moon Silver —
     * Head", "... — whole set", "... — next piece", "... — random piece". Any other says what sort
     * it is: "Wardrobe Scroll: Random Skin / Random Piece / Skin Collection". Either way in the
     * colour of the rarity it is about.
     */
    @Override
    public Component getName(ItemStack stack) {
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data != null && data.grant().isPresent()) {
            // "current" grants name the reader's own set, and only where the reader is known (client)
            SkinScrollTooltip.Reader reader = SkinScrollTooltip.reader;
            String origin = reader == null ? null : reader.originForName();
            Optional<SkinCatalog.Entry> skin = SkinGrant.namedSkin(data.grant().get(), origin);
            if (skin.isPresent()) {
                Component set = Component.translatable(skin.get().translationKey());
                String mode = SkinGrant.modeWord(data.grant().get());
                CosmeticSlot slot = CosmeticSlot.parse(mode);
                MutableComponent named = switch (mode) {
                    case "full", "next", "random" -> Component.translatable(getDescriptionId() + ".named." + mode, set);
                    default -> slot == null
                        ? Component.translatable(getDescriptionId() + ".named.full", set)
                        : Component.translatable(getDescriptionId() + ".named.slot", set,
                            Component.translatable("gui.yggdrasil_origins.customise.zone." + slot.key()));
                };
                return named.withStyle(skin.get().rarity().chatColor());
            }
        }
        SkinGrant.Kind kind = data == null ? null : data.kind();
        MutableComponent name = kind == null
            ? super.getName(stack).copy()
            : Component.translatable(getDescriptionId() + "." + kind.key());
        // a random grant or a collection says whose and of what rarity: "Random Skin (Elf, Epic)"
        Component about = data == null || kind == null ? null : about(data);
        if (about != null) name = Component.translatable(getDescriptionId() + ".about", name, about);
        SkinCatalog.Rarity rarity = data == null ? null : data.rarity();
        return rarity == null ? name : name.withStyle(rarity.chatColor());
    }

    /** "Elf, Epic", "your origin", "Legendary": whose sets and which rarity, or null for none. */
    private static Component about(SkinGrantData data) {
        String origin = data.grant().map(SkinGrant::originOf).orElse(null);
        if (origin == null && data.filter().origins().size() == 1) {
            origin = SkinCatalog.originPathOf(data.filter().origins().get(0));
        }
        SkinCatalog.Rarity rarity = data.filter().rarity()
            .orElseGet(() -> data.grant().map(SkinGrant::rarityOf).orElse(null));
        if (origin == null && rarity == null) return null;
        MutableComponent out = Component.empty();
        if (origin != null) {
            out.append("current".equals(origin)
                ? Component.translatable("item.yggdrasil_origins.skin_scroll.your_origin")
                : SkinCommands.originName(origin));
        }
        if (rarity != null) {
            if (origin != null) out.append(", ");
            out.append(Component.translatable(rarity.translationKey()));
        }
        return out;
    }

    /** Random or not, then what it gives in detail: see {@link SkinScrollTooltip}. */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null) {
            tooltip.add(Component.translatable("item.yggdrasil_origins.skin_scroll.empty").withStyle(ChatFormatting.GRAY));
            return;
        }
        SkinScrollTooltip.append(data, tooltip);
        if (flag.isAdvanced()) {
            tooltip.add(Component.literal(data.summary()).withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
