# Apps for the BlackBerry Q10

Small Android apps that keep a BlackBerry Q10 useful, made for its square screen, its keyboard and Android 4.3.

| App | What it does |
| --- | --- |
| [GBC Player](gbc) | Plays Game Boy and Game Boy Color games with the keyboard |
| [LocalSend Receive](localsend) | Receives files and text from [LocalSend](https://localsend.org) on the same Wi-Fi |

| Playing | Choosing keys | Receiving files |
| --- | --- | --- |
| ![µCity in GBC Player](docs/gbc-ucity.png) | ![Key settings in GBC Player](docs/gbc-keys.png) | ![LocalSend Receive asking before a transfer](docs/localsend-question.png) |

*The settings and question screens were drawn by the apps on a Q10. The game picture (µCity, a free game) was made on a
computer at the size the phone uses.*

## Install

Get the `.apk` files from [Releases](../../releases). They were made for a Q10 running
[BlackBerry Afterlife](https://github.com/veerman/blackberry-afterlife) (rooted BB10 with Android 4.3). With that phone
reachable over SSH as `bb10`, `gbc/install_gbc.sh` and `localsend/install.sh` install them. Other setups are untested.

## Build

On a Mac with `brew install openjdk@17 zig`: run `./get-tools.sh` once, then `gbc/build.sh` and `localsend/build.sh`.

## Status

Early, but working on a real Q10: the keyboard, full-speed games and receiving files.

Not connected to BlackBerry, Nintendo or the LocalSend project. Only play games you have the right to use.
