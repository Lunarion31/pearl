package dev.pearl.pack;

import com.mojang.blaze3d.Blaze3D;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Where the player picks a shader pack. It only writes the files that {@link PackLoader} watches. */
public final class PacksScreen extends Screen {
  static final int HEADER = 44, FOOTER = 33;
  private static final int ROW = 20;
  // Ticks between two looks at the folder, where a new pack can show up any time.
  private static final int LOOK = 20;

  private final Screen parent;
  private final Path game = Minecraft.getInstance().gameDirectory.toPath();
  private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, HEADER, FOOTER);
  private Packs packs;
  private List<String> names = List.of();
  private String chosen = "";
  private Flat settings;
  private CompletableFuture<Menu> reading;
  private String trouble;
  private int ticks;

  public PacksScreen(Screen parent) {
    super(Component.literal("Shader Packs"));
    this.parent = parent;
  }

  @Override
  protected void init() {
    layout.removeChildren();
    packs = layout.addToContents(new Packs());
    names = PackLoader.packs(game);
    chosen = PackLoader.chosen(game);
    packs.fill();
    var buttons = layout.addToFooter(LinearLayout.horizontal().spacing(8));
    int wide = Math.min(120, (width - 40) / 3);
    buttons.addChild(new Flat(Component.translatable("pack.openFolder"), b -> open()).wide(wide));
    settings = buttons.addChild(new Flat(Component.literal("Pack Settings"), b -> read()).wide(wide));
    buttons.addChild(new Flat(CommonComponents.GUI_DONE, b -> onClose()).wide(wide));
    layout.visitWidgets(this::addRenderableWidget);
    repositionElements();
  }

  @Override
  protected void repositionElements() {
    layout.arrangeElements();
    if (packs != null) packs.updateSize(width, layout);
  }

  /** The buttons get narrower too, so moving them is not enough. */
  @Override
  public void resize(int width, int height) {
    this.width = width;
    this.height = height;
    rebuildWidgets();
  }

  private void open() {
    var folder = game.resolve("shaderpacks");
    try {
      Files.createDirectories(folder);
      Blaze3D.openPath(folder);
    } catch (IOException e) {
      trouble = "Cannot open " + folder;
    }
  }

  private void choose(String name) {
    if (name.equals(chosen)) return;
    try {
      PackLoader.choose(game, name);
      chosen = name;
      trouble = null;
    } catch (IOException e) {
      trouble = "Cannot save the choice: " + why(e);
    }
  }

  /** Goes through the shaders of the pack, which takes a moment. */
  private void read() {
    if (reading != null || chosen.isEmpty()) return;
    var name = chosen;
    var language = minecraft.getLanguageManager().getSelected();
    var result = reading = new CompletableFuture<>();
    trouble = null;
    Thread.ofPlatform()
        .daemon()
        .stackSize(PackLoader.STACK)
        .name("Pearl pack settings")
        .start(
            () -> {
              try {
                result.complete(Menu.load(game.resolve("shaderpacks"), name, language));
              } catch (PackException | RuntimeException | Error e) {
                result.completeExceptionally(e);
              }
            });
  }

  @Override
  public void tick() {
    if (++ticks % LOOK == 0) {
      var now = PackLoader.packs(game);
      if (!now.equals(names)) {
        names = now;
        packs.fill();
      }
    }
    settings.active = reading == null && names.contains(chosen);
    if (reading == null || !reading.isDone()) return;
    var done = reading;
    reading = null;
    try {
      var menu = done.join();
      if (menu.empty()) trouble = brief(chosen) + " has no settings";
      else minecraft.gui.setScreen(new MenuScreen(this, menu, Menu.MAIN, brief(chosen)));
    } catch (CompletionException e) {
      trouble = Shaders.reason(e.getCause()).lines().findFirst().orElse("");
    }
  }

  @Override
  public void onClose() {
    minecraft.gui.setScreen(parent);
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor graphics) {
    super.extractRenderState(graphics);
    header(graphics, title, trouble, packs);
  }

  /** The title above a list, and what the pack is doing or what went wrong here. */
  static void header(GuiGraphicsExtractor graphics, Component title, String trouble, AbstractSelectionList<?> below) {
    var status = trouble == null ? Shaders.status() : trouble;
    boolean bad = trouble != null || Shaders.failed();
    Flat.header(graphics, title, status, bad, below.getRowLeft(), below.getRowRight());
  }

  /** Without the long path that most of these start with, there is only one line. */
  static String why(IOException e) {
    if (e instanceof AccessDeniedException) return "no permission to change the file";
    return e instanceof FileSystemException file && file.getReason() != null
        ? file.getReason()
        : e.getMessage();
  }

  private static String brief(String name) {
    return name.replaceFirst("(?i)\\.zip$", "");
  }

  private final class Packs extends ObjectSelectionList<Packs.Entry> {
    Packs() {
      super(PacksScreen.this.minecraft, PacksScreen.this.width, layout.getContentHeight(), HEADER, ROW);
    }

    void fill() {
      clearEntries();
      add("");
      names.forEach(this::add);
      if (getSelected() != null) centerScrollOn(getSelected());
    }

    private void add(String name) {
      var entry = new Entry(name);
      addEntry(entry);
      if (name.equals(chosen)) setSelected(entry);
    }

    // Every row has its own ground.
    @Override
    protected void extractListBackground(GuiGraphicsExtractor graphics) {}

    @Override
    protected void extractListSeparators(GuiGraphicsExtractor graphics) {}

    @Override
    protected void extractSelection(GuiGraphicsExtractor graphics, Entry entry, int color) {}

    @Override
    public int getRowWidth() {
      return Math.min(width - 48, 362);
    }

    final class Entry extends ObjectSelectionList.Entry<Entry> {
      private final String name;

      Entry(String name) {
        this.name = name;
      }

      private Component text() {
        return name.isEmpty()
            ? Component.literal(names.isEmpty() ? "No packs in the folder yet" : "Off")
                .withStyle(ChatFormatting.ITALIC)
            : Component.literal(brief(name));
      }

      @Override
      public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
        int x = getX(), y = getY(), right = x + Entry.this.getWidth(), bottom = y + ROW - 1;
        boolean on = name.equals(chosen);
        graphics.fill(x, y, right, bottom, on || hovered ? Flat.LIT : Flat.PANEL);
        if (on) graphics.fill(right - 3, y, right, bottom, Flat.PEARL);
        var mark = !on ? "" : Shaders.failed() ? "Does not load" : "In use";
        int end = right - 9 - font.width(mark), middle = y + (ROW - 1 - 8) / 2;
        var text = Component.literal(Flat.cut(text().getString(), end - x - 14)).withStyle(text().getStyle());
        graphics.text(font, text, x + 7, middle, on ? Flat.PEARL : Flat.WHITE);
        graphics.text(font, mark, end, middle, Flat.GRAY);
      }

      @Override
      public Component getNarration() {
        return Component.translatable("narrator.select", text());
      }

      @Override
      public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        choose(name);
        if (twice) read();
        return super.mouseClicked(event, twice);
      }

      @Override
      public boolean keyPressed(KeyEvent event) {
        if (!event.isSelection()) return super.keyPressed(event);
        choose(name);
        return true;
      }
    }
  }
}
