# Third-party notices

M1132 OTG Print — Copyright (C) 2026 [pese-bit](https://github.com/pese-bit) (original project components).
Original sources: GPL-2.0-or-later. Combined APK: GNU GPL version 3
(`licenses/GPL-3.0.txt`), without warranty. Third-party components retain their own licenses.

This file records third-party code included in M1132 OTG Print. Preserve the original copyright and license notices in vendored files.

## OpenPrinting foo2zjs / foo2xqx

- Upstream: https://github.com/OpenPrinting/foo2zjs
- Imported revision: `80499ed5bf6caa2963ad337e37cfda78a80aab1e`
- Vendored files: `native/src/foo2xqx.c`, `native/src/xqx.h`, `native/src/xqxdecode.c`
- `foo2xqx.c` (Robert Szalai, Rick Richardson) and `xqxdecode.c` (Copyright (C) 2003-2006 Rick Richardson) specify GPL-2.0-or-later. `xqx.h` has a provenance comment but no independent license statement.
- `xqxdecode.c` is used by host tests and is not built into the Android APK.

## JBIG-KIT

- Author notice in source: Markus Kuhn.
- Vendored files: `native/src/jbig.c`, `native/src/jbig.h`, `native/src/jbig_ar.c`, `native/src/jbig_ar.h`
- JBIG-KIT 2.1, Copyright 1995-2014 Markus Kuhn. `jbig.c` and `jbig_ar.c` specify GPL-2.0-or-later. `jbig.h` identifies GPL without a version; `jbig_ar.h` names the author without a separate license statement.
- Preserve the original copyright and license notices in each file.

## AndroidX / Jetpack Compose UI

The Compose/Material 3 UI is compiled into both debug and release variants; the Java print engine is
unchanged.

Direct dependencies:

- Kotlin standard library and Kotlin Gradle/Compose compiler plugins 2.4.21 — Apache License 2.0.
- `androidx.compose:compose-bom:2026.04.01` (Compose UI/Foundation 1.11.0, Material 3 1.4.0) — Apache 2.0.
- `androidx.activity:activity-compose:1.13.0` — Apache 2.0.
- `androidx.exifinterface:exifinterface:1.4.2` — Apache 2.0 (EXIF orientation).

The release runtime inventory in `licenses/runtime.txt` includes AndroidX (including graphics-path and ExifInterface),
Kotlin, JetBrains annotations, kotlinx.coroutines, kotlinx.serialization, Guava ListenableFuture
and JSpecify. Their Maven metadata declares Apache License 2.0 (see `licenses/Apache-2.0.txt`).
The BOM constrains versions; the Gradle and compiler plugins are build tools.
The Gradle 8.14.3 wrapper in the source archive is also distributed under Apache License 2.0.

## License texts

- The repository-level `LICENSE` contains the GNU General Public License version 2. The project is offered under GPL-2.0-or-later.
- `native/src/COPYING` is retained from the upstream import and includes upstream notices and the GPLv2 text. Do not replace it with this repository's root `LICENSE` or remove its notices.

## Update procedure

Before changing or refreshing vendored code:

1. Record the exact upstream URL and immutable commit or release tag.
2. Compare the imported files against upstream and record local patches.
3. Inspect every source-file license header and accompanying license file.
4. Update this notice and `docs/LEGAL.md`.
5. Preserve all upstream copyright, warranty, and license notices.
6. Run the complete host, native, Android, and hardware test plan applicable to the change.
