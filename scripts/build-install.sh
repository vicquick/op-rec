#!/usr/bin/env bash
# Build OP-Rec debug APK on the build server and install to the phone over the network.
set -e
cd /path/to/op-rec
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/opt/android-sdk
/opt/gradle-8.10.2/bin/gradle :app:assembleDebug --console=plain "$@"
adb connect PHONE_ADDRESS:5555 >/dev/null 2>&1 || true
adb -s PHONE_ADDRESS:5555 install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s PHONE_ADDRESS:5555 shell monkey -p com.oprec -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
echo "INSTALLED+LAUNCHED"
