package io.github.f000nkkk.livingrealms.platform.ui.layout;

/** Client-thread cache; unchanged primitive inputs reuse the exact same immutable layout. */
public final class UiPeripheralHudLayoutCache {

    private int width;
    private int height;
    private int lineHeight = 1;
    private int settingsRows;
    private int contextRows;
    private int hintRows;
    private int rightInset;
    private UiPeripheralHudLayout.Layout layout = UiPeripheralHudLayout.calculate(0, 0, 1, 0, 0, 0, 0);

    public UiPeripheralHudLayout.Layout resolve(int width, int height, int lineHeight,
            int settingsRows, int contextRows, int hintRows, int rightInset) {
        if (this.width == width && this.height == height && this.lineHeight == lineHeight
                && this.settingsRows == settingsRows && this.contextRows == contextRows
                && this.hintRows == hintRows && this.rightInset == rightInset) {
            return layout;
        }
        var next = UiPeripheralHudLayout.calculate(width, height, lineHeight,
                settingsRows, contextRows, hintRows, rightInset);
        this.width = width;
        this.height = height;
        this.lineHeight = lineHeight;
        this.settingsRows = settingsRows;
        this.contextRows = contextRows;
        this.hintRows = hintRows;
        this.rightInset = rightInset;
        layout = next;
        return next;
    }
}
