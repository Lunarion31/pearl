package dev.metalpearl.pack;

import java.nio.*;
import java.util.*;

/**
 * Something times a written zero is zero. OpenGL compilers have always simplified that, so packs
 * never see what it is otherwise: zero times infinity is not a number, and one such pixel spreads
 * over the whole screen. Metal only does it in a mode where shaders can't ask for such numbers.
 */
final class Zeros {
  private static final int HEADER = 5;
  private static final int BOUND = 3;
  private static final int NOP = 0;
  private static final int TYPE_FLOAT = 22;
  private static final int TYPE_VECTOR = 23;
  private static final int CONSTANT = 43;
  private static final int CONSTANT_COMPOSITE = 44;
  private static final int CONSTANT_NULL = 46;
  private static final int FUNCTION = 54;
  private static final int DECORATE = 71;
  private static final int COPY = 83;
  private static final int MULTIPLY = 133;
  private static final int DIVIDE = 136;
  private static final int VECTOR_TIMES_SCALAR = 142;
  private static final int NO_CONTRACTION = 42;

  private Zeros() {}

  /**
   * @param code SPIR-V, which stays as it is
   * @return the same program, with multiplications by zero and divisions of zero replaced
   */
  static ByteBuffer fold(ByteBuffer code) {
    var in = code.duplicate().order(ByteOrder.nativeOrder()).clear().asIntBuffer();
    var words = new int[in.remaining()];
    in.get(words);
    var types = new HashSet<Integer>();
    // From each constant that is zero to its type.
    var zeros = new HashMap<Integer, Integer>();
    // What "precise" asks to leave alone.
    var kept = new HashSet<Integer>();
    var added = new LinkedHashMap<Integer, Integer>();
    int body = words.length;
    for (int at = HEADER; at < words.length; at += words[at] >>> 16) {
      int type = at + 1 < words.length ? words[at + 1] : 0;
      switch (words[at] & 0xffff) {
        case TYPE_FLOAT -> types.add(type);
        case TYPE_VECTOR -> {
          if (types.contains(words[at + 2])) types.add(type);
        }
        case CONSTANT -> {
          // Also the zero with a minus.
          if (types.contains(type) && words[at] >>> 16 == 4 && words[at + 3] << 1 == 0)
            zeros.put(words[at + 2], type);
        }
        case CONSTANT_COMPOSITE -> {
          boolean zero = types.contains(type);
          for (int i = at + 3; i < at + (words[at] >>> 16); i++) zero &= zeros.containsKey(words[i]);
          if (zero) zeros.put(words[at + 2], type);
        }
        case CONSTANT_NULL -> {
          if (types.contains(type)) zeros.put(words[at + 2], type);
        }
        case DECORATE -> {
          if (words[at + 2] == NO_CONTRACTION) kept.add(type);
        }
        case FUNCTION -> body = Math.min(body, at);
        case MULTIPLY, DIVIDE, VECTOR_TIMES_SCALAR -> {
          int kind = words[at] & 0xffff;
          int zero = zeros.containsKey(words[at + 3]) ? words[at + 3] : 0;
          if (zero == 0 && kind != DIVIDE && zeros.containsKey(words[at + 4])) zero = words[at + 4];
          if (zero == 0 || kept.contains(words[at + 2])) continue;
          // A vector times a zero needs a vector of zeros.
          if (!zeros.get(zero).equals(type)) zero = added.computeIfAbsent(type, t -> words[BOUND]++);
          words[at] = 4 << 16 | COPY;
          words[at + 3] = zero;
          words[at + 4] = 1 << 16 | NOP;
        }
        default -> {}
      }
    }
    var out = ByteBuffer.allocateDirect((words.length + added.size() * 3) * 4);
    var all = out.order(ByteOrder.nativeOrder()).asIntBuffer();
    all.put(words, 0, body);
    added.forEach((type, zero) -> all.put(3 << 16 | CONSTANT_NULL).put(type).put(zero));
    all.put(words, body, words.length - body);
    return out;
  }
}
