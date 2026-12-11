package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.dialog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.DialogConnectionAccess;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.util.FormattedCharSequence;
import com.mojang.blaze3d.platform.InputConstants;

/** Living Realms forms use the wand's renderer; native dialog data still owns their actions. */
public final class RealmDialogScreen extends Screen {
    private static final String SETTLEMENT_KEY = "gui.livingrealms.settlement.";
    private static final String CITIZEN_KEY = "gui.livingrealms.citizen.";
    private static final int PANEL_WIDTH = 346;
    private static final int TABBED_HEIGHT = 248;
    private static final int MARGIN = 9;
    private static final int SCROLL_UNIT = 30;
    private static final int LABEL_GAP = 3;

    private static final String TAB_KEY = "gui.livingrealms.panel.tab.";
    private enum Tab {
        OVERVIEW("overview"), RESIDENTS("residents"), SETTLEMENTS("settlements"),
        MANAGEMENT("management"), FAMILY("family"), POSSESSIONS("possessions");
        final String key;
        Tab(String key) { this.key = key; }
        Component title() { return Component.translatable(TAB_KEY + key); }
        Component help() { return Component.translatable(TAB_KEY + key + "_help"); }
    }

    private record TabButton(Tab tab, Button button) {}
    private record Line(FormattedCharSequence text, int offset) {}
    private record Control(AbstractWidget widget, int offset) {}

    private final MultiActionDialog dialog;
    private final Screen previous;
    private final DialogConnectionAccess connection;
    private final List<Line> lines = new ArrayList<>();
    private final List<Control> controls = new ArrayList<>();
    private final Map<String, EditBox> fields = new LinkedHashMap<>();
    private final Map<String, String> drafts = new LinkedHashMap<>();
    private final Map<Button, List<Component>> tooltips = new LinkedHashMap<>();
    private final Map<EditBox, Component> inputLabels = new LinkedHashMap<>();
    private final List<TabButton> tabs = new ArrayList<>();
    private Tab activeTab = Tab.OVERVIEW;
    private final MinecraftUiRenderer painter;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int contentX;
    private int contentWidth;
    private int contentTop;
    private int contentBottom;
    private int scroll;
    private int scrollLimit;
    private Button close;

    public RealmDialogScreen(MultiActionDialog dialog, Screen previous, DialogConnectionAccess connection) {
        super(dialog.common().title());
        this.dialog = dialog;
        this.previous = previous;
        this.connection = connection;
        this.painter = new MinecraftUiRenderer(font, RealmUiThemes.DEFAULT);
    }

    /** Leave arbitrary Minecraft and datapack dialogs untouched. */
    public static boolean handles(Dialog candidate) {
        if (!(candidate instanceof MultiActionDialog dialog)
                || !(dialog.common().title().getContents() instanceof TranslatableContents title)) return false;
        String key = title.getKey();
        return (key.startsWith(SETTLEMENT_KEY) || key.startsWith(CITIZEN_KEY))
                && dialog.common().afterAction() == DialogAction.CLOSE
                && dialog.common().canCloseWithEscape()
                && dialog.common().body().size() <= 40
                && dialog.common().inputs().size() <= 4 && dialog.actions().size() <= 24
                && dialog.common().body().stream().allMatch(PlainMessage.class::isInstance)
                && dialog.common().inputs().stream().allMatch(input -> input.control() instanceof TextInput text
                        && text.multiline().isEmpty() && text.maxLength() <= 128)
                && dialog.actions().stream().allMatch(RealmDialogScreen::supportedAction)
                && dialog.exitAction().map(RealmDialogScreen::supportedAction).orElse(true);
    }

    /** Preserve list navigation within the same overlay, not on unrelated new dialogs. */
    public RealmDialogScreen follow(MultiActionDialog next, DialogConnectionAccess access) {
        var screen = new RealmDialogScreen(next, previous, access);
        if (next.common().title().equals(dialog.common().title())) screen.activeTab = activeTab;
        return screen;
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents translated ? translated.getKey() : "";
    }

    private static Tab bodyTab(Component text) {
        String key = key(text);
        if (key.startsWith(CITIZEN_KEY + "family.")) return Tab.FAMILY;
        if (key.startsWith(CITIZEN_KEY + "possessions.")) return Tab.POSSESSIONS;
        if (!key.startsWith(SETTLEMENT_KEY)) return Tab.OVERVIEW;
        return switch (key.substring(SETTLEMENT_KEY.length())) {
            case "population", "placement_status", "waiting_hint" -> Tab.RESIDENTS;
            case "polity_summary", "roster_page", "member_capital", "member_dependent" -> Tab.SETTLEMENTS;
            default -> Tab.OVERVIEW;
        };
    }

    private static Tab actionTab(ActionButton action) {
        String key = key(action.button().label());
        if (key.equals(SETTLEMENT_KEY + "roster_previous") || key.equals(SETTLEMENT_KEY + "roster_next")) {
            return Tab.SETTLEMENTS;
        }
        if (key.startsWith(SETTLEMENT_KEY)) return Tab.MANAGEMENT;
        return Tab.OVERVIEW;
    }

    private List<Tab> availableTabs() {
        String key = key(getTitle());
        if (key.equals(SETTLEMENT_KEY + "capital_title") || key.equals(SETTLEMENT_KEY + "dependent_title")) {
            return List.of(Tab.OVERVIEW, Tab.RESIDENTS, Tab.SETTLEMENTS, Tab.MANAGEMENT);
        }
        if (!key.startsWith(CITIZEN_KEY)) return List.of(Tab.OVERVIEW);
        var available = new ArrayList<Tab>();
        available.add(Tab.OVERVIEW);
        for (var section : List.of(Tab.FAMILY, Tab.POSSESSIONS)) {
            if (dialog.common().body().stream().map(PlainMessage.class::cast)
                    .anyMatch(body -> bodyTab(body.contents()) == section)) available.add(section);
        }
        return available;
    }

    private void select(Tab next) {
        if (activeTab == next) return;
        activeTab = next;
        scroll = 0;
        clearWidgets();
        init();
    }

    private static boolean supportedAction(ActionButton button) {
        var action = button.action().orElse(null);
        return action == null || action instanceof CommandTemplate
                || action instanceof StaticAction fixed && fixed.value() instanceof ClickEvent.RunCommand command
                        && command.command().startsWith("/realm ");
    }

    @Override protected void init() {
        var theme = RealmUiThemes.DEFAULT;
        fields.forEach((key, box) -> drafts.put(key, box.getValue()));
        lines.clear();
        tabs.clear();
        tooltips.clear();
        inputLabels.clear();
        controls.clear();
        fields.clear();
        panelWidth = Math.max(1, Math.min(PANEL_WIDTH, width - MARGIN * 2));
        panelX = (width - panelWidth) / 2;
        int pad = theme.metrics().panelPadding();
        int buttonHeight = theme.metrics().actionHeight();
        int gap = theme.metrics().gap();
        contentX = panelX + pad;
        contentWidth = Math.max(1, panelWidth - 2 * pad);
        var sections = availableTabs();
        if (!sections.contains(activeTab)) activeTab = sections.getFirst();
        boolean tabbed = sections.size() > 1;
        int row = 0;
        for (var body : dialog.common().body()) {
            var text = ((PlainMessage) body).contents();
            if (!tabbed || bodyTab(text) == activeTab) row = addText(text, row) + LABEL_GAP;
        }
        for (var input : dialog.common().inputs()) {
            if (tabbed && activeTab != Tab.MANAGEMENT) break;
            var text = (TextInput) input.control();
            if (text.labelVisible()) row = addText(text.label(), row) + LABEL_GAP;
            var box = addWidget(new EditBox(font, contentX + 4, 0, Math.max(1, contentWidth - 8), buttonHeight, text.label()));
            box.setBordered(false);
            box.setMaxLength(text.maxLength());
            box.setValue(drafts.getOrDefault(input.key(), text.initial()));
            inputLabels.put(box, text.label());
            box.setTextColor(theme.text());
            fields.put(input.key(), box);
            controls.add(new Control(box, row));
            row += buttonHeight + gap;
        }
        var actions = dialog.actions();
        var exit = dialog.exitAction();
        int bodyActions = actions.size();
        if (exit.isEmpty() && !actions.isEmpty()) {
            var last = actions.getLast();
            if (last.action().isEmpty()
                    && last.button().label().getContents() instanceof TranslatableContents label
                    && label.getKey().equals("gui.done")) {
                exit = java.util.Optional.of(last);
                bodyActions--;
            }
        }
        for (int i = 0; i < bodyActions; i++) {
            var action = actions.get(i);
            if (tabbed && actionTab(action) != activeTab) continue;
            controls.add(new Control(button(action, 0, buttonHeight), row));
            row += buttonHeight + gap;
        }
        int titleHeight = font.lineHeight + pad + gap;
        int heading = titleHeight + (tabbed ? buttonHeight + gap : 0);
        int footer = buttonHeight + 2 * pad;
        int desiredHeight = tabbed ? TABBED_HEIGHT : heading + row + footer;
        panelHeight = Math.max(1, Math.min(height - 2 * MARGIN, desiredHeight));
        panelY = (height - panelHeight) / 2;
        contentTop = panelY + heading;
        contentBottom = Math.max(contentTop, panelY + panelHeight - footer);
        scrollLimit = Math.max(0, row - (contentBottom - contentTop));
        scroll = Math.clamp(scroll, 0, scrollLimit);
        if (tabbed) {
            int tabY = panelY + titleHeight;
            for (int i = 0; i < sections.size(); i++) {
                Tab tab = sections.get(i);
                int start = contentWidth * i / sections.size();
                int end = contentWidth * (i + 1) / sections.size();
                var control = addWidget(Button.builder(tab.title(), ignored -> select(tab))
                        .bounds(contentX + start, tabY, Math.max(1, end - start - gap), buttonHeight).build());
                tabs.add(new TabButton(tab, control));
                tooltips.put(control, List.of(tab.help()));
            }
        }
        close = exit.map(action -> button(action, contentBottom + pad, buttonHeight))
                .orElseGet(() -> addWidget(Button.builder(Component.translatable("gui.done"), ignored -> onClose())
                        .bounds(contentX, contentBottom + pad, contentWidth, buttonHeight).build()));
        placeControls();
    }

    private int addText(Component component, int offset) {
        for (var line : font.split(component, contentWidth)) {
            lines.add(new Line(line, offset));
            offset += font.lineHeight + 2;
        }
        return offset;
    }

    private Button button(ActionButton button, int y, int height) {
        var widget = addWidget(Button.builder(button.button().label(), ignored -> submit(button))
                .bounds(contentX, y, contentWidth, height).build());
        var label = button.button().label();
        String key = key(label);
        var tip = button.button().tooltip().orElseGet(() -> switch (key) {
            case SETTLEMENT_KEY + "save_settlement_name", SETTLEMENT_KEY + "save_state_name" ->
                    Component.translatable(TAB_KEY + "rename_help");
            case SETTLEMENT_KEY + "pickup" -> Component.translatable(TAB_KEY + "pickup_help");
            default -> label;
        });
        tooltips.put(widget, List.of(tip));
        return widget;
    }

    private void submit(ActionButton action) {
        var values = new LinkedHashMap<String, Action.ValueGetter>();
        fields.forEach((key, edit) -> values.put(key, Action.ValueGetter.of(edit.getValue())));
        var click = action.action().flatMap(value -> value.createAction(values)).orElse(null);
        if (click instanceof ClickEvent.RunCommand command && command.command().startsWith("/realm ")) {
            boolean page = actionTab(action) == Tab.SETTLEMENTS;
            connection.runCommand(command.command().substring(1), page ? this : previous);
        } else if (click == null) {
            onClose();
        }
    }

    private void placeControls() {
        for (var control : controls) {
            var widget = control.widget();
            int y = contentTop + control.offset() - scroll;
            widget.setY(y);
            widget.visible = y >= contentTop && y + widget.getHeight() <= contentBottom;
            if (!widget.visible && widget.isFocused()) setFocused(null);
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (scrollLimit == 0 || !Double.isFinite(vertical)) return super.mouseScrolled(x, y, horizontal, vertical);
        scrollBy(-(int) Math.round(Math.clamp(vertical, -10, 10) * SCROLL_UNIT));
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (scrollLimit != 0 && (event.key() == InputConstants.KEY_PAGEUP || event.key() == InputConstants.KEY_PAGEDOWN)) {
            int page = Math.max(SCROLL_UNIT, contentBottom - contentTop - font.lineHeight);
            scrollBy(event.key() == InputConstants.KEY_PAGEUP ? -page : page);
            return true;
        }
        return super.keyPressed(event);
    }

    private void scrollBy(int amount) {
        scroll = Math.clamp(scroll + amount, 0, scrollLimit);
        placeControls();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        var theme = RealmUiThemes.DEFAULT;
        painter.panel(graphics, panelX, panelY, panelWidth, panelHeight);
        painter.textLine(graphics, getTitle(), contentX, panelY + theme.metrics().panelPadding(), contentWidth, theme.accent());
        for (var tab : tabs) {
            paintButton(graphics, tab.button(), mouseX, mouseY, tab.tab() == activeTab);
        }
        if (contentBottom > contentTop) {
            graphics.enableScissor(contentX, contentTop, contentX + contentWidth, contentBottom);
            try {
                for (var line : lines) {
                    int y = contentTop + line.offset() - scroll;
                    if (y + font.lineHeight > contentTop && y < contentBottom) {
                        painter.measuredLine(graphics, line.text(), contentX, y, theme.text());
                    }
                }
                for (var item : controls) {
                    if (!item.widget().visible) continue;
                    if (item.widget() instanceof Button button) {
                        paintButton(graphics, button, mouseX, mouseY, false);
                    } else if (item.widget() instanceof EditBox edit) {
                        painter.control(graphics, Component.empty(), contentX, edit.getY(), contentWidth,
                                edit.getHeight(), edit.isFocused());
                        int top = edit.getY();
                        edit.setY(top + Math.max(0, (edit.getHeight() - font.lineHeight) / 2));
                        try {
                            edit.extractRenderState(graphics, mouseX, mouseY, partialTick);
                        } finally {
                            edit.setY(top);
                        }
                    }
                }
            } finally {
                graphics.disableScissor();
            }
        }
        paintButton(graphics, close, mouseX, mouseY, false);
        tooltips.forEach((button, lines) -> {
            if (button.visible && button.isMouseOver(mouseX, mouseY)) painter.tooltip(graphics, lines, mouseX, mouseY);
        });
        inputLabels.forEach((box, label) -> {
            if (box.visible && !box.isFocused() && box.isMouseOver(mouseX, mouseY)) {
                painter.tooltip(graphics, List.of(label), mouseX, mouseY);
            }
        });
        if (scrollLimit > 0) {
            int track = contentBottom - contentTop;
            int x = contentX + contentWidth + 2;
            if (track > 0) {
                int thumb = Math.clamp(track * track / (track + scrollLimit), 1, track);
                int y = contentTop + (track - thumb) * scroll / scrollLimit;
                graphics.fill(x, y, x + 2, y + thumb, theme.accent());
            }
        }
    }

    private void paintButton(GuiGraphicsExtractor graphics, Button button, int mouseX, int mouseY, boolean selected) {
        var state = selected || button.isFocused() ? UiButtonState.FOCUSED
                : button.isMouseOver(mouseX, mouseY) ? UiButtonState.HOVERED : UiButtonState.NORMAL;
        painter.styledControl(graphics, button.getMessage(), button.getX(), button.getY(),
                button.getWidth(), button.getHeight(), RealmUiThemes.DEFAULT.buttons().style(state));
    }

    @Override public boolean isPauseScreen() { return dialog.common().pause(); }
    @Override public void onClose() { minecraft.gui.setScreen(previous); }
    public Screen previousScreen() { return previous; }
}
