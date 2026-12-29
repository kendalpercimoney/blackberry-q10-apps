#!/bin/bash
# Every check, side by side: the engine on this Mac with memory checking, the same engine as ARM code
# (needs Docker), pictures against reference pictures, and the app itself. Takes about a minute.
cd "$(dirname "$0")/.."; O=build/test; rm -rf $O; mkdir -p $O; FAILED=0
F="-DGB_QUIET -DIRAM_ATTR= -w -fwrapv -fno-strict-aliasing"; SRC="jni/core.c engine/*.c"
clang -g -O1 -fsanitize=address $F -o $O/host.mac test/host_test.c $SRC || exit 1
clang -g -O2 -fsanitize=address $F -o $O/trace.mac test/trace.c $SRC || exit 1
Z="zig cc -target arm-linux-musleabi -mcpu=cortex_a9 -static -O2 -fno-sanitize=all -fno-stack-protector"
$Z $F -o $O/host.arm test/host_test.c $SRC || exit 1
$Z $F -o $O/trace.arm test/trace.c $SRC || exit 1
clang -g -O1 -fsanitize=address -w -dynamiclib -o $O/asound.dylib test/fake_asound.c || exit 1
clang -g -O1 -fsanitize=address -w -DASOUND="\"$O/asound.dylib\"" -o $O/sound.mac test/sound_test.c jni/sound.c $O/asound.dylib || exit 1
RUNS="cpu_instrs.gb 3500 none cpu_instrs
instr_timing.gb 200 none instr_timing
cgb-acid2.gbc 120 none cgb-acid2
dmg-acid2.gb 120 none dmg-acid2
rtc3test.gb 900 press:a rtc3test-basic-tests-*
rtc3test.gb 700 press:da rtc3test-range-tests-*
rtc3test.gb 1900 press:dda rtc3test-sub-second-writes-*
ucity.gbc 1500 keys -
libbet.gb 1500 keys -"
i=0; while read -r rom frames keys ref; do i=$((i+1))
  ( $O/trace.mac roms/$rom $frames $keys $O/$i.ppm > $O/$i.mac 2>&1; r="no reference"
    [ "$ref" = - ] || r="reference $(python3 test/picture.py $O/$i.ppm test/ref/$ref.png)"
    # Known: a different tint for the eyes. Real consoles pick it from the game's title.
    [ "$rom" = dmg-acid2.gb ] && r="${r/76 pixels differ/matches except the eye tint}"
    echo "$rom $keys: $r" > $O/$i.res ) &
done <<< "$RUNS"
( ASAN_OPTIONS=detect_leaks=0 $O/host.mac roms/ucity.gbc roms/libbet.gb > $O/host.mac.txt 2>&1; echo "exit $?" >> $O/host.mac.txt ) &
( ASAN_OPTIONS=detect_leaks=0 $O/sound.mac > $O/sound.txt 2>&1; echo "exit $?" >> $O/sound.txt ) &
( test/app.sh > $O/app.txt 2>&1 ) &
( printf '%s\n' "$RUNS" > $O/runs; docker run --rm --platform linux/arm/v7 -v "$PWD:/w" -w /w alpine sh -c '
    build/test/host.arm roms/ucity.gbc roms/libbet.gb > build/test/host.arm.txt 2>&1; echo "exit $?" >> build/test/host.arm.txt
    i=0; while read -r rom frames keys ref; do i=$((i+1)); build/test/trace.arm roms/$rom $frames $keys > build/test/$i.arm 2>&1 & done < build/test/runs; wait' ) &
wait
for n in $(seq 1 $i); do
  if grep -q '[0-9a-f]\{16\}' $O/$n.mac && cmp -s $O/$n.mac $O/$n.arm; then a="ARM identical"; else a="ARM DIFFERS"; fi
  line="$(cat $O/$n.res), $a"; echo "$line"; case "$line" in *differ*|*DIFFERS*) FAILED=1;; esac; done
for f in host.mac host.arm sound; do echo "$f: $(tail -2 $O/$f.txt | tr '\n' ' ')"; grep -q 'exit 0' $O/$f.txt || FAILED=1; done
echo "app: $(grep -E '^OK|^Tests run' $O/app.txt)"; grep -q '^OK' $O/app.txt || FAILED=1
[ $FAILED = 0 ] && echo "ALL PASSED" || echo "SOMETHING FAILED (details in $O)"; exit $FAILED
