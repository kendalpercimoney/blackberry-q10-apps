#!/bin/bash
# Runs the app's own Java code on this Mac: Android 4.3 classes (Robolectric) + the real engine.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; J=$JAVA_HOME/bin; O=build/apptest; R=tools/robolectric
rm -rf $O; mkdir -p $O/cls $O/com/android/tools
clang -dynamiclib -w -o $O/asound.dylib test/fake_asound.c
clang -O2 -DASOUND="\"$O/asound.dylib\"" -DGB_QUIET -DIRAM_ATTR= -w -fwrapv -fno-strict-aliasing -I$JAVA_HOME/include -I$JAVA_HOME/include/darwin -dynamiclib -o $O/libgbccore.dylib jni/*.c engine/*.c
printf 'android_merged_manifest=%s\nandroid_merged_assets=%s\nandroid_resource_apk=%s\nandroid_custom_package=com.q10.gbc\n' "$PWD/app/AndroidManifest.xml" "$PWD/app/assets" "$PWD/build/base.apk" > $O/com/android/tools/test_config.properties
CP="$(ls $R/*.jar | tr '\n' ':')"
$J/javac -nowarn -Xlint:-options -d $O/cls -cp "tools/android-all-18.jar:$CP" $(find app/src build/gen test/app -name '*.java')
$J/java -Djava.library.path=$O -Drobolectric.offline=true -Drobolectric.dependency.dir="$PWD/$R/sdk" -Drobolectric.logging=stdout \
  --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED --add-opens java.base/java.net=ALL-UNNAMED \
  -cp "$O/cls:$O:${CP}$R/ref/android-all-33.jar" org.junit.runner.JUnitCore com.q10.gbc.AppTest 2>&1 | grep -vE 'LifecycleMonitor: |^\s+at (org|java|jdk|sun)' | sed 's/D.LifecycleMonitor.*//'
