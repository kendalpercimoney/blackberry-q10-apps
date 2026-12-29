# Apps for the BlackBerry Q10

Small Android apps that keep a BlackBerry Q10 useful, made for its square screen, its keyboard and Android 4.3.

| App | What it does |
| --- | --- |
| [GBC Player](gbc) | Plays Game Boy and Game Boy Color games with the keyboard |
| [LocalSend Receive](localsend) | Receives files and text from [LocalSend](https://localsend.org) on the same Wi-Fi |

| | |
| --- | --- |
| ![µCity](docs/gbc-ucity.png) | ![Libbet and the Magic Floor](docs/gbc-libbet.png) |

*GBC Player's output for two free games, µCity and Libbet and the Magic Floor, rendered on a computer.*

## Install

Get the `.apk` files from [Releases](../../releases). They were made for a Q10 running
[BlackBerry Afterlife](https://github.com/veerman/blackberry-afterlife) (rooted BB10 with Android 4.3). With that phone
reachable over SSH as `bb10`, `gbc/install_gbc.sh` and `localsend/install.sh` install them. Other setups are untested.

## Build

On a Mac with `brew install openjdk@17 zig`: run `./get-tools.sh` once, then `gbc/build.sh` and `localsend/build.sh`.

## Status

Early. The game buttons did not work in GBC Player 1.1 on the phone. Version 1.2 has a fix that is not yet confirmed on the
real keyboard.

Not connected to BlackBerry, Nintendo or the LocalSend project. Only play games you have the right to use.
