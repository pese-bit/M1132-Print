#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-2.0-or-later
# Build an unsigned release APK from a clean commit and sign it with an existing key.
set -euo pipefail
umask 077

ROOT=$(cd "$(dirname "$0")/.." && pwd)
REV=${1:-}
[ "$#" -eq 1 ] && [[ "$REV" =~ ^[0-9a-f]{40}$ ]] || {
    echo "Укажите полный SHA-1 коммита единственным аргументом" >&2
    exit 1
}
command -v git >/dev/null || { echo "git не найден" >&2; exit 1; }
RESOLVED=$(git -C "$ROOT" rev-parse --verify "$REV^{commit}") || exit 1
[ "$RESOLVED" = "$REV" ] || { echo "Указанный SHA не является коммитом" >&2; exit 1; }
git -C "$ROOT" diff --quiet && git -C "$ROOT" diff --cached --quiet || {
    echo "Отслеживаемые файлы изменены; требуется чистое рабочее дерево" >&2
    exit 1
}
echo "== Коммит: $RESOLVED"

KS=${M1132_KEYSTORE:-}
ALIAS=${M1132_KEY_ALIAS:-m1132}
EXPECTED_CERT=${M1132_CERT_SHA256:-}
[ -n "$KS" ] || { echo "Укажите путь к keystore в M1132_KEYSTORE" >&2; exit 1; }
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
DIR="$ROOT/app/build/outputs/apk/release"
OUT="$DIR/m1132-otg-print-signed.apk"

command -v flock >/dev/null || { echo "flock не найден" >&2; exit 1; }
exec 9<"$ROOT"
flock -n 9 || { echo "Подписание уже выполняется" >&2; exit 1; }
mkdir -p "$DIR"
rm -f "$OUT"

case "$KS" in
    /*) ;;
    *) KS="$ROOT/$KS" ;;
esac
command -v java >/dev/null || { echo "java не найдена" >&2; exit 1; }
command -v python3 >/dev/null || { echo "python3 не найден" >&2; exit 1; }
[ -f "$KS" ] && [ -r "$KS" ] || { echo "Keystore отсутствует или недоступен: $KS" >&2; exit 1; }
[ -O "$KS" ] && [ ! -L "$KS" ] || { echo "Keystore должен быть обычным файлом текущего пользователя" >&2; exit 1; }
[[ $(stat -c %a "$KS") =~ ^[46]00$ ]] || { echo "Ограничьте доступ к keystore: chmod 600 $KS" >&2; exit 1; }
[ -d "$SDK/build-tools" ] || { echo "Android SDK не найден: $SDK" >&2; exit 1; }

SDK=$(cd "$SDK" && pwd -P)
APKSIGNER=$(find "$SDK/build-tools" -mindepth 2 -maxdepth 2 -type f -name apksigner -executable | sort -V | tail -n 1)
[ -n "$APKSIGNER" ] || { echo "apksigner не найден" >&2; exit 1; }
ZIPALIGN="$(dirname "$APKSIGNER")/zipalign"
[ -x "$ZIPALIGN" ] || { echo "zipalign не найден рядом с apksigner" >&2; exit 1; }

# Пароль читается один раз и не попадает в аргументы или окружение.
if [ -t 0 ]; then
    IFS= read -r -s -p "Пароль keystore: " KS_PASS
    printf '\n' >&2
else
    IFS= read -r KS_PASS || true
fi
[ -n "${KS_PASS:-}" ] || { echo "Пароль keystore не передан" >&2; exit 1; }

cd "$ROOT"
TMP=$(mktemp -d "${TMPDIR:-/tmp}/m1132-signing.XXXXXXXX")
BUILD_ROOT="$TMP/source"
BUILD_IN="$BUILD_ROOT/app/build/outputs/apk/release/app-release-unsigned.apk"
cleanup() {
    unset KS_PASS || true
    if [ "${SIGNING_SUCCEEDED:-0}" != 1 ]; then
        rm -f "$OUT"
    fi
    if [ -n "${PUBLISH_TMP:-}" ]; then rm -f "$PUBLISH_TMP"; fi
    rm -rf "$TMP"
}
SIGNING_SUCCEEDED=0
trap cleanup EXIT

mkdir -p "$BUILD_ROOT"
git -C "$ROOT" archive --format=tar "$RESOLVED" | tar -xf - -C "$BUILD_ROOT"
if find "$BUILD_ROOT" -type l -print -quit | grep -q .; then
    echo "Символические ссылки в копии сборки запрещены" >&2
    exit 1
fi

cd "$BUILD_ROOT"
echo "== Сборка свежего unsigned release в изолированной копии"
env ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK" ./gradlew --no-daemon --rerun-tasks -Pm1132SigningRelease assembleRelease
[ -f "$BUILD_IN" ] || { echo "Unsigned APK не создан: $BUILD_IN" >&2; exit 1; }
python3 "$BUILD_ROOT/tools/check-unsigned-apk.py" "$BUILD_IN"
"$ZIPALIGN" -c -p 4 "$BUILD_IN"
python3 - "$BUILD_IN" "$BUILD_ROOT/app/src/main/jniLibs" <<'PY'
import hashlib
import pathlib
import sys
import zipfile

apk = pathlib.Path(sys.argv[1])
lib_root = pathlib.Path(sys.argv[2])
abis = ("arm64-v8a", "armeabi-v7a")
with zipfile.ZipFile(apk) as archive:
    names = archive.namelist()
    for abi in abis:
        entry = f"lib/{abi}/libfoo2xqx.so"
        source = lib_root / abi / "libfoo2xqx.so"
        if not source.is_file() or names.count(entry) != 1:
            raise SystemExit(f"native binary missing or duplicated for {abi}")
        expected = hashlib.sha256(source.read_bytes()).digest()
        actual = hashlib.sha256(archive.read(entry)).digest()
        if actual != expected:
            raise SystemExit(f"native binary mismatch for {abi}")
print("Native ABI payloads match the build outputs")
PY

echo "== Подпись существующим ключом"
SIGN_ARGS=(sign --ks "$KS" --ks-key-alias "$ALIAS" --ks-pass stdin --min-sdk-version 24 --out "$TMP/signed.apk")
printf '%s\n' "$KS_PASS" | "$APKSIGNER" "${SIGN_ARGS[@]}" "$BUILD_IN"
unset KS_PASS
"$APKSIGNER" verify --verbose --print-certs "$TMP/signed.apk" > "$TMP/verify.txt"
cat "$TMP/verify.txt"
actual=""
while IFS= read -r line; do
    case "$line" in
        'Signer #1 certificate SHA-256 digest: '*) actual=${line##*: } ;;
    esac
done < "$TMP/verify.txt"
grep -qx 'Verified using v2 scheme (APK Signature Scheme v2): true' "$TMP/verify.txt" &&
    grep -qx 'Verified using v3 scheme (APK Signature Scheme v3): true' "$TMP/verify.txt" &&
    grep -qx 'Number of signers: 1' "$TMP/verify.txt" ||
    { echo "Подпись не прошла проверку v2/v3 или содержит нескольких подписантов" >&2; exit 1; }
if [ -n "$EXPECTED_CERT" ] && [ "${actual,,}" != "${EXPECTED_CERT,,}" ]; then
    echo "Сертификат подписи не совпал с ожидаемым SHA-256" >&2
    exit 1
fi
sha256sum "$TMP/signed.apk"
PUBLISH_TMP=$(mktemp "$DIR/.m1132-signed.XXXXXXXX")
cp "$TMP/signed.apk" "$PUBLISH_TMP"
python3 -c 'import os, sys; os.replace(sys.argv[1], sys.argv[2])' "$PUBLISH_TMP" "$OUT"
SIGNING_SUCCEEDED=1
echo "Готово: $OUT"
echo "Для обновления установленного приложения проверьте совместимость сертификата и versionCode."
