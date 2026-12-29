#!/bin/bash
# Installs LocalSend Receive on the Q10 over USB (phone plugged in and unlocked).
set -e
cd "$(dirname "$0")"
export PATH="/opt/homebrew/opt/coreutils/libexec/gnubin:$PATH"
bash ../gbc/tools/phone/install-apk.sh --host bb10 --reinstall "$PWD/LocalSend-Receive.apk"
