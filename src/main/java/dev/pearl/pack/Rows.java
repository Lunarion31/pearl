package dev.pearl.pack;

import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;

/** Buttons and sliders in rows of the same length, which scroll. */
final class Rows extends ContainerObjectSelectionList<Rows.Row> {
  private static final int HEIGHT = 22, COLUMN = 180, GAP = 2, MARGIN = 24;

  private final int columns;

  Rows(Minecraft mc, int width, int height, int top, int columns) {
    super(mc, width, height, top, HEIGHT);
    this.columns = columns;
  }

  /** @param widgets one for each column, or null where nothing is */
  void add(List<AbstractWidget> widgets) {
    addEntry(new Row(widgets));
  }

  // Every button has its own ground.
  @Override
  protected void extractListBackground(GuiGraphicsExtractor graphics) {}

  @Override
  protected void extractListSeparators(GuiGraphicsExtractor graphics) {}

  @Override
  public int getRowWidth() {
    return Math.min(width - 2 * MARGIN, Math.max(columns, 2) * (COLUMN + GAP) - GAP);
  }

  final class Row extends ContainerObjectSelectionList.Entry<Row> {
    private final List<AbstractWidget> places;
    private final List<AbstractWidget> widgets;

    private Row(List<AbstractWidget> places) {
      this.places = places;
      widgets = places.stream().filter(Objects::nonNull).toList();
    }

    @Override
    public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
      int each = (getRowWidth() + GAP) / columns;
      for (int i = 0; i < places.size(); i++) {
        var widget = places.get(i);
        if (widget == null) continue;
        widget.setPosition(getRowLeft() + i * each, getContentY());
        widget.setWidth(each - GAP);
        widget.extractRenderState(graphics);
      }
    }

    @Override
    public List<? extends GuiEventListener> children() {
      return widgets;
    }

    @Override
    public List<? extends NarratableEntry> narratables() {
      return widgets;
    }
  }
}
