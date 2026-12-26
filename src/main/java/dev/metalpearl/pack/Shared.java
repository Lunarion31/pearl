package dev.metalpearl.pack;

import java.nio.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * The memory the threads of a compute group share. Metal has less of it than other graphics cards,
 * so where only one group runs, a buffer can stand in for it.
 */
final class Shared {
  /** What one group can share on any Apple GPU. */
  static final int MOST = 32768;

  private static final int HEADER = 5;
  private static final int WORKGROUP = 4;

  private static final Pattern DECLARATION =
      Pattern.compile("(?<![\\w.])shared\\s+(?:struct\\b\\s*\\w*\\s*(\\{[^{}]*})\\s*)?([^;{}]+);");

  // A buffer needs barriers of its own.
  private static final String BARRIERS =
      """
      #define barrier() { memoryBarrierBuffer(); barrier(); }
      #define memoryBarrierShared() memoryBarrierBuffer()
      """;

  private Shared() {}

  /** Counts the bytes a compiled program shares in each group. What it never uses is gone. */
  static long bytes(ByteBuffer code) {
    var words = code.duplicate().order(ByteOrder.nativeOrder()).clear().asIntBuffer();
    // The sizes of types, the types behind pointers to such memory, and whole numbers.
    var sizes = new HashMap<Integer, Long>();
    var pointers = new HashMap<Integer, Integer>();
    var numbers = new HashMap<Integer, Integer>();
    long bytes = 0;
    for (int at = HEADER; at < words.limit(); at += words.get(at) >>> 16) {
      int length = words.get(at) >>> 16;
      if (length < 2) continue;
      int id = words.get(at + 1);
      switch (words.get(at) & 0xffff) {
        case 20 -> sizes.put(id, 4L); // true or false
        case 21, 22 -> sizes.put(id, words.get(at + 2) / 8L); // numbers
        case 23, 24 -> { // vectors and matrices, where three take the room of four
          int count = words.get(at + 3);
          boolean vector = (words.get(at) & 0xffff) == 23;
          sizes.put(id, sizes.getOrDefault(words.get(at + 2), 0L) * (vector && count == 3 ? 4 : count));
        }
        case 28 -> // arrays
            sizes.put(
                id,
                sizes.getOrDefault(words.get(at + 2), 0L) * numbers.getOrDefault(words.get(at + 3), 0));
        case 30 -> { // structs, whose larger parts start at multiples of 16
          long size = 0;
          for (int i = 2; i < length; i++) {
            long part = sizes.getOrDefault(words.get(at + i), 0L);
            size = (part % 16 == 0 ? size + 15 & ~15 : part % 8 == 0 ? size + 7 & ~7 : size) + part;
          }
          sizes.put(id, size);
        }
        case 32 -> {
          if (words.get(at + 2) == WORKGROUP) pointers.put(id, words.get(at + 3));
        }
        case 43 -> numbers.put(words.get(at + 2), words.get(at + 3));
        case 59 -> {
          if (words.get(at + 3) == WORKGROUP)
            bytes += sizes.getOrDefault(pointers.get(id), 0L) + 15 & ~15;
        }
        default -> {}
      }
    }
    return bytes;
  }

  /** Moves everything a program shares into one buffer. */
  static String buffered(String body) {
    var structs = new StringBuilder();
    var members = new StringBuilder();
    var found = DECLARATION.matcher(body);
    int first = -1;
    int count = 0;
    var rest = new StringBuilder();
    while (found.find()) {
      if (first < 0) first = found.start();
      if (found.group(1) != null) {
        var name = "mp_Group" + count++;
        structs.append("struct " + name + " " + found.group(1) + "; ");
        members.append(name + " ");
      }
      members.append(found.group(2) + "; ");
      // Messages still name the right line.
      found.appendReplacement(rest, "\n".repeat((int) found.group().lines().count() - 1));
    }
    if (first < 0) return body;
    found.appendTail(rest);
    var block = structs + "layout(std430, binding=17) buffer mp_Shared { " + members + "};";
    return BARRIERS + "#line 1\n"
        + rest.insert(first, block.replaceAll("//[^\n]*", "").replace("\n", " "));
  }
}
