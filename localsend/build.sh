#!/bin/bash
# Builds LocalSend Receive for the BlackBerry Q10 (Android 4.3). Uses the tools and signing key of ../gbc.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; J=$JAVA_HOME/bin; T=../gbc/tools; API=$T/android-all-18.jar; O=build
rm -rf $O/cls $O/dex $O/gen; mkdir -p $O/cls $O/dex $O/gen
$T/aapt2 compile --dir app/res -o $O/res.zip
$T/aapt2 link -I $API --manifest app/AndroidManifest.xml --java $O/gen -o $O/base.apk $O/res.zip
$J/javac -nowarn -Xlint:-options --release 8 -cp $API -d $O/cls $(find app/src $O/gen -name '*.java')
$J/java -cp $T/r8.jar com.android.tools.r8.D8 --release --min-api 18 --lib $JAVA_HOME --lib $API --output $O/dex $(find $O/cls -name '*.class') 2>&1 | grep -v 'java.lang' || true
cp $O/base.apk $O/unsigned.apk; (cd $O/dex && zip -q ../unsigned.apk classes.dex)
[ -f $T/q10.p12 ] || $J/keytool -genkeypair -keystore $T/q10.p12 -storetype PKCS12 -storepass q10apps -alias q10 -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Q10 Apps"
$J/java -cp $T/apksig.jar $T/Sign.java $O/unsigned.apk LocalSend-Receive.apk $T/q10.p12 2>&1 | grep -v Note
ls -la LocalSend-Receive.apk
