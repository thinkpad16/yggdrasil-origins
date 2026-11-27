package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags;
import org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Water swim speed and full 3D water-equivalent lava swimming for {@code apoli:lava_born}.
 * Runs identically on server ({@link PowerEngine}) and local client ({@link ClientFlags})
 * so movement prediction matches smoothly without stuttering.
 */
@Mixin(LivingEntity.class)
public abstract class SwimSpeedMixin {

    @Shadow
    protected boolean jumping;

    /**
     * Full 3D lava swimming physics mirroring vanilla water swimming:
     * low fluid drag, responsive acceleration scaled by {@code lava_born.speed},
     * 3D pitch steering while in horizontal swim pose (via {@code Player#travel}),
     * Space to rise / pop cleanly back onto walkable lava surface, Shift to dive,
     * and automatic shore-ledge hop-out.
     */
    @Inject(method = "travel(Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"), cancellable = true)
    private void yggdrasil$lavaTravel(Vec3 travel, CallbackInfo info) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof Player player)) return;
        if (player.isPassenger() || player.getAbilities().flying) return;
        if (!player.isInLava() || player.isInWater()) return;
        if (!ClientFlags.swimsInLava(player)) return;

        double yBefore = self.getY();
        float speed = ClientFlags.lavaSwimSpeed(player);
        float drag = self.isSprinting() ? 0.90F : 0.82F;
        float accel = (self.isSprinting() ? 0.026F : 0.021F) * speed;

        self.moveRelative(accel, travel);
        self.move(MoverType.SELF, self.getDeltaMovement());

        Vec3 motion = self.getDeltaMovement();
        if (self.horizontalCollision && self.onClimbable()) {
            motion = new Vec3(motion.x, 0.2D, motion.z);
        }

        double vx = motion.x * drag;
        double vz = motion.z * drag;
        double vy = motion.y * 0.80D;

        if (this.jumping) {
            vy = Math.max(vy + 0.045D, 0.145D);
        } else if (self.isShiftKeyDown()) {
            vy = Math.min(vy - 0.040D, -0.11D);
        } else if (!self.isSwimming()) {
            // Near-neutral buoyancy while treading lava
            vy = vy * 0.85D - 0.004D;
        }

        Vec3 next = new Vec3(vx, vy, vz);
        if (self.horizontalCollision
                && self.isFree(next.x, next.y + 0.6D - self.getY() + yBefore, next.z)) {
            next = new Vec3(next.x, 0.30D, next.z);
        }

        self.setDeltaMovement(next);
        self.calculateEntityAnimation(false);
        info.cancel();
    }

    @ModifyVariable(method = "travel(Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"), argsOnly = true)
    private Vec3 yggdrasil$swimSpeed(Vec3 travel) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof Player player) || player.isPassenger()) return travel;
        if (!self.isInWater()) return travel;

        double factor;
        if (self instanceof ServerPlayer serverPlayer) {
            factor = PowerEngine.INSTANCE.swimMultiplier(serverPlayer);
        } else if (ClientFlags.isLocalPlayer(player)) {
            factor = ClientFlags.swimSpeed;
        } else {
            return travel;
        }
        if (Math.abs(factor - 1.0D) < 1.0E-4D) return travel;
        return travel.multiply(factor, 1.0D, factor);
    }
}
