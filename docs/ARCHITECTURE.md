# Архитектура

Только `TestPageSource` добавляет эталонную шкалу через `PageSource.overlayReference`.
`PrintJob` и `PreviewRenderer` вызывают её после `packRows` для каждой полосы.
`DiagnosticRamp` задаёт 0–15 чёрных участков в ячейке 5×3, с привязкой к листу.
Для обычных документов операция пустая. В исходном RGB-превью область оставлена
свободной до бинаризации, чтобы шкала не влияла на диффузию ошибки.

«О приложении» читает семь локальных документов из `assets/licenses/` на `Dispatchers.IO`.
`syncLicenses` собирает их из исходных файлов проекта. Единственная внешняя ссылка
на этом экране — профиль автора, который открывается по нажатию через обработчик Android.

`ImportLimits.forSelection` делит бюджет пикселей до чтения URI. `ImageSource` подбирает степень двойки с округлением обеих сторон вверх и проверяет реальные размеры после декодирования. Превышение отклоняет весь набор. Ограничение относится к удерживаемым изображениям одного импорта, без временной памяти декодера, предыдущего документа и предпросмотра.

Приложение работает в одном процессе. `PrintApp` в фоновом потоке вызывает `DocumentCache.prepare`, а `PageSources` через `DocumentCache.create` выполняет ту же подготовку перед первой записью. Общая блокировка и отметка подготовленного каталога защищают новые копии от запоздалой очистки. Если система удалила каталог, следующий импорт создаст его снова. Перед разделением компонентов по процессам потребуется межпроцессная координация.

`PageSources.openMany` передаёт каждому следующему импорту остаток общего лимита байтов через `ImportLimits.remainingAfter`. До выдачи результата набор владеет всеми принятыми источниками и закрывает их в `finally` при любом прерывании, включая ошибку конструктора составного документа.

TXT и таблицы читают временный файл через `TextEncoding.read` с общей проверкой размера до декодирования и длины после него. `TextLayout` при переносе измеряет постепенно растущий префикс очередной строки.

`PjlStatus` собирает ограниченный по размеру ответ до `FF` отдельно от скользящего буфера диагностики. Только после разбора всего сообщения `PrintJob` может получить подтверждение или ошибку `RESULT`. Принятый `END` не сбрасывается последующим кадром с чужим `RESULT`, а более поздний полный успешный `END` снимает прежний отказ. Перед стартом нового задания `PrintJob` ограниченно вычитывает остатки Bulk IN. Идентификатора задания в протоколе по-прежнему нет. `PrinterCodes` переводит только наблюдавшиеся коды M1132 в короткие пояснения; неизвестные коды остаются числом без предположений. `DiagnosticsReport` отделяет человекочитаемое описание от исходного значения. `AppText` хранит выбранный язык (`RU`/`EN`) для Compose и чистого Java-ядра; `PrintApp` применяет сохранённую настройку из `PrintPreferences` и реагирует на смену системной конфигурации. При ручном переключении экран пересоздаётся, а выбор сохраняется в приватных настройках.

`DocumentHolder` меняет версию при замене, удалении, изменении раскладки, N-up и обновлении порядка страниц. `MainController` связывает с версией опубликованное превью и при возврате проверяет её заново. `PrintJobManager` под блокировкой менеджера вызывает `DocumentHolder.reserve`: проверка источника, версии и захват документа составляют одну операцию. Отдельная тестовая страница диагностики не требует превью пользовательского файла.

`PrintJob.ensureReleased()` удерживает задание до выхода потоков записи и чтения даже при исключении в очистке. Повторный вызов закрытия USB исключён флагом `closeStarted` в потоке задания.

Начальный номер сессии выбирается случайно при создании менеджера. Полный номер входит в действие `PendingIntent` отмены. `PrintJobService.onDestroy()` запрашивает отмену своей сессии; только завершение движка освобождает ресурсы уже запущенного задания. При убийстве процесса вызов `onDestroy()` не гарантирован.

`PrintJob` передаёт флаг отмены через `UsbPrinter` в `BulkTransferWriter`. Отдельное исключение `Cancelled` отличает остановку перед следующим блоком от ошибки транспорта.

`PageSources` и `PrintJobRequest` вызывают `PageSource.requireComplete()` при импорте и перед печатью. Составной документ проверяет каждую часть и сверяет число страниц с текущей картой. Если при смене полей число страниц изменилось и страницы не перемещали и не удаляли, `CompositeDocumentSource` перестраивает порядок; при ручных правках изменение отклоняется, а прежние параметры детей восстанавливаются.

`PrintApp.onCreate()` передаёт `DocumentHolder` сохранённый `PageLayout` до первого импорта. Последующие Activity используют тот же экземпляр владельца документа.

## Навигация Material (2026-12-25)

`PageSource.preview` передаёт вызывающему изменяемый bitmap. `PreviewRenderer`
бинаризует его на месте блоками по 64 строки с одним `Rasterizer` на лист.
Длинная сторона документа — 2688 px (1280 при нехватке памяти на создание),
тестового листа — 2048 px. `ZoomPreview` сразу масштабирует текущий кадр,
а после окончания жеста при недостаточной детализации запрашивает до 3840 px
(около 40 МиБ дополнительно). При классе памяти 256–383 МиБ предел 3456 px,
при меньшем классе, на low-RAM устройствах и при отказе остаётся базовый кадр.
`PreviewQueue` сериализует вызовы `preview()` через общий Mutex. Основной запрос
принадлежит контроллеру, дополнительные — композиции страницы и видимым ячейкам
`PagePicker`. Отмена не прерывает уже начатый системный рендер. Блокировка
удерживается до выхода из него. Печатный тракт не использует эту очередь.
`PreviewRequests` разделяет запрошенную и показанную страницы. При новом свайпе
контроллер отменяет старую задачу; только актуальный запрос может обновить
изображение и завершить загрузку. Очередь вручную освобождает только растр,
который ещё не передавался интерфейсу.

`MainScreen` выбирает главный экран, `JobScreen`, `HistoryScreen` или `AboutScreen`.
История читает снимок `JobHistory` в IO-потоке без инициализации диагностики USB.
`JobPresentation` фильтрует исходы и определяет предупреждение о частичной печати.
`DiagnosticsActivity` показывает состояние принтера, отчёт и тестовый лист отдельно.
Отмена импорта через `PageSources.Cancellation` независима от `PrintJobManager.cancel()`.

## 1. Принципы

1. Импорт документов не зависит от принтера.
2. Рендеринг страницы не зависит от USB.
3. Форматирование потока для принтера не зависит от UI.
4. USB-транспорт не знает о PDF, изображениях и офисных форматах.
5. Все параметры задания передаются явно и проверяются до начала передачи.
6. Предпросмотр и финальный вывод используют одну геометрию страницы.
7. Потоковая обработка ограничивает пиковую память.
8. Архитектура растёт через адаптеры и контракты, а не через один центральный `MainActivity`.

## 2. Существующая архитектура

```text
PrintApp (Application)
  |-- PrinterManager      discovery, USB permission, attach/detach receiver
  |-- DocumentHolder      the open PageSource, outlives the activity
  +-- PrintJobManager     owns the one active job, observers, cancellation
          |
          +--> PrintJob   engine thread: render -> foo2xqx -> USB
          |      |-- Placement / Rasterizer
          |      |-- Foo2xqx (ProcessBuilder)
          |      |-- UsbPrinter (BulkTransferWriter)
          |      +-- PjlStatus / JobOutcome
          |
          +--> PrintJobService  foreground service (connectedDevice), notification + cancel
          |
          +--> PrintProgress    immutable snapshots
                 |-- PrintJobState
                 +-- JobOutcome

ui/home/MainActivity (Activity + MainController)
  |-- Intent / URI / system picker
  |-- HomeScreen: printer line, PreviewPane, DocumentStrip, PrintBar
  |-- ui/settings/PrintSettingsSheet (Страница / Качество / Вывод)
  +-- observes PrinterManager and PrintJobManager
         |
         +--> DocumentHolder
         |      |
         |      +--> PageSources.open(uri)
         |             |-- bounded copy to cache
         |             |-- FormatProbe (signature)
         |             |-- ImporterCatalog.resolve
         |             +-- PdfSource | ImageSource
         |
         +--> ImportLimits / DocumentMetadata / ImporterDescriptor
```

`MainActivity` больше не владеет ни USB-состоянием, ни документом, ни заданием. `PrintSettings` и `PrintJobRequest` неизменяемы и валидируются до старта; `PrintJob` читает только запрос. Правила записи в bulk OUT вынесены в `BulkTransferWriter`, итог задания - в `JobOutcome`, фазы - в `PrintJobState`. Все эти классы не зависят от Android UI и проверяются host-тестами.

Это структура после этапа 3; ниже перечислены дополнения этапов 4–7 и UI v2.

После этапа 7 (`664900d`) добавлены диагностика и история, не меняющие печатный тракт:

- `DiagnosticsActivity` (отдельный экран) показывает USB-инвентаризацию, Device ID, порт-статус, последний PJL-статус, настройки листа и историю; он же является предпросмотром экспорта.
- `UsbDiagnostics` резервирует устройство через `PrintJobManager.beginExternalAccess()`.
  Резервация диагностики и создание `JobSession` выполняются под одним монитором.
  Сервис подтверждает `startForeground()` для номера сессии. До этого движок
  не запускается. Отказ, истечение 10 секунд или отмена завершают ожидание.
  До уведомления о результате менеджер запрашивает остановку сервиса,
  формирует запись истории и снимает блокировку документа и USB.
  Сервис запускается из видимого интерфейса через `startService()`: это не создаёт
  фатального контракта `startForegroundService()` при отказе `startForeground()`.
  До подтверждения `startForeground()` менеджер не вызывает `stopService()`.
  При отказе или запоздалом старте сервис не повторяет `startForeground()`, снимает
  уведомление через `stopForeground(STOP_FOREGROUND_REMOVE)` (если оно было показано)
  и вызывает `stopSelf()`.
- `PrintJobManager` после терминального снимка пишет `JobRecord` в `JobHistory` (приватный файл, до 50 записей) и сохраняет `PrinterStatus` с временем получения.
- После успешного `startForeground()` экземпляр `PrintJobService` получает право обновлять уведомление. В `onDestroy()` после отписки он удаляет позднее обновление, только если уведомление ещё принадлежит ему. Сравнение токенов выполняется на главном потоке, статической ссылки на сервис нет.
- `TestPageSource` — отдельный `PageSource` для диагностического листа; печать идёт через обычный `PrintJob`.

История и диагностика не участвуют в решении об исходе задания: `JobOutcome` по-прежнему определяется только передачей и статусом принтера.

С 2026-12-03 (`feature/compose-prototype`) presentation-слой полностью на Compose/Material 3:

- `MainActivity` (Kotlin, `ComponentActivity`) рендерит `MainController`; контроллер держит Compose-состояние и вызывает существующие `PrinterManager`, `DocumentHolder`, `PageSources`, `PreviewRenderer`, `PrintJobManager`, `PrintPreferences`.
- `PrintSettingsSheet` — Compose-панель настроек; `AppTheme` — светлая/тёмная палитра Material 3.
- `DiagnosticsActivity` (Kotlin) с `DiagnosticsController` повторяет прежнюю диагностику: USB-инвентаризация, PJL-статус, история, тестовая страница, экспорт. Автоматическое обновление после задания сохраняет его итоговое сообщение; ручное «Обновить» возвращает статус принтера.
- Java Activity и XML-layout удалены; печатный тракт, импорт и USB-слой не переписывались.

Замеры и остаточные проверки UI ранее велись во внутренней документации проекта.

## 3. Целевая архитектура

```text
Presentation
  |-- Document picker / incoming intents
  |-- Document preview
  |-- Print settings
  |-- Printer diagnostics
  +-- Job progress and history
          |
          v
Application / Use Cases
  |-- ImportDocument
  |-- BuildPreview
  |-- ValidatePrintRequest
  |-- StartPrintJob
  |-- CancelPrintJob
  +-- ObservePrinterAndJobState
          |
          +------------------------------+
          |                              |
          v                              v
Document domain                    Printer domain
  |                                  |
  +-- DocumentImporterRegistry      +-- PrinterDiscovery
  +-- DocumentSource                +-- PrinterProfileRegistry
  +-- DocumentMetadata              +-- PrinterDriver
  +-- Page model                    +-- PrinterCapabilities
  +-- PageRenderer                  +-- PrinterStatus
          |                                  |
          v                                  v
PageGeometry / Placement           PrintTransport
          |                                  |
          v                                  +-- UsbTransport
Rasterizer / MonochromePage         +-- Future transports only by evidence
          |
          v
Printer Driver / Encoder
  +-- Foo2xqxDriver
          |
          v
USB Host transport -> Physical printer
```

## 4. Целевые контракты

Названия ниже задают ответственность и не являются готовым API. Реальные сигнатуры согласовать с существующим кодом при соответствующем этапе roadmap.

### Document import

Реализовано на этапе 4 (`b7385dd`):

- `FormatProbe` — определяет формат по сигнатуре (PDF с поиском заголовка в первых 1024 байтах, JPEG, PNG, GIF, WebP, BMP).
- `ImporterDescriptor` — объявление импортёра: id, поддерживаемые форматы, MIME, расширения.
- `ImporterCatalog` — упорядоченный список; выбор по содержимому, предупреждения при расхождении MIME/расширения.
- `ImportLimits` — размер входа, время копирования, число страниц, пиксели.
- `DocumentMetadata` — имя, формат, импортёр, страницы, размер, предупреждения.
- `PageSources` — ограниченное копирование в cache, probe, выбор импортёра, cleanup на всех путях отказа.
- `PageSource` — прежний контракт постраничного рендеринга; `PdfSource` и `ImageSource` его реализуют.
- `DocumentCapabilities` не вводился: оба импортёра дают одинаковый набор (диапазоны страниц, без поиска и multi-frame).

Каждый импортёр обязан закрывать открытые потоки/дескрипторы, иметь лимиты и освобождать cache-файл при закрытии документа.

### DOCX (план на будущее)

```text
content:// -> bounded cache copy -> FormatProbe (ZIP + OOXML) -> DocxImporter
  -> DocxDocument (параграфы, прогоны, таблицы, списки, изображения)
  -> DocxLayout (переносы, страницы, поля)
  -> DocxPdfRenderer (android.graphics.pdf.PdfDocument -> cache PDF)
  -> PdfSource (превью, полосы, поля, поворот)
```

DOCX не попадает в USB-слой и не требует второго печатного тракта. В `DocumentMetadata` остаётся
исходный формат `DOCX`; промежуточный PDF — деталь реализации, а не формат пользовательского документа.
Парсер и layout не зависят от Android и тестируются на host JVM; `PdfDocument` — единственная Android
часть генерации. Собственный ограниченный parser выбран вместо Apache POI/Mammoth из-за `minSdk 24`,
отсутствия AWT на Android, размера, лицензий и требований безопасности ZIP/XML.

### UI v2 (реализовано, этап 11)

Presentation-слой переведён на Compose/Material 3 без изменения доменных контрактов. UI работает с теми же
`PrintJobManager`, `DocumentHolder`, `PrinterManager`, `PrintProgress` и `DocumentMetadata`; печатный
тракт, USB и импорт от UI не зависят. Старый Views-интерфейс удалён.
ADR: [`docs/adr/0006-ui-v2-direction.md`](adr/0006-ui-v2-direction.md).

Компоновка presentation-кода (2026-12-03):

```text
app/src/main/java/org/m1132print/
  ui/theme/AppTheme.kt            светлая/тёмная палитра, типографика
  ui/home/MainActivity.kt         Activity, intents, MainController (состояние)
  ui/home/HomeScreen.kt           Scaffold главного экрана, строка принтера
  ui/home/PreviewPane.kt          лист A4 210:297, стрелки, счётчик страниц
  ui/home/DocumentStrip.kt        одна строка метаданных, порядок страниц
  ui/home/PrintBar.kt             копии, настройки, печать/прогресс/отмена
  ui/settings/PrintSettingsSheet.kt  каркас листа, PrintSetup, вкладки
  ui/settings/{Page,Quality,Output}Section.kt  содержимое вкладок
  ui/settings/Controls.kt         SectionHeader, Caption, SegmentedChoice, слайдер, Stepper
  ui/diagnostics/DiagnosticsActivity.kt   Activity + DiagnosticsController
  ui/diagnostics/DiagnosticsScreen.kt     отчёт, история, тестовая страница
```

Файлы лежат в подкаталогах `ui/`, но объявлены в пакете `org.m1132print`: Java-ядро (`PrintJobManager`,
`DocumentHolder`, `PageSources` и т.д.) имеет package-private видимость, и это сознательная граница. UI не
читает `Activity`/`View` в долгоживущих объектах и не формирует XQX/PBM; он только отражает состояние
контроллеров и передаёт действия.

### Page rendering

- `PageGeometry`: media width/height, printable bounds, dpi, margins, orientation.
- `PageLayout`: fit, fill, original size, rotation, crop, N-up placement.
- `PageRenderer`: выдаёт область страницы или полосы в заданных координатах.
- `Rasterizer`: преобразует нормализованный цветной источник в 1-bit PBM; не знает о PDF/USB.
- `Tone`: яркость, контраст, гамма и инверсия до бинаризации; общая для превью и печати.
- `MonochromePage`: контракт растра, включая ширину, высоту, bytes-per-line, bit order и polarity.

Реализовано на этапе 6 (`feat: add consistent print preview and page setup`, `feat: add page setup, tone controls and saved settings`):

- `PageGeometry` описывает полный лист и printable area; профиль принтера хранит её, поля совпадают с `-u/-l` драйвера. `inset()` добавляет пользовательские поля внутрь аппаратной области.
- `PageLayout` — неизменяемая настройка листа: `Fit` (`FIT`, `FILL`, `ACTUAL`), `Orientation` (`AUTO`, `PORTRAIT`, `LANDSCAPE`) и поля 0–25 мм. Ориентация поворачивает содержимое на листе A4, а не лист.
- `PageSource.applyLayout` применяет настройку ко всему документу; текст и CSV переливаются в новую printable area, изображения и PDF используют `Placement.place` с тем же масштабом и обрезкой, что и печать.
- `Tone` — таблица на 256 значений; `Rasterizer` применяет её к яркости до бинаризации. Предпросмотр и печать используют одну таблицу, но растрируются отдельно. При меньшем разрешении предпросмотра рисунок дизеринга и мелкие детали могут отличаться от отпечатка.
- `PrintPreferences` хранит только параметры печати, не документы и не пути; неизвестные значения откатываются к умолчанию.

Канонический растр не должен быть привязан к одному принтеру. Драйвер может иметь собственные ограничения печатной области и разрешения.

### Printer domain

- `PrinterIdentity`: vendor ID, product ID, interface descriptors, IEEE 1284 Device ID, transport identity.
- `PrinterProfile`: модель, поддерживаемые media, DPI, printable area, encoder/driver id и известные ограничения.
- `PrinterCapabilities`: реальные, подтверждённые возможности; неизвестное значение не подменять догадкой.
- `PrinterDriver`: преобразует страницы и параметры в протокол конкретного семейства.
- `PrintTransport`: операции передачи/приёма байтов, таймауты и отмена.
- `UsbTransport`: реализация для Android USB Host; не знает о XQX.
- `PrinterStatus`: раздельно хранит наблюдаемые USB и PJL статусы с timestamp и источником.

Не использовать fallback на произвольный Printer Class 7 без соответствующего драйвера.

### Print job

`PrintJobRequest` содержит неизменяемые `PageSource` reference, выбранные страницы, копии, `PrintSettings`, `PrinterProfile` и идентификатор задания.

Реализованные состояния (`PrintJobState`):

```text
CREATED
  -> VALIDATING
  -> PREPARING
  -> CONNECTING
  -> SENDING
  -> AWAITING_DEVICE
  -> DONE
```

Из любой активной фазы возможен переход в `DONE`; причина завершения хранится отдельно в `JobOutcome`:

```text
DEVICE_REPORTED_JOB_END
TRANSFERRED_STATUS_UNKNOWN
FAILED
CANCELLED_BEFORE_TRANSFER
CANCELLED_WITH_DEVICE_STATE_UNKNOWN
```

Разделение намеренное: фаза отвечает на вопрос «где мы», исход - «чем закончилось». Дублировать FAILED/CANCELLED в обоих типах не нужно.

`TRANSFERRED_STATUS_UNKNOWN` не эквивалентен `DEVICE_REPORTED_JOB_END`. В UI не показывать «Печать подтверждена», когда подтверждения нет.

Модель хранит отдельно:

- обработано и запланировано страниц с учётом копий (`pagesDone`, `pagesTotal`). Счётчик растёт после завершения подготовки страницы. Если копии одного растра делает принтер, остальные копии учитываются после успешной передачи потока. Подтверждение устройства определяется отдельно по PJL;
- передано байт (`bytesSent`);
- последний USB/PJL статус (в сообщении и в `PjlStatus` исполнителя);
- отмену и причину ошибки (`JobOutcome`, текст ошибки);
- подтверждение JOB END либо отсутствие такого подтверждения.

После подтверждения сервиса поток задания сохраняет в `JobHistory` предварительную запись
`INTERRUPTED_UNKNOWN` до запуска `PrintJob.run()`. При ошибке сохранения менеджер завершает
задание с `FAILED` без доступа движка к USB. Во время работы запись скрыта от читателей
истории в этом процессе. После перезапуска она читается как неподтверждённый результат.
Документ и команды печати не восстанавливаются, автоматического повтора нет.

Менеджер обслуживает одно задание. До освобождения его резерва `finish` заменяет
предварительную запись итогом в памяти. Записи на диск сериализованы отдельной
блокировкой: каждый поток берёт актуальный снимок уже под ней, синхронизирует
временный файл и переименовывает его без предварительного удаления старого.
Если процесс завершился до сохранения итога или запись итога не удалась, после
старта возможен неизвестный результат даже для фактически завершённой печати.
Лимит 50 записей включает предварительную. В ней хранится план страниц с копиями;
нули длительности и байтов — служебные значения, в UI и отчёте они не показываются.

## 5. Потоки данных и границы

### Импорт

`content:// URI -> ContentResolver -> ограниченное копирование в cache -> FormatProbe -> ImporterCatalog -> PageSource + DocumentMetadata`.

Не полагаться на то, что URI всегда указывает на локальный файл или что `openInputStream()` доступен без ошибок. Провайдер может быть облачным, временным, медленным или не поддерживать seek. Поэтому копирование ограничено по размеру, времени и свободному месту, а формат определяется по содержимому, не по MIME и расширению.

### Печать

`DocumentSource -> PageRenderer -> PageGeometry -> color/gray band -> Rasterizer -> monochrome band -> PrinterDriver -> PrintTransport`.

Для `foo2xqx` текущая реализация запускает нативный исполняемый бинарник через `ProcessBuilder` и передаёт PBM через stdin. На Android packaging должен сохранять возможность выполнения бинарника из `nativeLibraryDir`.

### Preview

Preview должен вызывать ту же `PageGeometry` и `PageLayout`, что и реальный вывод. Можно уменьшать DPI и размер bitmap для UI, но не менять координаты размещения, поворот, crop, printable bounds и масштаб.

## 6. Пакеты и модули

Переходить к целевой структуре постепенно внутри текущего Android-модуля:

```text
org.m1132print
  app/                 # Activity, navigation, UI state
  document/             # importers, sources, metadata
  page/                 # geometry, layout, rendering contracts
  raster/               # grayscale, threshold, dithering, PBM
  print/                # request, engine, state machine
  printer/              # discovery, profiles, drivers, status
  transport/            # USB transport
  nativebridge/         # foo2xqx process wrapper
```

Пакеты - логические границы, не обязательные отдельные Gradle-модули. Делить на Gradle-модули только при самостоятельной повторной сборке, существенном росте зависимостей или необходимости изолировать native code.

## 7. Жизненный цикл Android

Разделение выполнено на этапе 3 (`7d66fec`):

- `MainActivity` не владеет заданием и не передаёт себя долгоживущим объектам; она подписывается на `PrinterManager` и `PrintJobManager` в `onStart` и отписывается в `onStop`;
- документ принадлежит `DocumentHolder` и переживает пересоздание Activity; замена документа во время задания запрещена;
- задание принадлежит `PrintJobManager` (Application scope), поэтому поворот экрана и пересоздание Activity его не прерывают;
- `PrintJobService` типа `connectedDevice` удерживает процесс в foreground на время передачи и даёт отмену из уведомления;
- detach или потеря USB permission отменяет активное задание, а не продолжает писать в мёртвое устройство;
- остановка процесса теряет задание: сервис объявлен `START_NOT_STICKY`, повтор задания не выполняется автоматически.

Требования сервиса:

- `FOREGROUND_SERVICE` и `FOREGROUND_SERVICE_CONNECTED_DEVICE` в манифесте, `android:foregroundServiceType="connectedDevice"`;
- `POST_NOTIFICATIONS` на API 33+; при отказе сервис работает, но уведомление может быть скрыто;
- предусловие типа `connectedDevice` выполняется `UsbManager.requestPermission()`, который приложение вызывает перед печатью;
- старт только из видимого UI — обработчика кнопки «Печать», не из фонового кода;
- `startForeground(id, notification, type)` на API 29+ и без типа ниже.

Не использовать WorkManager как замену активной USB-сессии без проверки семантики и ограничений.

## 8. Архитектурные запреты

- Не помещать импорт PDF/DOCX в `UsbPrinter`.
- Не помещать XQX/PJL в `Rasterizer`.
- Не обращаться к `Activity` из `PrintJob`, драйвера или транспорта.
- Не допускать, чтобы UI самостоятельно менял состояние задания в обход `PrintJobManager`.
- Не определять поддержку принтера по одному VID/PID или Printer Class.
- Не расширять документные форматы простым добавлением `if (extension.equals(...))` в `PageSources`.
- Не кэшировать полный растр документа без лимитов и измерений.

## 9. Критерии готовности архитектурного этапа

- импортёр нового формата добавляется без изменений `UsbPrinter`, `PrinterDriver` и `PrintTransport`;
- новый драйвер может получать нормализованный растр без зависимости от PDF/Bitmap;
- тесты состояния печати выполняются без физического USB-устройства;
- превью и печать используют одну геометрию;
- закрытие документа освобождает все ресурсы;
- Activity recreation не теряет состояние активного задания;
- зависимости между пакетами соответствуют этой документации.
