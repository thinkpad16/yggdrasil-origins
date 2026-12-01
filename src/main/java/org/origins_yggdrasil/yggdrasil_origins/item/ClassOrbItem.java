package org.origins_yggdrasil.yggdrasil_origins.item;

import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;

import java.util.List;

/** Orb of origins: opens the picker to choose again; it is used up only when a change is confirmed. */
public class ClassOrbItem extends Item {

    public ClassOrbItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {

        ItemStack stack = player.getItemInHand(hand);

        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }

        if (!org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.config().enableClassOrb) {
            serverPlayer.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.class_orb.disabled")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return InteractionResultHolder.fail(stack);
        }

        // Fire standard vanilla item-use hooks before modifying the stack or opening the menu, so
        // advancements, scoreboards, NPC dialogues, and tutorial triggers observe the intact item first.
        CriteriaTriggers.CONSUME_ITEM.trigger(serverPlayer, stack);
        serverPlayer.awardStat(Stats.ITEM_USED.get(this));
        serverPlayer.gameEvent(GameEvent.ITEM_INTERACT_FINISH);
        serverPlayer.getCooldowns().addCooldown(this, 20);

        // Do not waste an orb if the player has no origin chosen yet — simply open the picker.
        if (ClassManager.chosen(serverPlayer).isEmpty()) {
            ClassManager.openFor(serverPlayer);
            return InteractionResultHolder.sidedSuccess(stack, false);
        }

        // The Orb is not spent here: the picker opens on a selection that takes it only when the
        // last choice is confirmed and the origin really changes. Esc on any step keeps both the
        // old origin and the Orb.
        ClassManager.beginOrbChange(serverPlayer);
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.yggdrasil_origins.class_orb.tooltip")
            .withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
