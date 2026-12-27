#!/bin/bash
# 手工打包脚本（不用 Gradle）：aapt2 + javac + d8 + zipalign + apksigner
# 需要：JDK 17、Android SDK build-tools 34、platform android-34
# 用法：JAVA_HOME=... ANDROID_HOME=... ./build.sh
set -e
cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:?请设置 JAVA_HOME}"
ANDROID_HOME="${ANDROID_HOME:?请设置 ANDROID_HOME}"
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
export PATH="$JAVA_HOME/bin:$PATH"

rm -rf build && mkdir -p build/gen build/classes build/dex build/libs
# Shizuku 官方 API 库（libs/*.aar，来自 Maven Central dev.rikka.shizuku 13.1.5）
for aar in libs/shizuku-api.aar libs/shizuku-provider.aar libs/shizuku-aidl.aar libs/shizuku-shared.aar; do
  name=$(basename "$aar" .aar)
  unzip -oq "$aar" classes.jar -d "build/libs/$name"
done
SHIZUKU_JARS="build/libs/shizuku-api/classes.jar:build/libs/shizuku-provider/classes.jar:build/libs/shizuku-aidl/classes.jar:build/libs/shizuku-shared/classes.jar"

echo "[1/6] aapt2 compile resources"
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip

echo "[2/6] aapt2 link"
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java build/gen \
  build/res.zip

echo "[3/6] javac"
find app/src/main/java build/gen -name "*.java" > build/sources.txt
javac -source 8 -target 8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" -classpath "$SHIZUKU_JARS" \
  -d build/classes @build/sources.txt

echo "[4/6] d8"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 21 --output build/dex \
  $(find build/classes -name "*.class") \
  build/libs/shizuku-api/classes.jar build/libs/shizuku-provider/classes.jar \
  build/libs/shizuku-aidl/classes.jar build/libs/shizuku-shared/classes.jar

echo "[5/6] add dex + zipalign"
cd build/dex && zip -q ../unsigned.apk classes.dex && cd ../..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

echo "[6/6] sign"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=Android Debug,O=AppFreezer,C=CN"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out AppFreezer.apk build/aligned.apk

echo "完成: AppFreezer.apk"
ls -lh AppFreezer.apk
