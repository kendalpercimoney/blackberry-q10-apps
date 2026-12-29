# GBC Player for the BlackBerry Q10

Game Boy and Game Boy Color emulator for the Q10's Android 4.3 runtime.

![The game list on the phone](../docs/gbc-list.png)

- Build: run `../get-tools.sh` once, then `./build.sh` (needs a Mac with Homebrew `openjdk@17` and `zig`). Makes `GBC-Player.apk`.
- Test: `test/all.sh`, about half a minute (also needs Docker, and the files under "Not included"). Runs the engine on the Mac and as ARM code, compares
  pictures with references from real hardware, and runs the app's own code on Android 4.3 classes.
- Install: `./install_gbc.sh` with the phone plugged in and unlocked
- Games: put `.gb`, `.gbc` or `.zip` files in `GBC/roms`. Saves go in `GBC/saves`, save states in `GBC/states`.
  Saves use the common `.sav` layout, clock included, so they can be swapped with other emulators.
- Default keys: W A S D move, L = A, K = B, Enter = Start, Space = Select, hold T = fast forward, M = menu.
  Tapping the screen also opens the menu.
- Change keys under Menu, Keys. Every button has a main key and can have a backup key; both work at any time.

  ![Main and backup key for the A button](../docs/gbc-key.png)
- The picture fills the screen and is drawn pixel for pixel at the phone's real 720 x 720, without smoothing. The menu
  also offers the original shape, and a smaller size where every game pixel is equally large.
- Original Game Boy games are shown in black and white. The menu also offers the green of the first Game Boy, and the
  colours a Game Boy Color would add.
- If keys don't respond, create an empty file `GBC/keylog`, open a game and press them: each key event is then written to
  the Android log under `GBCKeys`.

## Code

| Where | What |
| --- | --- |
| `app/src` `LibraryActivity`, `Roms` | game list, finding and reading games |
| `app/src` `GameActivity`, `Keys`, `Pad`, `ScreenView` | game screen and menu; key choices; held buttons; drawing |
| `app/src` `Emulator` | the game's thread: speed, sound, saving |
| `jni/core.c`, `jni/jni.c` | saves, states and clock around the engine; Java bindings |
| `engine/` | gnuboy. `engine/q10.patch` holds every change made here (marked "Q10" in the code) |

## Not included

- Commercial games.
- The test programs (`roms/`) and reference pictures (`test/ref/`). `test/all.sh` lists the names it expects. They come
  from [c-sp/game-boy-test-roms](https://github.com/c-sp/game-boy-test-roms) and
  [pinobatch/libbet](https://github.com/pinobatch/libbet). `test/app.sh` also needs Robolectric 4.10.3 and its
  dependencies in `tools/robolectric/`.
- The signing key. `build.sh` makes a new one, and an app signed with a different key can't update an installed one, so
  uninstall the old app first.

## Credits and licences

GBC Player is under the GPL v2, see [LICENSE](LICENSE), because its engine is: gnuboy, as maintained in
[ducalex/retro-go](https://github.com/ducalex/retro-go). The bundled game is
[µCity](https://github.com/AntonioND/ucity) by Antonio Niño Díaz, GPL v3 or later.
`tools/phone/install-apk.sh` comes from veerman/blackberry-afterlife, under the MIT licence next to it.
