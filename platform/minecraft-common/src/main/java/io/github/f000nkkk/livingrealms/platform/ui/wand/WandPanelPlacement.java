package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandPanelLayout.Panel;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Screen-confined form placement. Moving the panel never changes the coordinate editor or its history. */
public final class WandPanelPlacement {
    private record Position(int x, int y) {}
    private record Drag(Option<Position> original, double offsetX, double offsetY, int width, int height) {}

    private Option<Position> preferred = none();
    private Option<Drag> drag = none();
    private Panel previous;
    private Option<Panel> translated = none();

    public static boolean titleAt(Panel panel, double x, double y) {
        return panel.form().isSomeAnd(form -> form.title().contains(x - panel.contentX(), y - panel.contentY()));
    }

    /** Keep the same immutable panel identity while neither its base layout nor its origin changes. */
    public Option<Panel> resolve(Option<Panel> base, int width, int height) {
        if (!(base instanceof Some<Panel>(var panel)) || panel.form().isNone()
                || !(preferred instanceof Some<Position>(var position))) {
            return base;
        }
        int x = Math.clamp(position.x(), 0, Math.max(0, width - panel.width()));
        int y = Math.clamp(position.y(), 0, Math.max(0, height - panel.height()));
        if (x == panel.x() && y == panel.y()) {
            return base;
        }
        if (previous == panel && translated.isSomeAnd(value -> value.x() == x && value.y() == y)) {
            return translated;
        }
        int dx = x - panel.x();
        int dy = y - panel.y();
        translated = some(new Panel(x, y, panel.width(), panel.height(), panel.contentX() + dx,
                panel.contentY() + dy, panel.contentWidth(), panel.lineHeight(), panel.headerHeight(),
                panel.innerHeight(), panel.summaryRows(), panel.actionY() + dy, panel.actionHeight(),
                panel.actionWidth(), panel.indicatorWidth(), panel.form()));
        previous = panel;
        return translated;
    }

    public boolean begin(Panel panel, double x, double y) {
        if (drag.isSome() || !titleAt(panel, x, y)) {
            return false;
        }
        drag = some(new Drag(preferred, x - panel.x(), y - panel.y(), panel.width(), panel.height()));
        return true;
    }

    public boolean dragging() {
        return drag.isSome();
    }

    /** A pointer outside the window is legal during capture; the panel itself remains fully visible. */
    public boolean move(double x, double y, int width, int height) {
        if (!(drag instanceof Some<Drag>(var active)) || !Double.isFinite(x) || !Double.isFinite(y)
                || width < active.width() || height < active.height()) {
            return false;
        }
        int nextX = (int) Math.round(Math.clamp(x - active.offsetX(), 0, width - active.width()));
        int nextY = (int) Math.round(Math.clamp(y - active.offsetY(), 0, height - active.height()));
        if (!preferred.isSomeAnd(value -> value.x() == nextX && value.y() == nextY)) {
            preferred = some(new Position(nextX, nextY));
        }
        return true;
    }

    public boolean end(boolean commit) {
        if (!(drag instanceof Some<Drag>(var active))) {
            return false;
        }
        if (!commit) {
            preferred = active.original();
        }
        drag = none();
        return true;
    }

    public void reset() {
        preferred = none();
        drag = none();
        previous = null;
        translated = none();
    }
}
