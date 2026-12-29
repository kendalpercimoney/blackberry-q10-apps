#!/bin/bash
# Downloads the Android build tools into gbc/tools and checks each one. macOS only.
set -euo pipefail
cd "$(dirname "$0")/gbc/tools"
get() { [ -f "$1" ] || curl -fsSL -o "$1" "$2"; echo "$3  $1" | shasum -a 256 -c -; }
G=https://dl.google.com/dl/android/maven2/com/android/tools
get aapt2.jar $G/build/aapt2/9.5.3-16666295/aapt2-9.5.3-16666295-osx.jar a43df4c45549e8a877a8d61b130ee255669eec8a36064f2fc8cd58206457f2a3
get r8.jar $G/r8/9.6.3/r8-9.6.3.jar 1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac
get apksig.jar $G/build/apksig/9.5.3/apksig-9.5.3.jar 7ae2e5980c77d853e3513074ee7c822bbdcdcde1668889d17faa7fe8bc8aa821
get android-all-18.jar https://repo1.maven.org/maven2/org/robolectric/android-all/4.3_r2-robolectric-r1/android-all-4.3_r2-robolectric-r1.jar c3ffdc8a561682b1ae89c94b1d074575f4ccae92c34a7d8c25b819e0828e3495
[ -x aapt2 ] || unzip -oq aapt2.jar aapt2; chmod +x aapt2
