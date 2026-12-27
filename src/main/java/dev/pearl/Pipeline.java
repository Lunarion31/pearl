package dev.pearl;

import static dev.pearl.Metal.*;
import static dev.pearl.Msl.*;
import static org.lwjgl.sdl.SDLError.*;
import static org.lwjgl.sdl.SDLMetal.*;
import static org.lwjgl.sdl.SDLVideo.*;

import com.mojang.renderpearl.api.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.backend.api.*;
import java.nio.*;
import java.util.*;
import java.util.function.*;

final class Pipeline extends Resource implements BackendRenderPipeline {
  final CompiledRenderPipeline.CreateInfo info;

  private record Shader(ByteBuffer bytes, String entry, ShaderType type) {}

  final List<Shader> shaders;

  Pipeline(CompiledRenderPipeline.CreateInfo info) {
    this.info = info;
    shaders =
        info.shaders().stream()
            .map(s ->
                new Shader(
                    alloc(s.spv().remaining()).put(s.spv().duplicate()).flip(),
                    s.entryPoint(),
                    s.type()))
            .toList();
  }

  /** Gives back Metal's part, on the thread that made it. The next use makes it again. */
  void unbind() {
    if (handle != 0) call(RELEASE, handle);
    handle = 0;
  }

  long bind() {
    if (get() != 0) return handle;
    try {
      if (info.polygonMode() != PolygonMode.FILL)
        throw new UnsupportedOperationException("Requires fill mode");
      if (info.pushConstantsSize() != 0)
        for (var u : info.uniforms())
          if (u.binding() == PUSH_CONSTANTS)
            throw new UnsupportedOperationException("Too many uniforms beside push constants");
      for (var shader : shaders) {
        int kind = shader.type == ShaderType.VERTEX ? corners(shader.bytes) : FRAGMENT;
        command(SHADER, text(shader.bytes, shader.entry, kind), shader.type.ordinal());
      }
      for (var b : info.vertexBuffers()) call(LAYOUT, b.bufferSlot(), b.stride(), b.stepRate());
      for (var a : info.attribBindings())
        call(ATTRIBUTE, a.location(), a.bufferSlot(), a.offset(), vertex(a.format()));
      var targets = info.colorTargetStates();
      int slots = Math.max(targets.size(), info.subpass().colorAttachments().size());
      for (int slot = 0; slot < slots; slot++) {
        var color = slot < targets.size() ? targets.get(slot) : null;
        call(COLOR_TARGET, slot, color == null ? 0 : Integer.reverse(color.writeMask()) >>> 28);
        if (color == null || color.blendFunction().isEmpty()) continue;
        var b = color.blendFunction().get();
        call(
            BLEND,
            blend(b.color().sourceFactor()),
            blend(b.color().destFactor()),
            b.color().op().ordinal(),
            blend(b.alpha().sourceFactor()),
            blend(b.alpha().destFactor()),
            b.alpha().op().ordinal(),
            slot);
      }
      var d = info.depthStencilState();
      if (d != null && d.stencilTest() != null)
        throw new UnsupportedOperationException("Stencil test");
      handle =
          call(
              PIPELINE,
              d == null ? 7 : new int[] {7, 1, 3, 2, 5, 6, 4, 0}[d.depthTest().ordinal()],
              d != null && d.writeDepth() ? 1 : 0);
      return handle;
    } catch (RuntimeException e) {
      throw new IllegalStateException("Compiling " + info.name(), e);
    }
  }
}
