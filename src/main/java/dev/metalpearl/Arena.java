package dev.metalpearl;

import static dev.metalpearl.Metal.*;
import static org.lwjgl.sdl.SDLError.*;
import static org.lwjgl.sdl.SDLMetal.*;
import static org.lwjgl.sdl.SDLVideo.*;
import static org.lwjgl.util.spvc.Spvc.*;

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

/**
 * Transient allocations, valid until the encoder submits. Draws copy their data while encoding, so
 * the GPU never reads these blocks. Reuse still waits a few submissions, as it does on the stock
 * Vulkan backend, instead of recycling memory the moment the contract allows it.
 */
final class Arena implements TransientMemory {
  private static final int BLOCK = 1 << 20;
  private static final int ALIGNMENT = 256;

  private final List<List<ByteBuffer>> generations =
      List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
  private int generation, block, cursor;

  void rotate() {
    generation = (generation + 1) % generations.size();
    block = 0;
    cursor = 0;
  }

  /** Returns n uninitialized bytes. The capacity is exact because JNI reads it as the length. */
  ByteBuffer take(long n, long alignment) {
    int size = Math.toIntExact(n);
    int align = (int) Math.max(alignment, 16);
    if (size > BLOCK / 4 || align > ALIGNMENT) return aligned(size, align);
    int start = Math.ceilDiv(cursor, align) * align;
    if (start + size > BLOCK) {
      block++;
      start = 0;
    }
    var blocks = generations.get(generation);
    if (block == blocks.size())
      blocks.add(aligned(BLOCK, ALIGNMENT));
    cursor = start + size;
    return blocks.get(block).slice(start, size).order(ByteOrder.nativeOrder());
  }

  // alignedSlice rounds the start up and the end down, so pad for both.
  private static ByteBuffer aligned(int size, int align) {
    return alloc(size + 2L * align)
        .alignedSlice(align)
        .slice(0, size)
        .order(ByteOrder.nativeOrder());
  }

  private Metal.Buffer buffer(int usage, long n, long alignment) {
    return new Metal.Buffer(usage, take(n, alignment));
  }

  public ByteBuffer allocateCpu(long n, long alignment, long min, long elem) {
    return take(n, alignment);
  }

  public GpuBufferSlice allocateGpu(long n, long a, int u, long min, long elem) {
    return buffer(u, n, a).slice();
  }

  public GpuBufferSlice.MappedView allocateStaging(long n, long a, int u, long min, long elem) {
    return allocateGpu(n, a, u | 3, min, elem).map(false, true);
  }

  public GpuBufferSlice.MappedView allocateGpuMapped(long n, long a, int u, long min, long elem) {
    return allocateStaging(n, a, u, min, elem);
  }

  public GpuBufferSlice uploadGpu(List<ByteBuffer> input, long a, int u, long min, long elem) {
    long size = 0;
    for (var b : input) size += b.remaining();
    var buf = buffer(u, size, a);
    for (var b : input) buf.bytes.put(b.duplicate());
    buf.bytes.clear();
    return buf.slice();
  }

  public GpuBufferSlice uploadStaging(List<ByteBuffer> b, long a, int u, long min, long elem) {
    return uploadGpu(b, a, u, min, elem);
  }

  public List<GpuBufferSlice> multiUploadStaging(List<ByteBuffer> b, long a, int u) {
    return multiUploadGpu(b, a, u);
  }

  public List<GpuBufferSlice> multiUploadGpu(List<ByteBuffer> b, long a, int u) {
    return b.stream().map(x -> uploadGpu(x, a, u)).toList();
  }
}
