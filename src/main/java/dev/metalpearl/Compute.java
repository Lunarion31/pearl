package dev.metalpearl;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.*;
import java.nio.ByteBuffer;

/** A compute program, which the game has no call for. It runs between render passes. */
public final class Compute extends Metal.Resource {
  /**
   * @param code SPIR-V that reads its values from binding 16
   * @param x how many runs of the program make a group, with y and z
   * @param shared the bytes it wants at binding 17, which keep nothing it can count on
   */
  public Compute(ByteBuffer code, int x, int y, int z, int shared) {
    handle = Metal.command(Metal.COMPUTE, Pipeline.text(code, "main", Pipeline.COMPUTE), x, y, z, shared);
  }

  /** Starts a run. The values are copied, and all textures have to be named before the dispatch. */
  public void begin(ByteBuffer values) {
    Metal.command(Metal.BEGIN_COMPUTE, values, get());
  }

  public static void read(int binding, GpuTextureView view, GpuSampler sampler) {
    Metal.call(
        Metal.COMPUTE_TEXTURE, binding, Metal.id(view), ((Metal.Sampler) sampler).get());
  }

  /**
   * Also for textures whose sampler is in the shader. At the bindings from 32 to 71 the texture
   * must have been made with {@link #WRITTEN}.
   */
  public static void write(int binding, GpuTextureView view) {
    Metal.call(Metal.COMPUTE_TEXTURE, binding, Metal.id(view), 0);
  }

  /** Runs that many groups and ends the run. Zero does nothing but that. */
  public static void dispatch(int x, int y, int z) {
    Metal.call(Metal.DISPATCH, x, y, z);
  }

  /**
   * Textures from these bindings on are read with a sampler in the shader code, because Metal has
   * only 16 slots for samplers. It keeps to the edges and blends texels, or does not. All smooth
   * ones together take up one slot, and so do the sharp ones.
   */
  public static final int SMOOTH = 72, SHARP = SMOOTH + 32;

  /** Whether a binding is one of those. Some more smooth ones are where there was room left. */
  static boolean smooth(int binding) {
    return binding >= SMOOTH && binding < SHARP || binding >= MORE && binding < MORE + 8;
  }

  static boolean sharp(int binding) {
    return binding >= SHARP && binding < TEXTURES;
  }

  /** The first of eight more smooth ones. */
  public static final int MORE = 22;

  /** How many textures a shader can name on any Apple silicon Mac. */
  static final int TEXTURES = 128;

  /** What a texture needs in its usage before a compute program can write it. */
  public static final int WRITTEN = Metal.USAGE_SHADER_WRITE;

  /**
   * Lets everything the open render pass draws write a texture, or read it with a sampler that
   * its shaders bring along.
   *
   * @param slot the binding in the shaders, above all others
   */
  public static void drawInto(int slot, GpuTextureView view) {
    Metal.call(Metal.BIND_TEXTURE, slot, Metal.id(view), 0);
  }

  /** An empty texture that shaders read and write. With a depth it is a volume. */
  public static GpuTexture texture(
      String label, GpuFormat format, int width, int height, int depth) {
    int usage = GpuTexture.USAGE_TEXTURE_BINDING | WRITTEN | (depth > 0 ? Metal.USAGE_VOLUME : 0);
    var texture = Metal.texture(label, usage, format, width, height, Math.max(1, depth), 1);
    wipe(texture);
    return texture;
  }

  /** Sets everything in such a texture to zero. Not inside a render pass. */
  public static void wipe(GpuTexture texture) {
    Metal.call(Metal.WIPE, ((Metal.Texture) texture).get());
  }
}
