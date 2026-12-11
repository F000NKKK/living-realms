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
    private static final int MARGIN = 9;
    private static final int SCROLL_UNIT = 30;
    private static final int LABEL_GAP = 3;

    private record Line(FormattedCharSequence text, int offset) {}
    private record Control(AbstractWidget widget, int offset) {}

    private final MultiActionDialog dialog;
    private final Screen previous;
    private final DialogConnectionAccess connection;
    private final List<Line> lines = new ArrayList<>();
    private final List<Control> controls = new ArrayList<>();
    private final Map<String, EditBox> fields = new LinkedHashMap<>();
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

    private static boolean supportedAction(ActionButton button) {
        var action = button.action().orElse(null);
        return action == null || action instanceof CommandTemplate
                || action instanceof StaticAction fixed && fixed.value() instanceof ClickEvent.RunCommand command
                        && command.command().startsWith("/realm ");
    }

    @Override protected void init() {
        var theme = RealmUiThemes.DEFAULT;
        var lastValues = new LinkedHashMap<String, String>();
        fields.forEach((key, box) -> lastValues.put(key, box.getValue()));
        lines.clear();
        controls.clear();
        fields.clear();
        panelWidth = Math.max(1, Math.min(PANEL_WIDTH, width - MARGIN * 2));
        panelX = (width - panelWidth) / 2;
        int pad = theme.metrics().panelPadding();
        int buttonHeight = theme.metrics().actionHeight();
        int gap = theme.metrics().gap();
        contentX = panelX + pad;
        contentWidth = Math.max(1, panelWidth - 2 * pad);
        int row = 0;
        for (var body : dialog.common().body()) {
            row = addText(((PlainMessage) body).contents(), row) + LABEL_GAP;
        }
        for (var input : dialog.common().inputs()) {
            var text = (TextInput) input.control();
            if (text.labelVisible()) row = addText(text.label(), row) + LABEL_GAP;
            var box = addWidget(new EditBox(font, contentX + 4, 0, Math.max(1, contentWidth - 8), buttonHeight, text.label()));
            box.setBordered(false);
            box.setMaxLength(text.maxLength());
            box.setValue(lastValues.getOrDefault(input.key(), text.initial()));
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
            controls.add(new Control(button(actions.get(i), 0, buttonHeight), row));
            row += buttonHeight + gap;
        }
        int heading = font.lineHeight + pad + gap;
        int footer = buttonHeight + 2 * pad;
        panelHeight = Math.max(1, Math.min(height - 2 * MARGIN, heading + row + footer));
        panelY = (height - panelHeight) / 2;
        contentTop = panelY + heading;
        contentBottom = Math.max(contentTop, panelY + panelHeight - footer);
        scrollLimit = Math.max(0, row - (contentBottom - contentTop));
        scroll = Math.clamp(scroll, 0, scrollLimit);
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
        return addWidget(Button.builder(button.button().label(), ignored -> submit(button))
                .bounds(contentX, y, contentWidth, height).build());
    }

    private void submit(ActionButton action) {
        var values = new LinkedHashMap<String, Action.ValueGetter>();
        fields.forEach((key, edit) -> values.put(key, Action.ValueGetter.of(edit.getValue())));
        var click = action.action().flatMap(value -> value.createAction(values)).orElse(null);
        if (click instanceof ClickEvent.RunCommand command && command.command().startsWith("/realm ")) {
            connection.runCommand(command.command().substring(1), previous);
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
                        paintButton(graphics, button, mouseX, mouseY);
                    } else if (item.widget() instanceof EditBox edit) {
                        painter.control(graphics, Component.empty(), contentX, edit.getY(), contentWidth,
                                edit.getHeight(), edit.isFocused());
                        edit.extractRenderState(graphics, mouseX, mouseY, partialTick);
                    }
                }
            } finally {
                graphics.disableScissor();
            }
        }
        paintButton(graphics, close, mouseX, mouseY);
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

    private void paintButton(GuiGraphicsExtractor graphics, Button button, int mouseX, int mouseY) {
        var state = button.isFocused() ? UiButtonState.FOCUSED
                : button.isMouseOver(mouseX, mouseY) ? UiButtonState.HOVERED : UiButtonState.NORMAL;
        painter.styledControl(graphics, button.getMessage(), button.getX(), button.getY(),
                button.getWidth(), button.getHeight(), RealmUiThemes.DEFAULT.buttons().style(state));
    }

    @Override public boolean isPauseScreen() { return dialog.common().pause(); }
    @Override public void onClose() { minecraft.gui.setScreen(previous); }
    public Screen previousScreen() { return previous; }
}
