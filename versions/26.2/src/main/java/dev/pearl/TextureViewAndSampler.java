package dev.pearl;

import com.mojang.blaze3d.textures.*;

/** A texture and how to read it. */
public record TextureViewAndSampler(GpuTextureView view, GpuSampler sampler) {}
