package org.origins_yggdrasil.yggdrasil_origins.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Crisp surface collision for {@code apoli:walk_on_fluid}.
 * <p>
 * Vanilla {@link LiquidBlock#getCollisionShape} uses {@code STABLE_SHAPE} at height {@code 0.5}
 * and only on source blocks, which drops a fluid-walking player 0.39 blocks inside lava
 * ({@code isInLava() == true}), causing sinking, lava drag, and snagging on flowing slopes.
 * This places the walkable plane right on top of the fluid surface (for both source and flowing
 * blocks) while keeping feet cleanly out of the fluid, letting Shift dive immediately, and
 * keeping submerged swimmers free to move and rise back onto the surface.
 */
@Mixin(LiquidBlock.class)
public abstract class LiquidBlockMixin {

    private static final double[] SURFACE_TOPS = new double[9];
    private static final VoxelShape[] SURFACE_SHAPES = new VoxelShape[9];

    static {
        for (int amount = 0; amount <= 8; amount++) {
            double top = amount == 0
                ? 0.125D
                : Math.min(0.9375D, Math.max(0.125D, (amount / 9.0D) + 0.018D));
            SURFACE_TOPS[amount] = top;
            SURFACE_SHAPES[amount] = Shapes.box(0.0D, 0.0D, 0.0D, 1.0D, top, 1.0D);
        }
    }

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void yggdrasil$fluidSurfaceCollision(BlockState state, BlockGetter level, BlockPos pos,
                                                 CollisionContext context,
                                                 CallbackInfoReturnable<VoxelShape> info) {
        if (!(context instanceof EntityCollisionContext ecc)) return;
        if (!(ecc.getEntity() instanceof Player player)) return;

        FluidState fs = state.getFluidState();
        boolean lava = fs.is(FluidTags.LAVA);
        if (!lava && !fs.is(FluidTags.WATER)) return;
        if (!ClientFlags.canWalkOnFluid(player, lava)) return;

        // Holding Shift always dives straight into the fluid, and only the top exposed surface is walkable.
        if (player.isShiftKeyDown() || level.getFluidState(pos.above()).is(lava ? FluidTags.LAVA : FluidTags.WATER)) {
            info.setReturnValue(Shapes.empty());
            return;
        }

        int amount = Math.max(0, Math.min(8, fs.getAmount()));
        VoxelShape shape = SURFACE_SHAPES[amount];
        double top = SURFACE_TOPS[amount];
        boolean inFluid = lava ? player.isInLava() : player.isInWater();

        // While walking dry on top, a small 0.16-block step margin makes climbing flowing slopes seamless.
        // While already submerged, require strictly clearing the surface so swimming upward never snags.
        boolean standable = context.isAbove(shape, pos, true)
            || (!inFluid && player.getY() >= pos.getY() + top - 0.16D);
        info.setReturnValue(standable ? shape : Shapes.empty());
    }
}
