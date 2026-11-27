package org.origins_yggdrasil.yggdrasil_origins.item;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.origins_yggdrasil.yggdrasil_origins.clazz.ClassManager;

import java.util.List;

/** Orb of origins: clears the choice and opens the picker again (the Origins orb equivalent). */
public class ClassOrbItem extends Item {

    public ClassOrbItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {

        ItemStack stack = player.getItemInHand(hand);

        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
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

        // Do not waste an orb if the player has no origin chosen yet — simply open the picker.
        if (ClassManager.chosen(serverPlayer).isEmpty()) {
            ClassManager.openFor(serverPlayer);
            serverPlayer.getCooldowns().addCooldown(this, 20);
            return InteractionResultHolder.success(stack);
        }

        ClassManager.clear(serverPlayer);
        serverPlayer.getCooldowns().addCooldown(this, 20);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDER_EYE_DEATH, SoundSource.PLAYERS, 0.8F, 1.2F);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.yggdrasil_origins.class_orb.tooltip")
            .withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
