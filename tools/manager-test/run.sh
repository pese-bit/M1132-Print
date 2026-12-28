#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
build=$(mktemp -d "${TMPDIR:-/tmp}/manager-test.XXXXXXXX")
trap 'rm -rf "$build"' EXIT
core="$root/app/src/main/java/org/m1132print"
javac -d "$build/layout" "$root/tools/manager-test/src/android/content/Context.java" \
  "$root/tools/manager-test/src/android/util/Log.java" \
  "$root/tools/manager-test/layout/android/app/Application.java" \
  "$root/tools/manager-test/layout/android/content/res/Configuration.java" \
  "$root/tools/manager-test/layout/android/content/res/Resources.java" \
  "$root/tools/manager-test/layout/android/os/LocaleList.java" \
  "$root/tools/manager-test/layout/org/m1132print/StartupLayoutTest.java" \
  "$core"/{PrintApp,AppText,DocumentCache,LegacyDocumentCache,DocumentHolder,PageLayout,PageGeometry,Placement}.java
java -cp "$build/layout" org.m1132print.StartupLayoutTest
mapfile -t sources < <(find "$root/tools/manager-test/src" -name '*.java' -print | sort)
timeout --kill-after=2s 30s javac -d "$build" "${sources[@]}" "$root/app/src/main/java/org/m1132print/PrintJobManager.java" "$root/app/src/main/java/org/m1132print/AppText.java"
for scenario in history-failure history-cancel document stale-service diagnostics two-starts terminal-reentrant service-start-failure service-rejected service-timeout cancel-before-service; do
  timeout --kill-after=2s 20s java -cp "$build" org.m1132print.ManagerRaceTest "$scenario"
done
printf '%s\n' 'PrintJobManager regression tests passed.'
