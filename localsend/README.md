# LocalSend Receive for the BlackBerry Q10

Receives files, folders and text from any LocalSend app on the same Wi-Fi. Receiving only.

![The question before a transfer](../docs/localsend-question.png)

- `./build.sh` builds `LocalSend-Receive.apk`. It uses the tools and signing key in `../gbc/tools`, so run `../get-tools.sh` once first.
- `./install.sh` installs it over USB with the phone unlocked.
- `test/run.sh` tests the receiving side on the Mac.

Files go to Downloads; a single `.gb` or `.gbc` file goes to `GBC/roms` for GBC Player. Nothing is ever overwritten.

## How it works
- `Server`: LocalSend protocol v2 on port 53317. A file is written under a hidden name and only appears once it is complete.
- `Discovery`: announces the phone and answers others (UDP multicast 224.0.0.167). The network interface is named explicitly, because joining fails on this phone when it has no default route.
- `ReceiveService` keeps both running in the background; `Hub` holds what `MainActivity` shows.

## Limits
- The phone can be out of reach on Wi-Fi while it sleeps. Wake it if a sender can't find it.
- Transfers use plain HTTP, which LocalSend supports. They are not encrypted: use a trusted Wi-Fi.
- Anyone on the Wi-Fi can offer files; they are only received after Accept, unless "Accept: always" is on.
- Guest Wi-Fi networks often block devices from seeing each other.
