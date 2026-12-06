#!/bin/bash
# Сборка APK приложения «Школьный дневник» без Gradle:
# aapt2 (ресурсы) → ECJ (Java) → R8/D8 (dex) → zipalign → apksigner.
#
# Инструменты по умолчанию лежат в .tools/ (их не голосут в Git).
# Переклюичить можно переменными: TC=/path/to/tools AAPT2=/path/to/aapt2 ./build.sh
set -e

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
PROJ="$ROOT/app/src/main"
OUT="$ROOT/dist"
BUILD="$ROOT/.build"

TC="${TC:-$ROOT/.tools/toolchain/package/tools}"
AAPT2="${AAPT2:-$ROOT/.tools/aapt2}"
JAVA="${JAVA:-$ROOT/.tools/jdk/jdk4py/java-runtime/bin/java}"
KEYSTORE="${KEYSTORE:-$ROOT/.tools/keys/dnevnik.keystore}"
KS_PASS="${KS_PASS:-dnevnik}"
KS_ALIAS="${KS_ALIAS:-dnevnik}"

ANDROID_JAR="$TC/android.jar"
ECJ_JAR="$TC/ecj-3.45.0.jar"
D8_JAR="$TC/d8.jar"
APKSIGNER_JAR="$TC/apksigner.jar"

PKG="com.dnevnik.school"
PKG_PATH=$(echo "$PKG" | tr '.' '/')
APP_NAME="Школьный дневник"

echo "==> Сборка $APP_NAME ($PKG)"
rm -rf "$BUILD"
mkdir -p "$BUILD/res" "$BUILD/classes" "$BUILD/dex" "$BUILD/gen" "$BUILD/apk" "$OUT"

echo "==> 1/7 ресурсы (aapt2 compile)"
"$AAPT2" compile --dir "$PROJ/res" -o "$BUILD/res/compiled.zip"

echo "==> 2/7 связывание манифеста и ресурсов (aapt2 link)"
"$AAPT2" link \
    -o "$BUILD/apk/resources.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$PROJ/AndroidManifest.xml" \
    --auto-add-overlay \
    --java "$BUILD/gen" \
    "$BUILD/res/compiled.zip"

echo "==> 3/7 компиляция Java (ECJ)"
"$JAVA" -Xmx1g -jar "$ECJ_JAR" \
    -source 8 -target 8 -encoding UTF-8 \
    -bootclasspath "$ANDROID_JAR" \
    -classpath "$ANDROID_JAR:$ROOT/.tools/lambdastub/classes" \
    -d "$BUILD/classes" \
    $(find "$BUILD/gen" -name "*.java") \
    $(find "$PROJ/java" -name "*.java")

echo "==> 4/7 dex (R8/D8)"
find "$BUILD/classes" -name "*.class" > "$BUILD/classes.list"
printf -- '-dontshrink\n-dontoptimize\n-dontobfuscate\n-dontwarn **\n-keepattributes *Annotation*\n' > "$BUILD/proguard.pro"
"$JAVA" -Xmx2g -cp "$D8_JAR" com.android.tools.r8.R8 \
    --release --dex --min-api 26 \
    --lib "$ANDROID_JAR" \
    --pg-conf "$BUILD/proguard.pro" \
    --pg-map-output "$BUILD/mapping.txt" \
    --output "$BUILD/dex" \
    @"$BUILD/classes.list"

echo "==> 5/7 сборка APK"
cp "$BUILD/apk/resources.apk" "$BUILD/app-unsigned.apk"
(cd "$BUILD/dex" && zip -q -u ../app-unsigned.apk classes.dex)

echo "==> 6/7 zipalign"
python3 "$ROOT/.tools/zipalign.py" -f 4 "$BUILD/app-unsigned.apk" "$BUILD/app-aligned.apk"

echo "==> 7/7 подпись"
mkdir -p "$(dirname "$KEYSTORE")"
if [ ! -f "$KEYSTORE" ]; then
    "${KEYTOOL:-$ROOT/.tools/jdk/jdk4py/java-runtime/bin/keytool}" \
        -genkeypair -alias "$KS_ALIAS" -keyalg EC -groupname secp256r1 \
        -sigalg SHA256withECDSA -validity 10000 -keystore "$KEYSTORE" \
        -storetype PKCS12 -storepass "$KS_PASS" -keypass "$KS_PASS" \
        -dname "CN=Dnevnik School, O=WidgetLesson, C=DE"
fi
"$JAVA" -jar "$APKSIGNER_JAR" sign \
    --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
    --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
    --v1-signing-enabled true --v2-signing-enabled true \
    --out "$OUT/school-diary-v1.0.apk" \
    "$BUILD/app-aligned.apk"

echo "==> Проверка подписи"
"$JAVA" -jar "$APKSIGNER_JAR" verify "$OUT/school-diary-v1.0.apk"
"$AAPT2" dump badging "$OUT/school-diary-v1.0.apk" | head -3
echo "==> Готово: $OUT/school-diary-v1.0.apk"
