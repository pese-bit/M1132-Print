#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
build=$(mktemp -d "${TMPDIR:-/tmp}/import-test.XXXXXXXX")
trap 'rm -rf "$build"' EXIT
core="$root/app/src/main/java/org/m1132print"
mkdir "$build/cache" "$build/legacy" "$build/managed"
mapfile -t android_stubs < <(find "$root/tools/import-test/src/android" -name '*.java' -print | sort)
javac -d "$build" "${android_stubs[@]}" \
  "$root"/tools/import-test/src/{ImportTest,LegacyCacheTest,DocumentCacheTest}.java \
  "$core"/{DocumentCache,LegacyDocumentCache,ImportLimits,PageSources,DocumentMetadata,ImporterCatalog,ImporterDescriptor,DetectedFormat,FormatProbe,TextEncoding,CsvParser,AppText,PrinterCodes}.java
timeout 20s java -cp "$build" org.m1132print.LegacyCacheTest "$build/legacy"
timeout 20s java -cp "$build" org.m1132print.DocumentCacheTest "$build/managed"
timeout 20s java -cp "$build" org.m1132print.ImportTest "$build/cache"
