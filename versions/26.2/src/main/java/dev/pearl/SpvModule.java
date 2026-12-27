package dev.pearl;

import com.mojang.blaze3d.shaders.ShaderType;
import java.nio.ByteBuffer;

/** A shader in the form Vulkan takes. */
public record SpvModule(ByteBuffer spv, ShaderType type) implements AutoCloseable {
  @Override
  public void close() {}
}
