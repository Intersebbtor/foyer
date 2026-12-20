#!/bin/bash
# Builds the spike probe APK. Usage: ./build.sh <out.apk> [permission ...]  (full permission names)
set -e
cd "$(dirname "$0")"
OUT=$1; shift
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
BT=$SDK/build-tools/35.0.0; PL=$SDK/platforms/android-35/android.jar
W=$(mktemp -d)
P=""; for p in "$@"; do P="$P<uses-permission android:name=\"$p\" />"; done
sed "s#<!--PERMS-->#$P#" AndroidManifest.xml > $W/AndroidManifest.xml
mkdir -p $W/cls
javac -source 8 -target 8 -cp $PL -d $W/cls src/dev/foyer/testprobe/*.java 2>&1 | grep -v warning || true
$BT/d8 --lib $PL --output $W $(find $W/cls -name '*.class')
$BT/aapt2 link -o $W/base.apk --manifest $W/AndroidManifest.xml -I $PL
(cd $W && zip -q base.apk classes.dex)
$BT/zipalign -f 4 $W/base.apk $W/aligned.apk
$BT/apksigner sign --ks $HOME/.android/debug.keystore --ks-pass pass:android --key-pass pass:android --out $OUT $W/aligned.apk
