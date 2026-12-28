package org.m1132print;

/**
 * Page setup chosen by the user: how content is turned and scaled inside the printable area, plus extra
 * margins that make the printable area smaller.
 *
 * Everything here belongs to the document presentation, not to the print job: {@link DocumentHolder} keeps
 * one layout and applies it to the page source, so the preview and the printed raster cannot diverge.
 *
 * Orientation rotates the content on the sheet, it does not rotate the sheet itself: the confirmed profile is
 * A4 portrait and changing the sheet size or the driver arguments needs a hardware check. Margins only add to
 * the hardware unprintable area, they never print closer to the paper edge than the profile allows.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class PageLayout {
    enum Fit {
        FIT,
        FILL,
        ACTUAL;

        String displayName() {
            switch (this) {
                case FILL:
                    return AppText.t("Заполнить", "Fill");
                case ACTUAL:
                    return AppText.t("Оригинал", "Original");
                default:
                    return AppText.t("Вписать", "Fit");
            }
        }
    }

    enum Orientation {
        AUTO,
        PORTRAIT,
        LANDSCAPE;

        String displayName() {
            switch (this) {
                case PORTRAIT:
                    return AppText.t("Книжная", "Portrait");
                case LANDSCAPE:
                    return AppText.t("Альбомная", "Landscape");
                default:
                    return AppText.t("Авто", "Auto");
            }
        }
    }

    static final int MIN_MARGIN_MM = 0;
    static final int MAX_MARGIN_MM = 25;

    static final PageLayout DEFAULT = new PageLayout(Fit.FIT, Orientation.AUTO, MIN_MARGIN_MM);

    private final Fit fit;
    private final Orientation orientation;
    private final int marginMm;

    PageLayout(Fit fit, Orientation orientation, int marginMm) {
        if (fit == null) {
            throw new IllegalArgumentException(AppText.t("Не задан масштаб листа",
                    "Page fit is not set"));
        }
        if (orientation == null) {
            throw new IllegalArgumentException(AppText.t("Не задана ориентация листа",
                    "Page orientation is not set"));
        }
        if (marginMm < MIN_MARGIN_MM || marginMm > MAX_MARGIN_MM) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Поля должны быть %d..%d мм, получено %d",
                    "Margins must be %d..%d mm, got %d",
                    MIN_MARGIN_MM, MAX_MARGIN_MM, marginMm));
        }
        this.fit = fit;
        this.orientation = orientation;
        this.marginMm = marginMm;
    }

    Fit fit() {
        return fit;
    }

    Orientation orientation() {
        return orientation;
    }

    int marginMm() {
        return marginMm;
    }

    /**
     * Printable area after the user margins, derived from the profile geometry.
     *
     * @throws IllegalArgumentException when the margins leave no room to print
     */
    PageGeometry geometry(PageGeometry base) {
        if (base == null) {
            throw new IllegalArgumentException(AppText.t("Не задана геометрия листа",
                    "Page geometry is not set"));
        }
        int m = base.mm(marginMm);
        if (m == 0) return base;
        try {
            return base.inset(m, m, m, m);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Поля %d мм не оставляют места для печати",
                    "Margins of %d mm leave no room to print", marginMm), e);
        }
    }

    /**
     * True when content of this size is turned 90 degrees to sit better on the printable area.
     *
     * AUTO turns landscape content on a portrait sheet (and the reverse), PORTRAIT keeps it upright and
     * LANDSCAPE turns portrait content; content that already has the requested orientation is not turned.
     */
    boolean rotated(float contentWidth, float contentHeight, PageGeometry geometry) {
        if (contentWidth <= 0 || contentHeight <= 0) {
            throw new IllegalArgumentException(AppText.t("Пустое содержимое", "Empty content"));
        }
        switch (orientation) {
            case PORTRAIT:
                return false;
            case LANDSCAPE:
                return contentWidth <= contentHeight;
            default:
                boolean contentLandscape = contentWidth > contentHeight;
                boolean boxLandscape = geometry.printableWidth() > geometry.printableHeight();
                return contentLandscape != boxLandscape;
        }
    }

    /**
     * Placement of one page or image inside the printable area.
     *
     * @param naturalScale source units to raster pixels at the sheet resolution (1 for images, dpi/72 for PDF)
     */
    Placement place(float contentWidth, float contentHeight, PageGeometry geometry, float naturalScale) {
        boolean turn = rotated(contentWidth, contentHeight, geometry);
        return Placement.place(contentWidth, contentHeight, geometry.printableWidth(),
                geometry.printableHeight(), turn, fit, naturalScale);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PageLayout)) return false;
        PageLayout other = (PageLayout) o;
        return fit == other.fit && orientation == other.orientation && marginMm == other.marginMm;
    }

    @Override
    public int hashCode() {
        return (fit.hashCode() * 31 + orientation.hashCode()) * 31 + marginMm;
    }

    @Override
    public String toString() {
        return fit.displayName() + ", " + orientation.displayName()
                + AppText.fmt(", поля %d мм", ", margins %d mm", marginMm);
    }
}
