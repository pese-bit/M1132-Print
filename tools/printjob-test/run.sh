#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
build=$(mktemp -d "${TMPDIR:-/tmp}/printjob-test.XXXXXXXX")
trap 'rm -rf "$build"' EXIT
mapfile -t sources < <(find "$root/tools/printjob-test/src" -name '*.java' -print | sort)
timeout --kill-after=2s 30s javac -d "$build" "${sources[@]}" "$root"/app/src/main/java/org/m1132print/{PrintJob,BulkTransferWriter,JobOutcome,PrinterCodes,AppText}.java
for scenario in single-copies max-copies collated copies-failed \
    paper-empty paper-selected-empty paper-clear paper-unknown \
    cleanup-failure close-failure cancel-before cancel-chunk cancel-after-end blocked-pump blocked-close dead-pump trailer-failure trailer-once ensure-released; do
  timeout --kill-after=2s 20s java -cp "$build" org.m1132print.PrintJobReleaseTest "$scenario"
  echo "PASS $scenario"
done
