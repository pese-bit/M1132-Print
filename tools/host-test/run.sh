#!/usr/bin/env bash
# Host-side sanity check of everything that does not need a phone or the Android SDK:
#   1. unit tests of Rasterizer / Placement / PageRange / PjlStatus
#   2. renders a test A4 page at 600 dpi into a PBM exactly as the app does
#   3. builds foo2xqx + xqxdecode natively from native/src and converts the PBM with the app's arguments
# Needs: JDK (javac), gcc. Output goes to ./out (or the directory given as $1).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
OUT=${1:-$HERE/out}
mkdir -p "$OUT/classes"

echo "== compile Java (pure classes + test)"
javac -encoding UTF-8 -d "$OUT/classes" \
  "$HERE/android/graphics/Bitmap.java" \
  "$HERE/ImageSource.java" \
  "$ROOT"/app/src/main/java/org/m1132print/{PageSource,ImagePages,CompositeDocumentSource,PrintJobRequest}.java \
  "$ROOT"/app/src/main/java/org/m1132print/{PreviewRenderer,DiagnosticRamp,AppText}.java \
  "$ROOT"/app/src/main/java/org/m1132print/ui/home/PreviewNavigation.java \
  "$ROOT"/app/src/main/java/org/m1132print/ui/home/PreviewRequests.java \
  "$ROOT"/app/src/main/java/org/m1132print/ui/JobPresentation.java \
  "$ROOT"/app/src/main/java/org/m1132print/{Rasterizer,Placement,PageRange,PjlStatus,BulkTransferWriter,JobOutcome,PageGeometry,PageLayout,Tone,PrinterProfile,PrintSettings,PrintJobState,PrintProgress,PrinterStatus,PrinterCodes,JobRecord,JobHistory,DiagnosticsReport,DetectedFormat,FormatProbe,ExifTransform,ImportLimits,ImporterDescriptor,ImporterCatalog,DocumentMetadata,PageOrder,NUpLayout,TextEncoding,TextLayout,CsvParser,CsvLayout}.java \
  "$HERE/HostTest.java"

echo "== run tests, write test page"
java -Djava.awt.headless=true -cp "$OUT/classes" org.m1132print.HostTest "$OUT" "$HERE/fixtures"

echo "== build foo2xqx and xqxdecode"
SRC="$ROOT/native/src"
gcc -O2 -Wall -o "$OUT/foo2xqx"    "$SRC/foo2xqx.c"    "$SRC/jbig.c" "$SRC/jbig_ar.c" -I"$SRC"
gcc -O2      -o "$OUT/xqxdecode" "$SRC/xqxdecode.c" "$SRC/jbig.c" "$SRC/jbig_ar.c" -I"$SRC"

echo "== PBM -> XQX with the same arguments as Foo2xqx.java"
"$OUT/foo2xqx" -r600x600 -g4960x7016 -p9 -m1 -u88x84 -l88x84 -n1 -T3 < "$OUT/page.pbm" > "$OUT/page.xqx"
ls -l "$OUT/page.xqx"
"$OUT/xqxdecode" < "$OUT/page.xqx" > "$OUT/page.txt"

fail=0
need() { if grep -q -- "$1" "$OUT/page.txt"; then echo "PASS  stream has: $1"; else echo "FAIL  stream lacks: $1"; fail=1; fi; }
need "PJL JOB"
need "XQXI_RESOLUTION_X, 600"
need "XQXI_RESOLUTION_Y, 600"
need "XQXI_DMPAPER, 9"
need "XQXI_VIDEO_BPP, 1"
need "XQXI_VIDEO_X, 4784"        # 4960 - 88 - 88
need "XQXI_VIDEO_Y, 6848"        # 7016 - 84 - 84
need "XQX_END_DOC"
need "PJL EOJ"
exit $fail
