package org.m1132print;

import android.graphics.Bitmap;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * One printable document made of several files, in the order the user picked them.
 *
 * Pages are not copied: the order is a list of references into the child sources, so moving or deleting a
 * page is cheap. The composite owns the children and closes them together; a child's cache file is deleted
 * by its own close().
 */
final class CompositeDocumentSource implements PageSource, ImagePages {
    private final List<PageSource> sources;
    private PageOrder order;
    private final int[] originalCounts;
    private PageLayout layout = PageLayout.DEFAULT;
    private boolean edited;
    private PageSource openSource;
    private boolean closed;

    CompositeDocumentSource(List<PageSource> sources) {
        if (sources == null || sources.isEmpty()) throw new IllegalArgumentException(AppText.t("Нет документов",
                "No documents"));
        this.sources = new ArrayList<>(sources);
        originalCounts = new int[sources.size()];
        List<PageOrder.Entry> entries = new ArrayList<>();
        for (int s = 0; s < this.sources.size(); s++) {
            int pages = this.sources.get(s).pageCount();
            originalCounts[s] = pages;
            if (pages < 1) throw new IllegalArgumentException(AppText.t("Документ без страниц",
                    "Document has no pages"));
            for (int p = 0; p < pages; p++) entries.add(new PageOrder.Entry(s, p));
        }
        this.order = new PageOrder(entries);
    }

    int sourceCount() {
        return sources.size();
    }

    @Override
    public synchronized void requireComplete() {
        for (int i = 0; i < sources.size(); i++) {
            PageSource child = sources.get(i);
            child.requireComplete();
            // Edited page references cannot be remapped safely after reflow.
            if (child.pageCount() != originalCounts[i]) {
                throw new IllegalArgumentException(AppText.t("Изменилось число страниц в наборе. "
                        + "Верните прежние поля или откройте файлы по отдельности.",
                        "The page count in the selection changed. "
                        + "Restore the previous margins or open the files separately."));
            }
        }
    }

    @Override
    public synchronized int pageCount() {
        return order.size();
    }

    @Override
    public synchronized void beginPage(int index) throws IOException {
        PageOrder.Entry entry = order.get(index);
        openSource = sources.get(entry.source());
        openSource.beginPage(entry.page());
    }

    @Override
    public synchronized void drawBand(Bitmap band, int y0) {
        if (openSource == null) return;
        openSource.drawBand(band, y0);
    }

    @Override
    public synchronized void endPage() {
        if (openSource != null) {
            openSource.endPage();
            openSource = null;
        }
    }

    @Override
    public synchronized Bitmap preview(int index, int maxSide) throws IOException {
        PageOrder.Entry entry = order.get(index);
        return sources.get(entry.source()).preview(entry.page(), maxSide);
    }

    /** Applies the page setup to every child; the layout is shared by all files in the composite. */
    @Override
    public synchronized void applyLayout(PageLayout newLayout) {
        if (newLayout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа",
                "Page settings are not set"));
        int[] before = new int[sources.size()];
        for (int i = 0; i < sources.size(); i++) before[i] = sources.get(i).pageCount();
        try {
            for (PageSource s : sources) {
                s.applyLayout(newLayout);
            }
        } catch (RuntimeException failure) {
            restoreLayout(layout, before);
            throw failure;
        }
        int[] after = new int[sources.size()];
        boolean changed = false;
        for (int i = 0; i < sources.size(); i++) {
            after[i] = sources.get(i).pageCount();
            changed |= after[i] != before[i];
        }
        if (changed && edited) {
            restoreLayout(layout, before);
            throw new IllegalArgumentException(AppText.t("Нельзя изменить поля: в составном документе перемещены или "
                    + "удалены страницы. Верните прежние поля или откройте файлы по отдельности.",
                    "Cannot change margins: pages in the combined document were moved or removed. "
                    + "Restore the previous margins or open the files separately."));
        }
        if (changed) {
            List<PageOrder.Entry> entries = new ArrayList<>();
            for (int s = 0; s < after.length; s++) {
                if (after[s] < 1) {
                    restoreLayout(layout, before);
                    throw new IllegalArgumentException(AppText.t("Документ без страниц",
                            "Document has no pages"));
                }
                for (int p = 0; p < after[s]; p++) entries.add(new PageOrder.Entry(s, p));
            }
            order = new PageOrder(entries);
            System.arraycopy(after, 0, originalCounts, 0, after.length);
        }
        layout = newLayout;
    }

    private void restoreLayout(PageLayout previous, int[] counts) {
        for (PageSource s : sources) {
            try {
                s.applyLayout(previous);
            } catch (RuntimeException ignored) {
                // keep trying other children; consistency is checked below
            }
        }
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).pageCount() != counts[i]) {
                throw new IllegalStateException(AppText.t("Не удалось вернуть прежние параметры листа",
                        "Could not restore the previous page settings"));
            }
        }
    }

    /** Moves the page at {@code from} to {@code to} before printing. */
    synchronized void movePage(int from, int to) {
        order.move(from, to);
        edited = true;
    }

    /** Removes the page at {@code index}; the last remaining page cannot be removed. */
    synchronized void removePage(int index) {
        order.remove(index);
        edited = true;
    }

    /** Ordered image pages, or an empty list when any part is not a raster image. */
    @Override
    public synchronized List<ImageSource> imagePages() {
        List<ImageSource> images = new ArrayList<>();
        for (PageOrder.Entry entry : order.entries()) {
            PageSource source = sources.get(entry.source());
            if (!(source instanceof ImageSource)) return java.util.Collections.emptyList();
            images.add((ImageSource) source);
        }
        return images;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        endPage();
        for (PageSource s : sources) {
            try {
                s.close();
            } catch (Exception ignored) {
                // a discarded document must not block cleanup of the others
            }
        }
        sources.clear();
    }
}
