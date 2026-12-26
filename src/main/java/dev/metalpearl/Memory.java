package dev.metalpearl;

import java.nio.ByteBuffer;

/** Memory on the GPU that shaders read and write as they like. It starts out as zeros. */
public final class Memory extends Metal.Resource {
  /** Not inside a render pass. */
  public Memory(long bytes) {
    this(bytes, false);
  }

  /**
   * @param visible {@link #peek} may look inside
   */
  public Memory(long bytes, boolean visible) {
    handle = Metal.call(Metal.MEMORY, bytes, visible ? 1 : 0);
  }

  /** What is there right now, four bytes from this one on. The GPU may be frames behind. */
  public int peek(int offset) {
    return (int) Metal.call(Metal.PEEK, get(), offset);
  }

  /** Copies something to its start, in fours of bytes. Not inside a render pass. */
  public void fill(ByteBuffer contents) {
    Metal.command(Metal.WRITE_BUFFER, contents.duplicate().clear(), get(), 0);
  }

  /** Lets what the open render pass draws use it, or the compute program that has begun. */
  public void bind(int slot) {
    Metal.call(Metal.BIND_MEMORY, get(), slot);
  }
}
