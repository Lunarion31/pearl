package dev.pearl.mixin;

import dev.pearl.pack.Tags;
import net.minecraft.client.renderer.item.*;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemModelResolver.class)
abstract class ItemModelMixin {
  @Inject(method = "updateForTopItem", at = @At("TAIL"))
  private void pearl$item(
      ItemStackRenderState state,
      ItemStack stack,
      ItemDisplayContext context,
      Level level,
      ItemOwner owner,
      int seed,
      CallbackInfo callback) {
    ((Tags.Itemized) state).pearl$item(stack.getItem());
  }
}
