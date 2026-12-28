# Печатный тракт и USB

## Проверка 1.1.0 (2026-12-28)

Xiaomi 23090RA98G (Android 16, API 36), USB OTG, HP LaserJet Professional M1132 MFP
`03f0:042a`. SHA-256 установленного APK совпал с [файлом выпуска](RELEASE_NOTES_1.1.0.md).
Из диагностики отправлена одна тестовая страница. Приложение показало передачу 20 КБ,
затем подтверждение принтером одной страницы. Владелец отдельно проверил отпечаток:
лист вышел целиком, текст и рамка видны, все 16 ступеней различимы. После завершения
активных сервисов приложения не осталось. Отмену и отключение USB в этом прогоне не проверяли.

## Завершение передачи (2026-12-26)

Если очистка прервана исключением, `finally` ждёт выхода обоих USB-потоков и выполняет ещё не начатое закрытие. После ошибки закрытия фактическое состояние соединения неизвестно. Уже полученный `JOB END` сохраняется, предупреждение добавляется к сообщению.

Перед каждым блоком XQX (до 16 КиБ) проверяется отмена. Уже выполняющийся вызов завершается со своим таймаутом, принятые байты учитываются. После частичной передачи без ошибки USB возможна одна попытка завершения PJL; после ошибки записи повторной передачи и завершающей записи нет. Ошибка или таймаут первого блока сопровождается предупреждением проверить листы: часть блока могла дойти до принтера.

После таймаута ожидания USB-потока задание сохраняет владение соединением
до выхода обоих потоков передачи и чтения. Если системный вызов не вернётся,
печать и диагностика могут остаться заблокированными. Завершающая команда
при прерывании отправляется не более одного раза. Повторный запуск требует
нового подтверждения foreground service. `NOT VERIFIED ON HARDWARE`.

## 1. Текущий протокол

Текущий исходный код использует цепочку:

```text
PageSource
  -> A4 geometry / Placement
  -> Rasterizer
  -> PBM P4, 1 bpp
  -> foo2xqx (stdin/stdout process)
  -> XQX + PJL
  -> Android USB Host API
  -> USB Printer Class interface
  -> Bulk OUT
```

Ответы принтера читаются через Bulk IN, если endpoint существует. `PjlStatus` извлекает `USTATUS JOB END`, `DISPLAY` и `CODE` из входного текстового потока.

## 2. PBM и геометрия

Параметры текущей реализации:

| Параметр | Значение |
|---|---:|
| Формат растра | PBM P4 |
| Лист | A4 |
| Внутренний page raster | 4960 × 7016 px |
| Разрешение | 600 × 600 dpi |
| Глубина | 1 bit per pixel |
| Bytes per line | 620 |
| Высота band | 512 строк |
| Печатная область в аргументах foo2xqx | 4784 × 6848 px |
| Аргументы полей | `-u88x84 -l88x84` |
| Код бумаги | `-p9` |

Не менять размеры/поля без сравнения с upstream wrapper, тестом `xqxdecode` и отпечатком на физическом устройстве. A4 internal page size и реальные printable bounds - разные понятия; не называть полный bitmap физически печатаемой областью.

## 3. Нативный код

- `native/src/foo2xqx.c`, `xqx.h`, `jbig.c`, `jbig_ar.c/.h` vendored из OpenPrinting `foo2zjs`.
- Зафиксированный upstream commit указан в `native/src/SOURCE.txt`.
- `xqxdecode.c` нужен для host verification, в Android APK не включается.
- `native/build_foo2xqx.sh` cross-compiles ARM64 и ARMv7 executables с NDK.
- `foo2xqx` запускается как executable, несмотря на суффикс `.so`; `useLegacyPackaging = true` нужен для распаковки native library в filesystem, откуда вызывается процесс.
- Сборка использует linker flag `-Wl,-z,max-page-size=16384`; это надо сохранять и проверять на 16 KB Android environments.

Не обновлять vendored source без upstream URL, commit/tag, diff, license check и полного повторного PBM/XQX test.

## 4. Целевой принтер и статус совместимости

Код содержит:

- HP VID: `0x03F0`;
- целевой PID: `0x042A`;
- USB interface class: Printer Class 7;
- Bulk OUT для передачи;
- Bulk IN как необязательный канал статуса;
- предпочтение protocol 2 при наличии подходящего интерфейса.

2026-12-01 печать подтверждена на реальном HP LaserJet Pro M1132 (без `s`). Принтер сообщил:

```text
MFG:Hewlett-Packard;MDL:HP LaserJet Professional M1132 MFP;
CMD:ZJS,HBS,PJL,ACL,HTTP;CLS:PRINTER;
DES:HP LaserJet Professional M1132 MFP;FWVER:20120901;
```

В `CMD` перечислены `ZJS,HBS,PJL,ACL,HTTP`, но не `XQX`; задание всё равно принято и напечатано с `USTATUS JOB END`. Это наблюдение для одной модели, а не доказательство совместимости других устройств с похожим Device ID.

Upstream OpenPrinting `foo2zjs` перечисляет HP LaserJet Pro M1132s MFP среди устройств с XQX. M1132s приложением не проверялся.

Не отправлять XQX устройствам других производителей/моделей: discovery ограничен профилем `03F0:042A`.

### 4.1. Дескрипторы и endpoints (2026-12-02)

Снято приложением («Диагностика») на реальном HP LaserJet Professional M1132 MFP, Android 16, `/dev/bus/usb/001/002`:

```text
Производитель/модель: Hewlett-Packard / HP LaserJet Professional M1132 MFP
if0 alt0 class=7 sub=1 proto=2, endpoints=2
  ep 0x01 OUT bulk max=512 interval=0
  ep 0x81 IN  bulk max=512 interval=0
if1 alt0 class=255 sub=2 proto=16, endpoints=3
  ep 0x02 OUT bulk max=512 interval=0
  ep 0x82 IN  bulk max=512 interval=0
  ep 0x83 IN  interrupt max=8 interval=12
if2 alt0 class=255 sub=255 proto=255, endpoints=2
  ep 0x05 OUT bulk max=512 interval=0
  ep 0x85 IN  bulk max=512 interval=0
```

`if0` — стандартный bidirectional Printer Class: его выбирает `UsbPrinter.findPrinterInterface` (protocol 2). `if1` и `if2` — vendor-specific интерфейсы, приложением не используются. `GET_PORT_STATUS` вернул `0x18` (нет сигнала пустого лотка, выбрано, ошибки нет). На M1132 с пустым лотком до попытки подачи также наблюдали `0x18`, после неё — `0x28`. Доступ к USB не гарантирует готовность механизма.

## 5. USB Printer Class

Базовые запросы по USB Printer Class 1.1:

| Запрос | `bRequest` | Назначение |
|---|---:|---|
| GET_DEVICE_ID | 0 | Получить IEEE 1284 Device ID |
| GET_PORT_STATUS | 1 | Получить статус порта |
| SOFT_RESET | 2 | Сброс интерфейса принтера, если поддерживается |

GET_PORT_STATUS возвращает один байт:

- bit 5: Paper Empty;
- bit 4: Select;
- bit 3: Not Error.

Принтер может не поддерживать/не определять статус полностью и возвращать benign status. Поэтому USB Port Status - диагностический сигнал, а не гарантированный источник истины о наличии бумаги/ошибке.

Перед запуском кодировщика установленный бит 5 блокирует отправку текущего задания.
На M1132 при E1 он может оставаться установленным после загрузки бумаги до сброса ошибки.
При недоступном статусе или сброшенном бите 5 прежнее поведение сохранено.

GET_DEVICE_ID возвращает строку IEEE 1284 с двумя начальными байтами длины. `wIndex` включает номер interface и alternate setting; соответствие request parameters проверять по USB Printer Class Specification, а не по примеру из другого протокола.

## 6. Требования к USB transport

- Enumerate devices and interfaces without assuming ordering.
- Verify exact profile before opening the connection.
- Obtain permission via `UsbManager`.
- Open/claim the selected printer interface.
- Select a valid alternate setting when required.
- Identify Bulk OUT; Bulk IN is optional.
- Set bounded timeouts for every operation.
- Treat zero bytes transferred as no progress and fail safely.
- Never blindly retry a partially accepted XQX byte stream.
- Detect detach/permission loss and stop the native process/pump/reader.
- Close the connection and release claimed resources in all terminal states.
- Keep USB buffer sizes configurable and benchmark them on devices.

Реализация после `19a2b3c`:

| Требование | Где |
|---|---|
| Профиль до открытия и повторно в `open()` | `PrinterProfile`, `UsbPrinter.open` |
| IEEE 1284 Device ID gate | `PrinterProfile.deviceIdAccepted`, `PrintJob.execute` |
| Нулевой прогресс, короткая запись, `r < 0`, отмена | `BulkTransferWriter` |
| Таймауты: чанк 30 с, ожидание статуса 90 с, тишина 5 с, завершение конвертера 120 с | `PrintJob` |
| Только профильное устройство | `UsbPrinter.find` |

Устройство с `Printer Class 7`, но без совпадения VID:PID больше не выбирается. Присутствующий Device ID без фрагмента `M1132` блокирует задание до отправки данных; отсутствующий Device ID считается предупреждением.

## 7. JOB completion semantics

Подтверждение требует полного ответа `@PJL USTATUS JOB` со строкой `END` и завершающим `FF` (0x0C). Допустимы отсутствие `RESULT` и однократное `RESULT=OK`; другое значение или дубликат означает ошибку. Сообщения длиннее 8192 байт отбрасываются до `FF`. Сопоставления с уникальным идентификатором задания пока нет. С 1.0.2 полученный `JOB END` не отменяется последующим чужим `RESULT`, более поздний полный успешный `END` снимает ранний отказ, а перед новым заданием остатки Bulk IN ограниченно вычитываются. Запоздавший `JOB END`, пришедший уже во время следующего задания, всё ещё нельзя отличить от его собственного подтверждения.

Не смешивать четыре события:

1. `foo2xqx` успешно сформировал поток и завершился.
2. Android USB API принял/передал все байты без сообщённой ошибки.
3. Принтер прислал `USTATUS JOB END`.
4. Пользователь увидел физически готовый лист.

Только первые три события наблюдаемы программно в текущем тракте. Факт физически выданного листа требует внешней проверки или надёжной телеметрии устройства.

Статусы реализованы в `JobOutcome`:

- `TRANSFERRED_STATUS_UNKNOWN` - передача окончена, подтверждения JOB END нет.
- `INTERRUPTED_UNKNOWN` — в истории нет сохранённого итога. Объём передачи и физический результат неизвестны. Проверить лоток перед ручным повтором.
- `DEVICE_REPORTED_JOB_END` - получено сообщение JOB END.
- `FAILED` - сбой native process, USB или документа.
- `CANCELLED_BEFORE_TRANSFER` - отмена до передачи.
- `CANCELLED_WITH_DEVICE_STATE_UNKNOWN` - отмена после начала передачи.

Таймаут ожидания статуса не переводит задание в подтверждённый success. UI показывает сырой `CODE=nnnnn`, если принтер его прислал, и отдельно сообщает, что физический результат неизвестен.

## 8. PJL

`PjlStatus` - потоковый parser, не полный PJL interpreter.

Обязательные требования:

- ограниченный буфер;
- корректная обработка сообщений, разделённых между USB reads;
- обработка CR/LF и разного регистра команд, если протокол это допускает;
- ограничение максимального размера `DISPLAY` и других полей;
- сохранение последнего кода и времени получения;
- неизвестные `CODE` не трактовать без подтверждённой таблицы;
- PJL отсутствие не должно останавливать корректный USB transfer, но и не должно давать ложное подтверждение.

Кодировка: M1132 присылает `DISPLAY` в UTF-8 (`D0 94 D0 9E …` = «ДОКУМЕНТА»), хотя PJL определяет ASCII. Буфер хранится как byte-preserving ISO-8859-1, поле декодируется строгим UTF-8 с fallback на ISO-8859-1. Это покрыто host-тестами, включая двухбайтовый символ, разрезанный между двумя USB-чтениями.

## 9. HP Smart Install

README исходника описывает режим HP Smart Install, в котором USB устройство может показываться как Mass Storage Class 8, а не Printer Class 7, и предлагает отключение через SIUtility на Windows. Это исходная эксплуатационная инструкция проекта; применимость к каждой ревизии M1132/M1132s должна быть подтверждена отдельно.

Приложение должно распознавать HP-устройство без Printer Class как возможную проблему конфигурации, но не заявлять, что Smart Install - единственная возможная причина.

## 10. Аппаратный тестовый протокол

Для каждого профиля принтера сохранить:

- точное название модели и суффикс;
- VID:PID;
- firmware revision, если доступна;
- IEEE 1284 Device ID;
- interface descriptors и endpoint list;
- Android device model / API;
- OTG adapter/cable;
- результат permission request и interface claim;
- результат тестовой A4 страницы;
- результат PDF с текстом, графикой и фото;
- поведение на бумаге отсутствует/крышка открыта/ошибка;
- поведение при detach и cancel;
- факт/время получения JOB END.

Не сохранять персональные документы или секретные USB/Android identifiers без необходимости.

## 11. Диагностика в приложении

С 2026-12-02 (`664900d`) приложение показывает отчёт, который одновременно является предпросмотром экспорта:

- версия приложения, модель/API Android;
- VID:PID, путь USB, permission, интерфейсы и endpoints, IEEE 1284 Device ID;
- `GET_PORT_STATUS` с расшифровкой битов;
- последний PJL-статус с временем получения (`DISPLAY`, `CODE`, `USTATUS JOB END`);
- настройки листа и тона;
- история последних 50 заданий: время, длительность, страницы, копии, формат, профиль, исход, байты.

Device ID и статус читаются только когда нет активного задания. В историю не попадают имена документов, пути, URI, содержимое и `DISPLAY`; отчёт показывает `DISPLAY` как диагностическое поле. Тестовая страница печатается отдельным заданием и не использует открытый документ.
