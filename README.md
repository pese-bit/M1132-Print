# M1132 OTG Print

[![CI](https://github.com/pese-bit/M1132-Print/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/pese-bit/M1132-Print/actions/workflows/ci.yml)

Android-приложение для печати документов с телефона на **HP LaserJet Professional M1132 MFP** по USB-OTG.
Приложение работает полностью офлайн: без интернета, аккаунтов и облачных сервисов.

Поток печати: `PDF / изображение / текст / таблица → 1-bit растр A4 600 dpi → foo2xqx → XQX/PJL → USB Bulk OUT`.

> Copyright (C) 2026 [pese-bit](https://github.com/pese-bit).
> Исходный код проекта распространяется по [GPL-2.0-or-later](LICENSE).
> Объединённый APK распространяется по [GPLv3](licenses/GPL-3.0.txt) для совместимости с зависимостями Apache 2.0.
> Условия и сведения о сторонних компонентах: [docs/LEGAL.md](docs/LEGAL.md), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Текущий статус

- Версия: **1.1.0** (`versionCode 10`).
- Поддерживаемая модель принтера: **HP LaserJet Professional M1132 MFP** (без суффикса `s`), USB `03f0:042a`.
  Другие модели и Printer Class 7 устройства не поддерживаются.
- На Xiaomi 23090RA98G (Android 16, API 36) проверены обновление до 1.1.0, смена языка,
  история, диагностика и печать тестовой страницы на HP M1132. На листе видны рамка, текст и все 16 ступеней серого.
- Интерфейс доступен на русском и английском языках (по системной локали или вручную).
- API 24–35, другие телефоны и 16 KB page-size устройства пока не проверялись.

## Возможности

- **Форматы:** PDF (через Android `PdfRenderer`), изображения JPEG, PNG, GIF (первый кадр), WebP, BMP,
  текст UTF-8/UTF-16 и таблицы CSV/TSV. Формат определяется по содержимому, а не только по расширению.
- **Несколько файлов:** до 20 файлов, до 256 МиБ и 500 страниц; перемещение и удаление страниц;
  N-up 1/2/4/9 для документов из изображений.
- **Предпросмотр:** использует настройки печати при меньшем разрешении, поэтому мелкие детали и полутона
  могут отличаться от отпечатка. Доступны масштаб 100–500 %, свайпы,
  выбор страницы по номеру или из сетки миниатюр.
- **Настройки печати:** выбор диапазона страниц, копии, ориентация содержимого, масштаб
  («Вписать», «Заполнить», «Оригинал»), дополнительные поля 0–25 мм, четыре способа обработки изображения
  (порог, Флойд–Стейнберг, Аткинсон, Байер), яркость, контраст, полутона, негатив, плотность и экономия тонера.
- **USB и задание:** проверка VID:PID и IEEE 1284 Device ID; печать в фоне с уведомлением и отменой;
  явные итоги задания (подтверждено принтером, передано без подтверждения, ошибка, отмена).
- **Диагностика:** USB-дескрипторы, Device ID, состояние лотка, последнее сообщение принтера,
  пояснения наблюдаемых кодов состояния, экспорт отчёта без имён и содержимого документов.
- **Тестовая страница:** рамка печатной области, метки полос, линии 1–4 px, шахматка и эталонная
  16-ступенчатая серая шкала.
- **Приватность:** разрешение `INTERNET` отсутствует; история хранит только метаданные последних 50 заданий;
  резервное копирование и перенос данных отключены.

## Скриншоты

| Русский | English |
|---|---|
| ![Главный экран](docs/screenshots/main-ru.png) | ![Main screen](docs/screenshots/main-en.png) |
| ![Диагностика](docs/screenshots/diagnostics-ru.png) | ![Diagnostics](docs/screenshots/diagnostics-en.png) |

Дополнительные снимки: [тестовая страница](docs/screenshots/test-page-en.png), [отчёт о принтере](docs/screenshots/report-en.png).

## Установка

1. Скачайте подписанный APK из [Releases](https://github.com/pese-bit/M1132-Print/releases/latest) или [соберите приложение самостоятельно](docs/RELEASE.md).
2. Разрешите установку приложений из неизвестных источников для файлового менеджера.
3. Установите APK на телефон с поддержкой USB Host/OTG.
4. Подключите принтер кабелем OTG и разрешите приложению доступ к USB-устройству.
5. Откройте приложение, выберите документ и нажмите «Печать».

Обновление поверх установленной версии с тем же сертификатом сохраняет настройки и историю.
Если принтер виден как USB-накопитель (HP Smart Install), один раз отключите Smart Install
утилитой HP: приложение ожидает интерфейс Printer Class 7.

## Сборка из исходников

### Требования

- JDK 17;
- Android SDK: platform 36, build-tools 36.0.0;
- Android NDK `27.2.12479018`;
- GCC для хост-тестов и сборки `foo2xqx` на хосте.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"

# Если в окружении заданы другие SDK/NDK пути, снимите их:
env -u ANDROID_SDK_ROOT -u ANDROID_NDK_ROOT -u ANDROID_NDK \
  ANDROID_HOME="$ANDROID_HOME" ANDROID_NDK_HOME="$ANDROID_NDK_HOME" \
  ./gradlew --no-daemon assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.
Release-сборка без подписи: `./gradlew --no-daemon assembleRelease`.
Для подписи своим ключом см. [docs/RELEASE.md](docs/RELEASE.md).

### Проверки

```bash
bash tools/host-test/run.sh       # Java-ядро и XQX-поток
bash tools/printjob-test/run.sh   # контракт жизненного цикла задания
bash tools/manager-test/run.sh    # менеджер заданий и сервис
bash tools/import-test/run.sh     # импорт и ограничения ресурсов
python3 tools/check-doc-links.py  # локальные Markdown-ссылки
python3 -B tools/test-check-unsigned-apk.py
python3 -B tools/test-ui-smoke.py
```

`tools/host-test` и другие стенды работают на JVM и не требуют телефона или принтера.
Для аппаратной проверки нужны HP M1132 и Android-устройство с USB OTG.
В [GitHub Actions](docs/RELEASE.md#github-actions) также собираются debug и unsigned release,
выполняются Lint и проверка интерфейса на эмуляторе API 34.

## Документация

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — компоненты и границы архитектуры.
- [docs/PRINTING_AND_USB.md](docs/PRINTING_AND_USB.md) — XQX, USB Printer Class, PJL и профиль M1132.
- [docs/DOCUMENT_FORMATS.md](docs/DOCUMENT_FORMATS.md) — поддерживаемые форматы и лимиты импорта.
- [docs/RELEASE.md](docs/RELEASE.md) — сборка, версионирование и подпись.
- [docs/RELEASE_NOTES_1.1.0.md](docs/RELEASE_NOTES_1.1.0.md) — заметки к текущему релизу.
- [docs/SECURITY.md](docs/SECURITY.md) — модель угроз и приватность.
- [docs/LEGAL.md](docs/LEGAL.md) — лицензирование и происхождение кода.
- [docs/SOURCES.md](docs/SOURCES.md) — использованные технические источники.
- [CHANGELOG.md](CHANGELOG.md) — история изменений.
- [CONTRIBUTING.md](CONTRIBUTING.md) — как предложить изменение.
- [SECURITY.md](SECURITY.md) — как сообщить об уязвимости.

## Известные ограничения

- Поддерживается только HP LaserJet Professional M1132 MFP; профиль других принтеров не проверен.
- Физическая печать подтверждена на одном телефоне с Android 16; API 24–35 и слабые устройства
  требуют отдельной проверки.
- В протоколе PJL нет идентификатора задания: после ошибки или отмены проверяйте лоток и листы
  перед повтором. Запоздавшее подтверждение `JOB END` от прошлого задания нельзя надёжно
  отличить от подтверждения нового.
- DOCX, Markdown, HTML, A5/Letter и печать через облако не поддерживаются.
- N-up доступен только для документов из изображений.
- Имена документов и их содержимое не сохраняются в истории; повтор из истории не предусмотрен.

## Лицензия

Исходный код — **GPL-2.0-or-later** (`LICENSE`). Объединённый APK — **GPLv3** (`licenses/GPL-3.0.txt`).
Сторонние компоненты и их лицензии перечислены в [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
