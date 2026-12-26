package dev.metalpearl.pack;

import java.util.*;
import java.util.regex.*;

/**
 * GLSL's own functions, which packs may define again for some types. The compiler does not take
 * that, so theirs get another name, and so do all calls.
 */
final class Builtins {
  private static final Set<String> NAMES =
      Set.of(
          ("radians degrees sin cos tan asin acos atan sinh cosh tanh asinh acosh atanh pow exp log"
                  + " exp2 log2 sqrt inversesqrt abs sign floor trunc round roundEven ceil fract mod"
                  + " modf min max clamp mix step smoothstep isnan isinf floatBitsToInt"
                  + " floatBitsToUint intBitsToFloat uintBitsToFloat fma frexp ldexp packUnorm2x16"
                  + " packSnorm2x16 packUnorm4x8 packSnorm4x8 unpackUnorm2x16 unpackSnorm2x16"
                  + " unpackUnorm4x8 unpackSnorm4x8 packHalf2x16 unpackHalf2x16 length distance dot"
                  + " cross normalize faceforward reflect refract matrixCompMult outerProduct"
                  + " transpose determinant inverse lessThan lessThanEqual greaterThan"
                  + " greaterThanEqual equal notEqual any all not bitfieldExtract bitfieldInsert"
                  + " bitfieldReverse bitCount findLSB findMSB texture textureLod textureOffset"
                  + " texelFetch textureGrad textureGather textureQueryLevels textureQueryLod textureSize"
                  + " textureProj textureLodOffset texelFetchOffset imageSize min3 max3 mid3"
                  + " dFdx dFdy fwidth")
              .split(" "));

  // How the functions take their arguments. T stands for a float or a vector, I for whole
  // numbers, M for a square matrix.
  private static final List<String> FORMS =
      List.of(
          "T(T) radians degrees sin cos tan asin acos atan sinh cosh tanh asinh acosh atanh exp log"
              + " exp2 log2 sqrt inversesqrt abs sign floor trunc round roundEven ceil fract"
              + " normalize dFdx dFdy fwidth",
          "T(T,T) pow mod min max step atan reflect",
          "T(T,float) mod min max",
          "T(float,T) step",
          "T(T,T,T) clamp mix smoothstep fma faceforward",
          "T(T,float,float) clamp",
          "T(T,T,float) mix refract",
          "T(float,float,T) smoothstep",
          "float(T) length",
          "float(T,T) distance dot",
          "I(I) abs sign",
          "I(I,I) min max",
          "I(I,I,I) clamp",
          "I(I,int,int) clamp",
          "I(I,int) min max",
          "M(M) inverse transpose",
          "float(M) determinant");

  private static final Map<Character, List<String>> TYPES =
      Map.of(
          'T', List.of("float", "vec2", "vec3", "vec4"),
          'I', List.of("int", "ivec2", "ivec3", "ivec4"),
          'M', List.of("mat2", "mat3", "mat4"));

  private static final Pattern HEADER =
      Pattern.compile(
          "^\\s*(?:(?:highp|mediump|lowp|const|precise)\\s+)*\\w+\\s+(\\w+)\\s*\\(([^()]*)\\)\\s*$",
          Pattern.DOTALL);

  /** What the pack defines itself: names with the types they take. */
  private final Map<String, Set<String>> own = new TreeMap<>();

  /** Looks at what stands before a brace. Returns whether a function starts there. */
  boolean function(String header) {
    var match = HEADER.matcher(header);
    if (!match.matches()) return false;
    if (!NAMES.contains(match.group(1))) return true;
    var types = new ArrayList<String>();
    for (var parameter : match.group(2).split(",")) {
      var words =
          parameter.strip().replaceAll("\\b(const|in|highp|mediump|lowp)\\s+", "").split("\\s+");
      if (!words[0].isEmpty() && !words[0].equals("void")) types.add(words[0]);
    }
    own.computeIfAbsent(match.group(1), n -> new HashSet<>()).add(String.join(",", types));
    return true;
  }

  /** Gives the pack's own functions their names. Everything else stays as it is. */
  String rename(String body) {
    if (own.isEmpty()) return body;
    return Pattern.compile("(?<![\\w.])(" + String.join("|", own.keySet()) + ")(?=\\s*\\()")
        .matcher(body)
        .replaceAll("mp_own_$1");
  }

  /** The same functions for the types the pack leaves to GLSL, in one line. */
  String others() {
    var out = new StringBuilder();
    for (var form : FORMS) {
      int space = form.indexOf(' ');
      for (var name : form.substring(space + 1).split(" ")) {
        if (!own.containsKey(name)) continue;
        var done = own.get(name);
        for (var type : TYPES.getOrDefault(letter(form), List.of())) {
          var plain = form.substring(0, space).replaceAll("\\b[TIM]\\b", type);
          var types = plain.substring(plain.indexOf('(') + 1, plain.length() - 1);
          if (!done.add(types)) continue;
          var parts = types.split(",");
          var given = new StringJoiner(",");
          var passed = new StringJoiner(",");
          for (int i = 0; i < parts.length; i++) {
            given.add(parts[i] + " " + (char) ('a' + i));
            passed.add("" + (char) ('a' + i));
          }
          out.append(plain, 0, plain.indexOf('('))
              .append(" mp_own_" + name + "(" + given + "){return " + name + "(" + passed + ");}");
        }
      }
    }
    return out.isEmpty() ? "" : out.append('\n').toString();
  }

  private static char letter(String form) {
    for (char c : new char[] {'T', 'I', 'M'})
      if (Pattern.compile("\\b" + c + "\\b").matcher(form.substring(0, form.indexOf(' '))).find())
        return c;
    return ' ';
  }
}
