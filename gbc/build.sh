#!/bin/bash
# Builds GBC Player for the BlackBerry Q10 (Android 4.3, 32-bit ARM).
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; J=$JAVA_HOME/bin
API=tools/android-all-18.jar; O=build; rm -rf $O/cls $O/dex $O/gen $O/stub; mkdir -p $O/cls $O/dex $O/gen $O/stub $O/lib/armeabi-v7a
# Engine: linked against name-only stand-ins; the phone supplies the real libraries.
FN="malloc calloc free memcpy memmove memset memcmp strlen strncmp fopen fclose fread fwrite fseek ftell feof remove rename abort lrand48 __cxa_finalize"
for f in $FN; do echo "void $f(void){}"; done > $O/stub/c.c
H=/opt/homebrew/opt/zig/lib/zig/libc
INC="-isystem $H/include/arm-linux-musl -isystem $H/include/generic-musl -isystem $H/musl/include"
Z="zig cc -target arm-linux-musleabi -mcpu=cortex_a9"
$Z -w -fno-builtin -nostdlib -shared -Wl,-soname,libc.so -o $O/stub/libc.so $O/stub/c.c
echo 'void dlopen(void){} void dlsym(void){}' > $O/stub/dl.c; $Z -w -fno-builtin -nostdlib -shared -Wl,-soname,libdl.so -o $O/stub/libdl.so $O/stub/dl.c
$Z -O2 -fPIC -fvisibility=hidden -fwrapv -fno-strict-aliasing -fno-stack-protector -fno-sanitize=all -w -DGB_QUIET -DIRAM_ATTR= $INC \
  -I$JAVA_HOME/include -I$JAVA_HOME/include/darwin -nostdlib -shared -Wl,-soname,libgbccore.so -Wl,--hash-style=both -Wl,-z,defs -Wl,-z,norelro -Wl,-z,max-page-size=4096 -s \
  -o $O/lib/armeabi-v7a/libgbccore.so jni/*.c engine/*.c $O/stub/libc.so $O/stub/libdl.so -lcompiler_rt
tools/aapt2 compile --dir app/res -o $O/res.zip
tools/aapt2 link -I $API --manifest app/AndroidManifest.xml -A app/assets --java $O/gen -o $O/base.apk $O/res.zip
$J/javac -nowarn -Xlint:-options --release 8 -cp $API -d $O/cls $(find app/src $O/gen -name '*.java')
$J/java -cp tools/r8.jar com.android.tools.r8.D8 --release --min-api 18 --lib $JAVA_HOME --lib $API --output $O/dex $(find $O/cls -name '*.class')
cp $O/base.apk $O/unsigned.apk
(cd $O/dex && zip -q ../unsigned.apk classes.dex); (cd $O && zip -q unsigned.apk lib/armeabi-v7a/libgbccore.so)
[ -f tools/q10.p12 ] || $J/keytool -genkeypair -keystore tools/q10.p12 -storetype PKCS12 -storepass q10apps -alias q10 -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Q10 Apps" 2>/dev/null
$J/java -cp tools/apksig.jar tools/Sign.java $O/unsigned.apk GBC-Player.apk tools/q10.p12
ls -la GBC-Player.apk
