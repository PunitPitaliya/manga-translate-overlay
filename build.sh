#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BT="$SDK/build-tools/35.0.0"
BUILD="$ROOT/build"
DIST="$ROOT/dist"
KEYSTORE="$ROOT/local-signing.jks"
KEY_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="mangakey"

echo "==> 1. Cleaning build outputs"
rm -rf "$BUILD/test-classes" "$DIST"
mkdir -p "$BUILD/test-classes" "$DIST"

echo "==> 2. Running pure-JVM unit tests (11 suites)"
javac -encoding UTF-8 -d "$BUILD/test-classes" \
  "$ROOT/src/com/bravescreen/mangatranslator/MangaBlock.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/MangaJsonParser.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/ScrollDetector.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/PageCache.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/ColorSampler.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/OfflineTextParser.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/TextTranslationCache.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/LanguageSupportMatrix.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/FreeTranslateBatcher.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/ThemePalette.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/BubbleStyle.java" \
  "$ROOT/tests/MangaJsonParserTest.java" \
  "$ROOT/tests/ScrollDetectorTest.java" \
  "$ROOT/tests/PageCacheTest.java" \
  "$ROOT/tests/ColorSamplerTest.java" \
  "$ROOT/tests/OfflineTextParserTest.java" \
  "$ROOT/tests/TextTranslationCacheTest.java" \
  "$ROOT/tests/LanguageSupportMatrixTest.java" \
  "$ROOT/tests/AllLanguageMatrixTest.java" \
  "$ROOT/tests/FreeTranslateBatcherTest.java" \
  "$ROOT/tests/ThemePaletteTest.java" \
  "$ROOT/tests/BubbleStyleTest.java"
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.MangaJsonParserTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.ScrollDetectorTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.PageCacheTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.ColorSamplerTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.OfflineTextParserTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.TextTranslationCacheTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.LanguageSupportMatrixTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.AllLanguageMatrixTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.FreeTranslateBatcherTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.ThemePaletteTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.BubbleStyleTest

echo "==> 3. Generating local signing keystore if missing"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
    -dname "CN=Manga Translate Overlay,O=Local Build,C=IN" >/dev/null 2>&1
fi

echo "==> 4. Building signed release APK + Play Store AAB via Gradle (API 35 target, LiteRT-LM 0.19.1)"
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
export KEYSTORE_PASS="$KEY_PASS"
gradle --no-daemon -p "$ROOT" assembleRelease bundleRelease

OUT_APK="$DIST/manga-translate-overlay.apk"
OUT_AAB="$DIST/manga-translate-overlay.aab"
cp "$ROOT/build/outputs/apk/release/manga-translate-overlay-release.apk" "$OUT_APK"
cp "$ROOT/build/outputs/bundle/release/manga-translate-overlay-release.aab" "$OUT_AAB"

echo "==> 5. Verifying APK signature & manifest metadata"
"$BT/apksigner" verify --print-certs "$OUT_APK" | head -n 6
"$BT/aapt2" dump badging "$OUT_APK" | grep -E '^(package:|sdkVersion:|targetSdkVersion:|uses-permission:|application-label:|native-code:)'
ls -lh "$OUT_APK" "$OUT_AAB"
stat -c '%n %s bytes' "$OUT_APK" "$OUT_AAB"
