#!/bin/bash
# 手工构建 LSPosed 模块（无 gradle / 无 Android Studio）
set -e

JDK=/home/user/tools/jdk-17.0.21.1+2
BT=/home/user/tools/bt34/android-14
AJ=/home/user/tools/plat34/android-34/android.jar
OUT=build

export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/pkg"

echo "[1/6] javac"
find src stubs -name "*.java" > "$OUT/sources.txt"
javac -nowarn -g:none -source 8 -target 8 -bootclasspath "$AJ" -d "$OUT/classes" @"$OUT/sources.txt" 2>&1 \
  | grep -v -e "bootstrap class path" -e "^Note:" -e "^1 个警告" -e "警告" || true

echo "[2/6] 剔除 Xposed API 桩类（运行时由框架提供）"
rm -rf "$OUT/classes/de"

echo "[3/6] d8"
find "$OUT/classes" -name "*.class" > "$OUT/classes.txt"
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$AJ" \
     --output "$OUT/dex" @"$OUT/classes.txt"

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
  keytool -genkeypair -keystore keystore.jks -alias s \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass sstuner123 -keypass sstuner123 \
    -dname "CN=Screen Encode, O=Screen Encode, C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks keystore.jks --ks-pass pass:sstuner123 \
    --key-pass pass:sstuner123 --out ScreenTool.apk build/aligned.apk
"$BT/apksigner" verify --print-certs ScreenTool.apk | head -4

ls -lh ScreenTool.apk
echo "DONE"
