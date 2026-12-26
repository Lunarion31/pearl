package dev.metalpearl.keeper;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * Decides before the game starts whether this MetalPearl stays, gives way to another version, or is
 * left out this time.
 *
 * <p>Nothing is downloaded or installed without a yes. A version just installed is on trial until
 * one launch went well. If it fails, the one before comes back by itself, once.
 */
final class Keeper {
  enum Next {
    PLAY,
    QUIT
  }

  /** Makes sure that a downloaded version at least starts its own keeper. */
  interface Trial {
    void check(Path jar, Release release) throws IOException;
  }

  static final int TRIES = 2;
  private static final String QUIT = "Quit", WITHOUT = "Play Without It";

  private final Store store;
  private final Path jar;
  private final Release me;
  private final Release.Game game;
  private final Optional<Feed> feed;
  private final Ask ask;
  private final Trial trial;

  Keeper(Store store, Path jar, Release me, Release.Game game, Optional<Feed> feed, Ask ask, Trial trial) {
    this.store = store;
    this.jar = jar;
    this.me = me;
    this.game = game;
    this.feed = feed;
    this.ask = ask;
    this.trial = trial;
  }

  /** Runs once per launch. Loaded says whether Fabric took the MetalPearl inside this JAR. */
  Next start(boolean loaded) throws IOException {
    store.set("minecraft", game.minecraft(), "loader", game.loader(), "java", "" + game.java());
    store.tidy(jar.toAbsolutePath().getParent(), List.of(store.get("old"), store.get("new")));
    var phase = store.get("phase");
    if (phase.equals("back")) {
      if (!me.sha256().equals(store.get("old"))) return back("The way back was interrupted.");
      settled();
    } else if (phase.equals("trial")) {
      if (!me.sha256().equals(store.get("new"))) {
        store.log("The update was interrupted or undone by hand. MetalPearl " + me.version() + " stays.");
        settled();
      } else if (loaded) {
        var next = judge();
        if (next != null) return next;
      }
    }
    if (!loaded) return misfit();
    if (!store.get("without").isEmpty()) store.set("without", "");
    return offer();
  }

  /** Looks at how the launches since the update went. Null means the game may start. */
  private Next judge() throws IOException {
    var journal = Journal.since(store.dir.resolve("startup.log"), store.get("mark"));
    if (journal.good()) {
      store.log("MetalPearl " + me.version() + " works, the trial is over.");
      settled();
      return null;
    }
    int tries = Integer.parseInt("0" + store.get("tries"));
    if (tries >= TRIES) {
      if (!journal.pictures())
        return back("MetalPearl " + me.version() + " ended twice before it showed a picture.");
      var before = kept(store.get("old"));
      var goBack = before.map(r -> "Go Back to " + r.version()).orElse("");
      if (before.isPresent()
          && ask.ask("MetalPearl " + me.version() + " is new here, and the game has not closed normally since. Go back to the version before?", "Keep It", goBack)
              .equals(goBack)) return back("You asked for it.");
      tries = 0;
    }
    store.set("tries", "" + (tries + 1));
    return null;
  }

  private void settled() throws IOException {
    store.set("phase", "", "new", "", "old", "", "mark", "", "tries", "");
  }

  private Optional<Release> kept(String sha256) throws IOException {
    return store.kept().stream().filter(r -> r.sha256().equals(sha256)).findFirst();
  }

  private Next back(String why) throws IOException {
    var before = kept(store.get("old"));
    if (before.isEmpty()) {
      store.log(why + " The version before is not here any more, so nothing was changed.");
      settled();
      return Next.PLAY;
    }
    var failed = store.failed();
    failed.add(store.get("new"));
    // Written first, so that a power cut in between only delays the way back.
    store.set("phase", "back", "failed", String.join(",", failed));
    try {
      store.replace(jar, me.version(), store.place(before.get()), before.get());
    } catch (IOException e) {
      settled();
      return trouble("Going back to MetalPearl " + before.get().version() + " failed. " + e.getMessage());
    }
    settled();
    store.log(why + " Went back from " + me.version() + " to " + before.get().version() + ".");
    ask.tell(why + " Version " + before.get().version() + " is back in its place. Your worlds and settings were not touched.\n\nPlease start the game again.");
    return Next.QUIT;
  }

  /** The game started without the MetalPearl in this JAR. Explains why and looks for one that fits. */
  private Next misfit() throws IOException {
    var why = "MetalPearl " + me.version() + " cannot run here. "
        + me.misfit(game).orElse("Fabric left it out, its log says why.");
    store.log(why);
    var choice = me.version() + " " + game.minecraft() + " " + game.loader() + " " + game.java();
    if (store.get("without").equals(choice)) {
      ask.note("Playing with Minecraft's own renderer. " + why);
      return Next.PLAY;
    }
    var fit = store.kept().stream()
        .filter(r -> r.misfit(game).isEmpty() && !r.sha256().equals(me.sha256()) && !store.failed().contains(r.sha256()))
        .findFirst();
    if (fit.isPresent()) {
      var use = "Use " + fit.get().version();
      var answer = ask.ask(why + "\n\nMetalPearl " + fit.get().version() + " fits and is still on this Mac.", QUIT, WITHOUT, use);
      return answer.equals(use) ? install(fit.get(), store.place(fit.get())) : without(answer, choice);
    }
    if (feed.isEmpty() || setting().equals("never"))
      return without(ask.ask(why + "\n\nYou can play with Minecraft's own renderer meanwhile.", QUIT, WITHOUT), choice);
    var look = "Look Online";
    var answer = ask.ask(why + "\n\nLook for one that fits? This only reads a list from " + feed.get().host() + ".", QUIT, WITHOUT, look);
    if (!answer.equals(look)) return without(answer, choice);
    try {
      var found = list().best(game, store.failed());
      if (found.isEmpty())
        return without(ask.ask("There is no MetalPearl for Minecraft " + game.minecraft() + " yet.", QUIT, WITHOUT), choice);
      var next = fetch(found.get(), QUIT, WITHOUT);
      return next.isPresent() ? next.get() : without(WITHOUT, "");
    } catch (IOException e) {
      return trouble(e.getMessage());
    }
  }

  /** Without an answer the game goes on, since nothing would be won by closing it. */
  private Next without(String answer, String choice) throws IOException {
    if (answer.equals(QUIT)) return Next.QUIT;
    if (answer.equals(WITHOUT)) store.set("without", choice);
    store.log("Playing with Minecraft's own renderer.");
    return Next.PLAY;
  }

  private Feed.Listing list() throws IOException {
    var seen = store.get("number");
    var list = feed.orElseThrow().list(seen.isEmpty() ? 0 : Long.parseLong(seen));
    store.set("number", "" + list.number());
    return list;
  }

  /** Asks about one version, then downloads and installs it. Nothing means the answer was no. */
  private Optional<Next> fetch(Release release, String... no) throws IOException {
    var yes = "Install " + release.version();
    var buttons = new ArrayList<>(List.of(no));
    buttons.add(yes);
    var size = String.format(Locale.ROOT, "%.1f MB", release.size() / 1e6);
    var answer = ask.ask("MetalPearl " + release.version() + " fits Minecraft " + game.minecraft() + ". Download " + size + " from " + feed.orElseThrow().host()
            + " and install it? Version " + me.version() + " is kept, in case the new one fails.", buttons.toArray(String[]::new));
    if (answer.equals(QUIT)) return Optional.of(Next.QUIT);
    if (!answer.equals(yes)) return Optional.empty();
    var to = store.place(release);
    feed.get().download(release, to);
    return Optional.of(install(release, to));
  }

  /** Puts this version in the mods folder and on trial. The game must start again to use it. */
  Next install(Release release, Path from) throws IOException {
    try {
      var real = Store.describe(from);
      if (!real.version().equals(release.version()) || !real.sha256().equals(release.sha256()))
        throw new IOException("The file is not MetalPearl " + release.version() + ".");
      var wrong = real.misfit(game);
      if (wrong.isPresent()) throw new IOException(wrong.get());
      Store.checkReplaceable(jar);
      trial.check(from, release);
      store.keep(jar, me);
      store.set(
          "phase", "trial", "new", release.sha256(), "old", me.sha256(), "tries", "",
          "mark", Journal.last(store.dir.resolve("startup.log")), "without", "", "offer", "");
      store.replace(jar, me.version(), from, release);
    } catch (IOException e) {
      settled();
      return trouble("MetalPearl " + release.version() + " was not installed. " + e.getMessage());
    }
    store.log("Installed " + release.version() + " in place of " + me.version() + ".");
    ask.tell("MetalPearl " + release.version() + " is installed.\n\nPlease start the game again.");
    return Next.QUIT;
  }

  private Next trouble(String what) {
    store.log(what);
    ask.tell(what + "\n\nNothing was changed. The game goes on with what is there.");
    return Next.PLAY;
  }

  /** When to look for updates: when-needed, always or never. */
  String setting() {
    var file = store.dir.resolve("updates.txt");
    var settings = new Properties();
    try (var in = Files.newBufferedReader(file)) {
      settings.load(in);
    } catch (IOException | IllegalArgumentException e) {
      // No file means the usual.
    }
    return settings.getProperty("check", "when-needed").strip();
  }

  private Next offer() throws IOException {
    var version = store.get("offer");
    if (version.isEmpty() || feed.isEmpty() || !setting().equals("always")) return Next.PLAY;
    store.set("offer", "");
    var skip = "Skip This Version";
    try {
      var found = list().best(game, store.failed());
      if (found.isEmpty() || Release.compare(found.get().version(), me.version()) <= 0) return Next.PLAY;
      // A no today is a no to this version, otherwise the question would come at every start.
      store.set("skipped", found.get().version());
      return fetch(found.get(), skip).orElse(Next.PLAY);
    } catch (IOException e) {
      store.log("Could not get the update: " + e.getMessage());
      return Next.PLAY;
    }
  }

  /** While the game runs: notes a newer version for the next start, if the player wants that. */
  void look() {
    if (feed.isEmpty() || !setting().equals("always")) return;
    try {
      var found = list().best(game, store.failed());
      if (found.isPresent()
          && Release.compare(found.get().version(), me.version()) > 0
          && !found.get().version().equals(store.get("skipped"))) store.set("offer", found.get().version());
    } catch (IOException | RuntimeException e) {
      store.log("Could not look for updates: " + e.getMessage());
    }
  }

  /** What the helper window does: any kept version, or whatever the list has. */
  Next choose() throws IOException {
    var other = store.kept().stream()
        .filter(r -> !r.sha256().equals(me.sha256()) && r.misfit(game).isEmpty()).findFirst();
    var buttons = new ArrayList<>(List.of("Close"));
    var use = other.map(r -> (Release.compare(r.version(), me.version()) < 0 ? "Go Back to " : "Use ") + r.version());
    use.ifPresent(buttons::add);
    var look = "Look for Updates";
    if (feed.isPresent()) buttons.add(look);
    var state = me.misfit(game).orElse("It fits the Minecraft " + game.minecraft() + " played here last.");
    var answer = ask.ask("MetalPearl " + me.version() + " is installed. " + state
            + (feed.isEmpty() ? "\n\nThis build has no place to look for updates." : ""), buttons.toArray(String[]::new));
    if (use.isPresent() && answer.equals(use.get())) return install(other.get(), store.place(other.get()));
    if (!answer.equals(look)) return Next.QUIT;
    try {
      // Someone who looks by hand may try a version again that failed before.
      var found = list().best(game, Set.of());
      if (found.isEmpty() || found.get().sha256().equals(me.sha256()) || Release.compare(found.get().version(), me.version()) <= 0) {
        ask.tell("There is nothing newer for Minecraft " + game.minecraft() + ".");
        return Next.QUIT;
      }
      return fetch(found.get(), "Close").orElse(Next.QUIT);
    } catch (IOException e) {
      return trouble(e.getMessage());
    }
  }
}
