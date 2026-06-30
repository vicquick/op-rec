#!/usr/bin/env bash
set -e
echo "=== [1/5] JDK 17 ==="
apt-get install -y -q openjdk-17-jdk-headless >/dev/null 2>&1 && echo "jdk17 ok" || echo "jdk17 apt FAIL"
ls -d /usr/lib/jvm/java-17-openjdk-amd64

echo "=== [2/5] Android cmdline-tools ==="
mkdir -p /opt/android-sdk/cmdline-tools
cd /tmp
curl -fsSL -o cmdtools.zip "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
rm -rf /tmp/cmdline-tools
unzip -q cmdtools.zip
rm -rf /opt/android-sdk/cmdline-tools/latest
mv cmdline-tools /opt/android-sdk/cmdline-tools/latest
echo "cmdline-tools ok"

export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH="$JAVA_HOME/bin:$PATH"
SDKM=/opt/android-sdk/cmdline-tools/latest/bin/sdkmanager

echo "=== [3/5] licenses ==="
yes | "$SDKM" --licenses >/dev/null 2>&1 && echo "licenses ok" || echo "licenses warn"

echo "=== [4/5] platform-35 + build-tools-35 + platform-tools ==="
"$SDKM" "platform-tools" "platforms;android-35" "build-tools;35.0.0" >/tmp/sdkm.log 2>&1 && echo "sdk pkgs ok" || { echo "sdk pkgs FAIL"; tail -8 /tmp/sdkm.log; }

echo "=== [5/5] Gradle 8.10.2 ==="
cd /opt
curl -fsSL -o gradle.zip "https://services.gradle.org/distributions/gradle-8.10.2-bin.zip"
rm -rf /opt/gradle-8.10.2
unzip -q gradle.zip
echo "gradle ok: $(/opt/gradle-8.10.2/bin/gradle --version 2>/dev/null | grep Gradle)"
echo "=== ALL DONE ==="
