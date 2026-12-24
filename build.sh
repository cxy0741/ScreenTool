#!/usr/bin/env bash
# 无 Gradle 构建 LSPosed 模块：aapt2 + javac + d8 + zipalign + apksigner
#
#   export ANDROID_SDK=/path/to/android-sdk   # 需 build-tools;34.0.0 与 platforms;android-34
#   export JAVA_HOME=/path/to/jdk17
#   bash build.sh
#
set -e

: "${ANDROID_SDK:?请先 export ANDROID_SDK=/path/to/android-sdk}"
BT="${BUILD_TOOLS:-$ANDROID_SDK/build-tools/34.0.0}"
AJ="${PLATFORM_JAR:-$ANDROID_SDK/platforms/android-34/android.jar}"

if [ -n "$JAVA_HOME" ]; then
  JAVAC="$JAVA_HOME/bin/javac"
  JAVA="$JAVA_HOME/bin/java"
else
  JAVAC=javac
  JAVA=java
fi

OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/pkg"

echo "[1/6] javac"
find src stubs -name "*.java" > "$OUT/sources.txt"
"$JAVAC" -nowarn -g:none -source 8 -target 8 -bootclasspath "$AJ" \
  -d "$OUT/classes" @"$OUT/sources.txt" 2>&1 \
  | grep -v -e "bootstrap class path" -e "warning" -e "^Note:" -e "警告" || true

echo "[2/6] 剔除 Xposed API 桩类"
rm -rf "$OUT/classes/de"

echo "[3/6] d8"
find "$OUT/classes" -name "*.class" > "$OUT/classes.txt"
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 29 \
  --lib "$AJ" --output "$OUT/dex" @"$OUT/classes.txt"

echo "[4/6] aapt2 link"
RES=""
if [ -d res ]; then
  "$BT/aapt2" compile --dir res -o "$OUT/res.zip"
  RES="$OUT/res.zip"
fi
"$BT/aapt2" link -o "$OUT/pkg/base.apk" -I "$AJ" \
  --manifest AndroidManifest.xml -A assets $RES \
  --min-sdk-version 29 --target-sdk-version 34

echo "[5/6] 打包 + 对齐"
cd "$OUT"
cp pkg/base.apk unsigned.apk
zip -q -j unsigned.apk dex/classes.dex
"$BT/zipalign" -f 4 unsigned.apk aligned.apk
cd ..

echo "[6/6] 签名"
if [ ! -f keystore.jks ]; then
  echo "    生成临时签名（请换成你自己的）"
  keytool -genkeypair -keystore keystore.jks -alias s \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass sstuner123 -keypass sstuner123 \
    -dname "CN=Screen Encode, O=Screen Encode, C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks keystore.jks --ks-pass pass:sstuner123 \
  --key-pass pass:sstuner123 --out ScreenTool.apk build/aligned.apk

ls -lh ScreenTool.apk
echo "DONE"
