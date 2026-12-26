package dev.metalpearl.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.metalpearl.pack.Shaders;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leans the sun's path like the pack's shadows, and leaves out what the pack draws itself. */
@Mixin(SkyRenderer.class)
abstract class SkyMixin {
  @Inject(
      method = "renderSunMoonAndStars",
      at =
          @At(
              value = "INVOKE",
              target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V",
              ordinal = 1))
  private void metalpearl$lean(
      RenderPass pass,
      PoseStack pose,
      float sun,
      float moon,
      float stars,
      MoonPhase phase,
      float rain,
      float brightness,
      CallbackInfo callback) {
    float lean = Shaders.sunPath();
    if (lean != 0) pose.rotateDegrees(Axis.ZP, lean);
  }

  @Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
  private void metalpearl$sun(CallbackInfo callback) {
    if (Shaders.hides("sun")) callback.cancel();
  }

  @Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true)
  private void metalpearl$moon(CallbackInfo callback) {
    if (Shaders.hides("moon")) callback.cancel();
    else Shaders.moon(true);
  }

  @Inject(method = "renderMoon", at = @At("RETURN"))
  private void metalpearl$moonDone(CallbackInfo callback) {
    Shaders.moon(false);
  }

  /** Draws the disc once more for what is below, see the sky in Geometry. */
  @ModifyArg(
      method = "renderSkyDisc",
      at =
          @At(
              value = "INVOKE",
              target = "Lcom/mojang/renderpearl/api/commands/RenderPass;draw(IIII)V"),
      index = 1)
  private int metalpearl$around(int once) {
    return Shaders.wholeSky() ? 2 * once : once;
  }

  @Inject(method = "renderStars", at = @At("HEAD"), cancellable = true)
  private void metalpearl$stars(CallbackInfo callback) {
    if (Shaders.hides("stars")) callback.cancel();
  }

  @Inject(
      method = {"renderSkyDisc", "renderSkyOccluder", "renderSunriseAndSunset"},
      at = @At("HEAD"),
      cancellable = true)
  private void metalpearl$sky(CallbackInfo callback) {
    if (Shaders.hides("sky")) callback.cancel();
  }
}
