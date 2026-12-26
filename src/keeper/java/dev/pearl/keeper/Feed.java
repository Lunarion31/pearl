package dev.pearl.keeper;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/**
 * The signed list of releases and the files it names.
 *
 * <p>The list is plain text with an Ed25519 signature beside it. Nothing in it is looked at before
 * the signature fits the key inside this JAR. A file counts only with the size and SHA-256 the list
 * gives, so whoever holds the server cannot slip in another one. Requests carry nothing about the
 * player or the Mac.
 */
final class Feed {
  static final String HEADER = "pearl releases 1";
  private static final int MAX_LIST = 256 << 10;
  private static final long MAX_JAR = 64L << 20;

  /** The number grows with every list, so that an old one cannot be passed off as new. */
  record Listing(long number, List<Release> releases) {
    /** The newest version that fits the game, leaving out those that failed here before. */
    Optional<Release> best(Release.Game game, Set<String> failed) {
      return releases.stream()
          .filter(r -> r.misfit(game).isEmpty() && !failed.contains(r.sha256()))
          .max((a, b) -> Release.compare(a.version(), b.version()));
    }
  }

  private final URI list;
  private final PublicKey key;
  private static final HttpClient client =
      HttpClient.newBuilder()
          .followRedirects(HttpClient.Redirect.NORMAL)
          .connectTimeout(Duration.ofSeconds(10))
          .build();

  /** Takes the address of the list. Its signature lies beside it, files are named from there. */
  Feed(URI list, PublicKey key) {
    this.list = list;
    this.key = key;
  }

  /** The place this build was made for, or nothing if it has none. */
  static Optional<Feed> built() throws IOException {
    var place = text("source.txt");
    var key = text("release-key.txt");
    if (place.isEmpty() || key.isEmpty()) return Optional.empty();
    var list = URI.create(place.get());
    if (!"https".equals(list.getScheme())) throw new IOException("Updates need an https address.");
    return Optional.of(new Feed(list, key(key.get())));
  }

  static PublicKey key(String base64) throws IOException {
    try {
      return KeyFactory.getInstance("Ed25519")
          .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      throw new IOException("The release key in this JAR is unusable.", e);
    }
  }

  private static Optional<String> text(String name) throws IOException {
    try (var in = Feed.class.getResourceAsStream("/pearl-keeper/" + name)) {
      if (in == null) return Optional.empty();
      var text = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
      return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }
  }

  String host() {
    return list.getHost();
  }

  Listing list(long newestSeen) throws IOException {
    var name = Path.of(this.list.getPath()).getFileName().toString();
    byte[] list = within(30, () -> small(name));
    byte[] signature = within(30, () -> small(name + ".sig"));
    if (!signed(list, signature, key)) throw new IOException("The list of releases is not signed by Pearl.");
    var listing = parse(new String(list, StandardCharsets.UTF_8));
    if (listing.number < newestSeen) throw new IOException("The list of releases is older than one seen before.");
    return listing;
  }

  static boolean signed(byte[] list, byte[] signature, PublicKey key) throws IOException {
    try {
      var check = Signature.getInstance("Ed25519");
      check.initVerify(key);
      check.update(list);
      return check.verify(Base64.getMimeDecoder().decode(signature));
    } catch (SignatureException | IllegalArgumentException e) {
      return false;
    } catch (GeneralSecurityException e) {
      throw new IOException("Cannot check the signature of the list of releases.", e);
    }
  }

  static Listing parse(String text) throws IOException {
    var lines = text.lines().toList();
    if (lines.size() < 2 || !lines.get(0).equals(HEADER) || !lines.get(1).startsWith("number "))
      throw new IOException("This Pearl cannot read the list of releases.");
    try {
      var releases = new ArrayList<Release>();
      for (var line : lines.subList(2, lines.size())) {
        if (line.isBlank()) continue;
        var values = new Properties();
        for (var word : line.split(" ")) {
          var pair = word.split("=", 2);
          values.setProperty(pair[0], pair[1]);
        }
        var release = Release.read(values);
        if (!release.sha256().matches("[0-9a-f]{64}")
            || !release.file().matches("(\\.\\./)*[A-Za-z0-9][A-Za-z0-9._/-]*\\.jar")
            || release.size() <= 0
            || release.size() > MAX_JAR) throw new IllegalArgumentException(line);
        releases.add(release);
      }
      return new Listing(Long.parseLong(lines.get(1).substring(7)), List.copyOf(releases));
    } catch (RuntimeException e) {
      throw new IOException("The list of releases has a line that makes no sense.", e);
    }
  }

  /** Puts the release's file at this place, or nothing at all. */
  void download(Release release, Path to) throws IOException {
    download(list.resolve(release.file()), release, to);
  }

  /** The same from any address. What counts is the size and SHA-256 that the release gives. */
  static void download(URI from, Release release, Path to) throws IOException {
    within(120, () -> fetch(from, release, to));
  }

  private static Path fetch(URI from, Release release, Path to) throws IOException {
    var part = Files.createTempFile(to.getParent(), ".pearl-", ".tmp");
    try {
      try (var in = open(from); var out = Files.newOutputStream(part)) {
        long left = release.size();
        var buffer = new byte[1 << 16];
        for (int n; (n = in.read(buffer)) > 0; ) {
          if ((left -= n) < 0) throw new IOException("The download is larger than announced.");
          out.write(buffer, 0, n);
        }
        if (left != 0) throw new IOException("The download ended early.");
      }
      if (!release.sha256().equals(Store.sha256(part)))
        throw new IOException("The download is not the file it should be.");
      return Files.move(part, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(part);
    }
  }

  /** The client's own timeout ends with the first byte. A server that stalls later must not hold up the game. */
  static <T> T within(int seconds, Callable<T> work) throws IOException {
    var task = new FutureTask<>(work);
    var thread = new Thread(task, "Pearl download");
    thread.setDaemon(true);
    thread.start();
    try {
      return task.get(seconds, TimeUnit.SECONDS);
    } catch (ExecutionException e) {
      throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
    } catch (TimeoutException e) {
      task.cancel(true);
      throw new IOException("The server took too long.");
    } catch (InterruptedException e) {
      task.cancel(true);
      Thread.currentThread().interrupt();
      throw new InterruptedIOException("Interrupted");
    }
  }

  private byte[] small(String name) throws IOException {
    try (var in = open(list.resolve(name))) {
      var bytes = in.readNBytes(MAX_LIST + 1);
      if (bytes.length > MAX_LIST) throw new IOException(name + " is too large.");
      return bytes;
    }
  }

  private static InputStream open(URI from) throws IOException {
    var request =
        HttpRequest.newBuilder(from)
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "Pearl")
            .build();
    try {
      var answer = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
      if (answer.statusCode() == 200) return answer.body();
      answer.body().close();
      var path = from.getPath();
      throw new IOException(from.getHost() + " answered " + answer.statusCode() + " for " + path.substring(path.lastIndexOf('/') + 1) + ".");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InterruptedIOException("Interrupted");
    }
  }
}
