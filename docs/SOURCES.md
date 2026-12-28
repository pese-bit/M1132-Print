# Источники и назначение

2026-12-28: [AndroidX ExifInterface 1.4.2](https://developer.android.com/jetpack/androidx/releases/exifinterface),
[StorageManager.getAllocatableBytes](https://developer.android.com/reference/android/os/storage/StorageManager),
[правила резервного копирования Android 12+](https://developer.android.com/identity/data/autobackup),
[ограничения фоновых сервисов Android 8](https://developer.android.com/about/versions/oreo/android-8.0-changes)
и [Service.startForeground](https://developer.android.com/reference/android/app/Service).

2026-12-28: тексты [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0.txt)
и [GPLv3](https://www.gnu.org/licenses/gpl-3.0.txt), [совместимость](https://www.apache.org/licenses/GPL-compatibility.html),
[архив OpenPrinting](https://github.com/OpenPrinting/foo2zjs/archive/80499ed5bf6caa2963ad337e37cfda78a80aab1e.tar.gz) для сравнения исходников.
[AndroidX Graphics 1.0.1](https://developer.android.com/jetpack/androidx/releases/graphics)
и [исходники graphics-path](https://android.googlesource.com/platform/frameworks/support/+/8a05a22af450d589ef911d772a001a49dcb05b71/graphics/graphics-path/) — C++ и CMake.

2026-12-28: [Service](https://developer.android.com/reference/android/app/Service),
[NotificationManager](https://developer.android.com/reference/android/app/NotificationManager)
и [CountDownLatch](https://developer.android.com/reference/java/util/concurrent/CountDownLatch) —
остановка сервиса в instrumentation, ожидание итога и проверка удаления уведомления.

2026-12-27: [Instrumentation](https://developer.android.com/reference/android/app/Instrumentation) и [настройка тестового запуска](https://developer.android.com/training/dependency-injection/hilt-testing) — отдельная проверка ранней отмены без дополнительных библиотек.

2026-12-27: [BitmapFactory.Options](https://developer.android.com/reference/android/graphics/BitmapFactory.Options#inSampleSize) — уменьшение изображения при декодировании.

2026-12-27: Android Developers — [Application.onTerminate](https://developer.android.com/reference/android/app/Application#onTerminate()), [приватный кэш](https://developer.android.com/training/data-storage/app-specific), [File](https://developer.android.com/reference/java/io/File). При завершении процесса на устройстве нельзя рассчитывать на вызов обработчика очистки.

2026-12-26: [HP Printer Job Language Technical Reference Manual](https://h10032.www1.hp.com/ctg/Manual/bpl11897.pdf), разделы 5-15 и 7-38: формат ответа `USTATUS JOB`, необязательный `RESULT` и завершение `FF`.

Источники проверены 2026-11-27. При изменении Android target SDK, Gradle/NDK, форматов, USB request или лицензии повторно проверять актуальность upstream документации.

## Android platform

- [Жизненный цикл Service](https://developer.android.com/develop/background-work/services) и [идентичность PendingIntent](https://developer.android.com/reference/android/app/PendingIntent) — отмена конкретной сессии, 2026-12-26.

- [UsbDeviceConnection.bulkTransfer](https://developer.android.com/reference/android/hardware/usb/UsbDeviceConnection) — размер блока, таймаут и результат вызова, проверено 2026-12-26.

Задания (2026-12-26): [запуск foreground service](https://developer.android.com/develop/background-work/services/fgs/launch),
[Service.stopSelf(int)](https://developer.android.com/reference/android/app/Service#stopSelf(int)).

Иконка приложения: [Adaptive icons](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive) (2026-12-25).

Интерфейс (2026-12-25): [Material 3](https://developer.android.com/develop/ui/compose/designsystems/material3),
[доступность](https://developer.android.com/develop/ui/compose/accessibility/api-defaults),
[системные панели](https://developer.android.com/develop/ui/compose/system/setup-e2e),
[Activity Compose](https://developer.android.com/reference/kotlin/androidx/activity/compose/package-summary).

Предпросмотр (2026-12-25): [Bitmap](https://developer.android.com/reference/kotlin/android/graphics/Bitmap),
[жесты Compose](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/multi-touch).

Навигация (2026-12-26): [обработка жестов](https://developer.android.com/reference/kotlin/androidx/compose/foundation/gestures/package-summary),
[сетки](https://developer.android.com/reference/kotlin/androidx/compose/foundation/lazy/grid/package-summary),
[корутины и блокировки](https://developer.android.com/topic/performance/issues/anr).
Ограничение памяти: [Bitmap memory](https://developer.android.com/topic/performance/memory/bitmaps).

| Источник | Что использовать |
|---|---|
| [USB Host overview](https://developer.android.com/develop/connectivity/usb/host) | Обнаружение USB-устройств, USB attach intents, получение пользовательского разрешения, интерфейсы и endpoints через Android API. Базовый контракт `UsbPrinter`. |
| [Storage Access Framework: documents and files](https://developer.android.com/training/data-storage/shared/documents-files) | `ACTION_OPEN_DOCUMENT`, `CATEGORY_OPENABLE`, URI permissions и доступ через `ContentResolver`. Основной источник для расширения импорта файлов. |
| [PdfRenderer API reference](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) | Seekable file descriptor, открытие/закрытие страниц, одновременная работа с одной страницей, password exceptions. В API документирован контракт согласованности preview/print geometry. |
| [PdfDocument API reference](https://developer.android.com/reference/android/graphics/pdf/PdfDocument) | Генерация промежуточного PDF для DOCX: страницы, `Canvas`, запись в private cache. Требует Android API; парсер и layout остаются host-тестируемыми. |
| [Compose и Material 3](https://developer.android.com/develop/ui/compose) | UI v2 реализован на Compose/Material 3: темы, Material-компоненты, динамические цвета как возможное расширение. Ядро остаётся на Java. |
| [ZipFile](https://developer.android.com/reference/java/util/zip/ZipFile) | Чтение DOCX как ZIP-контейнера без полной распаковки; лимиты записей, размеров и защита от zip bomb остаются на стороне приложения. |
| [XML security](https://developer.android.com/training/articles/security-tips#xml) | Отключение внешних сущностей и DTD при разборе OOXML; не доверять структуре архива. |
| [Supported media formats](https://developer.android.com/media/platform/supported-formats) | Таблица платформенной поддержки BMP, GIF, JPEG, PNG, WebP, HEIF и AVIF, минимальные API и ограничения декодеров. Платформенная поддержка не означает поддержку приложением до добавления fixtures. |
| [Android app architecture](https://developer.android.com/topic/architecture) | Разделение UI/data/domain layers и архитектурные рекомендации для роста приложения. Использовать как руководство, не как требование сразу внедрять Compose/DI. |
| [Views architecture recommendations](https://developer.android.com/topic/architecture/views/recommendations-views) | UI state holders, ViewModel, lifecycle-aware state, unidirectional data flow для существующего Views-проекта. |
| [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types) | Типы foreground service, разрешения и prerequisites. Android описывает `connectedDevice` для внешних USB-устройств; `UsbManager.requestPermission()` указан среди предусловий. Проверять requirements перед реализацией сервиса. |
| [Foreground service changes](https://developer.android.com/develop/background-work/services/fgs/changes) | Изменения Android 14/15/16, quotas, типы сервиса и ограничения. |
| [Android 16 behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16) | Edge-to-edge и другие изменения при `targetSdk 36`. Нужен отдельный compatibility stage перед обновлением target. |
| [16 KB page size](https://source.android.com/docs/core/architecture/16kb-page-size/16kb) | ELF alignment и сборка native binaries с `-Wl,-z,max-page-size=16384`; в текущем native build script уже присутствует этот флаг. |
| [Build your app for release](https://developer.android.com/build/build-for-release) | Release signing, подпись APK/AAB, отличия debug/release и выпуск. |

## Documents

| Источник | Что использовать |
|---|---|
| [ECMA-376 Office Open XML](https://ecma-international.org/publications-and-standards/standards/ecma-376/) | Нормативная структура пакета WordprocessingML: части, relationships, styles, numbering, sectPr. Основа собственного ограниченного parser без стороннего офисного движка. |
| [Microsoft Learn: структура DOCX](https://learn.microsoft.com/office/open-xml/word/wordprocessingml) | Практическое описание `word/document.xml`, прогонов, абзацев, таблиц, изображений и разделов; использовать вместе со спецификацией, а не вместо неё. |

## USB printing

| Источник | Что использовать |
|---|---|
| [USB Printer Class Specification 1.1 (USB-IF PDF)](https://www.usb.org/sites/default/files/usbprint11a021811.pdf) | GET_DEVICE_ID, GET_PORT_STATUS, SOFT_RESET, interface request fields и биты статуса принтера. Включает определение Paper Empty (bit 5), Select (bit 4), Not Error (bit 3). |
| [OpenPrinting foo2zjs](https://github.com/OpenPrinting/foo2zjs) | Upstream source, XQX driver, поддерживаемые модели и build/usage context. В upstream перечне явно упоминается HP LaserJet Pro M1132s MFP; не доказывает поддержку модели M1132 без `s`. |
| [Pinned OpenPrinting source commit](https://github.com/OpenPrinting/foo2zjs/tree/80499ed5bf6caa2963ad337e37cfda78a80aab1e) | Фиксированная исходная точка vendored C-кода, указанная в `native/src/SOURCE.txt`. |

## CI и инструменты

| Источник | Что использовать |
|---|---|
| [actions/checkout releases](https://github.com/actions/checkout/releases) | Проверка актуальных стабильных версий и immutable commit SHA для GitHub Actions checkout. CI pin: `v7.0.1`. |
| [actions/setup-java releases](https://github.com/actions/setup-java/releases) | Проверка актуальных стабильных версий и immutable commit SHA для настройки JDK. CI pin: `v6.3.0`. |
| [sdkmanager](https://developer.android.com/tools/sdkmanager) | Установка SDK, Build Tools и NDK в CI. |
| [GitHub Actions artifacts](https://docs.github.com/en/actions/tutorials/store-and-share-data) | Передача debug APK на эмулятор, хранение отчётов Lint. |
| [Android Emulator Runner](https://github.com/ReactiveCircus/android-emulator-runner/tree/v2.38.0) | Запуск Android 34 на GitHub-hosted Ubuntu с KVM. |

## Правило использования источников

- При Android API изменениях сначала смотреть Android Developers API/reference и behavior changes.
- При USB protocol изменениях сначала смотреть USB-IF specification.
- При XQX/driver изменениях сравнивать код с закреплённым OpenPrinting commit; не обновлять silently.
- Для новой библиотеки читать официальный license, release notes, dependency tree и security advisories.
- В PR добавлять ссылку на источник, который обосновывает новое поведение или protocol assumption.
- Не копировать большие фрагменты чужой документации; фиксировать собственные выводы и ссылки.
