package org.m1132print;

import android.content.Context;
import java.util.List;

/** Exercise real process startup and document replacement without Android or a printer. */
public final class StartupLayoutTest {
    public static void main(String[] args) {
        check(PageLayout.DEFAULT);
        check(new PageLayout(PageLayout.Fit.FILL, PageLayout.Orientation.LANDSCAPE, 7));
        revisions();
        System.out.println("PASS first import uses saved layout after process restart");
    }

    private static void revisions() {
        DocumentHolder holder = new DocumentHolder();
        PageSource first = new PageSource(), second = new PageSource();
        holder.replace(first, null);
        long old = holder.revision();
        holder.replace(second, null);
        if (holder.reserve(second, old) || holder.reserve(first, holder.revision()))
            throw new AssertionError("stale preview or source accepted");
        long current = holder.revision();
        if (holder.setLayout(PageLayout.DEFAULT, old)) throw new AssertionError("late layout accepted");
        holder.refreshSheets();
        if (holder.reserve(second, current)) throw new AssertionError("stale edit accepted");
        current = holder.revision();
        holder.setLayout(new PageLayout(PageLayout.Fit.FILL, PageLayout.Orientation.AUTO, 3));
        if (holder.reserve(second, current)) throw new AssertionError("stale layout accepted");
        if (!holder.reserve(second, holder.revision()) || holder.reserve(second, holder.revision()))
            throw new AssertionError("reservation not exclusive");
        holder.setBusy(false);
        holder.clear();
        if (holder.reserve(second, holder.revision())) throw new AssertionError("closed source accepted");
        PageSource broken = new PageSource() {
            @Override void applyLayout(PageLayout value) {
                if (value.equals(PageLayout.DEFAULT)) throw new IllegalArgumentException("reflow failed");
            }
        };
        holder.replace(broken, null);
        try {
            holder.setLayout(PageLayout.DEFAULT);
            throw new AssertionError("layout failure ignored");
        } catch (IllegalArgumentException expected) {
            if (holder.reserve(broken, holder.revision())) throw new AssertionError("partial layout accepted");
        }
        if (!holder.setLayout(holder.layout()) || !holder.reserve(broken, holder.revision()))
            throw new AssertionError("could not restore the last valid layout");
        System.out.println("PASS stale document, edited pages, layout and duplicate reservation rejected");
    }

    private static void check(PageLayout saved) {
        PrintPreferences.saved = saved;
        PrintApp app = new PrintApp();
        app.onCreate();
        DocumentHolder holder = app.documents();
        PageSource source = new PageSource();
        holder.replace(source, null);
        if (!saved.equals(source.layout) || !saved.equals(holder.layout()) || holder.printable() != source)
            throw new AssertionError("Wrong initial layout: " + source.layout + ", expected " + saved);
        holder.setBusy(true);
        if (holder.setLayout(PageLayout.DEFAULT) || !saved.equals(source.layout))
            throw new AssertionError("Layout changed during printing");
    }
}

class PrintPreferences {
    enum LanguageMode { SYSTEM, RU, EN }
    static PageLayout saved;
    PrintPreferences(Context context) {}
    PageLayout layout() { return saved; }
    LanguageMode languageMode() { return LanguageMode.SYSTEM; }
    void saveLanguageMode(LanguageMode mode) {}
    static AppText.Language resolve(LanguageMode mode, java.util.Locale system) { return AppText.Language.RU; }
}
class PageSource {
    PageLayout layout;
    void applyLayout(PageLayout layout) { this.layout = layout; }
    int pageCount() { return 1; }
    void close() {}
}
class ImageSource { Object baseGeometry() { return null; } }
interface ImagePages { List<ImageSource> imagePages(); }
class ImageSheetSource extends PageSource {
    ImageSheetSource(List<ImageSource> images, int count, Object geometry, PageLayout layout) {}
}
class NUpLayout { static boolean isSupported(int n) { return n == 1; } }
class DocumentMetadata {}
class PrinterManager { PrinterManager(Context context) {} }
class PrinterStatusStore {}
class JobHistory { JobHistory(java.io.File file) {} }
class PrintJobManager {
    PrintJobManager(Context c, PrinterManager p, DocumentHolder d, JobHistory h, PrinterStatusStore s) {}
}
