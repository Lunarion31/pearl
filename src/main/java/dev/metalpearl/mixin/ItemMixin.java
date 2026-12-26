package dev.metalpearl.mixin;

import dev.metalpearl.pack.Tags;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the item with its model, which otherwise only knows shapes. */
@Mixin(ItemStackRenderState.class)
abstract class ItemMixin implements Tags.Itemized {
  @Unique private Item metalpearl$item;

  @Override
  public void metalpearl$item(Item item) {
    metalpearl$item = item;
  }

  @Inject(method = "clear", at = @At("HEAD"))
  private void metalpearl$clear(CallbackInfo callback) {
    metalpearl$item = null;
  }

  @Inject(method = "submit", at = @At("HEAD"))
  private void metalpearl$start(CallbackInfo callback) {
    Tags.item(metalpearl$item);
  }

  @Inject(method = "submit", at = @At("RETURN"))
  private void metalpearl$end(CallbackInfo callback) {
    Tags.item(null);
  }
}
