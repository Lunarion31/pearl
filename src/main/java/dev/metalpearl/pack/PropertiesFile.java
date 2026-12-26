package dev.metalpearl.pack;

import java.util.*;
import java.util.regex.*;

/**
 * One of a pack's .properties files. Unlike Java's own, they may hold #if blocks that follow the
 * same macros as the shaders. Every other line that starts with # is a comment.
 */
final class PropertiesFile {
  private static final Pattern DIRECTIVE =
      Pattern.compile("#\\s*(if|ifdef|ifndef|elif|else|endif|define|undef)\\b\\s*(.*)");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");

  private final String path;
  private final Map<String, String> macros;
  private final Preprocessor conditions;
  // Whether macros also count as words of a value.
  private final boolean lists;
  private final Set<String> odd;
  private int line;

  private PropertiesFile(String path, Map<String, String> macros, boolean lists, Set<String> odd) {
    this.path = path;
    this.macros = new HashMap<>(macros);
    conditions = new Preprocessor(macros);
    this.lists = lists;
    this.odd = odd;
  }

  /** Returns the entries in file order, or null when the pack has no such file. */
  static Map<String, String> read(PackFiles files, String path, Map<String, String> macros)
      throws PackException {
    return read(files, path, macros, new HashSet<>());
  }

  /** @param odd takes up conditions that make no sense */
  static Map<String, String> read(
      PackFiles files, String path, Map<String, String> macros, Set<String> odd)
      throws PackException {
    var text = files.read(path);
    return text == null ? null : new PropertiesFile(path, macros, false, odd).entries(text);
  }

  /** The same for a file whose values are lists of words. A word may be the name of more words. */
  static Map<String, String> lists(
      PackFiles files, String path, Map<String, String> macros, Set<String> odd)
      throws PackException {
    var text = files.read(path);
    return text == null ? null : new PropertiesFile(path, macros, true, odd).entries(text);
  }

  /**
   * Answers a condition in which every name must be known. Returns null for one that makes no
   * sense.
   */
  static Boolean evaluate(String condition, Map<String, String> names) {
    var words = NAME.matcher(condition);
    while (words.find()) if (!names.containsKey(words.group())) return null;
    var odd = new boolean[1];
    boolean answer = new Preprocessor(names).holds(condition, () -> odd[0] = true);
    return odd[0] ? null : answer;
  }

  /** The first few names of a list that may be long. */
  static String some(Collection<String> names) {
    var first = String.join(", ", names.stream().limit(8).toList());
    return names.size() <= 8 ? first : first + " and " + (names.size() - 8) + " more";
  }

  private Map<String, String> entries(String text) throws PackException {
    var out = new LinkedHashMap<String, String>();
    // For each open #if: whether this branch counts, and whether an earlier one already did.
    var open = new ArrayDeque<boolean[]>();
    var entry = new StringBuilder();
    for (var raw : text.split("\r\n|\r|\n")) {
      line++;
      var now = raw.strip();
      if (now.startsWith("#")) {
        var directive = DIRECTIVE.matcher(now);
        if (directive.matches()) follow(directive.group(1), directive.group(2).strip(), open);
        continue;
      }
      if (!counts(open)) continue;
      // A value goes on in the next line after a backslash.
      boolean more = now.endsWith("\\");
      entry.append(more ? now.substring(0, now.length() - 1) : now).append(' ');
      if (!more) add(entry, out);
    }
    add(entry, out);
    if (!open.isEmpty()) odd.add("/" + path + ":" + line + " ends inside an #if");
    return out;
  }

  private static boolean counts(Deque<boolean[]> open) {
    return open.stream().allMatch(branch -> branch[0]);
  }

  private void add(StringBuilder entry, Map<String, String> out) throws PackException {
    var text = entry.toString().strip();
    entry.setLength(0);
    if (text.isEmpty() || text.startsWith("!")) return;
    int split = text.indexOf('=');
    // Java reads a line without one as a name without a value, so whoever asks can report it.
    if (split < 0) {
      out.put(text, "");
      return;
    }
    if (split == 0) throw error("has no name before the = in \"" + text + "\"");
    var value = text.substring(split + 1).strip();
    if (lists) {
      var words = new ArrayList<String>();
      spell(value, words, new HashSet<>());
      value = String.join(" ", words);
    }
    out.put(text.substring(0, split).strip(), value);
  }

  private void spell(String value, List<String> out, Set<String> inside) {
    for (var word : value.split("\\s+")) {
      if (word.isEmpty()) continue;
      var more = macros.get(word);
      // As in C, a name inside its own meaning is only a word.
      if (more == null || !inside.add(word)) {
        out.add(word);
        continue;
      }
      spell(more, out, inside);
      inside.remove(word);
    }
  }

  private void follow(String directive, String rest, Deque<boolean[]> open) {
    var name = rest.split("\\s+", 2)[0];
    switch (directive) {
      case "if", "ifdef", "ifndef" -> {
        // Nothing inside a branch that does not count needs to make sense.
        boolean yes =
            counts(open)
                && switch (directive) {
                  case "ifdef" -> macros.containsKey(name);
                  case "ifndef" -> !macros.containsKey(name);
                  default -> holds(rest);
                };
        open.push(new boolean[] {yes, yes});
      }
      case "elif", "else" -> {
        if (open.isEmpty()) {
          odd.add("/" + path + ":" + line + " #" + directive + " without #if");
          break;
        }
        var branch = open.pop();
        boolean yes =
            !branch[1] && counts(open) && (directive.equals("else") || holds(rest));
        open.push(new boolean[] {yes, branch[1] || yes});
      }
      case "endif" -> {
        if (open.poll() == null) odd.add("/" + path + ":" + line + " #endif without #if");
      }
      case "define" -> {
        if (!counts(open)) break;
        macros.put(name, rest.substring(name.length()).strip());
        conditions.define(rest);
      }
      default -> {
        if (!counts(open)) break;
        macros.remove(name);
        conditions.undefine(name);
      }
    }
  }

  private boolean holds(String condition) {
    var plain = condition.replaceAll("//.*|/\\*.*?\\*/", "");
    return conditions.holds(
        plain, () -> odd.add("/" + path + ":" + line + " #if " + plain.strip()));
  }

  private PackException error(String message) {
    return new PackException("/" + path + ":" + line + " " + message);
  }
}
