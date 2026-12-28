#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BT="$SDK/build-tools/35.0.0"
PLATFORM_JAR="$SDK/platforms/android-35/android.jar"
BUILD="$ROOT/build"
DIST="$ROOT/dist"
KEYSTORE="$ROOT/local-signing.jks"
KEY_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="mangakey"

echo "==> 1. Cleaning build directories"
rm -rf "$BUILD" "$DIST"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/res_compiled" "$DIST"

echo "==> 2. Running pure-JVM unit tests (MangaJsonParserTest + ScrollDetectorTest + PageCacheTest + ColorSamplerTest)"
javac -encoding UTF-8 -d "$BUILD/test-classes" \
  "$ROOT/src/com/bravescreen/mangatranslator/MangaBlock.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/MangaJsonParser.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/ScrollDetector.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/PageCache.java" \
  "$ROOT/src/com/bravescreen/mangatranslator/ColorSampler.java" \
  "$ROOT/tests/MangaJsonParserTest.java" \
  "$ROOT/tests/ScrollDetectorTest.java" \
  "$ROOT/tests/PageCacheTest.java" \
  "$ROOT/tests/ColorSamplerTest.java"
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.MangaJsonParserTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.ScrollDetectorTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.PageCacheTest
java -cp "$BUILD/test-classes" com.bravescreen.mangatranslator.ColorSamplerTest

echo "==> 3. Generating launcher PNG mipmaps (mdpi..xxxhdpi)"
node -e '
const fs = require("fs");
const path = require("path");
const zlib = require("zlib");
const sizes = { "mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96, "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192 };
const crcTable = new Uint32Array(256);
for (let i = 0; i < 256; i++) { let c = i; for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1); crcTable[i] = c >>> 0; }
const crc32 = (b) => { let c = 0xffffffff; for (let i = 0; i < b.length; i++) c = crcTable[(c ^ b[i]) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
const chunk = (t, d) => { const l = Buffer.alloc(4); l.writeUInt32BE(d.length, 0); const tb = Buffer.from(t, "ascii"); const c = Buffer.alloc(4); c.writeUInt32BE(crc32(Buffer.concat([tb, d])), 0); return Buffer.concat([l, tb, d, c]); };
const distSeg = (px, py, x1, y1, x2, y2) => { const dx = x2 - x1, dy = y2 - y1, l2 = dx*dx + dy*dy; const t = l2 === 0 ? 0 : Math.max(0, Math.min(1, ((px-x1)*dx + (py-y1)*dy)/l2)); return Math.hypot(px-(x1+t*dx), py-(y1+t*dy)); };
const clamp = (v) => Math.max(0, Math.min(1, v));
const segs = [[0.20,0.34,0.52,0.34],[0.36,0.22,0.36,0.34],[0.46,0.34,0.30,0.62],[0.28,0.44,0.49,0.64],[0.56,0.78,0.68,0.42],[0.68,0.42,0.80,0.78],[0.60,0.66,0.76,0.66]];
for (const [dir, s] of Object.entries(sizes)) {
  const rgba = Buffer.alloc(s * s * 4);
  const r = s * 0.22, aa = 1 / s;
  for (let y = 0; y < s; y++) for (let x = 0; x < s; x++) {
    const px = x + 0.5, py = y + 0.5, nx = px / s, ny = py / s;
    const cx = Math.abs(px - s/2) - (s/2 - r), cy = Math.abs(py - s/2) - (s/2 - r);
    const sdf = Math.hypot(Math.max(cx, 0), Math.max(cy, 0)) + Math.min(Math.max(cx, cy), 0) - r;
    const ba = clamp(0.5 - sdf);
    if (ba <= 0) continue;
    const t = clamp(nx * 0.45 + ny * 0.55);
    let cr = 251*(1-t) + 216*t, cg = 94*(1-t) + 46*t, cb = 43*(1-t) + 20*t;
    const gl = clamp(1 - ny * 2.2) * 0.14;
    cr += (255 - cr)*gl; cg += (255 - cg)*gl; cb += (255 - cb)*gl;
    let dm = Infinity; for (const sg of segs) dm = Math.min(dm, distSeg(nx, ny, ...sg));
    const fa = clamp((0.044 + aa*0.6 - dm) / (aa*1.2));
    const idx = (y*s + x)*4;
    rgba[idx] = Math.round(cr*(1-fa) + 255*fa);
    rgba[idx+1] = Math.round(cg*(1-fa) + 255*fa);
    rgba[idx+2] = Math.round(cb*(1-fa) + 255*fa);
    rgba[idx+3] = Math.round(ba * 255);
  }
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(s,0); ihdr.writeUInt32BE(s,4); ihdr[8]=8; ihdr[9]=6;
  const raw = Buffer.alloc((s*4 + 1)*s);
  for (let y = 0; y < s; y++) { raw[y*(s*4+1)] = 0; rgba.copy(raw, y*(s*4+1)+1, y*s*4, (y+1)*s*4); }
  const png = Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]), chunk("IHDR", ihdr), chunk("IDAT", zlib.deflateSync(raw, {level:9})), chunk("IEND", Buffer.alloc(0))]);
  const outDir = path.join(process.argv[1], dir);
  fs.mkdirSync(outDir, { recursive: true });
  fs.writeFileSync(path.join(outDir, "ic_launcher.png"), png);
}
' "$ROOT/res"

echo "==> 4. Compiling & linking Android resources (aapt2)"
"$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res_compiled.zip"
"$BT/aapt2" link \
  -I "$PLATFORM_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  -o "$BUILD/unsigned-res.apk" \
  "$BUILD/res_compiled.zip"

echo "==> 5. Compiling Java sources against android-35"
JAVA_FILES=()
while IFS= read -r f; do JAVA_FILES+=("$f"); done < <(find "$ROOT/src" "$BUILD/gen" -name "*.java")
javac --release 11 -encoding UTF-8 -Xlint:deprecation -cp "$PLATFORM_JAR" -d "$BUILD/classes" "${JAVA_FILES[@]}"

echo "==> 6. Converting classes to DEX (d8 --release)"
CLASS_FILES=()
while IFS= read -r f; do CLASS_FILES+=("$f"); done < <(find "$BUILD/classes" -name "*.class")
"$BT/d8" --release --min-api 26 --lib "$PLATFORM_JAR" --output "$BUILD/dex" "${CLASS_FILES[@]}"

echo "==> 7. Assembling APK & zipaligning"
cp "$BUILD/unsigned-res.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q -u "$BUILD/unaligned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

echo "==> 8. Signing APK (apksigner v2 + v3)"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
    -dname "CN=Manga Translate Overlay,O=Local Build,C=IN" >/dev/null 2>&1
fi
OUT_APK="$DIST/manga-translate-overlay.apk"
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KEY_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"

echo "==> 9. Verifying APK signature & manifest metadata"
"$BT/apksigner" verify --print-certs "$OUT_APK" | head -n 6
"$BT/aapt2" dump badging "$OUT_APK" | grep -E '^(package:|sdkVersion:|targetSdkVersion:|uses-permission:|application-label:)'
ls -lh "$OUT_APK"
