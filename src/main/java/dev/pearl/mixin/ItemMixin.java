package dev.pearl.mixin;

import dev.pearl.pack.Tags;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the item with its model, which otherwise only knows shapes. */
@Mixin(ItemStackRenderState.class)
abstract class ItemMixin implements Tags.Itemized {
  @Unique private Item pearl$item;

  @Override
  public void pearl$item(Item item) {
    pearl$item = item;
  }

  @Inject(method = "clear", at = @At("HEAD"))
  private void pearl$clear(CallbackInfo callback) {
    pearl$item = null;
  }

  @Inject(method = "submit", at = @At("HEAD"))
  private void pearl$start(CallbackInfo callback) {
    Tags.item(pearl$item);
  }

  @Inject(method = "submit", at = @At("RETURN"))
  private void pearl$end(CallbackInfo callback) {
    Tags.item(null);
  }
}
