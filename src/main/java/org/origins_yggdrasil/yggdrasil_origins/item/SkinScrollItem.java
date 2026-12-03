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
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService;

import java.util.List;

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
     * "Wardrobe Scroll: Skin Piece / Whole Skin / Random Skin / ...", by what the scroll gives, in
     * the colour of the rarity it is about.
     */
    @Override
    public Component getName(ItemStack stack) {
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        SkinGrant.Kind kind = data == null ? null : data.kind();
        MutableComponent name = kind == null
            ? super.getName(stack).copy()
            : Component.translatable(getDescriptionId() + "." + kind.key());
        SkinCatalog.Rarity rarity = data == null ? null : data.rarity();
        return rarity == null ? name : name.withStyle(rarity.chatColor());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null) {
            tooltip.add(Component.translatable("item.yggdrasil_origins.skin_scroll.empty").withStyle(ChatFormatting.GRAY));
            return;
        }
        tooltip.add(Component.translatable("item.yggdrasil_origins.skin_scroll.use").withStyle(ChatFormatting.GRAY));
        if (data.grant().isPresent()) {
            tooltip.add(Component.literal(" ").append(SkinGrant.describe(data.grant().get())).withStyle(ChatFormatting.YELLOW));
        } else {
            tooltip.add(Component.translatable("item.yggdrasil_origins.skin_scroll.one_of").withStyle(ChatFormatting.GRAY));
            int total = data.pool().stream().mapToInt(SkinGrantData.Weighted::weight).sum();
            for (SkinGrantData.Weighted choice : data.pool()) {
                MutableComponent line = Component.literal(" • ").append(SkinGrant.describe(choice.grant()));
                if (data.pool().size() > 1) {
                    line.append(Component.literal(" (" + Math.round(100.0 * choice.weight() / total) + "%)"));
                }
                tooltip.add(line.withStyle(ChatFormatting.YELLOW));
            }
        }
        SkinGrantData.Filter filter = data.filter();
        if (filter.rarity().isPresent()) {
            tooltip.add(filterLine("rarity", rarityName(filter.rarity().get())));
        } else if (filter.minRarity().isPresent() || filter.maxRarity().isPresent()) {
            Component low = filter.minRarity().map(SkinScrollItem::rarityName)
                .orElse(rarityName(SkinCatalog.Rarity.COMMON));
            Component high = filter.maxRarity().map(SkinScrollItem::rarityName)
                .orElse(rarityName(SkinCatalog.Rarity.LEGENDARY));
            tooltip.add(filterLine("rarity_range", low, high));
        }
        if (!filter.origins().isEmpty()) tooltip.add(filterLine("origins", String.join(", ", filter.origins())));
        if (!filter.slots().isEmpty()) {
            tooltip.add(filterLine("slots", String.join(", ", filter.slots().stream().map(s -> s.key()).toList())));
        }
        if (!filter.exclude().isEmpty()) tooltip.add(filterLine("exclude", String.join(", ", filter.exclude())));
        filter.wholeOnly().ifPresent(whole -> tooltip.add(filterLine(whole ? "whole_only" : "pieces_only")));
        if (!data.onlyMissing()) tooltip.add(filterLine("may_repeat"));
        data.fallback().ifPresent(fallback -> tooltip.add(Component.translatable(
            "item.yggdrasil_origins.skin_scroll.fallback", SkinGrant.describe(fallback)).withStyle(ChatFormatting.GRAY)));
        data.boundName().ifPresent(name -> tooltip.add(Component.translatable(
            "item.yggdrasil_origins.skin_scroll.bound", name).withStyle(ChatFormatting.DARK_AQUA)));
        if (flag.isAdvanced()) {
            tooltip.add(Component.literal(data.summary()).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static Component rarityName(SkinCatalog.Rarity rarity) {
        return Component.translatable(rarity.translationKey()).withStyle(rarity.chatColor());
    }

    private static Component filterLine(String key, Object... args) {
        return Component.translatable("item.yggdrasil_origins.skin_scroll.filter." + key, args)
            .withStyle(ChatFormatting.GRAY);
    }
}
