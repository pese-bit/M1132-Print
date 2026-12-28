package org.m1132print;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class ImportTest {
    static final ImportLimits LIMITS = new ImportLimits(10, 4, 5000, 100);
    static boolean cancelled;

    static Uri text(String value) {
        return new Uri(new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)));
    }

    static long copies(Context c) throws IOException {
        try (java.util.stream.Stream<java.nio.file.Path> entries = java.nio.file.Files.walk(c.getCacheDir().toPath())) {
            return entries.filter(java.nio.file.Files::isRegularFile).count();
        }
    }

    static void clean(Context c) throws IOException {
        if (copies(c) != 0) throw new AssertionError("cache leaked");
    }

    static void reject(Context c, Uri last, String reason) throws IOException {
        try (PageSources.Imported ignored = PageSources.openMany(c, Arrays.asList(text("abcde"), last),
                LIMITS, () -> cancelled)) {
            throw new AssertionError("accepted " + reason);
        } catch (IOException expected) {
            if (!expected.getMessage().contains(reason)) throw expected;
        }
        clean(c);
        System.out.println("PASS rejected and cleaned: " + reason);
    }

    public static void main(String[] args) throws IOException {
        Context c = new Context(new File(args[0]));
        try (PageSources.Imported images = PageSources.openMany(c, Arrays.asList(text("BM1"), text("BM2")),
                LIMITS, null)) {
            if (ImageSource.budget != 100 || copies(c) != 2) throw new AssertionError("batch pixel budget");
        }
        clean(c);
        ImageSource.budget = 0;
        try (PageSources.Imported images = PageSources.openMany(c, Collections.nCopies(20, "BM1")
                .stream().map(ImportTest::text).collect(java.util.stream.Collectors.toList()),
                ImportLimits.defaults(), null)) {
            if (ImageSource.budget != 16_000_000 || copies(c) != 20)
                throw new AssertionError("20-image budget");
        }
        clean(c);
        System.out.println("PASS shared decoded image budget");
        try (PageSources.Imported result = PageSources.openMany(c, Arrays.asList(text("abcde"), text("12345")),
                LIMITS, null)) {
            if (result.metadata().sizeBytes() != 10 || copies(c) != 2)
                throw new AssertionError("exact cap");
        }
        clean(c);
        System.out.println("PASS exact aggregate limit and close");
        reject(c, text("123456"), "лимит");
        reject(c, text(""), "пуст");
        TextSource.pages = 3;
        reject(c, text("123"), "страниц");
        TextSource.pages = 1;
        reject(c, new Uri(new ByteArrayInputStream(new byte[]{65, 66}) {
            @Override public int read(byte[] b, int off, int len) {
                return available() == 1 ? 0 : super.read(b, off, 1);
            }
        }), "прогресс");
        reject(c, new Uri(new ByteArrayInputStream(new byte[]{65}) {
            @Override public void close() { cancelled = true; }
        }), "отменён");
        cancelled = false;
        CompositeDocumentSource.cancel = true;
        reject(c, text("123"), "отменён");
        CompositeDocumentSource.cancel = false;
        cancelled = false;
        CompositeDocumentSource.fail = true;
        reject(c, text("123"), "composite");
    }
}

class PageSource implements Closeable {
    final File file;
    PageSource(File file) { this.file = file; }
    int pageCount() { return 1; }
    void requireComplete() {}
    public void close() { if (!file.delete()) throw new AssertionError("double close"); }
}
class CompositeDocumentSource extends PageSource {
    static boolean fail;
    static boolean cancel;
    final List<PageSource> children;
    CompositeDocumentSource(List<PageSource> children) {
        super(null);
        if (fail) throw new IllegalStateException("composite");
        if (cancel) ImportTest.cancelled = true;
        this.children = children;
    }
    @Override public void close() { for (PageSource child : children) child.close(); }
}
class PageGeometry {}
class PrinterProfile {
    static final PrinterProfile M1132 = new PrinterProfile();
    PageGeometry geometry() { return new PageGeometry(); }
}
class PdfSource extends PageSource { PdfSource(File f, PageGeometry g) { super(f); } }
class ImageSource extends PageSource {
    static long budget;
    ImageSource(File f, ImportLimits l, PageGeometry g) {
        super(f);
        budget += l.maxDecodedPixels();
    }
}
class TextSource extends PageSource {
    static int pages = 1;
    TextSource(File f, ImportLimits l, PageGeometry g) { super(f); }
    @Override int pageCount() { return pages; }
}
class CsvSource extends PageSource { CsvSource(File f, ImportLimits l, PageGeometry g) { super(f); } }
