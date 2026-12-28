package org.m1132print;

/**
 * Process-wide owner of the open document.
 *
 * The document outlives the activity: rotating the screen, recreating the activity or printing twice does
 * not reopen the file. Replacement is refused while a job uses the document, because the engine renders
 * bands from it until the job finishes.
 */
final class DocumentHolder {
    private PageSource source;
    private DocumentMetadata metadata;
    private boolean busy;
    private long revision;
    private boolean layoutValid = true;

    synchronized long revision() {
        return revision;
    }

    synchronized boolean reserve(PageSource expected, long previewRevision) {
        if (busy || !layoutValid || expected == null || printable() != expected || revision != previewRevision)
            return false;
        busy = true;
        return true;
    }

    synchronized boolean setLayout(PageLayout newLayout, long expectedRevision) {
        return revision == expectedRevision && setLayout(newLayout);
    }
    private int perSheet = 1;
    private ImageSheetSource sheets;
    private boolean nupPossible;
    private PageLayout layout = PageLayout.DEFAULT;

    synchronized PageSource source() {
        return source;
    }

    synchronized PageLayout layout() {
        return layout;
    }

    /**
     * Applies a page setup to the open document. Refused while a job renders the document, because the
     * source re-flows its pages (text, CSV) and must not change under the running job.
     *
     * @return false when the change was refused because a job is running
     */
    synchronized boolean setLayout(PageLayout newLayout) {
        if (newLayout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа",
                "Page settings are not set"));
        if (busy) return false;
        if (layoutValid && newLayout.equals(layout)) return true;
        revision++;
        // A composite may have reflowed only some children when a later child throws.
        layoutValid = false;
        if (source != null) source.applyLayout(newLayout);
        if (sheets != null) sheets.applyLayout(newLayout);
        layout = newLayout;
        layoutValid = true;
        return true;
    }

    synchronized DocumentMetadata metadata() {
        return metadata;
    }

    synchronized boolean isEmpty() {
        return source == null;
    }

    synchronized int pageCount() {
        return source == null ? 0 : source.pageCount();
    }

    /** Pages that will actually be printed: sheets when N-up is active, otherwise document pages. */
    synchronized int printablePageCount() {
        PageSource printable = printable();
        return printable == null ? 0 : printable.pageCount();
    }

    /** The source the preview and the job must use: N-up sheets when active, otherwise the document. */
    synchronized PageSource printable() {
        if (!layoutValid) return null;
        return sheets != null ? sheets : source;
    }

    synchronized int perSheet() {
        return sheets == null ? 1 : perSheet;
    }

    /** True when every page is a raster image, so N-up can be applied. */
    synchronized boolean canNUp() {
        return nupPossible;
    }

    /**
     * Selects 1, 2, 4 or 9 pages per sheet. Ignored (and reported as false) when the document is not made of
     * images only; N-up of PDF pages needs a separate raster pass and is not implemented.
     */
    synchronized boolean setNUp(int pagesPerSheet) {
        if (!NUpLayout.isSupported(pagesPerSheet)) {
            throw new IllegalArgumentException(AppText.t("N-up поддерживает 1, 2, 4 или 9 страниц",
                    "N-up supports 1, 2, 4 or 9 pages"));
        }
        if (busy) return false;
        if (pagesPerSheet > 1 && !canNUp()) return false;
        revision++;
        perSheet = pagesPerSheet;
        rebuildSheets();
        return true;
    }

    /** Rebuilds the sheet view after pages were reordered or deleted. */
    synchronized void refreshSheets() {
        revision++;
        rebuildSheets();
    }

    private void rebuildSheets() {
        sheets = null;
        java.util.List<ImageSource> images = source instanceof ImagePages
                ? ((ImagePages) source).imagePages() : java.util.Collections.<ImageSource>emptyList();
        nupPossible = !images.isEmpty();
        if (perSheet <= 1 || images.isEmpty()) return;
        sheets = new ImageSheetSource(images, perSheet, images.get(0).baseGeometry(), layout);
    }

    /**
     * Takes ownership of {@code s} and closes the previous document off the UI thread.
     *
     * @throws IllegalStateException while a print job is using the current document
     */
    void replace(PageSource s, DocumentMetadata metadata) {
        PageSource old;
        synchronized (this) {
            if (busy) throw new IllegalStateException(AppText.t("Документ используется активным заданием печати",
                    "The document is in use by an active print job"));
            if (s != null) s.applyLayout(layout);
            boolean imagesOnly = s instanceof ImagePages && !((ImagePages) s).imagePages().isEmpty();
            revision++;
            layoutValid = true;
            old = source;
            source = s;
            this.metadata = metadata;
            perSheet = 1;            // N-up is a per-document choice; a new document starts as 1-up
            sheets = null;
            nupPossible = imagesOnly;
        }
        closeAsync(old);
    }

    /** Closes and forgets the document. Refused while a job is running. */
    void clear() {
        PageSource old;
        synchronized (this) {
            if (busy) throw new IllegalStateException(AppText.t("Документ используется активным заданием печати",
                    "The document is in use by an active print job"));
            old = source;
            revision++;
            layoutValid = true;
            source = null;
            metadata = null;
            sheets = null;
            nupPossible = false;
            perSheet = 1;
        }
        closeAsync(old);
    }

    /** Marks the document as in use by a job; the job manager is the only caller. */
    void setBusy(boolean busy) {
        synchronized (this) {
            this.busy = busy;
        }
    }

    synchronized boolean isBusy() {
        return busy;
    }

    private static void closeAsync(final PageSource s) {
        if (s == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    s.close();
                } catch (Exception ignored) {
                    // the document is being discarded; a close failure has no recovery path
                }
            }
        }, "close-doc").start();
    }
}
