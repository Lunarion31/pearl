package dev.metalpearl.pack;

import java.util.*;
import java.util.regex.*;

/**
 * Follows #if and expands macros as forgivingly as the programs packs are written for. The shader
 * compiler would refuse a pack for a stray #endif or a decimal number in a condition. Every line
 * keeps its number. Comments have to be gone already.
 */
final class Preprocessor {
  private static final Pattern DIRECTIVE = Pattern.compile("\\s*#\\s*(\\w*)(.*)", Pattern.DOTALL);
  private static final Pattern MACRO =
      Pattern.compile("\\s*([A-Za-z_]\\w*)(\\(([^)]*)\\))?(.*)", Pattern.DOTALL);
  private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
  private static final Pattern TERM =
      Pattern.compile(
          "\\s*(0[xX][0-9a-fA-F]+[uUlL]*|(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?[fFuUlL]*"
              + "|[A-Za-z_]\\w*|\\|\\||&&|[=!<>]=|<<|>>|\\S)");

  /** Parts of newer GLSL that packs for older versions ask for by name. All of them are there. */
  private static final List<String> EXTENSIONS =
      List.of(
          "ARB_compute_shader", "ARB_derivative_control", "ARB_explicit_attrib_location",
          "ARB_gpu_shader5", "ARB_shader_bit_encoding", "ARB_shader_image_load_store",
          "ARB_shader_storage_buffer_object", "ARB_shader_texture_lod",
          "ARB_shading_language_packing", "ARB_texture_gather", "ARB_texture_query_lod",
          "EXT_shader_integer_mix");

  /** The names a token must not be replaced by again, or null for none. */
  private record Hidden(String name, Hidden rest) {
    static boolean has(Hidden in, String name) {
      for (; in != null; in = in.rest) if (in.name.equals(name)) return true;
      return false;
    }

    static Hidden both(Hidden a, Hidden b) {
      Hidden out = null;
      for (; a != null; a = a.rest) if (has(b, a.name)) out = new Hidden(a.name, out);
      return out;
    }
  }

  private record Token(String text, Hidden hidden) {
    boolean blank() {
      return text.equals(" ");
    }

    boolean name() {
      return letter(text.charAt(0));
    }
  }

  private static final Token SPACE = new Token(" ", null);

  /** @param parameters null for a macro that is used without parentheses */
  private record Macro(List<String> parameters, List<Token> body) {}

  /** Tokens to look at next, and the text to go on with once they run out. */
  private static final class Input {
    final Deque<Token> tokens = new ArrayDeque<>();
    final String text;
    int at;
    // Line ends inside the arguments of a macro.
    int lines;

    Input(String text, int at) {
      this.text = text;
      this.at = at;
    }

    Token next() {
      if (!tokens.isEmpty()) return tokens.poll();
      if (at >= text.length()) return null;
      int end = end(text, at);
      var token = text.substring(at, end);
      at = end;
      if (!Character.isWhitespace(token.charAt(0))) return new Token(token, null);
      lines += (int) token.chars().filter(c -> c == '\n').count();
      return SPACE;
    }
  }

  private final Map<String, Macro> macros = new HashMap<>();

  Preprocessor(Map<String, String> macros) {
    macros.forEach((name, value) -> this.macros.put(name, new Macro(null, tokens(value))));
  }

  /**
   * Returns the text of a shader with nothing left to preprocess.
   *
   * @param macros what is defined from the start
   * @param odd takes up conditions that make no sense, as "line: condition"
   */
  static String run(String text, Map<String, String> macros, List<String> odd)
      throws Glsl.Failure {
    var known = new HashMap<>(macros);
    EXTENSIONS.forEach(name -> known.putIfAbsent("GL_" + name, "1"));
    known.putIfAbsent("GL_core_profile", "1");
    known.putIfAbsent("GL_FRAGMENT_PRECISION_HIGH", "1");
    return new Preprocessor(known).follow(text, odd);
  }

  private String follow(String text, List<String> odd) throws Glsl.Failure {
    var out = new StringBuilder(text.length());
    // Lines that count, up to the next change of a macro.
    var run = new StringBuilder();
    // For each open #if: whether this branch counts, and whether an earlier one already did.
    var open = new ArrayDeque<boolean[]>();
    boolean counts = true;
    var lines = text.split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      int number = i + 1;
      var line = lines[i];
      while (line.stripTrailing().endsWith("\\") && i + 1 < lines.length)
        line = line.stripTrailing().substring(0, line.stripTrailing().length() - 1) + lines[++i];
      var ends = "\n".repeat(i + 2 - number);
      var directive = line.indexOf('#') < 0 ? null : DIRECTIVE.matcher(line);
      if (directive == null || !directive.matches()) {
        if (counts) run.append(line);
        run.append(ends);
        continue;
      }
      var rest = directive.group(2);
      switch (directive.group(1)) {
        case "if", "ifdef", "ifndef" -> {
          boolean yes = counts && holds(directive.group(1), rest, number, odd);
          open.push(new boolean[] {yes, yes});
        }
        case "elif", "else" -> {
          if (open.isEmpty()) break;
          var branch = open.pop();
          boolean yes =
              !branch[1]
                  && counts(open)
                  && (directive.group(1).equals("else") || holds("if", rest, number, odd));
          open.push(new boolean[] {yes, branch[1] || yes});
        }
        // One too many ends nothing.
        case "endif" -> {
          if (open.poll() == null) odd.add(number + ": #endif without #if");
        }
        case "define", "undef" -> {
          if (!counts) break;
          out.append(expand(run.toString()));
          run.setLength(0);
          if (directive.group(1).equals("define")) define(rest);
          else macros.remove(first(rest));
        }
        case "error" -> {
          if (counts) throw new Glsl.Failure("pack:" + number + ": error: #error" + rest);
        }
        default -> {}
      }
      counts = counts(open);
      run.append(ends);
    }
    if (!open.isEmpty()) odd.add(lines.length + ": ends inside an #if");
    out.append(expand(run.toString()));
    // The last line had no end of its own.
    return out.substring(0, out.length() - 1);
  }

  private static boolean counts(Deque<boolean[]> open) {
    for (var branch : open) if (!branch[0]) return false;
    return true;
  }

  private static String first(String rest) {
    var name = NAME.matcher(rest);
    return name.find() ? name.group() : "";
  }

  /** Takes up what follows #define. The latest one counts. */
  void define(String rest) {
    var macro = MACRO.matcher(rest);
    if (!macro.matches()) return;
    List<String> parameters = null;
    if (macro.group(2) != null) {
      var list = macro.group(3).strip();
      parameters =
          list.isEmpty() ? List.of() : Arrays.stream(list.split(",")).map(String::strip).toList();
    }
    macros.put(macro.group(1), new Macro(parameters, tokens(macro.group(4))));
  }

  void undefine(String name) {
    macros.remove(name);
  }

  boolean defines(String name) {
    return macros.containsKey(name);
  }

  private boolean holds(String kind, String rest, int line, List<String> odd) {
    if (!kind.equals("if")) return defines(first(rest)) == kind.equals("ifdef");
    var answer = new Condition(rest);
    if (answer.odd) odd.add(line + ": #if " + rest.strip());
    return answer.holds;
  }

  /**
   * Whether a condition holds. One that makes no sense counts as far as it does, so "A = 1" only
   * asks whether A is something else than zero.
   *
   * @param odd is told so
   */
  boolean holds(String condition, Runnable odd) {
    var answer = new Condition(condition);
    if (answer.odd) odd.run();
    return answer.holds;
  }

  private static boolean letter(char c) {
    return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_';
  }

  private static boolean digit(char c) {
    return c >= '0' && c <= '9';
  }

  /** Where the token that starts somewhere ends. Numbers take their letters with them. */
  private static int end(String text, int at) {
    char c = text.charAt(at);
    int end = at + 1;
    if (letter(c)) {
      while (end < text.length() && (letter(text.charAt(end)) || digit(text.charAt(end)))) end++;
    } else if (digit(c) || c == '.' && end < text.length() && digit(text.charAt(end))) {
      for (; end < text.length(); end++) {
        char next = text.charAt(end);
        boolean sign =
            (next == '-' || next == '+')
                && (text.charAt(end - 1) == 'e' || text.charAt(end - 1) == 'E')
                && !text.startsWith("0x", at);
        if (!letter(next) && !digit(next) && next != '.' && !sign) break;
      }
    } else if (Character.isWhitespace(c)) {
      while (end < text.length() && Character.isWhitespace(text.charAt(end))) end++;
    } else if (c == '#' && end < text.length() && text.charAt(end) == '#') end++;
    return end;
  }

  private static List<Token> tokens(String text) {
    var input = new Input(text.strip(), 0);
    var out = new ArrayList<Token>();
    for (var token = input.next(); token != null; token = input.next()) out.add(token);
    return out;
  }

  private String expand(String text) {
    var out = new StringBuilder(text.length() + 64);
    int at = 0;
    while (at < text.length()) {
      int end = end(text, at);
      if (letter(text.charAt(at)) && macros.containsKey(text.substring(at, end))) {
        var input = new Input(text, end);
        input.tokens.push(new Token(text.substring(at, end), null));
        out.append(' ');
        replace(input, false, token -> out.append(token.text));
        out.append(' ').repeat('\n', input.lines);
        at = input.at;
        continue;
      }
      out.append(text, at, end);
      at = end;
    }
    return out.toString();
  }

  private List<Token> expand(List<Token> tokens, boolean condition) {
    var input = new Input("", 0);
    input.tokens.addAll(tokens);
    var out = new ArrayList<Token>();
    replace(input, condition, out::add);
    return out;
  }

  /** Replaces macros until no token is left. It may take more from the text for arguments. */
  private void replace(
      Input input, boolean condition, java.util.function.Consumer<Token> out) {
    while (!input.tokens.isEmpty()) {
      var token = input.tokens.poll();
      if (condition && token.text.equals("defined")) {
        out.accept(new Token(asked(input) ? "1" : "0", null));
        continue;
      }
      var macro = token.name() ? macros.get(token.text) : null;
      if (macro == null || Hidden.has(token.hidden, token.text)) {
        out.accept(token);
        continue;
      }
      var hidden = token.hidden;
      var body = macro.body;
      if (macro.parameters != null) {
        var arguments = new ArrayList<List<Token>>();
        var close = arguments(input, arguments);
        if (close == null) {
          out.accept(token);
          continue;
        }
        hidden = Hidden.both(hidden, close.hidden);
        body = fill(macro, arguments);
      }
      // Spaces keep the result from growing together with what is around it.
      input.tokens.push(SPACE);
      for (var part : body.reversed()) {
        var all = new Hidden(token.text, hidden);
        for (var more = part.hidden; more != null; more = more.rest)
          if (!Hidden.has(all, more.name)) all = new Hidden(more.name, all);
        input.tokens.push(part.name() ? new Token(part.text, all) : part);
      }
      input.tokens.push(SPACE);
    }
  }

  /** Answers what follows defined. */
  private boolean asked(Input input) {
    Token token;
    boolean wrapped = false;
    while ((token = input.next()) != null) {
      if (token.blank()) continue;
      if (!wrapped && token.text.equals("(")) wrapped = true;
      else break;
    }
    boolean answer = token != null && token.name() && macros.containsKey(token.text);
    if (wrapped)
      do token = input.next();
      while (token != null && !token.text.equals(")"));
    return answer;
  }

  /** Takes the arguments of a macro. Returns what closed them, or null if there are none. */
  private static Token arguments(Input input, List<List<Token>> out) {
    var before = List.copyOf(input.tokens);
    int at = input.at;
    int lines = input.lines;
    Token token;
    do token = input.next();
    while (token != null && token.blank());
    if (token != null && token.text.equals("(")) {
      int depth = 0;
      var now = new ArrayList<Token>();
      while ((token = input.next()) != null) {
        if (depth == 0 && token.text.equals(")")) {
          out.add(trim(now));
          return token;
        }
        if (depth == 0 && token.text.equals(",")) {
          out.add(trim(now));
          now = new ArrayList<>();
          continue;
        }
        if (token.text.equals("(")) depth++;
        if (token.text.equals(")")) depth--;
        now.add(token);
      }
    }
    input.tokens.clear();
    input.tokens.addAll(before);
    input.at = at;
    input.lines = lines;
    return null;
  }

  private static List<Token> trim(List<Token> tokens) {
    int from = 0;
    int to = tokens.size();
    while (from < to && tokens.get(from).blank()) from++;
    while (to > from && tokens.get(to - 1).blank()) to--;
    return tokens.subList(from, to);
  }

  /** The body of a macro with its arguments in place, and what ## joins joined. */
  private List<Token> fill(Macro macro, List<List<Token>> arguments) {
    var out = new ArrayList<Token>();
    var body = macro.body;
    boolean join = false;
    for (int i = 0; i < body.size(); i++) {
      var token = body.get(i);
      if (token.text.equals("##")) {
        while (!out.isEmpty() && out.getLast().blank()) out.removeLast();
        join = true;
        continue;
      }
      if (join && token.blank()) continue;
      int parameter = macro.parameters.indexOf(token.text);
      var put = List.of(token);
      if (parameter >= 0) {
        put = parameter < arguments.size() ? arguments.get(parameter) : List.of();
        if (!join && !joins(body, i + 1)) {
          put = new ArrayList<>(expand(put, false));
          put.addFirst(SPACE);
          put.addLast(SPACE);
        }
      }
      if (join && !out.isEmpty() && !put.isEmpty()) {
        out.addAll(tokens(out.removeLast().text + put.getFirst().text));
        put = put.subList(1, put.size());
      }
      out.addAll(put);
      join = false;
    }
    return out;
  }

  private static boolean joins(List<Token> body, int at) {
    while (at < body.size() && body.get(at).blank()) at++;
    return at < body.size() && body.get(at).text.equals("##");
  }

  /** From the operators that bind least to those that bind most. */
  private static final List<List<String>> LEVELS =
      List.of(
          List.of("||"),
          List.of("&&"),
          List.of("|"),
          List.of("^"),
          List.of("&"),
          List.of("==", "!="),
          List.of("<", ">", "<=", ">="),
          List.of("<<", ">>"),
          List.of("+", "-"),
          List.of("*", "/", "%"));

  /** What follows #if. Decimal numbers are fine here, although C does not know them. */
  private final class Condition {
    final boolean holds;
    boolean odd;
    // Something was missing that all depends on.
    private boolean broken;
    private final Deque<String> terms = new ArrayDeque<>();

    Condition(String text) {
      var plain = new StringBuilder();
      expand(tokens(text), true).forEach(t -> plain.append(t.text));
      var term = TERM.matcher(plain);
      while (term.find()) terms.add(term.group(1));
      double value = choice();
      odd |= broken || !terms.isEmpty();
      holds = value != 0 && !broken;
    }

    private double choice() {
      double value = binary(0);
      if (!"?".equals(terms.peek())) return value;
      terms.poll();
      double yes = choice();
      if (!":".equals(terms.poll())) broken = true;
      double no = choice();
      return value != 0 ? yes : no;
    }

    private double binary(int level) {
      if (level == LEVELS.size()) return single();
      double a = binary(level + 1);
      while (!terms.isEmpty() && LEVELS.get(level).contains(terms.peek())) {
        var operator = terms.poll();
        double b = binary(level + 1);
        boolean whole = a == Math.rint(a) && b == Math.rint(b);
        a =
            switch (operator) {
              case "||" -> a != 0 || b != 0 ? 1 : 0;
              case "&&" -> a != 0 && b != 0 ? 1 : 0;
              case "|" -> (long) a | (long) b;
              case "^" -> (long) a ^ (long) b;
              case "&" -> (long) a & (long) b;
              case "==" -> a == b ? 1 : 0;
              case "!=" -> a != b ? 1 : 0;
              case "<" -> a < b ? 1 : 0;
              case ">" -> a > b ? 1 : 0;
              case "<=" -> a <= b ? 1 : 0;
              case ">=" -> a >= b ? 1 : 0;
              case "<<" -> (long) a << (long) b;
              case ">>" -> (long) a >> (long) b;
              case "+" -> a + b;
              case "-" -> a - b;
              case "*" -> a * b;
              default -> {
                if (b == 0) broken = true;
                double c = operator.equals("%") ? a % b : a / b;
                yield b == 0 ? 0 : whole ? (long) c : c;
              }
            };
      }
      return a;
    }

    private double single() {
      var term = terms.poll();
      if (term == null) {
        broken = true;
        return 0;
      }
      switch (term) {
        case "!":
          return single() == 0 ? 1 : 0;
        case "-":
          return -single();
        case "+":
          return single();
        case "~":
          return ~(long) single();
        case "(":
          double value = choice();
          if (")".equals(terms.peek())) terms.poll();
          else broken = true;
          return value;
        default:
          break;
      }
      char c = term.charAt(0);
      // C reads an unknown name as zero.
      if (letter(c)) return 0;
      if (!digit(c) && c != '.') {
        broken = true;
        return 0;
      }
      if (term.matches("0[xX].*"))
        return Long.parseLong(term.substring(2).replaceAll("[uUlL]+$", ""), 16);
      return Double.parseDouble(term.replaceAll("[fFuUlL]+$", ""));
    }
  }
}
