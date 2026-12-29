#!/bin/bash
# Installs GBC Player on the Q10 over USB (phone plugged in and unlocked).
set -e
cd "$(dirname "$0")"
export PATH="/opt/homebrew/opt/coreutils/libexec/gnubin:$PATH"
bash tools/phone/install-apk.sh --host bb10 --reinstall "$PWD/GBC-Player.apk"
