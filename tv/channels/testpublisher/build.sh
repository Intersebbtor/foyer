#!/bin/bash
# Builds the tiny test publisher APK (package dev.foyer.testpub) without Gradle. Output: $OUT (default /tmp/foyer-testpub.apk)
set -e
cd "$(dirname "$0")"
BT=${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/35.0.0
PL=${ANDROID_HOME:-$HOME/Library/Android/sdk}/platforms/android-35/android.jar
OUT=${OUT:-/tmp/foyer-testpub.apk}
W=$(mktemp -d)
mkdir -p $W/cls
javac -source 8 -target 8 -cp $PL -d $W/cls src/dev/foyer/testpub/*.java 2>&1 | grep -v warning || true
$BT/d8 --lib $PL --output $W $(find $W/cls -name '*.class')
$BT/aapt2 link -o $W/base.apk --manifest AndroidManifest.xml -I $PL
(cd $W && zip -q base.apk classes.dex)
$BT/zipalign -f 4 $W/base.apk $W/aligned.apk
[ -f $HOME/.android/debug.keystore ] || keytool -genkeypair -keystore $HOME/.android/debug.keystore -storepass android -keypass android -alias androiddebugkey -dname "CN=Android Debug" -keyalg RSA -validity 10000
$BT/apksigner sign --ks $HOME/.android/debug.keystore --ks-pass pass:android --key-pass pass:android --out $OUT $W/aligned.apk
echo $OUT
