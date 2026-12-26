package dev.pearl.keeper;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.jar.*;
import java.util.zip.*;

/** Updates, their way back and starts that do not fit, against a release server on this Mac. */
public final class KeeperTest {
  private static final Release.Game GAME = new Release.Game("26.4.1", "0.20.1", 25);
  private static final Release.Game NEWER = new Release.Game("26.5", "0.20.1", 25);
  private static Path root, keyFile, web;
  private static PublicKey key;
  private static HttpServer server;
  private static final List<String> requests = Collections.synchronizedList(new ArrayList<>());
  private static final Map<String, byte[]> instead = new HashMap<>();
  private static String latest = "";

  /** Answers with what the test expects to be asked, and remembers the texts. */
  private static final class Script implements Ask {
    final Deque<String> answers = new ArrayDeque<>();
    final List<String> asked = new ArrayList<>(), told = new ArrayList<>(), noted = new ArrayList<>();

    Script(String... answers) {
      this.answers.addAll(List.of(answers));
    }

    @Override
    public String ask(String text, String... buttons) {
      asked.add(text);
      check(buttons.length <= 3, "the Mac shows at most three buttons: " + List.of(buttons));
      check(!answers.isEmpty(), "unexpected question: " + text);
      var answer = answers.poll();
      check(answer.isEmpty() || List.of(buttons).contains(answer), answer + " is not one of " + List.of(buttons));
      return answer;
    }

    @Override
    public void tell(String text) {
      told.add(text);
    }

    @Override
    public void note(String text) {
      noted.add(text);
    }
  }

  /** A game folder with things of the player's in it, which must stay as they are. */
  private static final class Folder {
    final Path game, mods;
    final Map<Path, String> others = new TreeMap<>();

    Folder(String version, String minecraft) throws IOException {
      game = Files.createTempDirectory(root, "game");
      mods = Files.createDirectories(game.resolve("mods"));
      KeeperTest.jar(mods.resolve("pearl-" + version + ".jar"), version, minecraft, true);
      for (var name : List.of("mods/sodium.jar", "mods/download-notes.tmp", "options.txt", "saves/World/level.dat", "shaderpacks/BSL.zip", "pearl/mine.txt")) {
        var file = game.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, name + Math.random());
        others.put(file, Store.sha256(file));
      }
    }

    Path jar() throws IOException {
      try (var files = Files.newDirectoryStream(mods, "pearl-*.jar")) {
        var all = new ArrayList<Path>();
        files.forEach(all::add);
        check(all.size() == 1, "exactly one Pearl: " + all);
        return all.getFirst();
      }
    }

    String version() throws IOException {
      return Store.describe(jar()).version();
    }

    Keeper.Next start(Ask ask, Release.Game with) throws IOException {
      try (var store = new Store(game.resolve("pearl"))) {
        check(store.lock(), "lock");
        var me = Store.describe(jar());
        return keeper(store, me, with, ask).start(me.misfit(with).isEmpty());
      } finally {
        for (var other : others.entrySet())
          check(Store.sha256(other.getKey()).equals(other.getValue()), other.getKey() + " was changed");
        try (var files = Files.newDirectoryStream(mods, ".pearl-*")) {
          check(!files.iterator().hasNext(), "leftovers in the mods folder");
        }
      }
    }

    Keeper keeper(Store store, Release me, Release.Game with, Ask ask) throws IOException {
      return new Keeper(store, jar(), me, with, Optional.of(feed(key)), ask, Helper::rehearse);
    }

    void journal(String... stages) throws IOException {
      var run = Long.toString(System.nanoTime(), 36);
      for (var stage : stages)
        Files.writeString(game.resolve("pearl/startup.log"), "2026-12-25T08:00:00Z " + run + " " + stage + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    String state(String name) throws IOException {
      return new Store(game.resolve("pearl")).get(name);
    }
  }

  public static void main(String[] args) throws Exception {
    if (args.length == 4 && args[0].equals("swap")) swapForever(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
    root = Files.createTempDirectory("keeper-test");
    try {
      keyFile = root.resolve("key");
      key = Publish.key(keyFile);
      check(Files.getPosixFilePermissions(keyFile).size() == 2, "only the owner reads the key");
      web = Files.createDirectories(root.resolve("web/list"));
      serve();
      versions();
      forgedLists();
      badDownloads();
      healthyInstallStaysUntouched();
      mismatchUpdates();
      noMeansNo();
      keptVersionIsUsed();
      trialEndsWell();
      failedUpdateGoesBack();
      doubtfulUpdateAsks();
      interrupted();
      unusableUpdates();
      linksAndLocks();
      wishedUpdates();
      byHand();
      sodium();
      likeGitHub();
      killed();
    } finally {
      if (server != null) server.stop(0);
      try (var all = Files.walk(root)) {
        for (var file : all.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
      }
    }
    System.out.println("Keeper tests passed");
  }

  private static void versions() {
    var order = List.of("0.9.0", "0.20.0-beta.1", "0.20.0", "0.20.1", "0.100.0", "1.0");
    for (int i = 0; i < order.size(); i++)
      for (int j = 0; j < order.size(); j++)
        check(Integer.signum(Release.compare(order.get(i), order.get(j))) == Integer.compare(i, j), order.get(i) + " and " + order.get(j));
    check(Release.compare("0.20.1+mc", "0.20.1") == 0, "build numbers do not count");
    var release = Release.of("1.0.0", "26.4.1,26.4", "0.20.1", "25", "1", "", "");
    check(release.misfit(GAME).isEmpty(), "fits");
    check(release.misfit(NEWER).orElse("").contains("26.5"), "names the game's version");
    check(release.misfit(new Release.Game("26.4", "0.19.9", 25)).orElse("").contains("Fabric Loader 0.20.1"), "old loader");
    check(release.misfit(new Release.Game("26.4", "0.21", 21)).orElse("").contains("Java 25"), "old Java");
    for (var bad : List.of("", "../1.0", "1.0/2", "1.0 2", "x")) fails(() -> Release.of(bad, "26.4.1", "", "1", "1", "", ""), "version " + bad);
  }

  private static void forgedLists() throws Exception {
    publish(5, jar("0.21.0", "26.4.1", true));
    check(feed(key).list(5).releases().size() == 1, "a good list");
    fails(() -> feed(key).list(6), "older than one seen before");
    var other = Publish.key(root.resolve("other-key"));
    fails(() -> feed(other).list(0), "not signed");
    var text = Files.readString(web.resolve("releases.txt"));
    Files.writeString(web.resolve("releases.txt"), text.replace("0.21.0", "0.22.0"));
    fails(() -> feed(key).list(0), "not signed");
    Files.writeString(web.resolve("releases.txt"), text);
    for (var signature : List.of("", "AAAA", "not base64 !", "x".repeat(300 << 10))) {
      Files.writeString(web.resolve("releases.txt.sig"), signature);
      fails(() -> feed(key).list(0), "signature " + signature.substring(0, Math.min(9, signature.length())));
    }
    Files.delete(web.resolve("releases.txt.sig"));
    fails(() -> feed(key).list(0), "404");
    // Signed, but nonsense. Nothing in it may lead to another server or folder.
    var line = "version=0.21.0 minecraft=26.4.1 loader=0.20.1 java=25 size=5 sha256=" + "0".repeat(64) + " file=";
    for (var bad : List.of(line + "https://example.com/a.jar", line + "//example.com/a.jar", line + "/a.jar", line + "a.exe", line + "a/../../b?.jar",
        line.replace("size=5", "size=-5") + "a.jar", line.replace("size=5", "size=99999999999") + "a.jar", line.replace("sha256=0", "sha256=") + "a.jar", "hello", "=")) {
      Publish.sign(keyFile, web, Feed.HEADER + "\nnumber 9\n" + bad + "\n");
      fails(() -> feed(key).list(0), "makes no sense");
    }
    Publish.sign(keyFile, web, "pearl releases 2\nnumber 9\n");
    fails(() -> feed(key).list(0), "cannot read");
    check(Feed.built().isEmpty(), "a build without a place or key has no updates");
  }

  private static void badDownloads() throws Exception {
    var jar = jar("0.21.0", "26.4.1", true);
    publish(1, jar);
    var release = feed(key).list(0).releases().getFirst();
    var folder = Files.createTempDirectory(root, "downloads");
    var to = folder.resolve("a.jar");
    feed(key).download(release, to);
    check(Store.sha256(to).equals(release.sha256()), "a good download");
    Files.delete(to);
    var real = Files.readAllBytes(jar);
    var changed = real.clone();
    changed[changed.length / 2] ^= 1;
    instead.put("/" + jar.getFileName(), changed);
    fails(() -> feed(key).download(release, to), "not the file");
    instead.put("/" + jar.getFileName(), Arrays.copyOf(real, real.length - 1));
    fails(() -> feed(key).download(release, to), "ended early");
    instead.put("/" + jar.getFileName(), Arrays.copyOf(real, real.length + 1));
    fails(() -> feed(key).download(release, to), "larger");
    instead.clear();
    try (var files = Files.list(folder)) {
      check(files.findAny().isEmpty(), "bad downloads leave nothing");
    }
    long begin = System.nanoTime();
    fails(() -> Feed.within(1, () -> { Thread.sleep(60_000); return 1; }), "too long");
    check(System.nanoTime() - begin < 5_000_000_000L, "a server that stalls is given up");
  }

  private static void healthyInstallStaysUntouched() throws Exception {
    var folder = new Folder("0.20.0", "26.4.1");
    var before = Store.sha256(folder.jar());
    requests.clear();
    for (int i = 0; i < 5; i++) {
      check(folder.start(new Script(), GAME) == Keeper.Next.PLAY, "plays");
      folder.journal("STARTED x", "LIBRARY_LOADED");
    }
    check(Store.sha256(folder.jar()).equals(before) && requests.isEmpty(), "nothing changed, nothing asked online");
    check(folder.jar().getFileName().toString().equals("pearl-0.20.0.jar"), "the name stays");
  }

  private static void mismatchUpdates() throws Exception {
    publish(2, jar("0.21.0", "26.5", true), jar("0.20.5", "26.5", true), jar("0.30.0", "26.6", true));
    var folder = new Folder("0.20.0", "26.4.1");
    requests.clear();
    var script = new Script("Look Online", "Install 0.21.0");
    check(folder.start(script, NEWER) == Keeper.Next.QUIT, "must start again");
    check(script.asked.getFirst().contains("made for Minecraft 26.4.1, and this is Minecraft 26.5"), "says why: " + script.asked);
    check(folder.version().equals("0.21.0") && folder.jar().endsWith("pearl-0.21.0.jar"), "the newest that fits, under its name");
    check(folder.state("phase").equals("trial") && folder.state("number").equals("2"), "on trial");
    check(requests.stream().allMatch(r -> r.equals("GET Pearl null")), "requests say nothing about the player: " + requests);
    // Back on the old Minecraft, the kept version is offered without the internet.
    requests.clear();
    check(folder.start(new Script("Use 0.20.0"), GAME) == Keeper.Next.QUIT && folder.version().equals("0.20.0"), "back to the old Minecraft");
    check(requests.isEmpty(), "no internet needed");
  }

  private static void noMeansNo() throws Exception {
    publish(3, jar("0.21.0", "26.5", true));
    for (var answers : List.of(List.of("Quit"), List.of("Play Without It"), List.of(""), List.of("Look Online", "Quit"), List.of("Look Online", "Play Without It"), List.of("Look Online", ""))) {
      var folder = new Folder("0.20.0", "26.4.1");
      requests.clear();
      var next = folder.start(new Script(answers.toArray(String[]::new)), NEWER);
      check(next == (answers.contains("Quit") ? Keeper.Next.QUIT : Keeper.Next.PLAY), answers + " gave " + next);
      check(folder.version().equals("0.20.0") && folder.state("phase").isEmpty(), answers + " changes nothing");
      check(requests.size() == (answers.size() > 1 ? 2 : 0), "only the list was read: " + requests);
      if (!answers.equals(List.of("Play Without It"))) continue;
      var again = new Script();
      check(folder.start(again, NEWER) == Keeper.Next.PLAY && again.noted.size() == 1, "asked once, then only a notice");
    }
    publish(4, jar("0.21.0", "26.6", true));
    var script = new Script("Look Online", "Play Without It");
    check(new Folder("0.20.0", "26.4.1").start(script, NEWER) == Keeper.Next.PLAY && script.asked.getLast().contains("no Pearl for Minecraft 26.5"), "none fits");
    server.removeContext("/");
    script = new Script("Look Online");
    check(new Folder("0.20.0", "26.4.1").start(script, NEWER) == Keeper.Next.PLAY && script.told.getFirst().contains("404"), "the server is lost: " + script.told);
    context();
    var never = new Folder("0.20.0", "26.4.1");
    Files.writeString(never.game.resolve("pearl/updates.txt"), "check=never\n");
    script = new Script("Play Without It");
    never.start(script, NEWER);
    check(!script.asked.getFirst().contains("online"), "never means never");
  }

  private static void keptVersionIsUsed() throws Exception {
    var folder = new Folder("0.20.0", "26.4.1");
    var kept = folder.game.resolve("pearl/versions/pearl-0.19.5.jar");
    jar(kept, "0.19.5", "26.5", true);
    Files.writeString(kept.resolveSibling("pearl-0.1.jar"), "rubbish");
    check(folder.start(new Script("Use 0.19.5"), NEWER) == Keeper.Next.QUIT && folder.version().equals("0.19.5"), "a kept version");
  }

  private static Folder updated() throws Exception {
    publish(7, jar("0.21.0", "26.4.1", true));
    var folder = new Folder("0.20.0", "26.4.1");
    folder.journal("STARTED a", "LIBRARY_LOADED", "FIRST_FRAME", "STABLE", "CLOSED");
    Files.writeString(folder.game.resolve("pearl/updates.txt"), "check=always\n");
    try (var store = new Store(folder.game.resolve("pearl"))) {
      store.lock();
      folder.keeper(store, Store.describe(folder.jar()), GAME, new Script()).look();
    }
    check(folder.state("offer").equals("0.21.0"), "noted for the next start");
    check(folder.start(new Script("Install 0.21.0"), GAME) == Keeper.Next.QUIT && folder.version().equals("0.21.0"), "updated");
    return folder;
  }

  private static void trialEndsWell() throws Exception {
    for (var good : List.of(List.of("STARTED b", "FIRST_FRAME", "STABLE"), List.of("STARTED b", "FIRST_FRAME", "CLOSED"))) {
      var folder = updated();
      check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.state("tries").equals("1"), "first try");
      folder.journal(good.toArray(String[]::new));
      check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.state("phase").isEmpty(), "the trial is over");
      for (int i = 0; i < 4; i++) {
        folder.journal("STARTED b");
        check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.version().equals("0.21.0"), "later failures are not the update's");
      }
    }
  }

  private static void failedUpdateGoesBack() throws Exception {
    var folder = updated();
    for (int i = 0; i < Keeper.TRIES; i++) {
      check(folder.start(new Script(), GAME) == Keeper.Next.PLAY, "try " + i);
      folder.journal("STARTED b", "LIBRARY_LOADED");
    }
    var script = new Script();
    check(folder.start(script, GAME) == Keeper.Next.QUIT && folder.version().equals("0.20.0"), "back by itself");
    check(folder.jar().endsWith("pearl-0.20.0.jar") && script.told.getFirst().contains("0.20.0 is back"), "and says so: " + script.told);
    check(folder.state("phase").isEmpty() && !folder.state("failed").isEmpty(), "the failure is remembered");
    // It is not offered again, and the old version is not judged for its own failures.
    for (int i = 0; i < 4; i++) {
      folder.journal("STARTED a");
      try (var store = new Store(folder.game.resolve("pearl"))) {
        folder.keeper(store, Store.describe(folder.jar()), GAME, new Script()).look();
      }
      check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.version().equals("0.20.0"), "no back and forth");
    }
    // Without the old version nothing can be done, and nothing is.
    folder = updated();
    Files.delete(folder.game.resolve("pearl/versions/pearl-0.20.0.jar"));
    for (int i = 0; i < 4; i++) check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.version().equals("0.21.0"), "nothing to go back to");
  }

  private static void doubtfulUpdateAsks() throws Exception {
    for (var answer : List.of("Keep It", "Go Back to 0.20.0", "")) {
      var folder = updated();
      for (int i = 0; i < Keeper.TRIES; i++) {
        folder.start(new Script(), GAME);
        folder.journal("STARTED b", "FIRST_FRAME");
      }
      var next = folder.start(new Script(answer), GAME);
      check(folder.version().equals(answer.startsWith("Go") ? "0.20.0" : "0.21.0") && next == (answer.startsWith("Go") ? Keeper.Next.QUIT : Keeper.Next.PLAY), "doubt: " + answer);
    }
  }

  /** Each folder looks as if the power had gone at one of the steps. */
  private static void interrupted() throws Exception {
    // The state was written, the JAR not yet replaced.
    var folder = updated();
    var kept = folder.game.resolve("pearl/versions/pearl-0.20.0.jar");
    Files.delete(folder.jar());
    Files.copy(kept, folder.mods.resolve("pearl-0.20.0.jar"));
    Files.writeString(folder.mods.resolve(".pearl-1.tmp"), "half a file");
    check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.version().equals("0.20.0") && folder.state("phase").isEmpty(), "an update that never came");
    // The JAR was replaced but not renamed.
    folder = updated();
    Files.move(folder.jar(), folder.mods.resolve("pearl-0.20.0.jar"));
    check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.version().equals("0.21.0") && folder.state("tries").equals("1"), "the old name");
    // The way back was written down, but not gone.
    folder = updated();
    try (var store = new Store(folder.game.resolve("pearl"))) {
      store.set("phase", "back");
    }
    check(folder.start(new Script(), GAME) == Keeper.Next.QUIT && folder.version().equals("0.20.0"), "the way back is finished");
    // The state itself is rubbish.
    folder = updated();
    Files.write(folder.game.resolve("pearl/keeper-state.txt"), new byte[] {'a', '=', '\\', 'u', 'z', (byte) 0xff});
    check(folder.start(new Script(), GAME) == Keeper.Next.PLAY && folder.version().equals("0.21.0"), "an unreadable state");
  }

  /** Signed and complete, but no good. */
  private static void unusableUpdates() throws Exception {
    var broken = jar("0.21.0", "26.5", false);
    var release = Store.describe(broken);
    fails(() -> Publish.list(keyFile, web, 8, List.of(broken), ""), "damaged");
    Files.copy(broken, web.getParent().resolve(broken.getFileName()), StandardCopyOption.REPLACE_EXISTING);
    Publish.sign(keyFile, web, Feed.HEADER + "\nnumber 8\nversion=0.21.0 minecraft=26.5 loader=0.20.1 java=25 size=" + release.size() + " sha256=" + release.sha256() + " file=../" + release.file() + "\n");
    var folder = new Folder("0.20.0", "26.4.1");
    var script = new Script("Look Online", "Install 0.21.0");
    check(folder.start(script, NEWER) == Keeper.Next.PLAY && folder.version().equals("0.20.0") && script.told.getFirst().contains("self-check failed: The Metal library is damaged."), "a damaged version is refused: " + script.told);
    // The list says it fits, the file knows better.
    var other = jar("0.21.0", "26.4.1", true);
    release = Store.describe(other);
    Files.copy(other, web.getParent().resolve(other.getFileName()), StandardCopyOption.REPLACE_EXISTING);
    Publish.sign(keyFile, web, Feed.HEADER + "\nnumber 9\nversion=0.21.0 minecraft=26.5 loader=0.20.1 java=25 size=" + release.size() + " sha256=" + release.sha256() + " file=../" + release.file() + "\n");
    folder = new Folder("0.20.0", "26.4.1");
    script = new Script("Look Online", "Install 0.21.0");
    check(folder.start(script, NEWER) == Keeper.Next.PLAY && folder.version().equals("0.20.0") && script.told.getFirst().contains("made for Minecraft 26.4.1"), "a wrong list: " + script.told);
  }

  private static void linksAndLocks() throws Exception {
    publish(10, jar("0.21.0", "26.5", true));
    var folder = new Folder("0.20.0", "26.4.1");
    var elsewhere = folder.game.resolve("elsewhere.jar");
    Files.move(folder.jar(), elsewhere);
    Files.createSymbolicLink(folder.mods.resolve("pearl-0.20.0.jar"), elsewhere);
    var script = new Script("Look Online", "Install 0.21.0");
    check(folder.start(script, NEWER) == Keeper.Next.PLAY && Files.isSymbolicLink(folder.jar()) && script.told.getFirst().contains("by hand"), "links are left alone");
    folder = new Folder("0.20.0", "26.4.1");
    folder.mods.toFile().setWritable(false);
    script = new Script("Look Online", "Install 0.21.0");
    check(folder.start(script, NEWER) == Keeper.Next.PLAY && folder.version().equals("0.20.0") && script.told.getFirst().contains("cannot be changed"), "a folder that cannot be written");
    folder.mods.toFile().setWritable(true);
    try (var one = new Store(folder.game.resolve("pearl")); var two = new Store(folder.game.resolve("pearl"))) {
      check(one.lock() && one.lock() && !two.lock(), "one keeper at a time");
      one.close();
      check(two.lock(), "until it is done");
    }
  }

  private static void sodium() throws Exception {
    var tested = Sodium.tested();
    check(tested.file().startsWith("https://") && tested.file().endsWith(".jar") && tested.sha256().matches("[0-9a-f]{64}") && tested.size() > 1 << 20, "the real one has a place");
    check(tested.misfit(GAME).isEmpty() && tested.misfit(NEWER).isPresent(), "for the Minecraft this Pearl is for");

    var bytes = new byte[90_000];
    new Random(4).nextBytes(bytes);
    var name = "sodium-fabric-0.9.9+mc26.4.jar";
    var online = web.getParent().resolve(name);
    Files.write(online, bytes);
    var place = "http://127.0.0.1:" + server.getAddress().getPort() + "/" + name.replace("+", "%2B");
    var sodium = Release.of("0.9.9", "26.4.1", "0.16.0", "25", "" + bytes.length, Store.sha256(online), place);
    Sodium.Clash none = file -> Optional.empty();

    var folder = new Folder("0.21.0", "26.4.1");
    var file = folder.mods.resolve(name);
    requests.clear();
    check(sodium(folder, sodium, NEWER, new Script(), none) == Keeper.Next.PLAY, "it does not fit another Minecraft");
    check(sodium(folder, sodium, GAME, new Script(""), none) == Keeper.Next.PLAY, "nobody could answer");
    check(sodium(folder, sodium, GAME, new Script(Sodium.NO), none) == Keeper.Next.PLAY, "a no");
    check(sodium(folder, sodium, GAME, new Script(), none) == Keeper.Next.PLAY, "a no is a no the next time too");
    check(requests.isEmpty() && !Files.exists(file), "nothing was asked for");

    folder = new Folder("0.21.0", "26.4.1");
    file = folder.mods.resolve(name);
    var script = new Script(Sodium.YES);
    check(sodium(folder, sodium, GAME, script, part -> {
      check(Store.sha256(part).equals(sodium.sha256()), "what is looked at is the real file");
      return Optional.empty();
    }) == Keeper.Next.QUIT, "a yes");
    check(Arrays.equals(Files.readAllBytes(file), bytes) && script.told.getFirst().contains("start the game again"), "Sodium is there, unchanged");
    check(script.asked.getFirst().contains("127.0.0.1") && script.asked.getFirst().contains("0.1 MB"), "says from where and how much");
    check(requests.equals(List.of("GET Pearl null")), "tells nobody about the player: " + requests);
    Files.delete(file);
    check(sodium(folder, sodium, GAME, new Script(), none) == Keeper.Next.PLAY && !Files.exists(file), "whoever removes it does not get it again");

    var longer = Arrays.copyOf(bytes, bytes.length + 1);
    var other = bytes.clone();
    other[70_000]++;
    for (var wrong : List.of(longer, Arrays.copyOf(bytes, 1000), new byte[0], other)) {
      instead.put("/" + name, wrong);
      refused(sodium, none, "Sodium was not installed", true);
    }
    instead.clear();
    refused(Release.of("0.9.9", "26.4.1", "0.16.0", "25", "5", "0".repeat(64), place.replace("sodium-", "gone-")), none, "404", true);
    refused(sodium, part -> Optional.of("It does not run together with Embeddium 1.0."), "Embeddium", false);
    refused(sodium, part -> { throw new IOException("Its description cannot be read"); }, "cannot be read", true);

    folder = new Folder("0.21.0", "26.4.1");
    file = folder.mods.resolve(name);
    Files.writeString(file, "the player's");
    check(sodium(folder, sodium, GAME, new Script(Sodium.YES), none) == Keeper.Next.PLAY && Files.readString(file).equals("the player's"), "never over a file that is there");
    folder = new Folder("0.21.0", "26.4.1");
    try (var store = new Store(folder.game.resolve("pearl"))) {
      store.set("phase", "trial");
    }
    check(sodium(folder, sodium, GAME, new Script(), none) == Keeper.Next.PLAY, "not while an update is on trial");
  }

  /** Whether the question comes again tells the player's own trouble from what stays as it is. */
  private static void refused(Release sodium, Sodium.Clash clash, String why, boolean again) throws Exception {
    var folder = new Folder("0.21.0", "26.4.1");
    var script = new Script(Sodium.YES);
    check(sodium(folder, sodium, GAME, script, clash) == Keeper.Next.PLAY, "the game goes on");
    check(script.told.getFirst().contains(why) && script.told.getFirst().contains("goes on without it"), "says why: " + script.told);
    try (var files = Files.newDirectoryStream(folder.mods, "sodium-fabric*")) {
      check(!files.iterator().hasNext(), "nothing was installed");
    }
    script = again ? new Script("") : new Script();
    sodium(folder, sodium, GAME, script, clash);
    check(script.asked.size() == (again ? 1 : 0), "asks again: " + again);
  }

  private static Keeper.Next sodium(Folder folder, Release sodium, Release.Game with, Ask ask, Sodium.Clash clash) throws IOException {
    try (var store = new Store(folder.game.resolve("pearl"))) {
      return Sodium.offer(sodium, store, folder.mods, with, ask, clash);
    } finally {
      check(!Files.exists(folder.game.resolve("pearl/sodium.part")), "no leftovers");
      for (var other : folder.others.entrySet())
        check(Store.sha256(other.getKey()).equals(other.getValue()), other.getKey() + " was changed");
    }
  }

  private static void wishedUpdates() throws Exception {
    publish(11, jar("0.21.0", "26.4.1", true), jar("0.19.0", "26.4.1", true));
    var folder = new Folder("0.20.0", "26.4.1");
    requests.clear();
    var ask = new Script("Skip This Version");
    for (int i = 0; i < 3; i++) {
      try (var store = new Store(folder.game.resolve("pearl"))) {
        folder.keeper(store, Store.describe(folder.jar()), GAME, ask).look();
      }
      if (i == 0) {
        check(requests.isEmpty(), "nobody asked for it");
        Files.writeString(folder.game.resolve("pearl/updates.txt"), "check=always\n");
      }
      check(folder.start(ask, GAME) == Keeper.Next.PLAY && folder.version().equals("0.20.0"), "start " + i);
    }
    check(ask.asked.size() == 1, "one question per version: " + ask.asked);
  }

  private static void byHand() throws Exception {
    var folder = updated();
    folder.journal("STARTED b", "FIRST_FRAME", "CLOSED");
    folder.start(new Script(), GAME);
    try (var store = new Store(folder.game.resolve("pearl"))) {
      var script = new Script("Go Back to 0.20.0");
      folder.keeper(store, Store.describe(folder.jar()), GAME, script).choose();
      check(folder.version().equals("0.20.0"), "back by hand");
      script = new Script("Look for Updates", "Install 0.21.0");
      folder.keeper(store, Store.describe(folder.jar()), GAME, script).choose();
      check(folder.version().equals("0.21.0"), "forward by hand");
      script = new Script("Look for Updates");
      folder.keeper(store, Store.describe(folder.jar()), GAME, script).choose();
      check(script.told.getFirst().contains("nothing newer"), "nothing newer");
    }
  }

  /** The whole way of a release: prepared, put online by hand, checked, and found by players. */
  private static void likeGitHub() throws Exception {
    var hub = new Feed(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/owner/repo/releases/latest/download/releases.txt"), key);
    var one = jar("0.20.0", "26.4.1", true);
    var two = jar("0.21.0", "26.5", true);
    var ready = root.resolve("ready");
    fails(() -> Publish.release(keyFile, one, ready, hub, false, 100), "404");
    check(!Files.exists(ready), "nothing half prepared");
    Publish.release(keyFile, one, ready, hub, true, 100);
    fails(() -> Publish.release(keyFile, one, ready, hub, true, 101), "not empty");
    upload(ready, "v0.20.0");
    check(Publish.verify(hub, one).contains("0.20.0 is online"), "the first release");
    fails(() -> Publish.release(keyFile, two, ready, hub, true, 200), "not the first release");
    fails(() -> Publish.release(keyFile, two, ready, hub, false, 100), "newer than this Mac's clock");
    fails(() -> Publish.release(root.resolve("other-key"), two, ready, hub, false, 200), "does not belong");
    var changed = jar(Files.createTempDirectory(root, "again").resolve("pearl-0.20.0.jar"), "0.20.0", "26.4.1", true, 60_000);
    fails(() -> Publish.release(keyFile, changed, ready, hub, false, 200), "Raise the version");
    check(!Files.exists(ready), "a refusal leaves nothing");
    fails(() -> Publish.verify(hub, two), "not in the list");
    Publish.release(keyFile, two, ready, hub, false, 200);
    upload(ready, "v0.21.0");
    check(Publish.verify(hub, two).contains("[0.21.0, 0.20.0]") && Publish.verify(hub, one).contains("0.20.0 is online"), "both stay available");
    fails(() -> Publish.verify(hub, changed), "another file");
    // One player gets the new release, the other the old one from its own release page.
    for (var way : List.of(List.of("0.20.0", "26.4.1", "26.5", "0.21.0"), List.of("0.21.0", "26.5", "26.4.1", "0.20.0"))) {
      var folder = new Folder(way.get(0), way.get(1));
      try (var store = new Store(folder.game.resolve("pearl"))) {
        var game = new Release.Game(way.get(2), "0.20.1", 25);
        var ask = new Script("Look Online", "Install " + way.get(3));
        new Keeper(store, folder.jar(), Store.describe(folder.jar()), game, Optional.of(hub), ask, Helper::rehearse).start(false);
      }
      check(folder.version().equals(way.get(3)), "Minecraft " + way.get(2) + " gets " + way.get(3));
    }
    Files.delete(web.getParent().resolve("assets/v0.21.0/pearl-0.21.0.jar"));
    fails(() -> Publish.verify(hub, two), "404");
  }

  private static void upload(Path ready, String tag) throws IOException {
    Files.createDirectories(web.getParent().resolve("assets"));
    Files.move(ready, web.getParent().resolve("assets").resolve(tag));
    latest = tag;
  }

  /** Kills a process that does nothing but swap, again and again. The JAR must always be one of the two. */
  private static void killed() throws Exception {
    var folder = Files.createTempDirectory(root, "killed");
    // Large, so that a good part of the time goes into writing and many kills fall into it.
    var a = jar(folder.resolve("a.jar"), "0.20.0", "26.4.1", true, 20_000_000);
    var b = jar(folder.resolve("b.jar"), "0.21.0", "26.4.1", true, 20_000_000);
    var target = Files.createDirectories(folder.resolve("mods")).resolve("pearl.jar");
    Files.copy(a, target);
    var good = Set.of(Store.sha256(a), Store.sha256(b));
    var random = new Random(1);
    int swapped = 0;
    for (int i = 0; i < 25; i++) {
      var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", System.getProperty("java.class.path"), KeeperTest.class.getName(), "swap", target.toString(), a.toString(), b.toString()).start();
      check(child.getInputStream().read() == '.', "the child swaps");
      Thread.sleep(random.nextInt(150));
      child.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
      check(good.contains(Store.sha256(target)), "a whole JAR after kill " + i);
      if (Store.sha256(target).equals(Store.sha256(b))) swapped++;
    }
    check(swapped > 2 && swapped < 23, "killed at different moments: " + swapped);
  }

  private static void swapForever(Path target, Path a, Path b) throws IOException {
    var releases = List.of(Store.describe(a), Store.describe(b));
    try (var store = new Store(target.getParent().resolveSibling("pearl"))) {
      for (int i = 0; ; i++) {
        store.replace(target, "none", i % 2 == 0 ? b : a, releases.get(1 - i % 2));
        if (i == 0) {
          System.out.print('.');
          System.out.flush();
        }
      }
    }
  }

  private static Feed feed(PublicKey key) {
    return new Feed(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/list/releases.txt"), key);
  }

  private static void publish(long number, Path... jars) throws Exception {
    for (var jar : jars) Files.copy(jar, web.getParent().resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
    Publish.list(keyFile, web, number, List.of(jars), "../");
  }

  private static void serve() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    context();
    server.start();
  }

  private static void context() {
    server.createContext("/", exchange -> {
      var headers = exchange.getRequestHeaders();
      requests.add(exchange.getRequestMethod() + " " + headers.getFirst("User-Agent") + " " + exchange.getRequestURI().getQuery());
      var path = exchange.getRequestURI().getPath();
      // GitHub sends "latest" on to the newest release, and that on to another server.
      var hub = "/owner/repo/releases/";
      if (path.startsWith(hub)) {
        var to = path.startsWith(hub + "latest/download/") ? path.replace("latest/download/", "download/" + latest + "/") : path.replace(hub + "download/", "/assets/") + "?token=1";
        exchange.getResponseHeaders().add("Location", (to.startsWith("/assets/") ? "http://localhost:" : "http://127.0.0.1:") + server.getAddress().getPort() + to);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
        return;
      }
      var file = web.getParent().resolve(path.substring(1)).normalize();
      byte[] body = instead.containsKey(path) ? instead.get(path) : Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
      exchange.sendResponseHeaders(body == null ? 404 : 200, body == null || body.length == 0 ? -1 : body.length);
      if (body != null) exchange.getResponseBody().write(body);
      exchange.close();
    });
  }

  private static Path jar(String version, String minecraft, boolean whole) throws IOException {
    return jar(Files.createTempDirectory(root, "built").resolve("pearl-" + version + ".jar"), version, minecraft, whole);
  }

  private static Path jar(Path to, String version, String minecraft, boolean whole) throws IOException {
    return jar(to, version, minecraft, whole, 50_000);
  }

  /** A Pearl with the real keeper around a mod that is only a library of random bytes. */
  private static Path jar(Path to, String version, String minecraft, boolean whole, int size) throws IOException {
    var library = new byte[size];
    new Random(version.hashCode()).nextBytes(library);
    var digest = Files.createTempFile(root, "library", "");
    Files.write(digest, library);
    var sum = Store.sha256(digest);
    if (!whole) library[7]++;
    var core = new ByteArrayOutputStream();
    try (var out = new ZipOutputStream(core)) {
      put(out, "macos-arm64/libpearl.dylib", library);
      put(out, "macos-arm64/libpearl.sha256", sum.getBytes());
    }
    Files.createDirectories(to.getParent());
    try (var out = new JarOutputStream(Files.newOutputStream(to))) {
      put(out, Store.INFO, ("version=" + version + "\nminecraft=" + minecraft + "\nloader=0.20.1\njava=25\n").getBytes(StandardCharsets.UTF_8));
      put(out, Helper.CORE, core.toByteArray());
      put(out, "pearl-keeper/release-key.txt", Base64.getEncoder().encode(key.getEncoded()));
      for (var name : List.of("Helper", "Store", "Release", "Release$Game", "Feed", "Feed$Listing", "Keeper", "Keeper$Next", "Keeper$Trial", "Ask", "Ask$Mac", "Journal")) {
        var path = "dev/pearl/keeper/" + name + ".class";
        try (var in = KeeperTest.class.getResourceAsStream("/" + path)) {
          put(out, path, in.readAllBytes());
        }
      }
    }
    return to;
  }

  private static void put(ZipOutputStream out, String name, byte[] bytes) throws IOException {
    out.putNextEntry(new ZipEntry(name));
    out.write(bytes);
    out.closeEntry();
  }

  private interface Work {
    void run() throws Exception;
  }

  /** Expects a refusal whose message has this in it, if it is one of the texts players see. */
  private static void fails(Work work, String what) {
    try {
      work.run();
    } catch (IOException | IllegalArgumentException e) {
      var known = List.of("older than one seen before", "not signed", "404", "makes no sense", "cannot read", "not the file", "ended early", "larger", "too long", "damaged",
          "not empty", "not the first release", "newer than this Mac's clock", "does not belong", "Raise the version", "not in the list", "another file");
      check(!known.contains(what) || String.valueOf(e.getMessage()).contains(what), "expected " + what + ", got " + e.getMessage());
      return;
    } catch (Exception e) {
      throw new AssertionError(what, e);
    }
    throw new AssertionError("accepted: " + what);
  }

  private static void check(boolean right, String what) {
    if (!right) throw new AssertionError(what);
  }
}
