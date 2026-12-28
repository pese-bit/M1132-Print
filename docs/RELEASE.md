# Сборка и выпуск

## 1. Toolchain

| Компонент | Значение |
|---|---|
| JDK | 17+ |
| Kotlin | 2.4.21 |
| Jetpack Compose | 1.11.0 (BOM 2026.04.01), Material 3 1.4.0 |
| Android Gradle Plugin | 8.13.0 |
| Gradle Wrapper | 8.14.3 |
| compileSdk | 36 (platform 36, build-tools 36.0.0) |
| targetSdk | 34 |
| minSdk | 24 |
| NDK | 27.2.12479018 (проверяется `native/build_foo2xqx.sh`) |
| ABI | arm64-v8a, armeabi-v7a |
| applicationId | org.m1132print |

Версии закреплены как исходная точка. Обновление Compose/AGP/SDK выполнять отдельным изменением
с проверкой поведения и release notes.

Зависимости release-сборки перечислены в [`licenses/runtime.txt`](../licenses/runtime.txt).
Перед изменением зависимостей обновите этот список, проверьте лицензии, NOTICE и размер APK.
Задача Gradle `verifyRuntimeLicenses` сверяет координаты runtime-зависимостей со списком.

## GitHub Actions

[CI](../.github/workflows/ci.yml) запускается при push, pull request и вручную.
Параллельно работают четыре хостовых стенда и тесты проверки APK в одной задаче,
а сборка Android с JDK 17, SDK 36 и NDK 27.2.12479018 — в другой.
Проверяются воспроизводимость native-кода, ELF alignment, обе сборки, Lint, лицензии,
отсутствие подписи и разрешения INTERNET в release, `zipalign` и содержимое обеих ARM-библиотек.
`testDebugUnitTest` пока возвращает `NO-SOURCE`; JVM-регрессии запускают скрипты `tools/`.

В разделе Actions → CI → конкретный запуск → Artifacts семь дней доступны `debug-apk`
и отчёты `android-lint`. Debug APK имеет тестовую подпись и не предназначен для обновления
релизной установки. Ключ выпуска в CI не передаётся, подпись и публикация выполняются отдельно.

После сборки `Android 34 UI smoke` устанавливает этот же debug APK на чистый эмулятор
Google APIs x86_64. Сценарий проверяет главный экран, пустую историю, переход на русский
и сохранение выбора после остановки процесса. Кнопки находятся по тексту и описаниям
в дереве UI Automator. Для локального запуска нужен отдельный чистый эмулятор с английским
интерфейсом; укажите его серийный номер из `adb devices`:

```bash
ANDROID_SERIAL=emulator-5554 python3 tools/ui_smoke.py app/build/outputs/apk/debug/app-debug.apk
```

Сценарий откажется работать на телефоне или поверх существующей установки. USB, печать
и аппаратный `PrintServiceSmoke` в CI не запускаются.

## 2. Debug-сборка

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"

env -u ANDROID_SDK_ROOT -u ANDROID_NDK_ROOT -u ANDROID_NDK \
  ANDROID_HOME="$ANDROID_HOME" ANDROID_NDK_HOME="$ANDROID_NDK_HOME" \
  ./gradlew --no-daemon assembleDebug
```

Готовый файл: `app/build/outputs/apk/debug/app-debug.apk`.
Debug-сборка подписывается debug-ключом и предназначена только для разработки.

## 3. Native-компонент

```bash
bash native/build_foo2xqx.sh
```

Скрипт требует NDK `27.2.12479018` и проверяет версию в `source.properties`.
Он собирает `libfoo2xqx.so` для `arm64-v8a` и `armeabi-v7a` с alignment `0x4000` и
`-ffile-prefix-map`, чтобы путь машины сборки не попадал в бинарник.
`tools/test-native-repro.sh` проверяет побайтовую воспроизводимость двух сборок,
alignment 16 KiB и отсутствие локальных путей.

Исходники `native/src/` импортированы из OpenPrinting `foo2zjs` без изменений:
см. [`native/src/SOURCE.txt`](../native/src/SOURCE.txt), [`native/src/COPYING`](../native/src/COPYING)
и [`THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md).

## 4. Release-сборка и подпись

`./gradlew --no-daemon assembleRelease` создаёт неподписанный APK:
`app/build/outputs/apk/release/app-release-unsigned.apk`.
Его нельзя установить в качестве обновления без подписи.

Для подписи своим ключом используйте `tools/build-and-sign.sh`:

- передайте полный SHA-1 коммита, который хотите собрать;
- рабочее дерево должно быть чистым: скрипт собирает архив этого коммита во временной копии;
- укажите путь к существующему keystore в `M1132_KEYSTORE` (права `600` или `400`),
  alias — в `M1132_KEY_ALIAS` (по умолчанию `m1132`);
- пароль введите в терминале или передайте через stdin;
- при необходимости задайте ожидаемый SHA-256 сертификата в `M1132_CERT_SHA256`.

```bash
export M1132_KEYSTORE="$HOME/keys/m1132-release.jks"
export M1132_KEY_ALIAS=m1132
# пароль вводится в терминале скрыто; либо передайте его через stdin:
#   printf '%s\n' "$KEYSTORE_PASSWORD" | bash tools/build-and-sign.sh "$(git rev-parse HEAD)"
bash tools/build-and-sign.sh "$(git rev-parse HEAD)"
```

Скрипт не создаёт ключ автоматически и не принимает пароль через аргументы командной строки
или переменные окружения. После сборки он проверяет отсутствие подписи у входного APK,
`zipalign`, наличие обеих ABI и побайтовое совпадение `libfoo2xqx.so` с результатами native-сборки,
затем подписывает APK схемами v2/v3 и проверяет результат через `apksigner`.
Готовый файл: `app/build/outputs/apk/release/m1132-otg-print-signed.apk`.

Не коммитьте keystore, пароли, сертификаты с закрытым ключом и готовые APK.
После публикации APK публикуйте его SHA-256 рядом с релизом.

## 5. Проверки APK перед публикацией

- `applicationId`, `versionCode`, `versionName`;
- `minSdk`, `targetSdk`;
- ABI и наличие native-библиотек;
- разрешения манифеста; разрешение `INTERNET` должно отсутствовать;
- отсутствие debug-подписи и debug-логов с пользовательскими документами;
- подпись и SHA-256 сертификата;
- запуск на устройстве, обновление с тем же сертификатом и удаление;
- ELF alignment `0x4000` для обеих ABI;
- наличие лицензионных текстов в `assets/licenses/` и исходников зависимостей.

## 6. Версионирование

Используется SemVer: `MAJOR.MINOR.PATCH`.

- `MAJOR` — несовместимое изменение поведения, формата настроек или протокола.
- `MINOR` — новая функциональность с обратной совместимостью.
- `PATCH` — исправления без изменения контрактов.

Текущая версия — `1.1.0` (`versionCode 10`). Предыдущие версии: `1.0.3` (`9`), `1.0.2` (`7`),
`1.0.1` (`5`), `1.0.0` (`3`), `1.0.0-rc.1` (`2`), debug `0.1` (`1`).
Каждая новая публикация требует увеличить `versionCode`.

## 7. Исходники и лицензии

Проект распространяется по GPL-2.0-or-later; объединённый APK — по GPLv3.
Перед публикацией убедитесь, что:

1. корневой [`LICENSE`](../LICENSE), [`THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md)
   и [`licenses/`](../licenses/) актуальны;
2. в APK входят тексты лицензий и уведомления;
3. Corresponding Source доступен получателям: исходный архив проекта и исходники
   всех зависимостей из `licenses/runtime.txt` (включая `graphics-path` и `ExifInterface`);
4. лицензионные условия native-заголовков проверены владельцем/юристом.

## 8. Публикация GitHub Release

1. Убедитесь, что `main` чистый и CI зелёный.
2. Проверьте `CHANGELOG.md` и notes для версии.
3. Соберите APK из чистого tagged commit.
4. Проверьте подпись, SHA-256 и установку на устройстве.
5. Создайте tag `vX.Y.Z` и GitHub Release.
6. Приложите APK, SHA-256, release notes, исходный архив и исходники зависимостей.
7. Не публикуйте keystore, пароли, личные документы и диагностические отчёты с приватными данными.

В репозитории не хранятся подписанные APK и keystore: они должны находиться в release assets
и защищённом хранилище владельца.
