#!/bin/bash
# Tests the receiving side on the Mac.
set -euo pipefail
cd "$(dirname "$0")/.."
J=/opt/homebrew/opt/openjdk@17/bin; API=../gbc/tools/android-all-18.jar; S=app/src/com/q10/receive
rm -rf build/test; mkdir -p build/test
$J/javac -nowarn -cp $API -d build/test $S/Server.java $S/Session.java $S/Files.java test/ServerTest.java 2>&1 | grep -v '^Note' || true
$J/java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -Xmx1g -cp build/test:$API com.q10.receive.ServerTest "$(ipconfig getifaddr en0 || true)"
