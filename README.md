# Otter Desktop

The desktop client of the Otter family messenger, for Ubuntu and Windows (x86-64). It is a Compose Multiplatform
desktop app with its own Otter account: you sign it up with an invite link, just as you would a new phone. It is not a
mirror of your phone.
It uses the same engine as the phone app (messaging, Signal sessions, nodes, backups, files). The engine is built
from an `otter-android` checkout next to this one, through a Gradle composite build, and is never copied.

Design: `docs/superpowers/specs/2026-11-29-dsk-desktop-design.md`. Changes: `CHANGELOG.md`.

## Build

You need JDK 21 (Gradle's toolchain resolver downloads one if it is missing) and an `otter-android` checkout. Point
`otter.android.dir` at the checkout: in `gradle.properties` or with `-P`. The default is `../otter-android`, which
release builds must use (D151). Any other directory prints a warning.

```sh
./gradlew :app:createDistributable                                  # engine from ../otter-android
./gradlew :app:createDistributable -Potter.android.dir=../otter-android-dsk2   # a development engine branch
./gradlew :app:test                                                 # unit, UI and screenshot tests
```

`createDistributable` builds a self-contained app image with its own Java runtime in
`app/build/compose/binaries/main/app/otter-desktop/`. The image is about 380 MB: the runtime is 87 MB, and the
libsignal jar alone is 162 MB because it carries every platform's native library, test builds included. DSK3
trims it. Installers (`.deb`, `.msi`) and in-app updates come in DSK3.

The screenshot baselines are in `app/src/test/screenshots/`. To record them again after an intended UI change, run:
`./gradlew :app:test --tests '*ScreenshotsTest' -Dotter.recordScreenshots=true`.

## Run

```sh
app/build/compose/binaries/main/app/otter-desktop/bin/otter-desktop       # Linux
app\build\compose\binaries\main\app\otter-desktop\otter-desktop.exe       # Windows
./gradlew :app:run                                                        # from the sources
```

Only one copy runs at a time per data folder: a second launch brings the open window to the front.

The debugging options below are JVM system properties. The app image's launcher ignores `JDK_JAVA_OPTIONS`
(only the `java` command reads it), so pass them through `JAVA_TOOL_OPTIONS`, which the JVM itself reads (it prints
"Picked up JAVA_TOOL_OPTIONS"). For example:
`JAVA_TOOL_OPTIONS="-Dotter.dataDir=/tmp/otter-a -Dotter.keyStore=none" bin/otter-desktop`. With `:app:run`, pass them
as `-P` properties instead:

| Option | Meaning |
|---|---|
| `-Dotter.dataDir=/path` | Keep everything, the cache included, under this folder (a second, throwaway account) |
| `-Dotter.keyStore=none` | Do not use the OS key store: the app asks for a start password |
| `-Dotter.allowPlaintext=true` | Allow `ws://` node addresses (loopback test nodes only) |
| `OTTER_ALLOW_PLAINTEXT=1` (environment variable) | The same as `-Dotter.allowPlaintext=true`: enables `ws://`; for development and loopback only, off by default |
| `-Dotter.lockTimeoutMs=5000` | Lock after 5 s away (smoke tests only) |
| `-Dotter.downloadsDir=/path` | «Save to Downloads» writes here |

## Where the data lives

| | Linux | Windows |
|---|---|---|
| Account, database, keys | `${XDG_DATA_HOME:-~/.local/share}/otter-desktop/` (`files`, `no_backup`, `keys`) | `%LOCALAPPDATA%\Otter\` |
| Cache (disposable) | `${XDG_CACHE_HOME:-~/.cache}/otter-desktop/cache` | `%LOCALAPPDATA%\Otter\cache` |
| Files opened with «Open» | `~/.cache/otter-desktop/open` (0700, swept) | `%LOCALAPPDATA%\Otter\open` |
| Window and language settings | `ui.properties` in the data folder (`0600`) | `ui.properties` in the data folder |

On Linux the app's folders are owner-only (`0700`). Deleting the data folder removes the account from this computer.
The account itself stays in your network.

## Key protection

- The database is encrypted with SQLite3MultipleCiphers. Its random key, and the recovery seed, are wrapped by a
  key-encryption key that is never written to disk in the clear.
- **Ubuntu:** the key-encryption key is kept in the Secret Service (GNOME keyring), in an item named
  «Otter Desktop (…)». Each data folder has its own item.
- **Windows:** the key-encryption key is sealed with DPAPI for the current user.
- **Start password:** used when there is no key store (a desktop without a keyring, or `-Dotter.keyStore=none`).
  The app asks you to set a start password on first run and asks for it at every start. The key is derived with
  Argon2id. Nobody can recover a forgotten start password. Restore the account from your password backup instead.
- If the keyring item is lost (for example, the keyring was reset), the database cannot be opened. The app says so
  and offers to restore from the password backup.
- **App lock:** the same PIN and idle timeout as on the phone (Settings → App lock; Ctrl+L locks).

## Troubleshooting

- **No tray icon on Ubuntu:** the tray needs the «Ubuntu AppIndicators» GNOME extension
  (`gnome-extensions enable ubuntu-appindicators@ubuntu.com`, or the Extensions app). Without a tray, closing the
  window quits the app instead of hiding it.
- **No notifications:** on Linux they go through `org.freedesktop.Notifications` (D-Bus, `gdbus`). Check that the
  desktop's notification service runs and that Do Not Disturb is off. If the service is missing, the app falls back
  to tray balloons. Mute and the privacy setting (sender and text, or «New message» only) apply as on the phone.
- **"The key store did not answer" at start:** unlock the GNOME keyring (log in again, or open «Passwords and Keys»)
  and press Retry.
- **The start password screen appears on Ubuntu:** the Secret Service was not available when the account was created,
  so this account uses a start password. That stays so for this data folder.
- **Nodes unreachable:** the header shows the connection status. Messages wait in the outbox and are sent
  automatically.
- **Logs:** start the app from a terminal to see them (standard error).
