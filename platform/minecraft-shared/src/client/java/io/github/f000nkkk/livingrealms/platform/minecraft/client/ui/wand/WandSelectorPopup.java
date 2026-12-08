package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandSelectorChoices.Kind;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiDropdown;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** One ticket-bound, exclusively focused selector over the advanced menu. */
final class WandSelectorPopup {
    private static final String KEY = "gui.livingrealms.realm.";
    private final UUID ticket;
    private final Kind kind;
    private final UiDropdown<WandUiAction> dropdown;
    private boolean painted;

    WandSelectorPopup(UUID ticket, Kind kind, UiDropdown<WandUiAction> dropdown) {
        this.ticket = ticket;
        this.kind = kind;
        this.dropdown = dropdown;
        dropdown.input().moveFocus(true);
    }

    UUID ticket() {
        return ticket;
    }

    void paint(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, WandClientUi ui, int x, int y) {
        var d = dropdown;
        var theme = ui.theme();
        painter.popupPanel(graphics, d.x(), d.y(), d.width(), d.height());
        var title = Component.translatable(KEY + switch (kind) {
            case MODE -> "selector_mode";
            case TYPE -> "selector_type";
            case LAYER -> "selector_layer";
        });
        painter.textLine(graphics, title, d.contentX(), d.contentY(), d.actionWidth(), theme.accent());
        d.input().movePointer(d.relativeX(x), d.relativeY(y));
        painter.actionGrid(graphics, d.input(), d.contentX(), d.actionY(), d.actionWidth(), d.actionHeight(),
                WandUiText::action);
        painter.scrollIndicator(graphics, d.x() + d.width() - (d.contentX() - d.x()) - d.indicatorWidth(),
                d.actionY(), d.indicatorWidth(), d.input());
        painted = true;
    }

    boolean contains(double x, double y) {
        return dropdown.contains(x, y);
    }

    void press(MouseButtonEvent event) {
        if (!painted || event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return;
        }
        var d = dropdown;
        if (d.scrollbar(event.x(), event.y())) {
            d.input().pressScrollbar(d.relativeY(event.y()));
        } else {
            d.input().press(d.relativeX(event.x()), d.relativeY(event.y()));
        }
    }

    Option<WandUiAction> release(MouseButtonEvent event) {
        if (!painted || event.button() != InputConstants.MOUSE_BUTTON_LEFT || dropdown.input().releaseScrollbar()) {
            return none();
        }
        return dropdown.input().release(dropdown.relativeX(event.x()), dropdown.relativeY(event.y()));
    }

    void drag(MouseButtonEvent event) {
        if (painted && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dropdown.input().dragScrollbar(dropdown.relativeY(event.y()));
        }
    }

    void scroll(double delta) {
        if (painted && Double.isFinite(delta) && delta != 0) {
            int row = dropdown.input().layout().cell(0, 0).height();
            dropdown.input().scrollBy((int) Math.copySign(Math.ceil(Math.abs(delta) * row), -delta));
        }
    }

    Option<WandUiAction> key(KeyEvent event, boolean repeat) {
        if (!painted) {
            return none();
        }
        if (event.key() == InputConstants.KEY_UP || event.key() == InputConstants.KEY_DOWN) {
            dropdown.input().moveFocus(event.key() == InputConstants.KEY_DOWN);
        } else if (event.isCycleFocus() && !repeat) {
            dropdown.input().moveFocus(!event.hasShiftDown());
        } else if (!repeat && (event.isConfirmation() || event.key() == InputConstants.KEY_SPACE)) {
            return dropdown.input().activateFocus();
        }
        return none();
    }
}
