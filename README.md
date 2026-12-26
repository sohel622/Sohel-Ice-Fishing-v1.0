# Sohel Ice Fishing v1.3

A single-player ice wheel game for Android — **free coins only, no real money, no internet, no permissions**.

- Package: `com.sohel.icefishing`
- Version: 1.3 (versionCode 4)
- minSdk 24, targetSdk 34, portrait, fullscreen, arm64-v8a
- APK: `dist/Sohel_Ice_Fishing_v1_3.apk` (built by the script below)

## What is in the box

| Path | What it is |
|---|---|
| `src/ice_core.h`, `src/ice_core.cpp` | C++17 game core: wheel layout, bets, undo, double, all-bonuses, badge, payouts, refill, save/load |
| `src/jni_bridge.cpp` | JNI bridge Java <-> C++ |
| `android/java/com/sohel/icefishing/MainActivity.java` | the whole UI: Android Canvas drawing, touch, sounds, SharedPreferences |
| `android/AndroidManifest.xml` | manifest — **no `<uses-permission>` at all** |
| `scripts/make_assets.py` | Pillow artwork generator (3 fish, ice cube, launcher icon) |
| `scripts/build_android.sh` | one-command APK build (no Gradle) |
| `scripts/test_core.sh` | desktop autotest for the C++ core |
| `tests/test_core.cpp` | the autotest itself (113 checks) |
| `assets/`, `res/` | generated PNG artwork (fish, ice cube, `card_*.png` card art) + `res/raw/voice_*.mp3` (Bengali presenter voice, Sarvam TTS) |
| `CMakeLists.txt` | builds `libicefishing.so` for arm64-v8a |
| `keystore/` | **private** signing keystore + `keystore.properties` — git-ignored, never commit |

## Rules of the game

The wheel has **54 segments**:

| Segment | Count | Bet | Pays (total, stake included) |
|---|---|---|---|
| white | 22 | WHITE 1:1 | 2x |
| light blue | 22 | LIGHT BLUE 1:1 | 2x |
| blue fish | 6 | BLUE FISH | 5x |
| orange fish | 3 | ORANGE FISH | 15x |
| red fish | 1 | RED FISH | 50x |

- You start with **10,000 free coins**. Coins are virtual: no deposit, no withdrawal, no payments, no ads.
- In about **35 % of rounds** one fish segment gets a random **x2 … x10 badge**. It is visible on the wheel
  during the betting phase; if the wheel stops on exactly that segment the fish payout is multiplied by it.
- Chips: 10 / 50 / 100 / 500. Tap a card to place the selected chip on it. Several bets can be placed in
  one round. **ALL BONUSES** splits the chip over the three fish (remainder to the blue fish: 10 -> 4/3/3).
- **UNDO** removes the last action (a bet, a DOUBLE or an ALL BONUSES — each is one action).
  **DOUBLE x2** doubles every current bet when the balance can cover the extra amount.
- **REFILL +10,000** is enabled only while the balance is below 100 coins.
- Round flow: 10 s betting countdown (ring, top right) -> **SPIN NOW** skips it -> ~5 s spin with a small
  settle -> result banner -> next round starts by itself. The last 14 results sit in the history strip.
- Balance, history, the current in-round bets and the sound setting are saved to SharedPreferences, so
  closing the app in the middle of betting loses nothing.

## What is new in 1.1

- **Splash screen**: on start the word **SOHEL** appears on an ice-blue screen for 2 seconds.
- **Layout redone to match the reference picture**: presenter box top-left, win-feed list, green countdown
  ring top-right, ice wheel with snowflake wedges and fish names written along the wedges,
  big "PLACE YOUR BETS" over the wheel, history dots, white / light-blue 1:1 buttons with the fish-tail
  icon, three fish cards with a BONUS strip, ALL BONUSES with a chip icon, circular bottom controls
  (spin, UNDO, chip, x2 DOUBLE, menu), Total Bet / Balance line.
- **Fish names**: LIL' BLUES (blue, 5x), BIG ORANGES (orange, 15x), HUGE REDS (red, 50x).
- **Presenter**: a small cartoon presenter in the top-left box whose mouth moves while a **Bengali voice**
  announces the round ("বাজি ধরুন", "চাকা ঘুরছে", "লিল ব্লুজ" ...). Voice clips are in `res/raw`.
- **Win feed**: decorative list of other players' coin wins (fake names, coin amounts - no ₹).
- **Menu** (bottom right): HOW TO PLAY, REFILL +10,000, RESET GAME.
- Chip button in the bottom centre cycles 10 -> 50 -> 100 -> 500.
- The red speaker dot at the left of the history row is the SOUND on/off button.

## Bonus round (1.3)

When the wheel stops on a fish wedge (LIL' BLUES / BIG ORANGES / HUGE REDS) the underwater bonus screen
opens: 15 fish swim around. Tap one — its prize is revealed (x2, x3, x4, x5, x8, x10, x15, x20, x30,
HELICOPTER x50, FIGHTER JET x100, ROBOT x250). The bonus coins are the bet on that fish times the prize.

## Build the APK

Needs: Android SDK with `platforms;android-34`, `build-tools;34.0.0`, `ndk;27.x`, `cmake;3.22.1`,
a JDK 17, python3 + Pillow.

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-17
./scripts/build_android.sh
```

The script generates the artwork, builds `libicefishing.so` with CMake + the NDK, compiles the Java with
`javac` + `d8`, links resources with `aapt2`, zipaligns and signs with `apksigner`.
First run creates `keystore/sohel_ice_fishing.jks` + `keystore/keystore.properties` (random password).
**Keep those two files safe and private** — the same keystore must be used for every future version so
the new APK installs over the old one. Raise `VERSION_CODE` in the script for each new delivery.

## Run the core tests

```bash
./scripts/test_core.sh        # prints e.g.  PASS 113/113
```

## Version history

| version | versionCode | notes |
|---|---|---|
| 1.0 | 1 | first build: 54-segment wheel, badge, undo/double/all-bonuses, refill, save/load, sounds |
| 1.1 | 2 | splash screen, picture-style layout, Bengali presenter voice, win feed, menu, fish names LIL' BLUES / BIG ORANGES / HUGE REDS |
| 1.2 | 3 | the three bet cards now use the supplied card artwork (LIL' BLUES / BIG ORANGES / HUGE REDS), BET amount drawn on the BONUS strip |
| 1.3 | 4 | underwater bonus round (tap a fish: x2..x250, helicopter / fighter jet / robot prizes), presenter chatter, wheel colours + leaf icons like the reference |
