package dev.metalpearl.mixin;

import com.mojang.blaze3d.audio.AbstractDeviceTracker;
import java.util.concurrent.atomic.AtomicBoolean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Tells whether another thread is asking for the list of sound devices right now. */
@Mixin(AbstractDeviceTracker.class)
public interface DeviceTrackerAccess {
  @Accessor("updatePending")
  AtomicBoolean metalpearl$listing();
}
