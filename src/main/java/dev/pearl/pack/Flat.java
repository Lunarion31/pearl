package dev.pearl.pack;

import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * A dark, flat button. With a value it has its name on the left and the value on the right, or a box
 * for a switch. This goes with the settings of Sodium, from where most players come here.
 */
final class Flat extends Button {
  static final int WHITE = 0xffffffff, GRAY = 0xffa0a0a0, RED = 0xffff7070, PEARL = 0xffc9d6f2;
  static final int PANEL = 0x90000000, LIT = 0xe0000000;
  private static final int BOX = 10, EDGE = 7;

  /** What stands on the right. A switch has a state in place of a text. */
  record Value(Component text, Boolean on) {}

  private final Component label;
  private final Supplier<Value> value;

  /** A plain button with its name in the middle. */
  Flat(Component label, OnPress press) {
    this(label, null, press);
  }

  Flat(Component label, Supplier<Value> value, OnPress press) {
    super(0, 0, 150, 20, label, press, DEFAULT_NARRATION);
    this.label = label;
    this.value = value;
    refresh();
  }

  Flat wide(int width) {
    setWidth(width);
    return this;
  }

  /** Has the narrator read the value too. */
  void refresh() {
    if (value != null && value.get().text != null)
      setMessage(CommonComponents.optionNameValue(label, value.get().text));
  }

  @Override
  protected void extractContents(GuiGraphicsExtractor graphics) {
    panel(graphics, this);
    if (value == null) {
      int color = active ? WHITE : GRAY;
      graphics.centeredText(font(), label, getX() + width / 2, middle(this), color);
      return;
    }
    var now = value.get();
    if (now.on == null) {
      sides(graphics, this, label, now.text);
      return;
    }
    int x = getRight() - EDGE - BOX, y = getY() + (height - BOX) / 2;
    int color = now.text.getStyle().getColor() == null ? PEARL : now.text.getStyle().getColor().getValue() | 0xff000000;
    graphics.outline(x, y, BOX, BOX, color);
    if (now.on) graphics.fill(x + 2, y + 2, x + BOX - 2, y + BOX - 2, color);
    line(graphics, this, label, getX() + EDGE, x - EDGE, WHITE);
  }

  private static Font font() {
    return Minecraft.getInstance().font;
  }

  private static int middle(AbstractWidget widget) {
    return widget.getY() + (widget.getHeight() - 8) / 2;
  }

  /** The ground of a widget. The keyboard needs to see where it is. */
  static void panel(GuiGraphicsExtractor graphics, AbstractWidget widget) {
    int x = widget.getX(), y = widget.getY(), right = widget.getRight(), bottom = widget.getBottom();
    boolean here = widget.isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
    graphics.fill(x, y, right, bottom, widget.active && (here || widget.isHovered()) ? LIT : PANEL);
    if (here) graphics.outline(x, y, right - x, bottom - y, PEARL);
  }

  /** A name on the left and what it is set to on the right. Where both do not fit, they move. */
  static void sides(GuiGraphicsExtractor graphics, AbstractWidget widget, Component name, Component value) {
    int left = widget.getX() + EDGE, right = widget.getRight() - EDGE;
    int room = right - left - EDGE;
    int wide = Math.min(font().width(value), Math.max(room / 2, room - font().width(name)));
    line(graphics, widget, name, left, right - wide - EDGE, WHITE);
    line(graphics, widget, value, right - wide, right, WHITE);
  }

  private static void line(GuiGraphicsExtractor graphics, AbstractWidget widget, Component text, int left, int right, int color) {
    if (font().width(text) <= right - left) graphics.text(font(), text, left, middle(widget), color);
    else graphics.textRenderer().acceptScrolling(text, (left + right) / 2, left, right, widget.getY(), widget.getBottom());
  }

  /** The bar above a list: a title, and what is going on. */
  static void header(GuiGraphicsExtractor graphics, Component title, String status, boolean bad, int left, int right) {
    graphics.fill(left, 6, right, 38, PANEL);
    int room = right - left - 2 * EDGE;
    graphics.text(font(), cut(title.getString(), room), left + EDGE, 12, PEARL);
    graphics.text(font(), cut(status, room), left + EDGE, 24, bad ? RED : GRAY);
  }

  static String cut(String text, int room) {
    if (font().width(text) <= room) return text;
    return font().plainSubstrByWidth(text, room - font().width("...")) + "...";
  }
}
