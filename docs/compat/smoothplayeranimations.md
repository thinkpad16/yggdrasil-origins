# Smooth Player Animations (SPA)

- Mod: <https://modrinth.com/mod/smoothplayeranimations>. Mod id `spa_packs`, client only, Fabric / NeoForge, 1.21.1.
- Licence: All Rights Reserved. No source code; issue tracker at <https://github.com/jayku5249-dot/SmoothPlayerAnimations/issues>.
- Never a dependency of Yggdrasil Origins. It is only detected with `FabricLoader.isModLoaded("spa_packs")` and only called through its public `SpaApi` class, by reflection.

## What SPA does to the player model

Checked against `SmoothPlayerAnimations_Fabric_1.21.1_2.1.0.jar`. We read only its mixin config, the targets of its injections and the signatures of its public API, to find the integration points. None of its code is copied here or in the mod.

| SPA hook | Target (Mojang names) | Effect on us |
|---|---|---|
| `BipedModelMixin` | `HumanoidModel.setupAnim` at `RETURN` | Its pose is written back into the vanilla `head`, `body`, `rightArm`, `leftArm` parts. Our `VisualPartsLayer` reads those with `ModelPart.translateAndRotate`, so parts follow the head, the body and the **upper** arm. |
| `ModelPartMixin` | `ModelPart.render` at `HEAD`, cancellable | It cancels the vanilla parts of the player model and draws its own bent, skinned mesh instead. Our own baked parts are not rig roots and are drawn as usual. |
| `PlayerRendererMixin` | `PlayerRenderer.<init>` at `TAIL` (`addLayer`, `bakeLayer`) | It adds layers of its own. It does not cancel `PlayerRenderer.render`, so our layer still runs on the same `PoseStack`. |
| `LivingEntityRendererMixin` | `LivingEntityRenderer.render`, around `setupAnim` and at `RETURN` | Pose bookkeeping. No effect on layers. |
| `FirstPersonHandsMixin` | `renderItemInHand` at `HEAD`, not cancellable | First-person hand motion. Our `FirstPersonArmMixin` sits at `PlayerRenderer.renderRightHand/renderLeftHand` `TAIL` and is not affected. |
| (none) | `PlayerRenderer.scale` | Not touched, so `PlayerScaleMixin` (dwarf and elf scale) works as before. |

Public API (`com.huaxiaosheng.spapacks.api.SpaApi`, `VERSION`):

- `onBentRig(AbstractClientPlayer)`: whether the player is drawn on the bent model.
- `bentRigEnabled()`.
- `anchor(player, id, double[] position, float[] rotation)`, with ids in `ANCHORS` (`head`, `body`, `torso_upper`, `right_arm_lower_def`, `left_arm_lower_def`, `right_hand`, …).
- `set/get/fire/clear` for its animation variables.

`anchor` reports where the bone was **last drawn**. That is a frame old and not in the pose stack of the layer being rendered, so it cannot place a part during this frame's render.

## What breaks and what we do about it

1. **The menu preview twitched** while the player flew, fell or stood on a block edge. SPA animates from the entity's live state, and the portrait used to follow the real player.
   - Fixed: `PreviewStudio.ensureMannequin` renders a separate `RemotePlayer` with the same profile, so the same visual parts and skins are shown.
   - Every time it is used, the stand-in is put back to: on the ground, zero velocity, no fall distance, fixed rotations, old position equal to the new one, walk distance and `tickCount` at 0.
   - To SPA it stands still, and the studio poses (stand, sneak, run, fly) and the spin work the same with and without SPA.
2. **Parts on the arms hang beside the hand.** SPA bends the forearm on its mesh only; no vanilla part carries it, so a part fixed to the arm stays straight while the elbow bends.
   - Fallback: while `SpaApi.onBentRig(player)` is true, parts anchored to the arm (claws, spurs, bracers, arm scales, Blockbench groups on an arm slot) are hidden in third person instead of floating.
   - The first-person hand and the menu preview keep them.
   - Config `hideArmPartsOnBentModel` (default `true`); `false` draws them on the upper arm as before.
   - One warning goes to the log at start-up when SPA is present.
3. **The upper spine bends** (`torso_upper`) on the mesh only, so wings and back parts follow the lower body frame. They stay attached, just not leaning with the chest. Left as is.
4. **Crash safety.** Every cosmetic client mixin of ours has `require = 0`: first-person arm parts, scale, nameplate, glow, night vision, lava sight and the client lava swim. If another mod changes the same target, that feature is lost, not the game.

## Still to check in game (both SPA modes: bent model and "CEM engine")

- [ ] Menu preview stable while flying in creative, falling, standing on an edge, sneaking, swimming, with elytra and with levitation.
- [ ] Third person: horns, ears, tail, wings move with the body when running, sneaking and swimming, and with elytra.
- [ ] Arm parts hidden only while the bent model is drawn, shown again with SPA's CEM engine mode or `hideArmPartsOnBentModel=false`.
- [ ] Dwarf and elf scale correct, no double scaling.
- [ ] First person: claws and spurs on the hand.
- [ ] No crash and no mixin warnings at start-up beyond the one compat line.

## Issue text for the SPA author

> **Title:** API request: bone transforms at render time for third-party render layers
>
> Hi! I maintain Yggdrasil Origins, a Fabric 1.21.1 mod that draws race parts (horns, ears, tails, wings, claws) on the player with a regular `RenderLayer<AbstractClientPlayer, PlayerModel<…>>`. The parts are attached with `getParentModel().head/body/rightArm/leftArm.translateAndRotate(poseStack)`.
>
> With SPA's bent model this works well for the head, the body and the upper arms, because you write the pose back into the vanilla `ModelPart`s after `setupAnim`, thank you for that. Two bones are not reachable that way: the **lower arm** (`right_arm_lower_def` / `left_arm_lower_def`) and the **upper torso** (`torso_upper`). Anything on the forearm or hand stays straight while the elbow bends, so for now we hide those parts while `SpaApi.onBentRig(player)` is true.
>
> `SpaApi.anchor(...)` gives the last drawn position, which is a frame late and in world space, so it can't be used inside the current layer render. Would you consider one of these?
>
> 1. `SpaApi.boneTransform(AbstractClientPlayer player, String bone, PoseStack poseStack)`: applies the current frame's transform of `bone` (relative to the model root, the same space as `ModelPart.translateAndRotate`) to the given pose stack. Valid during the render of that player, after `setupAnim`.
> 2. Or an event fired after the pose is set up for a player, carrying read-only local matrices per bone.
>
> Either would let layer mods follow the bent forearm and spine exactly, the way your armour does. We only use the public API through reflection and never depend on SPA, so this would be fully optional on our side. Thanks!
