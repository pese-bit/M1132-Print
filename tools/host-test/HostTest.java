package org.m1132print;

import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;
import javax.imageio.ImageIO;

/**
 * Host-side checks of the pure-Java parts (no Android needed).
 *   java -cp <classes> org.m1132print.HostTest <outdir>
 * Writes <outdir>/page.pbm (A4, 600 dpi, exactly what the app feeds to foo2xqx) and <outdir>/preview.png.
 */
public final class HostTest {
    private static int failures;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        testPageRange();
        testPlacement();
        testRasterizer();
        testDiagnosticRamp();
        testPjl();
        testBulkWriter();
        testJobOutcome();
        testAppText();
        testJobPresentation();
        testPreviewBands();
        testPreviewNavigation();
        testPreviewRequests();
        testPrinterProfile();
        testPrintSettings();
        testPrintJobState();
        testPrintProgress();
        testPrinterStatus();
        testJobHistory();
        testDiagnosticsReport();
        testFormatProbe();
        testPdfHeaderBoundary();
        testExifTransform();
        testImporterCatalog();
        testImportLimits();
        testDocumentMetadata();
        testPageOrder();
        testNUpLayout();
        testTextEncoding();
        testTextLimits(new File(args[0], "text-limits.txt"));
        testPageGeometry();
        testPageLayout();
        testTone();
        testDitherModes();
        testTextLayout();
        testCsv();
        testCompositeReflow();
        if (args.length > 0) endToEnd(new File(args[0]));
        if (args.length > 1) testFixtures(new File(args[1]));
        System.out.println(failures == 0 ? "ALL OK" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ---------------------------------------------------------------- PageRange
    private static void testPageRange() {
        check(Arrays.equals(PageRange.parse("", 3), new int[] {0, 1, 2}), "PageRange: empty = all");
        check(Arrays.equals(PageRange.parse("все", 3), new int[] {0, 1, 2}), "PageRange: Russian 'all' = all");
        check(Arrays.equals(PageRange.parse("1-3,5", 6), new int[] {0, 1, 2, 4}), "PageRange: 1-3,5");
        check(Arrays.equals(PageRange.parse("4-", 6), new int[] {3, 4, 5}), "PageRange: open end");
        check(Arrays.equals(PageRange.parse("-2", 6), new int[] {0, 1}), "PageRange: open start");
        check(Arrays.equals(PageRange.parse("3 1", 6), new int[] {2, 0}), "PageRange: order kept");
        check(throwsIae("7", 6), "PageRange: out of range rejected");
        check(throwsIae("3-2", 6), "PageRange: reversed rejected");
        check(throwsIae("abc", 6), "PageRange: garbage rejected");
        check(throwsIae("0", 6), "PageRange: zero rejected");
    }

    private static boolean throwsIae(String s, int n) {
        try {
            PageRange.parse(s, n);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    // ---------------------------------------------------------------- Placement
    private static boolean inside(float[] p) {
        float e = 0.01f;
        return p[0] >= -e && p[0] <= Rasterizer.PAGE_W + e && p[1] >= -e && p[1] <= Rasterizer.PAGE_H + e;
    }

    private static boolean cornersInside(Placement pl, float w, float h) {
        return inside(pl.map(0, 0)) && inside(pl.map(w, 0)) && inside(pl.map(0, h)) && inside(pl.map(w, h));
    }

    private static void testPlacement() {
        int W = Rasterizer.PAGE_W;
        int H = Rasterizer.PAGE_H;
        Placement a4 = Placement.fit(595, 842, W, H);
        check(!a4.rotated && Math.abs(a4.scale - 600f / 72f) < 0.02f, "Placement: A4 portrait is 1:1 (600/72 px per pt)");
        check(cornersInside(a4, 595, 842), "Placement: A4 portrait corners inside page");

        Placement land = Placement.fit(842, 595, W, H);
        check(land.rotated, "Placement: A4 landscape is rotated");
        check(cornersInside(land, 842, 595), "Placement: A4 landscape corners inside page");
        // clockwise: the content's top-left corner must land at the page's top-right
        float[] tl = land.map(0, 0);
        check(tl[0] > W * 0.99f && tl[1] < H * 0.01f, "Placement: rotation is 90 degrees clockwise");

        Placement letter = Placement.fit(612, 792, W, H);
        check(!letter.rotated && cornersInside(letter, 612, 792) && letter.scale < 600f / 72f * 1.001f,
                "Placement: Letter scaled down to fit");

        Placement photo = Placement.fit(4000, 3000, W, H);
        check(photo.rotated && cornersInside(photo, 4000, 3000), "Placement: 4:3 photo rotated and fitted");
        float[] c0 = photo.map(0, 0);
        float[] c1 = photo.map(4000, 3000);
        float cx = (c0[0] + c1[0]) / 2f;
        float cy = (c0[1] + c1[1]) / 2f;
        check(Math.abs(cx - W / 2f) < 1 && Math.abs(cy - H / 2f) < 1, "Placement: content is centred");
    }

    // ---------------------------------------------------------------- Rasterizer
    private static int[] solid(int rows, int argb) {
        int[] a = new int[rows * Rasterizer.PAGE_W];
        Arrays.fill(a, argb);
        return a;
    }

    private static void testDiagnosticRamp() {
        PageSource reference = new PageSource() {
            public int pageCount() { return 1; }
            public void applyLayout(PageLayout layout) {}
            public void beginPage(int index) {}
            public void drawBand(android.graphics.Bitmap bitmap, int y) {}
            public void endPage() {}
            public android.graphics.Bitmap preview(int index, int size) { return null; }
            public void close() {}
            public void overlayReference(byte[] data, int w, int h, int y, int rows) {
                DiagnosticRamp.apply(PageGeometry.A4_600, data, w, h, y, rows);
            }
        };
        int w = 1448, h = 2048;
        byte[] expected = new byte[w / 8 * h];
        DiagnosticRamp.apply(PageGeometry.A4_600, expected, w, h, 0, h);
        int[] pixels = new int[w * h], unpacked = new int[w * h];
        Rasterizer.unpack(expected, w, h, unpacked);
        for (Rasterizer.Mode mode : Rasterizer.Mode.values()) {
            Arrays.fill(pixels, 0xff000000);
            PreviewRenderer.binarize(new android.graphics.Bitmap(w, pixels), mode, 255,
                    new Tone(0, 0, 100, true), reference);
            check(Arrays.equals(pixels, unpacked), "reference preview after inversion: " + mode);
        }
        for (int height : new int[]{7016, 2048, 2056}) {
            int width = Math.round(4960f * height / 7016);
            int stride = (width + 7) / 8;
            int top = Math.round(6512f * height / 7016);
            int left = Math.round(200f * height / 7016);
            int bottom = Math.round(6752f * height / 7016);
            int right = Math.round(4760f * height / 7016);
            for (int fill : new int[]{0, 255}) {
                byte[] all = new byte[(bottom - top + 2) * stride];
                Arrays.fill(all, (byte)fill);
                byte[] split = all.clone();
                DiagnosticRamp.apply(PageGeometry.A4_600, all, width, height, top - 1, all.length / stride);
                for (int row = 0; row < split.length / stride; row += 37) {
                    int end = Math.min(row + 37, split.length / stride);
                    byte[] band = Arrays.copyOfRange(split, row * stride, end * stride);
                    DiagnosticRamp.apply(PageGeometry.A4_600, band, width, height, top - 1 + row, end - row);
                    System.arraycopy(band, 0, split, row * stride, band.length);
                }
                check(Arrays.equals(all, split), "reference ramp: no band seam " + height);
                int[] black = new int[16], total = new int[16];
                boolean intact = true;
                for (int y = 0; y < all.length / stride; y++) {
                    for (int x = 0; x < stride * 8; x++) {
                        int bit = (all[y * stride + x / 8] >> (7 - x % 8)) & 1;
                        if (x < left || x >= right || y == 0 || y > bottom - top) {
                            intact &= bit == (fill & 1);
                        } else {
                            int i = (x - left) * 16 / (right - left);
                            black[i] += bit;
                            total[i]++;
                        }
                    }
                }
                check(intact, "reference ramp: outside and padding unchanged " + height);
                for (int i = 0; i < 16; i++) {
                    double ratio = black[i] / (double)total[i];
                    check(Math.abs(ratio - (15 - i) / 15.0) < .04
                            && (i == 0 || ratio < black[i-1] / (double)total[i-1]),
                            "reference ramp " + height + " level " + i * 17 + " black=" + ratio);
                }
            }
        }
    }

    private static void testRasterizer() {
        int W = Rasterizer.PAGE_W;
        int B = Rasterizer.BPL;
        byte[] hdr = Rasterizer.pbmHeader();
        check(new String(hdr).equals("P4\n4960 7016\n"), "Rasterizer: PBM header is 'P4\\n4960 7016\\n'");
        check(W % 8 == 0 && B == 620, "Rasterizer: row is 620 bytes, no padding bits");

        // bit order, threshold mode: black at x=0 and x=7 and x=8, white elsewhere
        int[] px = solid(1, 0xFFFFFFFF);
        px[0] = 0xFF000000;
        px[7] = 0xFF000000;
        px[8] = 0xFF000000;
        byte[] out = new byte[B];
        new Rasterizer(false, 128).packRows(px, 1, out);
        check((out[0] & 0xFF) == 0x81 && (out[1] & 0xFF) == 0x80 && out[2] == 0, "Rasterizer: MSB-first, 1 = black");

        // threshold boundary
        px = solid(1, 0xFF808080);   // luma 128
        new Rasterizer(false, 128).packRows(px, 1, out);
        check(out[0] == 0, "Rasterizer: luma == threshold stays white");
        new Rasterizer(false, 129).packRows(px, 1, out);
        check((out[0] & 0xFF) == 0xFF, "Rasterizer: luma < threshold turns black");

        // transparent pixels count as white
        px = solid(1, 0x00000000);
        new Rasterizer(false, 128).packRows(px, 1, out);
        check(out[0] == 0, "Rasterizer: transparent = white");

        // dither: white -> nothing, black -> everything, mid-gray -> about half
        Rasterizer d = new Rasterizer(true, 128);
        byte[] big = new byte[B * 64];
        d.startPage();
        d.packRows(solid(64, 0xFFFFFFFF), 64, big);
        check(count(big) == 0, "Dither: white page has no black dots");
        d.startPage();
        d.packRows(solid(64, 0xFF000000), 64, big);
        check(count(big) == (long) 64 * W, "Dither: black page is fully black");
        d.startPage();
        d.packRows(solid(64, 0xFF808080), 64, big);
        double frac = count(big) / (double) (64L * W);
        check(frac > 0.46 && frac < 0.54, "Dither: 50% gray gives ~50% dots (" + String.format("%.3f", frac) + ")");

        // bands must join seamlessly: one 1024-row call == two 512-row calls
        int rows = 1024;
        int[] grad = new int[rows * W];
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < W; x++) {
                int v = (x * 255) / (W - 1);
                grad[y * W + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        }
        byte[] one = new byte[rows * B];
        Rasterizer r1 = new Rasterizer(true, 128);
        r1.startPage();
        r1.packRows(grad, rows, one);
        byte[] two = new byte[rows * B];
        Rasterizer r2 = new Rasterizer(true, 128);
        r2.startPage();
        int[] half = new int[512 * W];
        byte[] halfOut = new byte[512 * B];
        for (int part = 0; part < 2; part++) {
            System.arraycopy(grad, part * 512 * W, half, 0, 512 * W);
            r2.packRows(half, 512, halfOut);
            System.arraycopy(halfOut, 0, two, part * 512 * B, 512 * B);
        }
        check(Arrays.equals(one, two), "Dither: error diffusion carries across band boundaries");
    }

    private static long count(byte[] b) {
        long n = 0;
        for (byte x : b) n += Integer.bitCount(x & 0xFF);
        return n;
    }

    // ---------------------------------------------------------------- PjlStatus
    private static void testPjl() {
        PjlStatus s = new PjlStatus();
        check(!s.hasData() && !s.jobEnded(), "PjlStatus: starts empty");
        byte[] a = "@PJL USTATUS DEVICE\r\nCODE=10001\r\nDISPLAY=\"Ready\"\r\nONLINE=TRUE\r\n".getBytes();
        s.feed(a, a.length);
        check(s.hasData() && !s.jobEnded(), "PjlStatus: device status is not job end");
        check("Ready".equals(s.lastDisplay()) && "10001".equals(s.lastCode()), "PjlStatus: DISPLAY and CODE parsed");
        byte[] b = "\f@PJL USTATUS JOB\r\nEND\r\nNAME=\"x\"\r\n\f".getBytes();
        s.feed(b, 10);
        s.feed(Arrays.copyOfRange(b, 10, b.length), b.length - 10);
        check(s.jobEnded(), "PjlStatus: job END detected");

        PjlStatus oldReject = new PjlStatus();
        byte[] canceled = "@PJL USTATUS JOB\r\nEND\r\nRESULT=USER_CANCELED\r\n\f".getBytes();
        oldReject.feed(canceled, canceled.length);
        check(oldReject.jobRejected() && !oldReject.jobEnded(), "PjlStatus: old result rejected");
        oldReject.feed(b, b.length);
        check(oldReject.jobEnded() && !oldReject.jobRejected(), "PjlStatus: later good END supersedes old reject");
        PjlStatus oldEnd = new PjlStatus();
        oldEnd.feed(b, b.length);
        oldEnd.feed(canceled, canceled.length);
        check(oldEnd.jobEnded() && !oldEnd.jobRejected(), "PjlStatus: late foreign reject keeps confirmed END");

        for (String invalid : new String[] {
                "@PJL USTATUS DEVICE\r\nDISPLAY=\"USTATUS JOB END\"\r\n\f",
                "@PJL USTATUS JOB\r\nENDING\r\n\f",
                "@PJL USTATUS JOB\r\nEND\r\nRESULT=USER_CANCELED\r\n\f",
                "@PJL USTATUS JOB\r\nEND\r\nRESULT=UNKNOWN\f",
                "@PJL USTATUS JOB\r\nEND\r\nRESULT=OK\r\nRESULT=ERROR\f",
                "@PJL USTATUS JOB\r\nEND\r\nRES",
                "@PJL USTATUS JOB\fEND\r\n\f"}) {
            PjlStatus rejected = new PjlStatus();
            byte[] data = invalid.getBytes(StandardCharsets.US_ASCII);
            rejected.feed(data, data.length);
            check(!rejected.jobEnded(), "PjlStatus: reject false END #" + invalid.hashCode());
            if (invalid.contains("RESULT=")) check(rejected.jobRejected(), "PjlStatus: reject bad RESULT");
        }
        PjlStatus oversized = new PjlStatus();
        byte[] giant = ("@PJL USTATUS JOB\r\nEND\r\nNAME=\"" +
                new String(new char[PjlStatus.MAX_CHARS]).replace('\0', 'a') + "\"\f")
                .getBytes(StandardCharsets.US_ASCII);
        oversized.feed(giant, giant.length);
        check(!oversized.jobEnded(), "PjlStatus: oversized frame discarded");
        oversized.feed(b, b.length);
        check(oversized.jobEnded(), "PjlStatus: recovers at next frame");
        PjlStatus fragmented = new PjlStatus();
        for (byte value : "@PJL USTATUS JOB\r\nEND\r\nRESULT=OK ".getBytes(StandardCharsets.US_ASCII))
            fragmented.feed(new byte[] {value}, 1);
        check(!fragmented.jobEnded(), "PjlStatus: wait for complete result");
        fragmented.feed(new byte[] {12}, 1);
        check(fragmented.jobEnded(), "PjlStatus: bytewise RESULT=OK");

        PjlStatus timed = new PjlStatus();
        check(timed.lastFeedAt() == 0, "PjlStatus: no timestamp before data");
        timed.feed(a, a.length, 1700000000000L);
        check(timed.lastFeedAt() == 1700000000000L,
                "PjlStatus: last data arrival is timestamped");
        byte[] empty = new byte[0];
        timed.feed(empty, 0, 1700000001000L);
        check(timed.lastFeedAt() == 1700000000000L,
                "PjlStatus: an empty read does not move the timestamp");

        // One message split over two USB reads in the middle of the command word.
        PjlStatus split = new PjlStatus();
        byte[] first = "@PJL USTA".getBytes();
        byte[] rest = "TUS JOB\r\nEND\r\n\f".getBytes();
        split.feed(first, first.length);
        check(!split.jobEnded(), "PjlStatus: partial message is not job end yet");
        split.feed(rest, rest.length);
        check(split.jobEnded(), "PjlStatus: job END found across fragmented reads");

        // The buffer must not grow without bound; the tail must stay searchable.
        PjlStatus big = new PjlStatus();
        byte[] noise = new byte[1024];
        Arrays.fill(noise, (byte) 'x');
        for (int i = 0; i < 20; i++) big.feed(noise, noise.length);
        check(big.bufferedChars() <= PjlStatus.MAX_CHARS,
                "PjlStatus: buffer capped at " + PjlStatus.MAX_CHARS + " chars (" + big.bufferedChars() + ")");
        byte[] tail = "\f@PJL USTATUS JOB\r\nEND\r\nCODE=40022\r\n\f".getBytes();
        big.feed(tail, tail.length);
        check(big.jobEnded() && "40022".equals(big.lastCode()),
                "PjlStatus: buffer trimming keeps recent USTATUS JOB END and CODE");
        for (int i = 0; i < 10; i++) big.feed(noise, noise.length);
        check(big.jobEnded(), "PjlStatus: complete END survives diagnostic buffer rotation");

        // The M1132 sends DISPLAY as UTF-8 ("ДОКУМЕНТА"), although PJL specifies ASCII.
        byte[] utf8 = "@PJL USTATUS DEVICE\r\nDISPLAY=\"ДОКУМЕНТА\"\r\nCODE=10407\r\n"
                .getBytes(StandardCharsets.UTF_8);
        PjlStatus cyrillic = new PjlStatus();
        int cut = 31;                         // inside the first two-byte 'Д'
        cyrillic.feed(Arrays.copyOfRange(utf8, 0, cut), cut);
        cyrillic.feed(Arrays.copyOfRange(utf8, cut, utf8.length), utf8.length - cut);
        check("ДОКУМЕНТА".equals(cyrillic.lastDisplay()),
                "PjlStatus: UTF-8 DISPLAY decoded once, even split across reads");
        check("10407".equals(cyrillic.lastCode()), "PjlStatus: CODE next to a UTF-8 DISPLAY is parsed");

        PjlStatus ascii = new PjlStatus();
        byte[] plain = "@PJL USTATUS DEVICE\r\nDISPLAY=\"Ready\"\r\n".getBytes(StandardCharsets.US_ASCII);
        ascii.feed(plain, plain.length);
        check("Ready".equals(ascii.lastDisplay()), "PjlStatus: ASCII DISPLAY is unchanged");

        PjlStatus latin1 = new PjlStatus();
        byte[] singleByte = "@PJL USTATUS DEVICE\r\nDISPLAY=\"G\u00f6tt\"\r\n"
                .getBytes(StandardCharsets.ISO_8859_1);   // not valid UTF-8
        latin1.feed(singleByte, singleByte.length);
        check("Gött".equals(latin1.lastDisplay()),
                "PjlStatus: a field that is not UTF-8 keeps its ISO-8859-1 bytes");
    }

    // ---------------------------------------------------------------- BulkTransferWriter
    /** Accepts a bounded number of bytes per call; records the requested sizes and can simulate failures. */
    static final class Sink implements BulkTransferWriter.Sink {
        static final int NORMAL = 0;
        static final int ZERO = 1;
        static final int NEGATIVE = 2;
        static final int TOO_MANY = 3;

        final int limit;
        final java.util.List<Integer> calls = new java.util.ArrayList<>();
        int mode;

        Sink(int limit) {
            this.limit = limit;
        }

        @Override
        public int transfer(byte[] b, int off, int len, int timeoutMs) {
            calls.add(len);
            if (mode == ZERO) return 0;
            if (mode == NEGATIVE) return -1;
            if (mode == TOO_MANY) return len + 1;
            return Math.min(len, limit);
        }
    }

    private interface Call {
        void run() throws Exception;
    }

    private static boolean throwsOn(Class<? extends Throwable> type, Call c) {
        try {
            c.run();
            return false;
        } catch (Throwable t) {
            return type.isInstance(t);
        }
    }

    private static void testBulkWriter() throws IOException {
        final byte[] data = new byte[BulkTransferWriter.CHUNK * 2 + 1000];
        Arrays.fill(data, (byte) 7);

        Sink all = new Sink(Integer.MAX_VALUE);
        long sent = BulkTransferWriter.write(all, data, 0, data.length, 1000, null);
        check(sent == data.length && all.calls.size() == 3,
                "BulkWriter: two chunks + tail, all bytes accounted");
        check(all.calls.get(0) == BulkTransferWriter.CHUNK
                        && all.calls.get(1) == BulkTransferWriter.CHUNK
                        && all.calls.get(2) == 1000,
                "BulkWriter: request never exceeds the chunk size");

        Sink shortWrites = new Sink(7);
        sent = BulkTransferWriter.write(shortWrites, data, 0, data.length, 1000, null);
        check(sent == data.length && shortWrites.calls.size() > 3,
                "BulkWriter: short writes advance the offset and finish");

        final Sink zero = new Sink(Integer.MAX_VALUE);
        zero.mode = Sink.ZERO;
        check(throwsOn(IOException.class, new Call() {
            public void run() throws Exception {
                BulkTransferWriter.write(zero, data, 0, data.length, 1000, null);
            }
        }), "BulkWriter: zero progress is an error");
        check(zero.calls.size() == 1, "BulkWriter: zero progress does not loop");

        final Sink negative = new Sink(Integer.MAX_VALUE);
        negative.mode = Sink.NEGATIVE;
        String timeoutError = "";
        try {
            BulkTransferWriter.write(negative, data, 0, data.length, 1000, null);
        } catch (IOException e) {
            timeoutError = e.getMessage() == null ? "" : e.getMessage();
        }
        check(timeoutError.contains("первого блока") && timeoutError.contains("проверьте листы"),
                "BulkWriter: first timeout warns the first block may have reached the printer");
        check(throwsOn(IOException.class, new Call() {
            public void run() throws Exception {
                BulkTransferWriter.write(negative, data, 0, data.length, 1000, null);
            }
        }), "BulkWriter: negative result is an error");

        final Sink tooMany = new Sink(Integer.MAX_VALUE);
        tooMany.mode = Sink.TOO_MANY;
        check(throwsOn(IOException.class, new Call() {
            public void run() throws Exception {
                BulkTransferWriter.write(tooMany, data, 0, data.length, 1000, null);
            }
        }), "BulkWriter: device cannot accept more bytes than requested");

        final boolean[] cancelled = {false};
        BulkTransferWriter.Sink cancellingSink = new BulkTransferWriter.Sink() {
            @Override
            public int transfer(byte[] b, int off, int len, int timeoutMs) {
                cancelled[0] = true;               // user cancels as soon as the first chunk is accepted
                return len;
            }
        };
        check(throwsOn(IOException.class, new Call() {
            public void run() throws Exception {
                BulkTransferWriter.write(cancellingSink, data, 0, data.length, 1000,
                        new BulkTransferWriter.Cancellation() {
                            @Override
                            public boolean isCancelled() {
                                return cancelled[0];
                            }
                        });
            }
        }), "BulkWriter: cancellation stops the transfer");

        Sink empty = new Sink(Integer.MAX_VALUE);
        sent = BulkTransferWriter.write(empty, data, 0, 0, 1000, null);
        check(sent == 0 && empty.calls.isEmpty(), "BulkWriter: empty write sends nothing");

        // A failure on a later chunk must not hide the bytes that were already accepted.
        final java.util.List<Long> reported = new java.util.ArrayList<>();
        BulkTransferWriter.Sink failAfterOne = new BulkTransferWriter.Sink() {
            int calls;

            @Override
            public int transfer(byte[] b, int off, int len, int timeoutMs) {
                return ++calls == 1 ? Math.min(len, BulkTransferWriter.CHUNK) : -1;
            }
        };
        check(throwsOn(IOException.class, new Call() {
            public void run() throws Exception {
                BulkTransferWriter.write(failAfterOne, data, 0, data.length, 1000, null,
                        new BulkTransferWriter.Progress() {
                            @Override
                            public void accepted(int chunkBytes, long totalBytes) {
                                reported.add(totalBytes);
                            }
                        });
            }
        }), "BulkWriter: a failing chunk fails the write");
        check(reported.size() == 1 && reported.get(0) == (long) BulkTransferWriter.CHUNK,
                "BulkWriter: bytes accepted before the failure are reported");

        final Sink bounds = new Sink(Integer.MAX_VALUE);
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() throws Exception {
                BulkTransferWriter.write(bounds, data, 10, data.length, 1000, null);
            }
        }), "BulkWriter: offset+length beyond the buffer is rejected");
    }

    // ---------------------------------------------------------------- JobOutcome
    private static void testPreviewNavigation() {
        check(PreviewNavigation.page("1", 500) == 0, "Jump: first page");
        check(PreviewNavigation.page("500", 500) == 499, "Jump: last page");
        for (String value : new String[]{"", "0", "-1", "3", "x", "999999999999"}) {
            check(PreviewNavigation.page(value, 2) == -1, "Jump: reject " + value);
        }
        check(PreviewNavigation.swipe(-80, 5, 50, 0, 3) == 1, "Swipe: next");
        check(PreviewNavigation.swipe(80, 5, 50, 1, 3) == 0, "Swipe: previous");
        check(PreviewNavigation.swipe(80, 5, 50, 0, 3) == 0, "Swipe: first");
        check(PreviewNavigation.swipe(-80, 5, 50, 2, 3) == 2, "Swipe: last");
        check(PreviewNavigation.swipe(-49, 0, 50, 1, 3) == 1, "Swipe: too short");
        check(PreviewNavigation.swipe(-80, 90, 50, 1, 3) == 1, "Swipe: vertical");
        check(PreviewNavigation.offset(0, 2, 40, 0, 200, 100) == -40, "Zoom: focal point");
        check(PreviewNavigation.offset(0, 1, 0, 500, 300, 100) == 100, "Zoom: clamp");
        check(PreviewNavigation.offset(50, .5f, 0, 0, 80, 100) == 0, "Zoom: reset");
        check(PreviewNavigation.detail(1f, 1220, 2688) == 0, "Detail: base sufficient");
        check(PreviewNavigation.detail(2f, 1220, 2688) == 3840, "Detail: zoom");
        check(PreviewNavigation.detail(5f, 1220, 1280) == 0, "Detail: compact fallback");
        check(PreviewNavigation.limit(3840, true, 256) == 0, "Detail: low RAM");
        check(PreviewNavigation.limit(3840, false, 128) == 0, "Detail: small heap");
        check(PreviewNavigation.limit(3840, false, 256) == 3456, "Detail: moderate heap");
        check(PreviewNavigation.limit(3840, false, 512) == 3840, "Detail: large heap");
        check(PreviewNavigation.limit(384, true, 128) == 384, "Detail: thumbnails still available");
    }

    private static void testPreviewRequests() {
        PreviewRequests q = new PreviewRequests();
        long first = q.start(1);
        check(q.target(0) == 1, "Requests: navigate relative to pending page");
        long last = q.start(q.target(0) + 1);
        check(!q.current(first) && q.current(last), "Requests: newest wins");
        q.finish(first);
        check(q.target(0) == 2, "Requests: stale completion cannot clear pending page");
        q.cancel();
        check(!q.current(last) && q.target(0) == 0, "Requests: cancelled");
        long replacement = q.start(2);
        check(!q.current(last) && q.current(replacement), "Requests: same index in new document");
        q.finish(replacement);
        check(!q.current(replacement) && q.target(0) == 0, "Requests: failed request cleared");
        check(q.current(q.start(2)), "Requests: retry");
    }

    private static void testPreviewBands() {
        int width = 79;
        Tone tone = new Tone(-10, 5, 120, true);
        for (int height : new int[]{1, 64, 131}) {
            for (Rasterizer.Mode mode : Rasterizer.Mode.values()) {
                int[] pixels = new int[width * height];
                for (int i = 0; i < pixels.length; i++) pixels[i] = i * 0x7f123457;
                Rasterizer ref = new Rasterizer(mode, 149, width, tone);
                byte[] packed = new byte[ref.bytesPerLine() * height];
                ref.startPage();
                ref.packRows(pixels, height, packed);
                int[] expected = new int[pixels.length];
                Rasterizer.unpack(packed, width, height, expected);
                android.graphics.Bitmap image = new android.graphics.Bitmap(width, pixels);
                check(PreviewRenderer.binarize(image, mode, 149, tone) == image
                        && image.largestRead <= 64 && Arrays.equals(pixels, expected),
                        "Preview: bounded in-place conversion " + mode + " height " + height);
            }
        }
    }

    private static void testJobPresentation() {
        for (JobOutcome outcome : JobOutcome.values()) {
            check(JobPresentation.ALL.includes(outcome), "UI: all includes " + outcome);
            check(JobPresentation.CONFIRMED.includes(outcome) == outcome.confirmed(),
                    "UI: confirmation requires JOB END " + outcome);
            check(JobPresentation.OTHER.includes(outcome) != outcome.confirmed(),
                    "UI: unconfirmed filter " + outcome);
        }
        check(!JobPresentation.partial(JobOutcome.FAILED, 0), "UI: failure before transfer");
        check(JobPresentation.partial(JobOutcome.FAILED, 1), "UI: one byte may reach device");
        check(JobPresentation.partial(JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN, 1),
                "UI: cancel after transfer warns");
        check(!JobPresentation.partial(JobOutcome.CANCELLED_BEFORE_TRANSFER, 0),
                "UI: cancel before transfer");
        check(!JobPresentation.partial(JobOutcome.DEVICE_REPORTED_JOB_END, 1),
                "UI: confirmed result is not partial");
    }

    private static void testAppText() {
        AppText.setLanguage(AppText.Language.EN);
        check("Print".equals(AppText.t("Печать", "Print")), "AppText: English selection");
        check("2 pages".equals(AppText.count(2, "страница", "страницы", "страниц", "page", "pages"))
                        && "1 page".equals(AppText.count(1, "страница", "страницы", "страниц", "page", "pages")
                        ),
                "AppText: English singular/plural");
        check("the printer confirmed the print".equals(JobOutcome.DEVICE_REPORTED_JOB_END.displayName())
                        && "text".equals(DetectedFormat.TEXT.displayName())
                        && "Fit".equals(PageLayout.Fit.FIT.displayName()),
                "AppText: core labels switch to English");
        check(PrinterCodes.codeWithMeaning("10407").contains("processing the document")
                        && DiagnosticsReport.describePortStatus(0x18).contains("paper out")
                        && DiagnosticsReport.describePortStatus(0x18).contains("no errors"),
                "AppText: report status explanations switch to English");
        AppText.setLanguage(AppText.Language.RU);
        check("Печать".equals(AppText.t("Печать", "Print")), "AppText: Russian selection");
        check("2 страницы".equals(AppText.count(2, "страница", "страницы", "страниц", "page", "pages"))
                        && "5 страниц".equals(AppText.count(5, "страница", "страницы", "страниц", "page", "pages"))
                        && "1 страница".equals(AppText.count(1, "страница", "страницы", "страниц", "page", "pages")),
                "AppText: Russian plural rules");
    }

    private static void testJobOutcome() {
        check(JobOutcome.decide(false, false, 1000, true) == JobOutcome.DEVICE_REPORTED_JOB_END,
                "JobOutcome: JOB END from the device is the only confirmed success");
        check(JobOutcome.decide(false, false, 1000, false) == JobOutcome.TRANSFERRED_STATUS_UNKNOWN,
                "JobOutcome: sent bytes without JOB END is not success");
        check(JobOutcome.decide(false, true, 1000, false) == JobOutcome.FAILED,
                "JobOutcome: error without cancellation is a failure");
        check(JobOutcome.decide(true, false, 0, false) == JobOutcome.CANCELLED_BEFORE_TRANSFER,
                "JobOutcome: cancel before any byte sent is a plain cancellation");
        check(JobOutcome.decide(true, false, 500, false) == JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN,
                "JobOutcome: cancel after bytes sent leaves the device state unknown");
        check(JobOutcome.decide(true, true, 500, false) == JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN,
                "JobOutcome: cancellation wins over the USB error it caused");
        check(JobOutcome.decide(true, true, 0, false) == JobOutcome.FAILED,
                "JobOutcome: an error before any byte sent stays a failure");
        check(JobOutcome.decide(true, false, 0, true) == JobOutcome.CANCELLED_BEFORE_TRANSFER,
                "JobOutcome: cancel is not reported as confirmed print");
        check(JobOutcome.decide(true, false, 500, true) == JobOutcome.DEVICE_REPORTED_JOB_END,
                "JobOutcome: late cancel keeps a confirmed JOB END");
        check(JobOutcome.decide(true, true, 500, true) == JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN,
                "JobOutcome: failure still prevents confirmation");
    }

    // ---------------------------------------------------------------- PrinterProfile
    private static void testPrinterProfile() {
        PrinterProfile p = PrinterProfile.M1132;
        check(p.matches(0x03F0, 0x042A), "PrinterProfile: accepts HP 03f0:042a");
        check(!p.matches(0x03F0, 0x042B), "PrinterProfile: rejects another HP product id");
        check(!p.matches(0x04B8, 0x042A), "PrinterProfile: rejects another vendor with the same product id");
        check(!p.matches(0x0000, 0x0000), "PrinterProfile: rejects an empty identity");

        check(p.deviceIdAccepted(null), "PrinterProfile: missing Device ID is not a mismatch");
        check(p.deviceIdAccepted(""), "PrinterProfile: empty Device ID is not a mismatch");
        check(p.deviceIdAccepted(
                        "MFG:Hewlett-Packard;MDL:HP LaserJet Professional M1132 MFP;CMD:PJL,XQX;"),
                "PrinterProfile: accepts the M1132 Device ID");
        check(p.deviceIdAccepted("MFG:Hewlett-Packard;MDL:HP LaserJet Professional M1132 MFP;"
                        + "CMD:ZJS,HBS,PJL,ACL,HTTP;CLS:PRINTER;"
                        + "DES:HP LaserJet Professional M1132 MFP;FWVER:20120901;"),
                "PrinterProfile: accepts the Device ID read from the real printer");
        check(p.deviceIdAccepted("MFG:HP;MDL:HP LaserJet Pro M1132s MFP;CMD:PJL,XQX;"),
                "PrinterProfile: accepts the M1132s Device ID (same XQX family)");
        check(!p.deviceIdAccepted("MFG:HP;MDL:HP LaserJet P1005;CMD:PJL;"),
                "PrinterProfile: rejects a different HP model");
        check(!p.deviceIdAccepted("MFG:HP;MDL:HP LaserJet M1120 MFP;CMD:PJL,XQX;"),
                "PrinterProfile: rejects a neighbouring M11xx model");
        check(!p.deviceIdAccepted("complete garbage"),
                "PrinterProfile: a present but unrelated Device ID is a mismatch");
    }

    // ---------------------------------------------------------------- PrintSettings
    private static void testPrintSettings() {
        PrintSettings s = PrintSettings.fromText("1-2", 5, 3, 4, true, Rasterizer.Mode.FLOYD_STEINBERG, 200);
        check(s.pagesSelected() == 2 && s.pageAt(0) == 0 && s.pageAt(1) == 1,
                "PrintSettings: page range parsed into 0-based indices");
        check(s.copies() == 3 && s.density() == 4 && s.econo() && s.mode() == Rasterizer.Mode.FLOYD_STEINBERG && s.threshold() == 200,
                "PrintSettings: copies, density, econo, dither and threshold kept");

        PrintSettings all = PrintSettings.fromText("", 4, 1, 3, false, Rasterizer.Mode.THRESHOLD, 128);
        check(all.pagesSelected() == 4, "PrintSettings: empty range means every page");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("1", 5, 0, 3, false, Rasterizer.Mode.THRESHOLD, 128);
            }
        }), "PrintSettings: zero copies rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("1", 5, 100, 3, false, Rasterizer.Mode.THRESHOLD, 128);
            }
        }), "PrintSettings: 100 copies rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("1", 5, 1, 0, false, Rasterizer.Mode.THRESHOLD, 128);
            }
        }), "PrintSettings: density 0 rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("1", 5, 1, 6, false, Rasterizer.Mode.THRESHOLD, 128);
            }
        }), "PrintSettings: density 6 rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("1", 5, 1, 3, false, Rasterizer.Mode.THRESHOLD, 0);
            }
        }), "PrintSettings: threshold 0 rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("1", 5, 1, 3, false, Rasterizer.Mode.THRESHOLD, 256);
            }
        }), "PrintSettings: threshold 256 rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PrintSettings.fromText("9", 5, 1, 3, false, Rasterizer.Mode.THRESHOLD, 128);
            }
        }), "PrintSettings: page beyond the document rejected");

        // The page array must not be reachable for mutation.
        PrintSettings guarded = PrintSettings.fromText("1,2", 5, 1, 3, false, Rasterizer.Mode.THRESHOLD, 128);
        check(guarded.pageAt(0) == 0 && guarded.pagesSelected() == 2,
                "PrintSettings: pages are read through accessors");

        Tone tone = new Tone(20, -10, 150, true);
        PrintSettings toned = PrintSettings.fromText("", 1, 1, 3, false, Rasterizer.Mode.THRESHOLD, 128,
                tone);
        check(toned.tone().equals(tone), "PrintSettings: tone adjustments are carried into the job");
        check(guarded.tone().isNeutral(), "PrintSettings: tone defaults to neutral");
    }

    // ---------------------------------------------------------------- PrintJobState
    private static void testPrintJobState() {
        check(!PrintJobState.CREATED.isTerminal() && PrintJobState.DONE.isTerminal(),
                "PrintJobState: only DONE is terminal");
        check(PrintJobState.CREATED.canTransitionTo(PrintJobState.VALIDATING),
                "PrintJobState: CREATED -> VALIDATING");
        check(PrintJobState.VALIDATING.canTransitionTo(PrintJobState.PREPARING),
                "PrintJobState: VALIDATING -> PREPARING");
        check(PrintJobState.PREPARING.canTransitionTo(PrintJobState.CONNECTING),
                "PrintJobState: PREPARING -> CONNECTING");
        check(PrintJobState.CONNECTING.canTransitionTo(PrintJobState.SENDING),
                "PrintJobState: CONNECTING -> SENDING");
        check(PrintJobState.SENDING.canTransitionTo(PrintJobState.AWAITING_DEVICE),
                "PrintJobState: SENDING -> AWAITING_DEVICE");
        check(PrintJobState.AWAITING_DEVICE.canTransitionTo(PrintJobState.DONE),
                "PrintJobState: AWAITING_DEVICE -> DONE");
        check(PrintJobState.SENDING.canTransitionTo(PrintJobState.DONE),
                "PrintJobState: any active phase can finish");
        check(!PrintJobState.CREATED.canTransitionTo(PrintJobState.SENDING),
                "PrintJobState: phases cannot be skipped");
        check(!PrintJobState.DONE.canTransitionTo(PrintJobState.DONE),
                "PrintJobState: DONE is final");
    }

    // ---------------------------------------------------------------- PrintProgress
    private static void testPrintProgress() {
        PrintProgress created = PrintProgress.created();
        check(created.state() == PrintJobState.CREATED && !created.isTerminal()
                        && created.pagesTotal() == 0 && created.bytesSent() == 0,
                "PrintProgress: created snapshot is empty and active");

        PrintProgress sending = new PrintProgress(PrintJobState.SENDING, 1, 3, 4096, "Страница 2 из 3", null);
        check(sending.pagesDone() == 1 && sending.pagesTotal() == 3 && sending.bytesSent() == 4096
                        && !sending.isTerminal(), "PrintProgress: sending snapshot keeps counters");

        PrintProgress done = new PrintProgress(PrintJobState.DONE, 3, 3, 9000, "Готово",
                JobOutcome.DEVICE_REPORTED_JOB_END);
        check(done.isTerminal() && done.outcome() == JobOutcome.DEVICE_REPORTED_JOB_END,
                "PrintProgress: terminal snapshot carries the outcome");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PrintProgress(PrintJobState.DONE, 1, 1, 1, "x", null);
            }
        }), "PrintProgress: DONE without an outcome is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PrintProgress(PrintJobState.SENDING, 1, 1, 1, "x", JobOutcome.FAILED);
            }
        }), "PrintProgress: an active phase cannot carry an outcome");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PrintProgress(PrintJobState.SENDING, 4, 3, 1, "x", null);
            }
        }), "PrintProgress: more pages done than expected is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PrintProgress(PrintJobState.SENDING, 0, 1, -1, "x", null);
            }
        }), "PrintProgress: negative byte count is rejected");

        PrintProgress noMessage = new PrintProgress(PrintJobState.CONNECTING, 0, 1, 0, null, null);
        check("".equals(noMessage.message()), "PrintProgress: null message becomes empty");

        boolean labelled = true;
        for (JobOutcome outcome : JobOutcome.values()) {
            labelled &= outcome.displayName() != null && !outcome.displayName().isEmpty();
        }
        check(labelled, "JobOutcome: every outcome has a human-readable label");
    }

    // ---------------------------------------------------------------- diagnostics and history
    private static void testPrinterStatus() {
        check(!PrinterStatus.NONE.hasData() && PrinterStatus.NONE.atMillis() == 0,
                "PrinterStatus: empty snapshot has no data");
        PrinterStatus s = new PrinterStatus("ДОКУМЕНТА", "10407", 1700000000000L, true);
        check(s.hasData() && "ДОКУМЕНТА".equals(s.display()) && "10407".equals(s.code())
                        && s.jobEnded() && s.atMillis() == 1700000000000L,
                "PrinterStatus: keeps display, code, job end and timestamp");
        PrinterStatus noDisplay = new PrinterStatus("", null, 1L, false);
        check(noDisplay.display() == null && noDisplay.code() == null && noDisplay.hasData(),
                "PrinterStatus: empty fields become null, timestamp alone is data");
        check(new PrinterStatus("a", "1", 5L, true).equals(new PrinterStatus("a", "1", 5L, true))
                        && !new PrinterStatus("a", "1", 5L, true).equals(noDisplay),
                "PrinterStatus: value equality");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PrinterStatus("a", "1", -1L, false);
            }
        }), "PrinterStatus: negative timestamp is rejected");
    }

    private static JobRecord record(long started, int pages, JobOutcome outcome) {
        return new JobRecord(started, 12500, pages, 1, "PDF", "HP LaserJet Pro M1132", outcome, 2048);
    }

    private static void testJobHistory() throws Exception {
        JobRecord r = record(1700000000000L, 2, JobOutcome.DEVICE_REPORTED_JOB_END);
        check(r.pages() == 2 && r.copies() == 1 && "PDF".equals(r.format())
                        && r.outcome() == JobOutcome.DEVICE_REPORTED_JOB_END && r.bytesSent() == 2048,
                "JobRecord: keeps job metadata");
        JobRecord decoded = JobRecord.decode(r.encode());
        check(decoded != null && decoded.startedAtMillis() == r.startedAtMillis()
                        && decoded.durationMillis() == r.durationMillis()
                        && decoded.pages() == r.pages() && decoded.format().equals(r.format())
                        && decoded.profile().equals(r.profile()) && decoded.outcome() == r.outcome()
                        && decoded.bytesSent() == r.bytesSent(),
                "JobRecord: encodes and decodes all fields");
        check(r.describe().contains("2 страницы") && r.describe().contains("PDF")
                        && r.describe().contains("DEVICE_REPORTED_JOB_END"),
                "JobRecord: describe includes pages, format and outcome");
        JobRecord collated = new JobRecord(1700000000000L, 10, 4, 2, "PDF", "P",
                JobOutcome.DEVICE_REPORTED_JOB_END, 100);
        check(collated.describe().contains("4 страницы · 2 копии") && !collated.describe().contains("×"),
                "JobRecord: total already includes copies");

        check(JobRecord.decode(null) == null && JobRecord.decode("") == null
                        && JobRecord.decode("garbage") == null,
                "JobRecord: broken lines decode to null");
        check(JobRecord.decode("v1\tx\t1\t1\t1\tPDF\tP\tFAILED\t0") == null,
                "JobRecord: non-numeric fields decode to null");
        check(JobRecord.decode("v1\t1700000000000\t1\t1\t1\tPDF\tP\tNOT_AN_OUTCOME\t0") == null,
                "JobRecord: unknown outcome decodes to null");
        check(JobRecord.decode("v1\t1700000000000\t1\t1\t1\tNOT_A_FORMAT\tP\tFAILED\t0") == null,
                "JobRecord: unknown format decodes to null");
        check(JobRecord.decode("v2\t1700000000000\t1\t1\t1\tPDF\tP\tFAILED\t0") == null,
                "JobRecord: unknown version decodes to null");

        JobRecord tabbed = new JobRecord(1700000000000L, 0, 0, 1, "PDF", "P\nQ",
                JobOutcome.FAILED, 0);
        check("P Q".equals(tabbed.profile()) && JobRecord.decode(tabbed.encode()) != null,
                "JobRecord: newlines are sanitized so the line format survives");
        JobRecord unknownFormat = new JobRecord(1700000000000L, 0, 0, 1, "PD\tF", "P",
                JobOutcome.FAILED, 0);
        check("PD F".equals(unknownFormat.format()),
                "JobRecord: a tab in the format column is flattened");

        File dir = new File(System.getProperty("java.io.tmpdir"), "m1132-history-" + System.nanoTime());
        File file = new File(dir, "job-history.tsv");
        try {
            JobHistory history = new JobHistory(file);
            check(history.size() == 0, "JobHistory: missing file starts empty");
            history.add(record(1700000000000L, 1, JobOutcome.DEVICE_REPORTED_JOB_END));
            history.add(record(1700000001000L, 2, JobOutcome.FAILED));
            check(history.size() == 2 && history.records().get(0).pages() == 2,
                    "JobHistory: newest record comes first");

            JobHistory reloaded = new JobHistory(file);
            check(reloaded.size() == 2 && reloaded.records().get(1).pages() == 1,
                    "JobHistory: records survive a reload from disk");

            JobRecord pending = new JobRecord(1700000002000L, 0, 3, 2, "PDF", "HP",
                    JobOutcome.INTERRUPTED_UNKNOWN, 0);
            check(history.begin(pending) && history.size() == 2,
                    "JobHistory: active marker durable but hidden in live history");
            JobHistory restarted = new JobHistory(file);
            JobRecord recovered = restarted.records().get(0);
            check(restarted.size() == 3 && recovered.outcome() == JobOutcome.INTERRUPTED_UNKNOWN
                    && !recovered.outcome().confirmed() && recovered.copies() == 2
                    && recovered.pages() == 3 && !recovered.describe().contains("0 КБ"),
                    "JobHistory: restart shows unknown outcome without fake transfer metrics");
            check(new JobHistory(file).size() == 3, "JobHistory: repeated restart never duplicates marker");
            history.finish(record(1700000002000L, 0, JobOutcome.CANCELLED_BEFORE_TRANSFER));
            check(history.size() == 3 && history.flush() && new JobHistory(file).size() == 3
                    && new JobHistory(file).records().get(0).outcome() == JobOutcome.CANCELLED_BEFORE_TRANSFER,
                    "JobHistory: cancellation replaces marker once");
            check(history.begin(pending) && history.flush() && new JobHistory(file).size() == 4,
                    "JobHistory: delayed flush retains next marker even at identical timestamp");
            history.finish(record(1700000002000L, 6, JobOutcome.DEVICE_REPORTED_JOB_END));
            check(history.flush() && new JobHistory(file).records().get(0).outcome().confirmed(),
                    "JobHistory: success replaces only its own marker");
            File blocked = new File(file.getPath() + ".tmp");
            check(blocked.mkdir() && !history.begin(pending) && new JobHistory(file).size() == 4,
                    "JobHistory: failed marker write preserves previous records");
            blocked.delete();
            JobHistory interrupted = new JobHistory(file);
            check(interrupted.begin(pending) && blocked.mkdir(), "JobHistory: prepare failed final write");
            interrupted.finish(record(1700000002000L, 6, JobOutcome.DEVICE_REPORTED_JOB_END));
            check(!interrupted.flush() && new JobHistory(file).records().get(0).outcome()
                    == JobOutcome.INTERRUPTED_UNKNOWN, "JobHistory: failed final write retains fallback");
            blocked.delete();
            check(interrupted.flush() && new JobHistory(file).size() == 5,
                    "JobHistory: retry replaces fallback without duplication");

            try (java.io.FileWriter w = new java.io.FileWriter(file)) {
                w.write(record(1700000000000L, 1, JobOutcome.FAILED).encode() + "\n"
                        + record(1700000005000L, 2, JobOutcome.DEVICE_REPORTED_JOB_END).encode() + "\n");
            }
            check(new JobHistory(file).records().get(0).pages() == 2,
                    "JobHistory: records are sorted newest first even if the file is not");

            for (int i = 0; i < JobHistory.MAX_RECORDS + 5; i++) {
                reloaded.add(record(1700000002000L + i, 1, JobOutcome.FAILED));
            }
            check(reloaded.size() == JobHistory.MAX_RECORDS,
                    "JobHistory: capped at " + JobHistory.MAX_RECORDS + " records");
            check(reloaded.begin(pending) && new JobHistory(file).size() == JobHistory.MAX_RECORDS,
                    "JobHistory: active marker fits within history limit");

            JobHistory broken = new JobHistory(file);
            try (java.io.FileWriter w = new java.io.FileWriter(file)) {
                w.write("nonsense\nv1\tbroken\n");
            }
            check(new JobHistory(file).size() == 0, "JobHistory: broken file is skipped, not fatal");
            check(broken.size() > 0, "JobHistory: already loaded records stay in memory");

            File oversized = new File(dir, "oversized.tsv");
            byte[] junk = new byte[JobHistory.MAX_FILE_BYTES + 1];
            Arrays.fill(junk, (byte) 'x');
            try (FileOutputStream out = new FileOutputStream(oversized)) {
                out.write(junk);
            }
            check(new JobHistory(oversized).size() == 0,
                    "JobHistory: an oversized file is ignored instead of read into memory");
            oversized.delete();
        } finally {
            file.delete();
            dir.delete();
        }
    }

    private static void testDiagnosticsReport() {
        PrinterStatus status = new PrinterStatus("ДОКУМЕНТА", "10407", 1700000000000L, true);
        JobRecord job = record(1700000000000L, 2, JobOutcome.DEVICE_REPORTED_JOB_END);
        DiagnosticsReport report = new DiagnosticsReport(
                "0.1 (1)",
                "Android 16 (API 36), Xiaomi 23090RA98G",
                "HP LaserJet Pro M1132 (03f0:042a)",
                true, true, "/dev/bus/usb/001/002", 0x03F0, 0x042A,
                Arrays.asList("if0 alt0 class=7 sub=1 proto=2, endpoints=2",
                        "  ep 0x01 OUT bulk max=512 interval=0"),
                "MFG:Hewlett-Packard;MDL:HP LaserJet Professional M1132 MFP;",
                0x18, "Вписать, Авто, поля 0 мм; режим Порог, порог 128",
                status, Collections.singletonList(job), false);
        String text = report.render();
        check(text.contains("03f0:042a") && text.contains("/dev/bus/usb/001/002"),
                "Diagnostics: report shows VID:PID and USB path");
        check(text.contains("if0 alt0 class=7") && text.contains("ep 0x01 OUT bulk"),
                "Diagnostics: report shows interface and endpoint inventory");
        check(text.contains("MFG:Hewlett-Packard"), "Diagnostics: report shows the IEEE 1284 Device ID");
        check(text.contains("На экране принтера: «ДОКУМЕНТА»")
                        && text.contains("Код состояния: 10407 — принтер обрабатывает документ")
                        && text.contains("Задание завершено (JOB END): да"),
                "Diagnostics: last printer message includes display, explained code and job end");
        check(text.contains("PDF") && text.contains("2 страницы")
                        && text.contains("DEVICE_REPORTED_JOB_END"),
                "Diagnostics: history line keeps format, pages and outcome");
        check(!text.contains("content://") && !text.contains(".pdf,"),
                "Diagnostics: report contains no document references");

        String dirtyDeviceId = "MFG:HP;MDL:X;SERIALNO=AB123456;DES=User Name;CMD:PJL;";
        String cleanDeviceId = DiagnosticsReport.sanitizeDeviceId(dirtyDeviceId);
        check(cleanDeviceId.contains("MFG:HP") && cleanDeviceId.contains("CMD:PJL"),
                "Diagnostics: device ID keeps manufacturer and commands");
        check(!cleanDeviceId.contains("AB123456") && !cleanDeviceId.contains("User Name")
                        && !cleanDeviceId.contains("SERIALNO") && !cleanDeviceId.contains("DES="),
                "Diagnostics: serial number and free-form description are removed from the device ID");

        DiagnosticsReport injected = new DiagnosticsReport("0.1", "Android", "profile", true, true,
                "/dev/bus/usb/001/002", 1, 2, Arrays.asList("if0 line\nMALICIOUS"),
                "MFG:HP;MDL:X;", 0x18, "лист", new PrinterStatus("A\nB", "1\n2", 1L, false),
                Collections.<JobRecord>emptyList(), false);
        String injectedText = injected.render();
        check(!injectedText.contains("\nMALICIOUS") && !injectedText.contains("\nB")
                        && injectedText.contains("MALICIOUS") && injectedText.contains("A B"),
                "Diagnostics: multi-line device and printer text is flattened to one line");

        check(DiagnosticsReport.describePortStatus(0x18).contains("не сообщает об отсутствии бумаги")
                        && DiagnosticsReport.describePortStatus(0x18).contains("лоток выбран")
                        && DiagnosticsReport.describePortStatus(0x18).contains("ошибок нет"),
                "Diagnostics: port status 0x18 decodes paper, select and error bits");
        check(DiagnosticsReport.describePortStatus(0x20).contains("принтер сообщает, что нет бумаги"),
                "Diagnostics: port status bit 5 is paper empty");
        check(DiagnosticsReport.describePortStatus(0).contains("не сообщает об отсутствии бумаги")
                        && DiagnosticsReport.describePortStatus(0x38).contains("принтер сообщает, что нет бумаги"),
                "Diagnostics: paper signal is independent of select and error bits");
        check("не проверено — принтер не ответил".equals(DiagnosticsReport.describePortStatus(-1)),
                "Diagnostics: unknown port status stays unknown");
        check(DiagnosticsReport.describeDuration(12500).contains("12")
                        && DiagnosticsReport.describeDuration(90000).contains("мин"),
                "Diagnostics: duration formats seconds and minutes");
        TimeZone utc = TimeZone.getTimeZone("UTC");
        check("2023-11-14 22:13:20".equals(DiagnosticsReport.describeTime(1700000000000L, utc)),
                "Diagnostics: timestamps are formatted in the given time zone");
        check("—".equals(DiagnosticsReport.describeTime(0L, utc)),
                "Diagnostics: a missing timestamp is shown as a dash");

        DiagnosticsReport empty = new DiagnosticsReport("0.1 (1)", "Android", "profile", false, false,
                null, 0, 0, Collections.<String>emptyList(), null, -1, "лист",
                PrinterStatus.NONE, Collections.<JobRecord>emptyList(), true);
        String emptyText = empty.render();
        check(emptyText.contains("Принтер не найден")
                        && emptyText.contains("Принтер ещё не присылал сообщений")
                        && emptyText.contains("Печать сейчас: идёт задание"),
                "Diagnostics: empty state is explicit instead of blank");
        check("принтер обрабатывает документ".equals(PrinterCodes.describeCode("10407"))
                        && "принтер готов к работе".equals(PrinterCodes.describeCode("41004"))
                        && PrinterCodes.describeCode("99999") == null,
                "PrinterCodes: known codes explained, unknown codes stay uninterpreted");
        check(PrinterCodes.codeWithMeaning("99999").contains("пояснение не подтверждено")
                        && PrinterCodes.displayWithMeaning("Normal").contains("нормальная работа"),
                "PrinterCodes: unknown code and display text are shown without guessing");
    }

    // ---------------------------------------------------------------- document import
    private static void testFormatProbe() {
        check(FormatProbe.detect(bytes("%PDF-1.7"), 8) == DetectedFormat.PDF,
                "FormatProbe: %PDF- is PDF");
        check(FormatProbe.detect(bytes("junk junk %PDF-1.4"), 15) == DetectedFormat.PDF,
                "FormatProbe: PDF header found after leading junk");
        check(FormatProbe.detect(new byte[] {(byte) 0x00, (byte) 0x9F, (byte) 0xFF, 0x01}, 4)
                        == DetectedFormat.UNKNOWN,
                "FormatProbe: binary garbage is unknown");
        check(FormatProbe.detect(bytes("just a note"), 11) == DetectedFormat.TEXT,
                "FormatProbe: printable UTF-8 without a known signature is text");

        check(FormatProbe.detect(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, 4)
                        == DetectedFormat.JPEG,
                "FormatProbe: JPEG magic");
        check(FormatProbe.detect(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 8)
                        == DetectedFormat.PNG,
                "FormatProbe: PNG magic");
        check(FormatProbe.detect(bytes("GIF87a...."), 10) == DetectedFormat.GIF,
                "FormatProbe: GIF87a");
        check(FormatProbe.detect(bytes("GIF89a...."), 10) == DetectedFormat.GIF,
                "FormatProbe: GIF89a");
        check(FormatProbe.detect(bytes("BM12345678"), 10) == DetectedFormat.BMP,
                "FormatProbe: BMP magic");
        check(FormatProbe.detect(bytes("RIFF\0\0\0\0WEBPVP8 "), 16) == DetectedFormat.WEBP,
                "FormatProbe: RIFF/WEBP magic");
        check(FormatProbe.detect(bytes("RIFF\0\0\0\0WAVEfmt "), 16) == DetectedFormat.UNKNOWN,
                "FormatProbe: RIFF/WAVE is not an image");
        check(FormatProbe.detect(bytes("\0\0\0\30ftypheic\0\0\0\0"), 16) == DetectedFormat.HEIF,
                "FormatProbe: HEIC brand is HEIF");
        check(FormatProbe.detect(bytes("\0\0\0\30ftypmif1\0\0\0\0"), 16) == DetectedFormat.HEIF,
                "FormatProbe: generic mif1 brand is HEIF");
        check(FormatProbe.detect(bytes("\0\0\0\30ftypavif\0\0\0\0"), 16) == DetectedFormat.AVIF,
                "FormatProbe: AVIF brand is AVIF");
        check(FormatProbe.detect(bytes("\0\0\0\30ftypmp42\0\0\0\0"), 16) == DetectedFormat.UNKNOWN,
                "FormatProbe: an MP4 brand is not an image format we import");

        check(FormatProbe.detect(new byte[] {'%', 'P'}, 2) == DetectedFormat.TEXT,
                "FormatProbe: a truncated PDF header is treated as text");
        check(FormatProbe.detect(new byte[0], 0) == DetectedFormat.UNKNOWN,
                "FormatProbe: empty head is unknown");
        check(FormatProbe.detect(new byte[] {(byte) 0x00, (byte) 0x01}, 2) == DetectedFormat.UNKNOWN,
                "FormatProbe: binary garbage is unknown");

        check(DetectedFormat.PDF.mimeType().equals("application/pdf")
                        && DetectedFormat.UNKNOWN.mimeType().equals("application/octet-stream"),
                "FormatProbe: formats expose their MIME type");
    }

    private static void testExifTransform() {
        check(ExifTransform.of(0) == ExifTransform.NORMAL && ExifTransform.of(9) == ExifTransform.NORMAL
                        && ExifTransform.of(-3) == ExifTransform.NORMAL,
                "ExifTransform: values outside 1..8 are normal");

        ExifTransform t = ExifTransform.of(1);
        check(t.rotation() == 0 && !t.mirror(), "ExifTransform: 1 is identity");
        check(t.uprightWidth(100, 60) == 100 && t.uprightHeight(100, 60) == 60,
                "ExifTransform: 1 keeps dimensions");

        t = ExifTransform.of(2);
        check(t.rotation() == 0 && t.mirror(), "ExifTransform: 2 is a horizontal mirror");
        check(near(t.map(0, 0, 100, 60), 100, 0), "ExifTransform: 2 maps left edge to the right");

        t = ExifTransform.of(3);
        check(t.rotation() == 180 && !t.mirror(), "ExifTransform: 3 is a 180 rotation");
        check(near(t.map(0, 0, 100, 60), 100, 60), "ExifTransform: 3 maps top-left to bottom-right");

        t = ExifTransform.of(4);
        check(t.rotation() == 180 && t.mirror(), "ExifTransform: 4 is a vertical mirror");
        check(near(t.map(0, 0, 100, 60), 0, 60), "ExifTransform: 4 maps top-left to bottom-left");

        t = ExifTransform.of(5);
        check(t.rotation() == 90 && t.mirror(), "ExifTransform: 5 is transpose");
        check(t.uprightWidth(100, 60) == 60 && t.uprightHeight(100, 60) == 100,
                "ExifTransform: 5 swaps dimensions");
        check(near(t.map(0, 0, 100, 60), 0, 0) && near(t.map(100, 0, 100, 60), 0, 100)
                        && near(t.map(0, 60, 100, 60), 60, 0),
                "ExifTransform: 5 is a true transpose");

        t = ExifTransform.of(6);
        check(t.rotation() == 90 && !t.mirror(), "ExifTransform: 6 is a 90 clockwise rotation");
        check(t.uprightWidth(100, 60) == 60, "ExifTransform: 6 swaps dimensions");
        check(near(t.map(0, 0, 100, 60), 60, 0) && near(t.map(0, 60, 100, 60), 0, 0),
                "ExifTransform: 6 maps stored top-left to upright top-right");

        t = ExifTransform.of(7);
        check(t.rotation() == 270 && t.mirror(), "ExifTransform: 7 is transverse");
        check(near(t.map(0, 0, 100, 60), 60, 100) && near(t.map(100, 60, 100, 60), 0, 0),
                "ExifTransform: 7 maps stored top-left to upright bottom-right");

        t = ExifTransform.of(8);
        check(t.rotation() == 270 && !t.mirror(), "ExifTransform: 8 is a 270 clockwise rotation");
        check(near(t.map(0, 0, 100, 60), 0, 100) && near(t.map(100, 0, 100, 60), 0, 0),
                "ExifTransform: 8 maps stored top-left to upright bottom-left");

        for (int tag = 1; tag <= 8; tag++) {
            ExifTransform x = ExifTransform.of(tag);
            float[] p = x.map(0, 0, 120, 80);
            float uw = x.uprightWidth(120, 80);
            float uh = x.uprightHeight(120, 80);
            if (p[0] < -0.01f || p[1] < -0.01f || p[0] > uw + 0.01f || p[1] > uh + 0.01f) {
                check(false, "ExifTransform: tag " + tag + " maps the origin outside the upright image");
                return;
            }
        }
        check(true, "ExifTransform: every tag keeps the origin inside the upright image");
    }

    private static boolean near(float[] p, float x, float y) {
        return Math.abs(p[0] - x) < 0.01f && Math.abs(p[1] - y) < 0.01f;
    }

    private static void testFixtures(File dir) throws Exception {
        if (!dir.isDirectory()) {
            check(false, "Fixtures: directory not found: " + dir);
            return;
        }
        testGrayRendering(dir);
        String[][] expected = {
                {"page.png", "PNG"},
                {"photo.jpg", "JPEG"},
                {"photo.webp", "WEBP"},
                {"photo.bmp", "BMP"},
                {"animated.gif", "GIF"},
        };
        for (String[] item : expected) {
            File f = new File(dir, item[0]);
            if (!f.isFile()) {
                check(false, "Fixtures: missing " + item[0]);
                continue;
            }
            byte[] head = new byte[FormatProbe.PDF_SEARCH_LIMIT];
            int n;
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                n = in.read(head);
            }
            DetectedFormat got = FormatProbe.detect(head, n);
            check(got.name().equals(item[1]), "Fixtures: " + item[0] + " detected as " + got);
        }
        for (int tag = 1; tag <= 8; tag++) {
            File f = new File(dir, "orient-" + tag + ".jpg");
            if (!f.isFile()) {
                check(false, "Fixtures: missing orient-" + tag + ".jpg");
                continue;
            }
            byte[] head = new byte[64];
            int n;
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                n = in.read(head);
            }
            check(FormatProbe.detect(head, n) == DetectedFormat.JPEG,
                    "Fixtures: orient-" + tag + ".jpg is JPEG");
        }

        File heif = new File(dir, "not-a-real.heif");
        check(!heif.exists(), "Fixtures: no fake HEIF file is shipped");
    }

    /**
     * The page fixture has a mid-gray disc (luma 160). In threshold mode it must vanish (that is what the
     * default 128 threshold does), and in photo mode it must come back as a dot pattern. This is the exact
     * defect that made the disc disappear from a printed sheet.
     */
    private static void testGrayRendering(File dir) throws Exception {
        File png = new File(dir, "page.png");
        if (!png.isFile()) {
            check(false, "Gray: page.png missing");
            return;
        }
        BufferedImage img = ImageIO.read(png);
        if (img == null) {
            check(false, "Gray: page.png cannot be decoded");
            return;
        }
        int w = img.getWidth();
        int h = img.getHeight();
        int[] row = new int[Rasterizer.PAGE_W];
        int[] page = new int[Rasterizer.PAGE_W * h];
        Arrays.fill(page, 0xFFFFFFFF);
        for (int y = 0; y < h; y++) {
            img.getRGB(0, y, w, 1, row, 0, w);
            System.arraycopy(row, 0, page, y * Rasterizer.PAGE_W, w);
        }

        // Inside the disc but below the text lines that cross it, so only the gray fill is measured.
        int x1 = w / 3 + 20;
        int x2 = 2 * w / 3 - 20;
        int y1 = h - 130;
        int y2 = h - 85;

        byte[] threshold = new byte[Rasterizer.BPL * h];
        new Rasterizer(false, 128).packRows(page, h, threshold);
        long thresholdDots = dotsIn(threshold, x1, x2, y1, y2);

        byte[] dithered = new byte[Rasterizer.BPL * h];
        Rasterizer dither = new Rasterizer(true, 128);
        dither.startPage();
        dither.packRows(page, h, dithered);
        long ditherDots = dotsIn(dithered, x1, x2, y1, y2);

        long area = (long) (x2 - x1) * (y2 - y1);
        double ditherFraction = ditherDots / (double) area;
        check(thresholdDots == 0,
                "Gray: mid-gray disc is white in threshold mode (" + thresholdDots + " dots)");
        check(ditherFraction > 0.25 && ditherFraction < 0.75,
                "Gray: the same disc becomes a dot pattern in photo mode ("
                        + String.format("%.3f", ditherFraction) + ")");
    }

    private static long dotsIn(byte[] packed, int x1, int x2, int y1, int y2) {
        long n = 0;
        for (int y = y1; y < y2; y++) {
            for (int x = x1; x < x2; x++) {
                n += (packed[y * Rasterizer.BPL + (x >> 3)] >> (7 - (x & 7))) & 1;
            }
        }
        return n;
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void testImporterCatalog() {
        ImporterCatalog catalog = ImporterCatalog.withDefaults();
        check(catalog.importers().size() == 3, "ImporterCatalog: PDF, image and text importers registered");
        check("text".equals(catalog.resolve(DetectedFormat.TEXT, "text/plain", "notes.txt").importer().id()),
                "ImporterCatalog: text content goes to the text importer");

        ImporterCatalog.Match pdf = catalog.resolve(DetectedFormat.PDF, "application/pdf", "doc.pdf");
        check(pdf != null && "pdf".equals(pdf.importer().id()) && pdf.warnings().isEmpty(),
                "ImporterCatalog: PDF content goes to the PDF importer without warnings");

        ImporterCatalog.Match jpeg = catalog.resolve(DetectedFormat.JPEG, "application/pdf", "doc.pdf");
        check(jpeg != null && "image".equals(jpeg.importer().id()),
                "ImporterCatalog: content wins over a wrong MIME and extension");
        check(jpeg.warnings().size() == 2,
                "ImporterCatalog: wrong MIME and wrong extension are both reported");

        ImporterCatalog.Match png = catalog.resolve(DetectedFormat.PNG, "image/png", "scan.png");
        check(png != null && "image".equals(png.importer().id()) && png.warnings().isEmpty(),
                "ImporterCatalog: PNG content and matching hints go to the image importer");

        check(catalog.resolve(DetectedFormat.UNKNOWN, "application/pdf", "doc.pdf") == null,
                "ImporterCatalog: unknown signature is not accepted even with a PDF MIME type");
        check(catalog.resolve(DetectedFormat.HEIF, "image/heif", "photo.heic") == null,
                "ImporterCatalog: HEIF is recognised but has no importer");
        check(catalog.resolve(DetectedFormat.AVIF, "image/avif", "photo.avif") == null,
                "ImporterCatalog: AVIF is recognised but has no importer");
        check(catalog.resolve(DetectedFormat.PDF, null, null) != null,
                "ImporterCatalog: missing hints are not a warning");

        String names = String.join(",", catalog.safMimeTypes());
        check(names.contains("application/pdf") && names.contains("image/*") && names.contains("text/plain"),
                "ImporterCatalog: SAF filters cover the registered importers (" + names + ")");

        boolean duplicateRejected = false;
        try {
            new ImporterCatalog(Arrays.asList(ImporterCatalog.PDF, ImporterCatalog.PDF));
        } catch (IllegalArgumentException e) {
            duplicateRejected = true;
        }
        check(duplicateRejected, "ImporterCatalog: duplicate importer ids are rejected");
    }

    private static void testImportLimits() throws IOException {
        ImportLimits batch = new ImportLimits(10, 5, 1000, 100, 4, 20);
        check(batch.forSelection(3).maxDecodedPixels() == 33 && batch.forSelection(1) == batch,
                "ImportLimits: split decoded pixel budget without rounding up");
        check(batch.imageSample(10, 10) == 1 && batch.imageSample(21, 20) == 4,
                "ImportLimits: ceil both dimensions at odd sample boundaries");
        check(batch.imageSample(201, 1) == 4 && batch.imageSample(1, 201) == 4,
                "ImportLimits: narrow dimension never rounds to zero");
        check(throwsOn(IOException.class, () -> new ImportLimits(10, 5, 1000, 1)
                .imageSample(Integer.MAX_VALUE, 1)), "ImportLimits: sample overflow rejected");
        ImportLimits last = batch.remainingAfter(9);
        check(last.maxInputBytes() == 1 && batch.maxInputBytes() == 10
                        && last.maxTextChars() == 20 && last.maxPages() == 5,
                "ImportLimits: only remaining bytes available to next file");
        check(throwsOn(IOException.class, () -> batch.remainingAfter(10)),
                "ImportLimits: no additional file after exact cap");
        check(throwsOn(IOException.class, () -> batch.remainingAfter(Long.MAX_VALUE)),
                "ImportLimits: reject overflow before subtracting");
        ImportLimits d = ImportLimits.defaults();
        check(d.maxInputBytes() > 0 && d.maxPages() > 0 && d.maxCopyMillis() > 0
                        && d.maxDecodedPixels() > 0,
                "ImportLimits: defaults are positive");
        check(ImportLimits.defaults().maxPages() <= 1000,
                "ImportLimits: default page cap stays small enough to render");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new ImportLimits(0, 10, 10, 10);
            }
        }), "ImportLimits: zero input size rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new ImportLimits(10, 0, 10, 10);
            }
        }), "ImportLimits: zero page cap rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new ImportLimits(10, 10, -1, 10);
            }
        }), "ImportLimits: negative time limit rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new ImportLimits(10, 10, 10, 0);
            }
        }), "ImportLimits: zero pixel cap rejected");
    }

    private static void testDocumentMetadata() {
        DocumentMetadata m = new DocumentMetadata("scan.pdf", DetectedFormat.PDF, "pdf", 3, 1024,
                Arrays.asList("hint"));
        check(m.name().equals("scan.pdf") && m.format() == DetectedFormat.PDF && m.pageCount() == 3
                        && m.sizeBytes() == 1024 && m.warnings().size() == 1,
                "DocumentMetadata: keeps name, format, pages, size and warnings");
        check(m.mimeType().equals("application/pdf"), "DocumentMetadata: MIME comes from the format");

        DocumentMetadata unnamed = new DocumentMetadata(null, DetectedFormat.JPEG, "image", 1, 0,
                null);
        check("Документ".equals(unnamed.name()) && unnamed.warnings().isEmpty(),
                "DocumentMetadata: missing name and warnings get safe defaults");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new DocumentMetadata("x", DetectedFormat.PDF, "pdf", 0, 10, null);
            }
        }), "DocumentMetadata: zero pages rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new DocumentMetadata("x", DetectedFormat.PDF, "pdf", 1, -1, null);
            }
        }), "DocumentMetadata: negative size rejected");

        check(!m.imagesOnly(), "DocumentMetadata: a PDF is not an image-only document");
        check(new DocumentMetadata("x", DetectedFormat.JPEG, "image", 1, 1, null).imagesOnly(),
                "DocumentMetadata: a JPEG is an image-only document");
        check(new DocumentMetadata("3 файла", DetectedFormat.MIXED, "composite", 3, 10, null, true)
                        .imagesOnly(),
                "DocumentMetadata: a composite of images keeps the image-only flag");
        check(!new DocumentMetadata("2 файла", DetectedFormat.MIXED, "composite", 2, 10, null, false)
                        .imagesOnly(),
                "DocumentMetadata: a mixed composite is not image-only");
    }

    // ---------------------------------------------------------------- PageOrder
    private static void testPageOrder() {
        java.util.List<PageOrder.Entry> entries = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) entries.add(new PageOrder.Entry(0, i));
        PageOrder order = new PageOrder(entries);
        check(order.size() == 4 && order.get(2).page() == 2,
                "PageOrder: keeps the given order");

        order.move(3, 0);
        check(order.get(0).page() == 3 && order.get(1).page() == 0,
                "PageOrder: moving a page keeps the rest in order");
        order.move(0, 3);
        check(order.get(3).page() == 3 && order.get(0).page() == 0,
                "PageOrder: moving back restores the order");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                order.move(0, 9);
            }
        }), "PageOrder: move outside the order is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                order.move(-1, 0);
            }
        }), "PageOrder: negative move is rejected");

        order.remove(1);
        check(order.size() == 3 && order.get(0).page() == 0 && order.get(1).page() == 2,
                "PageOrder: removing a page closes the gap");

        PageOrder single = new PageOrder(java.util.Collections.singletonList(new PageOrder.Entry(0, 0)));
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                single.remove(0);
            }
        }), "PageOrder: the last page cannot be removed");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PageOrder(java.util.Collections.<PageOrder.Entry>emptyList());
            }
        }), "PageOrder: an empty order is rejected");

        check(new PageOrder(java.util.Collections.singletonList(new PageOrder.Entry(2, 7)))
                        .get(0).source() == 2,
                "PageOrder: entries keep their source index");
    }

    // ---------------------------------------------------------------- geometry and dither
    private static void testPageGeometry() {
        PageGeometry g = PageGeometry.A4_600;
        check(g.width() == 4960 && g.height() == 7016, "Geometry: A4 raster is 4960x7016");
        check(g.printableWidth() == 4960 - 2 * Rasterizer.CLIP_X
                        && g.printableHeight() == 7016 - 2 * Rasterizer.CLIP_Y,
                "Geometry: printable area matches the driver clip");
        check(g.printableX() == Rasterizer.CLIP_X && g.printableY() == Rasterizer.CLIP_Y,
                "Geometry: printable origin matches the driver clip");
        check(g.mm(25.4f) == 600, "Geometry: millimetres convert at 600 dpi");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PageGeometry(1000, 1000, 600, 10, 600, 10, 600);
            }
        }), "Geometry: margins that leave no area are rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PageGeometry(0, 1000, 0, 0, 0, 0, 600);
            }
        }), "Geometry: zero page size is rejected");

        PageGeometry inset = PageGeometry.A4_600.inset(100, 200, 300, 400);
        check(inset.width() == 4960 && inset.height() == 7016
                        && inset.left() == Rasterizer.CLIP_X + 100 && inset.top() == Rasterizer.CLIP_Y + 200
                        && inset.printableWidth() == PageGeometry.A4_600.printableWidth() - 400
                        && inset.printableHeight() == PageGeometry.A4_600.printableHeight() - 600,
                "Geometry: inset adds margins to the printable area");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                PageGeometry.A4_600.inset(-1, 0, 0, 0);
            }
        }), "Geometry: negative inset is rejected");
    }

    // ---------------------------------------------------------------- page layout
    private static void testPageLayout() {
        PageGeometry base = PageGeometry.A4_600;
        PageLayout defaults = PageLayout.DEFAULT;
        check(defaults.fit() == PageLayout.Fit.FIT
                        && defaults.orientation() == PageLayout.Orientation.AUTO
                        && defaults.marginMm() == 0,
                "PageLayout: defaults are fit/auto/no extra margins");
        check(defaults.geometry(base) == base, "PageLayout: zero margins keep the profile geometry");

        PageLayout ten = new PageLayout(PageLayout.Fit.FIT, PageLayout.Orientation.AUTO, 10);
        PageGeometry inset = ten.geometry(base);
        int mm10 = base.mm(10);
        check(inset.printableX() == Rasterizer.CLIP_X + mm10
                        && inset.printableWidth() == base.printableWidth() - 2 * mm10
                        && inset.printableHeight() == base.printableHeight() - 2 * mm10,
                "PageLayout: extra margins shrink the printable area on both sides");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PageLayout(PageLayout.Fit.FIT, PageLayout.Orientation.AUTO, PageLayout.MAX_MARGIN_MM + 1);
            }
        }), "PageLayout: margins above the maximum are rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new PageLayout(null, PageLayout.Orientation.AUTO, 0);
            }
        }), "PageLayout: a missing fit mode is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                ten.geometry(new PageGeometry(1000, 1000, 480, 10, 480, 10, 600));
            }
        }), "PageLayout: margins that leave no printable area are rejected");

        check(defaults.rotated(842, 595, inset), "PageLayout: AUTO turns landscape content on a portrait sheet");
        check(!defaults.rotated(595, 842, inset), "PageLayout: AUTO keeps portrait content upright");
        PageLayout portrait = new PageLayout(PageLayout.Fit.FIT, PageLayout.Orientation.PORTRAIT, 0);
        check(!portrait.rotated(842, 595, inset), "PageLayout: PORTRAIT leaves landscape content unrotated");
        PageLayout landscape = new PageLayout(PageLayout.Fit.FIT, PageLayout.Orientation.LANDSCAPE, 0);
        check(landscape.rotated(595, 842, inset), "PageLayout: LANDSCAPE turns portrait content");
        check(!landscape.rotated(842, 595, inset), "PageLayout: LANDSCAPE leaves landscape content upright");

        // 4:3 image, rotated to portrait: 3000 x 4000 in the printable box.
        Placement fit = ten.place(4000, 3000, inset, 1f);
        PageLayout fill = new PageLayout(PageLayout.Fit.FILL, PageLayout.Orientation.AUTO, 10);
        Placement filled = fill.place(4000, 3000, inset, 1f);
        check(filled.scale > fit.scale, "PageLayout: FILL scales up past FIT");
        check(Math.abs(filled.scale * 4000 - inset.printableHeight()) < 1f,
                "PageLayout: FILL makes the content cover the box height");
        check(filled.scale * 3000 > inset.printableWidth(),
                "PageLayout: FILL lets the content overflow the box width");

        PageLayout actual = new PageLayout(PageLayout.Fit.ACTUAL, PageLayout.Orientation.AUTO, 10);
        check(Math.abs(actual.place(4000, 3000, inset, 1f).scale - 1f) < 1e-6f,
                "PageLayout: ACTUAL keeps image pixels 1:1");
        check(Math.abs(actual.place(595, 842, inset, 600f / 72f).scale - 600f / 72f) < 1e-4f,
                "PageLayout: ACTUAL maps PDF points at the sheet resolution");

        check(new PageLayout(PageLayout.Fit.FILL, PageLayout.Orientation.PORTRAIT, 5)
                        .equals(new PageLayout(PageLayout.Fit.FILL, PageLayout.Orientation.PORTRAIT, 5)),
                "PageLayout: value equality");
        check(!ten.equals(new PageLayout(PageLayout.Fit.FILL, PageLayout.Orientation.AUTO, 10)),
                "PageLayout: different fit modes are not equal");
    }

    // ---------------------------------------------------------------- tone
    private static void testTone() {
        Tone neutral = Tone.DEFAULT;
        boolean identity = true;
        for (int i = 0; i < 256; i++) identity &= neutral.map(i) == i;
        check(identity && neutral.isNeutral(), "Tone: defaults are neutral");

        Tone bright = new Tone(50, 0, 100, false);
        check(bright.map(128) > 128 && bright.map(255) == 255 && bright.map(0) > 0,
                "Tone: brightness lifts all levels and clamps white");
        Tone dark = new Tone(-50, 0, 100, false);
        check(dark.map(128) < 128, "Tone: negative brightness darkens mid gray");

        Tone inverted = new Tone(0, 0, 100, true);
        check(inverted.map(0) == 255 && inverted.map(255) == 0 && inverted.map(128) == 127,
                "Tone: invert flips the scale");

        Tone gammaUp = new Tone(0, 0, 200, false);
        Tone gammaDown = new Tone(0, 0, 50, false);
        check(gammaUp.map(64) > 64, "Tone: gamma above 1.0 lightens shadows");
        check(gammaDown.map(64) < 64, "Tone: gamma below 1.0 darkens shadows");

        Tone contrastUp = new Tone(0, 100, 100, false);
        check(contrastUp.map(200) > 200 && contrastUp.map(50) < 50,
                "Tone: contrast pushes values away from mid gray");

        Tone[] all = {neutral, bright, dark, inverted, gammaUp, gammaDown, contrastUp,
                new Tone(-30, 40, 150, true)};
        boolean monotonic = true;
        for (Tone t : all) {
            boolean increasing = t.map(255) >= t.map(0);
            for (int i = 1; i < 256; i++) {
                monotonic &= increasing ? t.map(i) >= t.map(i - 1) : t.map(i) <= t.map(i - 1);
            }
        }
        check(monotonic, "Tone: every lookup table is monotonic");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new Tone(Tone.MAX_BRIGHTNESS + 1, 0, 100, false);
            }
        }), "Tone: brightness above the maximum is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                new Tone(0, 0, Tone.MIN_GAMMA_PERCENT - 1, false);
            }
        }), "Tone: gamma below the minimum is rejected");

        // The rasterizer must use the tone: -100 brightness darkens light gray below threshold 128.
        int width = 64;
        int[] lightGray = new int[width];
        Arrays.fill(lightGray, 0xFFC8C8C8);          // luma 200
        byte[] plain = new byte[width / 8];
        new Rasterizer(Rasterizer.Mode.THRESHOLD, 128, width).packRows(lightGray, 1, plain);
        check(plain[0] == 0, "Tone: light gray stays white at threshold 128 without adjustments");
        byte[] darkened = new byte[width / 8];
        new Rasterizer(Rasterizer.Mode.THRESHOLD, 128, width,
                new Tone(Tone.MIN_BRIGHTNESS, 0, 100, false)).packRows(lightGray, 1, darkened);
        check((darkened[0] & 0xFF) == 0xFF, "Tone: negative brightness moves light gray below the threshold");

        int[] midGray = new int[width];
        Arrays.fill(midGray, 0xFF808080);            // luma 128
        byte[] flipped = new byte[width / 8];
        new Rasterizer(Rasterizer.Mode.THRESHOLD, 128, width, inverted).packRows(midGray, 1, flipped);
        check((flipped[0] & 0xFF) == 0xFF, "Tone: inversion makes mid gray print black");
    }

    private static long dots(int[] pixels, Rasterizer.Mode mode, int threshold, int width, int rows) {
        Rasterizer r = new Rasterizer(mode, threshold, width);
        byte[] packed = new byte[r.bytesPerLine() * rows];
        r.startPage();
        r.packRows(pixels, rows, packed);
        long n = 0;
        for (byte b : packed) n += Integer.bitCount(b & 0xFF);
        return n;
    }

    private static void testDitherModes() {
        int width = 64;
        int rows = 64;
        int[] white = new int[width * rows];
        Arrays.fill(white, 0xFFFFFFFF);
        int[] black = new int[width * rows];
        Arrays.fill(black, 0xFF000000);
        int[] gray = new int[width * rows];
        Arrays.fill(gray, 0xFF808080);      // luma 128

        for (Rasterizer.Mode mode : Rasterizer.Mode.values()) {
            check(dots(white, mode, 128, width, rows) == 0,
                    "Dither " + mode + ": white stays white");
            check(dots(black, mode, 128, width, rows) == (long) width * rows,
                    "Dither " + mode + ": black is fully black");
            double fraction = dots(gray, mode, 128, width, rows) / (double) (width * rows);
            if (mode == Rasterizer.Mode.THRESHOLD) {
                check(fraction == 0.0, "Dither THRESHOLD: luma 128 is not below threshold 128");
            } else {
                check(fraction > 0.3 && fraction < 0.7,
                        "Dither " + mode + ": mid gray gives a dot pattern ("
                                + String.format("%.3f", fraction) + ")");
            }
        }

        // The threshold slider must change the result in every mode.
        int dark = (int) dots(gray, Rasterizer.Mode.THRESHOLD, 200, width, rows);
        check(dark == width * rows, "Dither: threshold 200 makes luma 128 fully black");
        int light = (int) dots(gray, Rasterizer.Mode.THRESHOLD, 100, width, rows);
        check(light == 0, "Dither: threshold 100 keeps luma 128 white");
        double bayerDark = dots(gray, Rasterizer.Mode.BAYER, 200, width, rows) / (double) (width * rows);
        double bayerLight = dots(gray, Rasterizer.Mode.BAYER, 60, width, rows) / (double) (width * rows);
        check(bayerDark > bayerLight, "Dither: Bayer honours the threshold too ("
                + String.format("%.2f", bayerDark) + " > " + String.format("%.2f", bayerLight) + ")");

        // Determinism: same input, same output.
        int[] noise = new int[width * rows];
        for (int i = 0; i < noise.length; i++) {
            int v = (i * 37) & 0xFF;
            noise[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        for (Rasterizer.Mode mode : Rasterizer.Mode.values()) {
            check(dots(noise, mode, 128, width, rows) == dots(noise, mode, 128, width, rows),
                    "Dither " + mode + ": output is deterministic");
        }

        // Unpack must restore black and white exactly for the preview path.
        int[] packedSource = new int[width * rows];
        Arrays.fill(packedSource, 0xFF808080);
        Rasterizer r = new Rasterizer(Rasterizer.Mode.THRESHOLD, 200, width);
        byte[] packed = new byte[r.bytesPerLine() * rows];
        r.startPage();
        r.packRows(packedSource, rows, packed);
        int[] unpacked = new int[width * rows];
        Rasterizer.unpack(packed, width, rows, unpacked);
        boolean pure = true;
        for (int p : unpacked) pure &= p == 0xFF000000 || p == 0xFFFFFFFF;
        check(pure, "Dither: unpack produces only black and white pixels");
    }

    // ---------------------------------------------------------------- text
    private static void testTextLimits(File file) throws IOException {
        ImportLimits limits = new ImportLimits(1024, 5, 1000, 100, 1, 2);
        for (String value : new String[] {"ab", "\ufeff中文", "😀"}) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(value.getBytes(StandardCharsets.UTF_8));
            }
            check(TextEncoding.read(file, limits).equals(value.replace("\ufeff", "")),
                    "TextEncoding: exact limit including multibyte text");
        }
        for (String value : new String[] {"abc", "0123456789", "\ufeffa\0"}) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(value.getBytes(StandardCharsets.UTF_8));
            }
            check(throwsOn(IOException.class, () -> TextEncoding.read(file, limits)),
                    "TextEncoding: reject over-limit or binary text");
        }
    }

    private static void testTextEncoding() {
        byte[] utf8 = "Привет, мир".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        TextEncoding.Decoded plain = TextEncoding.decode(utf8);
        check("Привет, мир".equals(plain.text()) && !plain.hadBom()
                        && plain.charset() == java.nio.charset.StandardCharsets.UTF_8,
                "TextEncoding: plain UTF-8 decoded");

        byte[] withBom = new byte[utf8.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(utf8, 0, withBom, 3, utf8.length);
        TextEncoding.Decoded bom = TextEncoding.decode(withBom);
        check("Привет, мир".equals(bom.text()) && bom.hadBom(),
                "TextEncoding: UTF-8 BOM is stripped");

        byte[] le = "Привет".getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        byte[] leBom = new byte[le.length + 2];
        leBom[0] = (byte) 0xFF;
        leBom[1] = (byte) 0xFE;
        System.arraycopy(le, 0, leBom, 2, le.length);
        check("Привет".equals(TextEncoding.decode(leBom).text()),
                "TextEncoding: UTF-16LE BOM decoded");

        byte[] be = "Привет".getBytes(java.nio.charset.StandardCharsets.UTF_16BE);
        byte[] beBom = new byte[be.length + 2];
        beBom[0] = (byte) 0xFE;
        beBom[1] = (byte) 0xFF;
        System.arraycopy(be, 0, beBom, 2, be.length);
        check("Привет".equals(TextEncoding.decode(beBom).text()),
                "TextEncoding: UTF-16BE BOM decoded");

        byte[] cp1251 = new byte[] {(byte) 0xCF, (byte) 0xF0, (byte) 0xE8, (byte) 0xE2, (byte) 0xE5,
                (byte) 0xF2};
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                TextEncoding.decode(cp1251);
            }
        }), "TextEncoding: windows-1251 bytes are not guessed");

        check(TextEncoding.looksLikeText("hello".getBytes(StandardCharsets.US_ASCII)),
                "TextEncoding: ASCII looks like text");
        check(TextEncoding.looksLikeText(utf8), "TextEncoding: UTF-8 Cyrillic looks like text");
        byte[] truncated = Arrays.copyOf(utf8, 3);          // ends inside a two-byte character
        check(TextEncoding.looksLikeText(truncated),
                "TextEncoding: a head ending mid-character still looks like text");
        check(!TextEncoding.looksLikeText(new byte[] {1, 2, 0, 4}), "TextEncoding: NUL bytes are not text");
        check(!TextEncoding.looksLikeText(cp1251), "TextEncoding: invalid UTF-8 is not text");
        check(!TextEncoding.looksLikeText(new byte[0]), "TextEncoding: empty head is not text");
    }

    private static TextLayout.Metrics fakeMetrics(final int charWidth, final int lineHeight) {
        return new TextLayout.Metrics() {
            @Override
            public float width(String s, int start, int end) {
                return (end - start) * (float) charWidth;
            }

            @Override
            public float lineHeight() {
                return lineHeight;
            }
        };
    }

    private static void testTextLayout() {
        long[] measured = {0};
        String dense = new String(new char[10000]).replace('\0', 'x');
        List<String> pieces = TextLayout.wrap(dense, new TextLayout.Metrics() {
            public float width(String s, int start, int end) {
                measured[0] += end - start;
                return end - start;
            }
            public float lineHeight() { return 1; }
        }, 20);
        check(pieces.size() == 500 && measured[0] < 20L * dense.length(),
                "TextLayout: long unbroken lines have bounded measurement cost");
        check(TextLayout.wrap("😀😀", fakeMetrics(1, 1), 1).equals(Arrays.asList("😀", "😀")),
                "TextLayout: do not split surrogate pairs");
        check(TextLayout.splitLines("a\nb\r\nc\rd").equals(Arrays.asList("a", "b", "c", "d")),
                "TextLayout: LF, CRLF and CR split lines");
        check(TextLayout.splitLines("one").equals(java.util.Collections.singletonList("one")),
                "TextLayout: a single line stays one line");

        check("a   b".equals(TextLayout.expandTabs("a\tb", 4)), "TextLayout: tab advances to the stop");
        check("        x".equals(TextLayout.expandTabs("\t\tx", 4)),
                "TextLayout: two tabs advance to the second stop");

        TextLayout.Metrics m = fakeMetrics(10, 20);
        check(TextLayout.wrap("0123456789ABCDEF", m, 100).size() == 2,
                "TextLayout: a long line is split into fitting pieces");
        check(TextLayout.wrap("hello world foo", m, 60).get(0).equals("hello "),
                "TextLayout: wrapping prefers a space boundary");
        check(TextLayout.wrap("", m, 100).size() == 1 && TextLayout.wrap("", m, 100).get(0).isEmpty(),
                "TextLayout: an empty line is preserved");

        TextLayout.Metrics tooWide = fakeMetrics(1000, 20);
        check(TextLayout.wrap("abc", tooWide, 100).size() == 3,
                "TextLayout: an over-wide character gets its own line and does not loop");

        TextLayout.Result result = TextLayout.paginate("1\n2\n3\n4\n5\n6\n7\n8\n9", m, 200, 100, 10, 10,
                4, 10);
        check(result.pages().size() == 3 && result.truncatedLines() == 0,
                "TextLayout: nine lines at four per page become three pages");
        check(result.pages().get(0).lines().size() == 4
                        && result.pages().get(2).lines().size() == 1,
                "TextLayout: the last page holds the remainder");

        TextLayout.Result capped = TextLayout.paginate("1\n2\n3\n4\n5\n6\n7\n8\n9", m, 200, 100, 10,
                10, 4, 2);
        check(capped.pages().size() == 2 && capped.truncatedLines() == 1,
                "TextLayout: the page cap is respected and truncation is reported");
        result.requireComplete();
        check(throwsOn(IllegalArgumentException.class, capped::requireComplete),
                "TextLayout: incomplete text cannot be printed");

        TextLayout.Result longLine = TextLayout.paginate(
                "0123456789012345678901234567890123456789", m, 200, 100, 10, 10, 4, 10);
        check(longLine.pages().get(0).lines().size() == 3,
                "TextLayout: a wrapped line consumes several line slots");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                TextLayout.paginate("x", m, 10, 10, 10, 10, 4, 10);
            }
        }), "TextLayout: a page without usable area is rejected");
    }

    private static void testCompositeReflow() throws Exception {
        class Child implements PageSource {
            int count = 2;
            public int pageCount() { return count; }
            public void applyLayout(PageLayout layout) {}
            public void beginPage(int index) {}
            public void drawBand(android.graphics.Bitmap bitmap, int y) {}
            public void endPage() {}
            public android.graphics.Bitmap preview(int index, int size) { return null; }
            public void close() {}
        }
        Child first = new Child(), second = new Child();
        CompositeDocumentSource source = new CompositeDocumentSource(Arrays.asList(first, second));
        source.movePage(0, 3);
        source.removePage(1);
        PrintSettings settings = PrintSettings.fromText("", 3, 1, 3, false, Rasterizer.Mode.THRESHOLD, 128);
        Call start = () -> new PrintJobRequest("test", source, settings, PrinterProfile.M1132);
        start.run();
        first.count = 3;
        second.count = 1;
        check(throwsOn(IllegalArgumentException.class, start),
                "Composite: unchanged total cannot hide changed child page counts");
        first.count = second.count = 2;
        start.run();
        check(source.pageCount() == 3, "Composite: restoring layout preserves manual edits");

        class ReflowChild extends Child {
            @Override
            public void applyLayout(PageLayout layout) {
                count = layout.marginMm() == 0 ? 2 : 1;
            }
        }
        ReflowChild left = new ReflowChild(), right = new ReflowChild();
        CompositeDocumentSource unedited = new CompositeDocumentSource(Arrays.asList(left, right));
        PageLayout pressed = new PageLayout(PageLayout.Fit.FIT, PageLayout.Orientation.AUTO, 25);
        unedited.applyLayout(pressed);
        check(unedited.pageCount() == 2 && left.count == 1 && right.count == 1,
                "Composite: reflow rebuilds an unedited page order");
        unedited.beginPage(1);
        unedited.endPage();
        unedited.requireComplete();

        ReflowChild editedLeft = new ReflowChild(), editedRight = new ReflowChild();
        CompositeDocumentSource edited = new CompositeDocumentSource(Arrays.asList(editedLeft, editedRight));
        edited.movePage(0, 1);
        boolean refused = false;
        try {
            edited.applyLayout(pressed);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        check(refused && edited.pageCount() == 4 && editedLeft.count == 2 && editedRight.count == 2,
                "Composite: reflow with manual edits is refused and rolled back");
        edited.requireComplete();
    }

    private static void testPdfHeaderBoundary() {
        byte[] head = new byte[FormatProbe.PDF_SEARCH_LIMIT];
        Arrays.fill(head, (byte) 'a');
        head[1020] = '%';
        head[1021] = 'P';
        head[1022] = 'D';
        head[1023] = 'F';
        check(FormatProbe.detect(head, head.length) == DetectedFormat.TEXT,
                "FormatProbe: truncated %PDF at the end of the search window stays text");
        System.arraycopy("%PDF-".getBytes(StandardCharsets.US_ASCII), 0, head, 1019, 5);
        check(FormatProbe.detect(head, head.length) == DetectedFormat.PDF,
                "FormatProbe: complete %PDF- ending at byte 1023 is detected");
    }

    private static void testCsv() {
        CsvParser.Table simple = CsvParser.parse("a,b\n1,2\n", 100, 10);
        check(simple.rows().size() == 2 && simple.delimiter() == ',',
                "Csv: comma table parsed");
        check(simple.rows().get(1).equals(Arrays.asList("1", "2")), "Csv: fields split by delimiter");

        CsvParser.Table quoted = CsvParser.parse("\"a,b\",c\n\"he said \"\"hi\"\"\",2", 100, 10);
        check(quoted.rows().get(0).equals(Arrays.asList("a,b", "c")),
                "Csv: a delimiter inside quotes stays in the field");
        check(quoted.rows().get(1).equals(Arrays.asList("he said \"hi\"", "2")),
                "Csv: doubled quotes become one quote");

        CsvParser.Table multiline = CsvParser.parse("\"line1\nline2\",x", 100, 10);
        check(multiline.rows().get(0).get(0).equals("line1\nline2"),
                "Csv: a newline inside quotes stays in the cell");

        check(CsvParser.detectDelimiter("a;b;c\n1;2;3") == ';', "Csv: semicolon delimiter detected");
        check(CsvParser.detectDelimiter("a\tb\tc") == '\t', "Csv: tab delimiter detected");
        check(CsvParser.detectDelimiter("a;\"b;c\"") == ';', "Csv: quoted delimiters are not counted");

        check(CsvParser.looksLikeTable("a;b;c\n1;2;3"), "Csv: semicolons suggest a table");
        check(CsvParser.looksLikeTable("a\tb\tc"), "Csv: tabs suggest a table");
        check(CsvParser.looksLikeTable("a,b,c"), "Csv: three comma fields suggest a table");
        check(!CsvParser.looksLikeTable("Привет, мир"), "Csv: a single comma stays prose");
        check(!CsvParser.looksLikeTable("just text"), "Csv: plain text is not a table");
        check(!CsvParser.looksLikeTable(""), "Csv: empty head is not a table");

        CsvParser.Table ragged = CsvParser.parse("a,b,c\n1", 100, 10);
        check(ragged.rows().get(1).equals(Arrays.asList("1", "", "")),
                "Csv: short rows are padded to the column count");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                CsvParser.parse("", 100, 10);
            }
        }), "Csv: empty input is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                CsvParser.parse("a,b\n1,2", 1, 10);
            }
        }), "Csv: the row limit is enforced");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                CsvParser.parse("a,b,c\n1,2,3", 100, 2);
            }
        }), "Csv: the column limit is enforced");

        List<List<String>> table = new java.util.ArrayList<>();
        table.add(Arrays.asList("h1", "h2"));
        for (int i = 0; i < 8; i++) table.add(Arrays.asList("r" + i, "value " + i));
        TextLayout.Metrics m = fakeMetrics(10, 20);
        CsvLayout.Result layout = CsvLayout.paginate(table, m, 400, 100, 10, 10);
        check(layout.pages().size() > 1, "CsvLayout: many rows span several pages");
        boolean headerEverywhere = true;
        for (CsvLayout.Page page : layout.pages()) {
            headerEverywhere &= !page.rows().isEmpty() && page.rows().get(0).header();
        }
        check(headerEverywhere, "CsvLayout: the header row is repeated on every page");
        int dataRows = 0;
        for (CsvLayout.Page page : layout.pages()) {
            for (CsvLayout.Row row : page.rows()) if (!row.header()) dataRows++;
        }
        check(dataRows == 8, "CsvLayout: every data row is printed once");
        CsvLayout.paginate(table, m, 400, 100, 10, layout.pages().size()).requireComplete();
        check(throwsOn(IllegalArgumentException.class,
                () -> CsvLayout.paginate(table, m, 400, 100, 10, 1).requireComplete()),
                "CsvLayout: refusing a partial table at the page cap");
        check(throwsOn(IllegalArgumentException.class,
                () -> CsvLayout.paginate(table, m, 400, 50, 10, 10).requireComplete()),
                "CsvLayout: row cannot fit below repeated header");

        List<Float> widths = CsvLayout.columnWidths(table, m, 100, 10);
        float total = 0;
        for (float w : widths) total += w;
        check(total + widths.size() * 10 <= 100, "CsvLayout: columns are scaled to fit the page");

        List<List<String>> wide = java.util.Collections.singletonList(
                Arrays.asList("0123456789012345678901234567890123456789", "b"));
        CsvLayout.Result wrapped = CsvLayout.paginate(wide, m, 200, 1000, 10, 10);
        check(throwsOn(IllegalArgumentException.class,
                () -> CsvLayout.paginate(wide, m, 200, 25, 10, 10).requireComplete()),
                "CsvLayout: oversized header rejected");
        check(wrapped.pages().get(0).rows().get(0).cells().size() > 2,
                "CsvLayout: a long cell is wrapped into several lines");
    }

    // ---------------------------------------------------------------- NUpLayout
    private static void testNUpLayout() {
        int w = Rasterizer.PAGE_W;
        int h = Rasterizer.PAGE_H;

        java.util.List<NUpLayout.Cell> one = NUpLayout.cells(1, w, h);
        check(one.size() == 1, "NUp: 1-up has a single cell");
        check(one.get(0).x == NUpLayout.MARGIN_X && one.get(0).y == NUpLayout.MARGIN_Y,
                "NUp: the cell starts at the printable margin");
        check(one.get(0).width == w - 2 * NUpLayout.MARGIN_X
                        && one.get(0).height == h - 2 * NUpLayout.MARGIN_Y,
                "NUp: 1-up fills the printable area");

        java.util.List<NUpLayout.Cell> two = NUpLayout.cells(2, w, h);
        check(two.size() == 2, "NUp: 2-up has two cells");
        check(two.get(0).x == two.get(1).x && two.get(0).width == two.get(1).width,
                "NUp: 2-up keeps the column width");
        check(two.get(1).y == two.get(0).y + two.get(0).height + NUpLayout.GAP,
                "NUp: 2-up stacks cells with the gap");
        check(two.get(1).y + two.get(1).height == h - NUpLayout.MARGIN_Y,
                "NUp: 2-up ends at the bottom margin");

        PageGeometry inset = new PageLayout(PageLayout.Fit.FIT, PageLayout.Orientation.AUTO, 10)
                .geometry(PageGeometry.A4_600);
        java.util.List<NUpLayout.Cell> insetTwo = NUpLayout.cells(2, inset);
        check(insetTwo.get(0).x == inset.printableX() && insetTwo.get(0).y == inset.printableY(),
                "NUp: cells start at the printable origin of the layout");
        check(insetTwo.get(insetTwo.size() - 1).y + insetTwo.get(insetTwo.size() - 1).height
                        <= inset.printableY() + inset.printableHeight(),
                "NUp: cells stay inside the printable area after extra margins");
        check(insetTwo.get(0).x > two.get(0).x, "NUp: extra margins move the cells inwards");

        check(NUpLayout.cells(4, w, h).size() == 4, "NUp: 4-up has four cells");
        check(NUpLayout.cells(9, w, h).size() == 9, "NUp: 9-up has nine cells");

        for (int perSheet : new int[] {1, 2, 4, 9}) {
            java.util.List<NUpLayout.Cell> cells = NUpLayout.cells(perSheet, w, h);
            boolean inside = true;
            for (NUpLayout.Cell c : cells) {
                inside &= c.x >= 0 && c.y >= 0 && c.x + c.width <= w && c.y + c.height <= h;
            }
            check(inside, "NUp: " + perSheet + "-up stays inside the sheet");
            check(!overlaps(cells), "NUp: " + perSheet + "-up cells do not overlap");
            check(sameSize(cells), "NUp: " + perSheet + "-up cells are equal");
        }

        check(NUpLayout.sheetCount(5, 2) == 3, "NUp: 5 pages at 2-up need 3 sheets");
        check(NUpLayout.sheetCount(9, 9) == 1, "NUp: 9 pages at 9-up fit one sheet");
        check(NUpLayout.sheetCount(10, 9) == 2, "NUp: 10 pages at 9-up need 2 sheets");
        check(NUpLayout.sheetCount(1, 1) == 1, "NUp: one page at 1-up is one sheet");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                NUpLayout.cells(3, w, h);
            }
        }), "NUp: 3-up is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                NUpLayout.cells(9, 200, 200);
            }
        }), "NUp: a too small sheet is rejected");
        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                NUpLayout.sheetCount(0, 4);
            }
        }), "NUp: zero pages is rejected");

        // Sheet -> page mapping, including a partially filled last sheet.
        check(NUpLayout.pageAt(0, 0, 2, 3) == 0 && NUpLayout.pageAt(0, 1, 2, 3) == 1
                        && NUpLayout.pageAt(1, 0, 2, 3) == 2 && NUpLayout.pageAt(1, 1, 2, 3) == -1,
                "NUp: 3 pages at 2-up fill sheet 1 fully and leave one empty slot on sheet 2");
        check(NUpLayout.slotsOnSheet(0, 2, 3) == 2 && NUpLayout.slotsOnSheet(1, 2, 3) == 1,
                "NUp: slotsOnSheet counts the partial last sheet");

        check(NUpLayout.slotsOnSheet(0, 4, 5) == 4 && NUpLayout.slotsOnSheet(1, 4, 5) == 1,
                "NUp: 5 pages at 4-up leave one page on the second sheet");
        check(NUpLayout.pageAt(1, 0, 4, 5) == 4 && NUpLayout.pageAt(1, 1, 4, 5) == -1,
                "NUp: the fifth page is the first slot of the second sheet");

        check(NUpLayout.slotsOnSheet(0, 9, 9) == 9, "NUp: 9 pages at 9-up fill one sheet");
        check(NUpLayout.slotsOnSheet(1, 9, 10) == 1, "NUp: 10 pages at 9-up leave one page on sheet 2");

        check(throwsOn(IllegalArgumentException.class, new Call() {
            public void run() {
                NUpLayout.pageAt(0, 2, 2, 3);
            }
        }), "NUp: a slot outside the sheet is rejected");
    }

    private static boolean overlaps(java.util.List<NUpLayout.Cell> cells) {
        for (int i = 0; i < cells.size(); i++) {
            for (int j = i + 1; j < cells.size(); j++) {
                NUpLayout.Cell a = cells.get(i);
                NUpLayout.Cell b = cells.get(j);
                if (a.x < b.x + b.width && b.x < a.x + a.width
                        && a.y < b.y + b.height && b.y < a.y + a.height) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean sameSize(java.util.List<NUpLayout.Cell> cells) {
        for (NUpLayout.Cell c : cells) {
            if (c.width != cells.get(0).width || c.height != cells.get(0).height) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- end to end
    private static void endToEnd(File dir) throws Exception {
        dir.mkdirs();
        int W = Rasterizer.PAGE_W;
        int H = Rasterizer.PAGE_H;
        BufferedImage page = new BufferedImage(W, H, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = page.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.BLACK);
        try {
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 120));
            g.drawString("HP LaserJet M1132 - test page", 300, 500);
            g.setFont(new Font(Font.SERIF, Font.PLAIN, 50));
            for (int i = 0; i < 12; i++) {
                g.drawString("The quick brown fox jumps over the lazy dog 0123456789 / line " + (i + 1), 300, 700 + i * 80);
            }
        } catch (Throwable t) {
            System.out.println("NOTE  no fonts available for AWT, text omitted: " + t);
        }
        g.setStroke(new java.awt.BasicStroke(6));
        g.drawRect(88, 84, W - 176, H - 168);                 // the printable area foo2xqx will keep
        g.drawLine(0, 0, W, H);                               // orientation marker: top-left to bottom-right
        g.setPaint(new GradientPaint(300, 0, Color.BLACK, W - 300, 0, Color.WHITE));
        g.fillRect(300, 2000, W - 600, 700);                  // grayscale ramp for the dither
        g.setColor(new Color(110, 110, 110));
        g.fillOval(1200, 3200, 2200, 2200);                   // mid-gray disc
        g.dispose();

        // Render + pack in bands exactly like PrintJob, once threshold and once dither on the lower half.
        File pbm = new File(dir, "page.pbm");
        BufferedImage preview = new BufferedImage(W / 8, H / 8, BufferedImage.TYPE_BYTE_GRAY);
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(pbm), 1 << 16)) {
            os.write(Rasterizer.pbmHeader());
            Rasterizer th = new Rasterizer(false, 128);
            Rasterizer di = new Rasterizer(true, 128);
            th.startPage();
            di.startPage();
            int[] px = new int[W * Rasterizer.BAND_H];
            byte[] packed = new byte[Rasterizer.BPL * Rasterizer.BAND_H];
            for (int y0 = 0; y0 < H; y0 += Rasterizer.BAND_H) {
                int rows = Math.min(Rasterizer.BAND_H, H - y0);
                page.getRGB(0, y0, W, rows, px, 0, W);
                // top of the page: threshold; ramp and disc (y >= 1900): dither
                Rasterizer r = y0 >= 1900 ? di : th;
                r.packRows(px, rows, packed);
                os.write(packed, 0, rows * Rasterizer.BPL);
                for (int ry = 0; ry < rows; ry += 8) {            // 1/8 size preview from the packed bits
                    int py = (y0 + ry) / 8;
                    if (py >= preview.getHeight()) continue;
                    for (int x = 0; x < W; x += 8) {
                        int black = 0;
                        for (int k = 0; k < 8; k++) {
                            int idx = ry * Rasterizer.BPL + (x + k) / 8;
                            black += ((packed[idx] >> (7 - ((x + k) & 7))) & 1);
                        }
                        int v = 255 - black * 255 / 8;
                        preview.getRaster().setSample(x / 8, py, 0, v);
                    }
                }
            }
        }
        ImageIO.write(preview, "png", new File(dir, "preview.png"));
        check(pbm.length() == Rasterizer.pbmHeader().length + (long) Rasterizer.BPL * H,
                "E2E: page.pbm has the exact size for 4960x7016 (" + pbm.length() + " bytes)");
    }
}
