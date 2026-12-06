package org.origins_yggdrasil.yggdrasil_origins.power;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

/**
 * Absorption shields from powers ({@code apoli:absorb}).
 * <p>
 * Since 1.20.2 absorption never goes above the Max Absorption attribute, which is 0 unless an
 * Absorption effect raises it: a plain {@code setAbsorptionAmount} gives nothing at all. A shield
 * therefore makes room for itself with a modifier on that attribute, and the room shrinks with the
 * shield as it is used up, so it never lets anything else keep more absorption than it gave.
 */
public final class Shields {

    /** The room a power's shield takes in Max Absorption. Transient: a shield is not saved. */
    public static final ResourceLocation ROOM =
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "power_shield");

    private Shields() { }

    /** Raises the target's shield to {@code amount}; a larger shield already standing wins. */
    public static void grant(LivingEntity target, float amount) {
        if (amount <= 0.0F || !target.isAlive() || amount <= target.getAbsorptionAmount()) return;
        AttributeInstance cap = target.getAttribute(Attributes.MAX_ABSORPTION);
        if (cap != null) {
            double others = cap.getValue() - ours(cap);
            double room = amount - others;
            if (room > 0.0D) {
                cap.addOrUpdateTransientModifier(new AttributeModifier(ROOM, room, AttributeModifier.Operation.ADD_VALUE));
            }
        }
        target.setAbsorptionAmount(amount);
    }

    private static double ours(AttributeInstance cap) {
        AttributeModifier room = cap.getModifier(ROOM);
        return room == null ? 0.0D : room.amount();
    }

    /** Once a second: the room shrinks to what is left of the shield and is gone with it. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 7) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) settle(player);
    }

    static void settle(LivingEntity entity) {
        AttributeInstance cap = entity.getAttribute(Attributes.MAX_ABSORPTION);
        if (cap == null) return;
        double ours = ours(cap);
        if (ours <= 0.0D) return;
        double others = cap.getValue() - ours;
        double needed = entity.getAbsorptionAmount() - others;
        if (needed <= 0.0D) {
            cap.removeModifier(ROOM);
        } else if (needed < ours - 1.0E-4D) {
            cap.addOrUpdateTransientModifier(new AttributeModifier(ROOM, needed, AttributeModifier.Operation.ADD_VALUE));
        }
    }
}
