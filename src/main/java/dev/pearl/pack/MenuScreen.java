package dev.pearl.pack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** One page of the settings of a pack. */
final class MenuScreen extends Screen {
  private static final int HEADER = PacksScreen.HEADER, FOOTER = PacksScreen.FOOTER, HEIGHT = 20;

  private final Screen parent;
  private final Menu menu;
  private final String page;
  private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, HEADER, FOOTER);
  private Rows rows;
  // Shows another profile when a setting that belongs to it changes.
  private final List<Runnable> profiles = new ArrayList<>();
  private String trouble;
  // Whether it stayed open once to show the trouble. The next time it leaves without saving.
  private boolean told;

  /** @param page a page of the menu, or {@link Menu#MAIN} */
  MenuScreen(Screen parent, Menu menu, String page, String title) {
    super(Component.literal(title));
    this.parent = parent;
    this.menu = menu;
    this.page = page;
  }

  private boolean main() {
    return page.equals(Menu.MAIN);
  }

  @Override
  protected void init() {
    layout.removeChildren();
    profiles.clear();
    var shown = menu.page(page);
    rows =
        layout.addToContents(
            new Rows(minecraft, width, layout.getContentHeight(), HEADER, shown.columns()));
    var items = shown.items();
    for (int i = 0; i < items.size(); i += shown.columns()) {
      var row = new ArrayList<AbstractWidget>();
      for (var item : items.subList(i, Math.min(i + shown.columns(), items.size())))
        row.add(widget(item));
      rows.add(row);
    }
    var buttons = layout.addToFooter(LinearLayout.horizontal().spacing(8));
    int wide = Math.min(120, (width - 40) / 3);
    if (main()) {
      buttons.addChild(
          new Flat(Component.literal("Reset All"), b -> {
            menu.reset();
            rebuildWidgets();
          }).wide(wide));
      buttons.addChild(new Flat(Component.literal("Apply"), b -> save()).wide(wide));
    }
    buttons.addChild(new Flat(CommonComponents.GUI_DONE, b -> onClose()).wide(wide));
    layout.visitWidgets(this::addRenderableWidget);
    repositionElements();
  }

  @Override
  protected void repositionElements() {
    layout.arrangeElements();
    if (rows != null) rows.updateSize(width, layout);
  }

  @Override
  public void resize(int width, int height) {
    this.width = width;
    this.height = height;
    rebuild();
  }

  private AbstractWidget widget(Menu.Item item) {
    return switch (item.kind()) {
      case GAP -> null;
      case PROFILE -> profile(item);
      case PAGE -> {
        var title = menu.title(item);
        var button =
            new Flat(
                Component.literal(title),
                () -> new Flat.Value(Component.literal(">"), null),
                b -> minecraft.gui.setScreen(new MenuScreen(this, menu, item.name(), title)));
        if (!menu.about(item).isEmpty())
          button.setTooltip(Tooltip.create(Component.literal(menu.about(item))));
        yield button;
      }
      case OPTION ->
          menu.slides(item.name()) ? new Slider(item) : cycle(item);
    };
  }

  /** Goes to the next value, or back with the shift key. */
  private AbstractWidget cycle(Menu.Item item) {
    var option = item.name();
    var values = menu.values(option);
    var button =
        new Flat(Component.literal(menu.title(item)), () -> shown(option), b -> {
          int next = values.indexOf(menu.value(option)) + (minecraft.hasShiftDown() ? -1 : 1);
          menu.set(option, values.get(Math.floorMod(next, values.size())));
          ((Flat) b).refresh();
          profiles.forEach(Runnable::run);
        });
    button.setTooltip(tooltip(item));
    return button;
  }

  private Flat.Value shown(String option) {
    var value = menu.value(option);
    // A pack that has its own words for on and off wants them seen.
    boolean box = menu.toggles(option) && menu.title(option, value).equals(value);
    return new Flat.Value(value(option, value), box ? (Boolean) (value.equals(Options.ON) || value.equals("true")) : null);
  }

  /** What an option is set to. The player's own choices stand out. */
  private Component value(String option, String value) {
    var title = menu.title(option, value);
    var text =
        !title.equals(value)
            ? Component.literal(title)
            : value.equals(Options.ON) || value.equals("true")
                ? CommonComponents.OPTION_ON.copy()
                : value.equals(Options.OFF) || value.equals("false")
                    ? CommonComponents.OPTION_OFF.copy()
                    : Component.literal(value);
    return value.equals(menu.usual(option)) ? text : text.withStyle(ChatFormatting.YELLOW);
  }

  private Tooltip tooltip(Menu.Item item) {
    var about = menu.about(item);
    var usual = Component.literal("Default: ").append(value(item.name(), menu.usual(item.name())));
    return Tooltip.create(
        Component.literal(about.isEmpty() ? "" : about + "\n")
            .append(usual.withStyle(ChatFormatting.GRAY)));
  }

  private AbstractWidget profile(Menu.Item item) {
    var button =
        new Flat(
            Component.literal(menu.title(item)),
            () -> {
              var name = menu.profile();
              return new Flat.Value(Component.literal(name == null ? "Custom" : menu.profileTitle(name)), null);
            },
            b -> {
              var all = menu.profiles();
              int now = all.indexOf(menu.profile());
              int next = minecraft.hasShiftDown() ? Math.max(now, 0) - 1 : now + 1;
              menu.pick(all.get(Math.floorMod(next, all.size())));
              rebuild();
            });
    profiles.add(button::refresh);
    if (!menu.about(item).isEmpty())
      button.setTooltip(Tooltip.create(Component.literal(menu.about(item))));
    return button;
  }

  /** Shows new values in the same place. */
  private void rebuild() {
    double at = rows.scrollAmount();
    rebuildWidgets();
    rows.setScrollAmount(at);
  }

  private final class Slider extends AbstractSliderButton {
    private final Menu.Item item;
    private final List<String> values;

    Slider(Menu.Item item) {
      super(0, 0, HEIGHT, HEIGHT, CommonComponents.EMPTY, 0);
      this.item = item;
      values = menu.values(item.name());
      value = values.indexOf(menu.value(item.name())) / (double) (values.size() - 1);
      setTooltip(tooltip(item));
      updateMessage();
    }

    private int at() {
      return (int) Math.round(value * (values.size() - 1));
    }

    @Override
    protected void updateMessage() {
      setMessage(
          CommonComponents.optionNameValue(
              Component.literal(menu.title(item)), value(item.name(), values.get(at()))));
    }

    @Override
    protected void applyValue() {
      int at = at();
      value = at / (double) (values.size() - 1);
      menu.set(item.name(), values.get(at));
      profiles.forEach(Runnable::run);
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
      Flat.panel(graphics, this);
      Flat.sides(graphics, this, Component.literal(menu.title(item)), value(item.name(), values.get(at())));
      // The game's own reach of a slider, so that the knob is under the mouse.
      int from = getX() + 4, knob = from + (int) (value * (width - 8)), y = getBottom() - 3;
      graphics.fill(from, y, getRight() - 4, y + 1, 0xff505868);
      graphics.fill(from, y, knob, y + 1, Flat.PEARL);
      graphics.fill(knob - 1, y - 2, knob + 2, y + 2, Flat.WHITE);
      handleCursor(graphics);
    }

    // The game moves by one pixel, which is not always enough for the next value.
    @Override
    public boolean keyPressed(KeyEvent event) {
      if (!canChangeValue || !event.isLeft() && !event.isRight()) return super.keyPressed(event);
      setValue((at() + (event.isLeft() ? -1 : 1)) / (double) (values.size() - 1));
      return true;
    }
  }

  private void save() {
    try {
      menu.save();
      trouble = null;
    } catch (IOException e) {
      trouble = "Cannot save the settings: " + PacksScreen.why(e);
    }
  }

  @Override
  public void onClose() {
    if (main()) save();
    if (trouble == null || told) minecraft.gui.setScreen(parent);
    told = true;
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor graphics) {
    super.extractRenderState(graphics);
    PacksScreen.header(graphics, title, trouble, rows);
  }
}
