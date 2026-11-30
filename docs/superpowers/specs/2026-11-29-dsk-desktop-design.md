# Otter Desktop (Ubuntu + Windows) — design

Status: owner-approved design, 2026-11-29. Desktop milestones **DSK1–DSK3**, separate from the phone's M-series.
Decisions D150–D158 (global numbering, reserved here; D147–D149 are M13). Desktop docs live in `otter-desktop/docs/`.

## Goal

A desktop Otter app for Ubuntu and Windows that uses its **own account** (for example «Al (ПК)»). To nodes and
contacts it is one more member with one device. There is no multi-device sync, and the phone protocol and node
behaviour stay as they are until DSK3, which adds only installer hosting.

Real multi-device (one account on phone and laptop) stays an idea and is **not** part of this work. It
would need per-device keys, per-device mailboxes and signed device records.

## Owner decisions (2026-11-28/29)

| # | Question | Choice |
|---|---|---|
| 1 | Scope of the first version | **Messaging core:** chats, groups, text, photos, files, news, settings, tray, notifications. No calls. Location received only (static map). |
| 2 | Where the code lives | **New repo `otter-desktop`** in a new folder next to `otter-android`. |
| 3 | Sharing with the phone | **Link the engine, own screens.** `otter-desktop` builds the shared engine modules from `../otter-android` (Gradle composite build). Screens are the desktop's own: copied from the phone where that fits, otherwise written fresh. |
| 4 | Versions | Desktop has its **own version line**, starting at 0.1.0. It does not follow the phone's. |
| 5 | Key protection | **OS key store + app lock.** DPAPI (Windows) or Secret Service / GNOME keyring (Ubuntu) wraps the database key. No start password. |
| 6 | Window layout | **Three panes:** chat list · conversation · right panel (profile, shared media, group members), which can be toggled. It collapses to two panes when the window is narrow. |
| 7 | Closing the window | **To the tray.** It stays connected and shows notifications. «Выйти» is in the tray menu. «Запускать при входе в систему» is off by default. |
| 8 | Distribution and updates | **From the nodes**, like the APK. Installers are `.deb` and `.msi`, signed by a desktop release key checked by the app. No Windows code-signing certificate for now (SmartScreen warns once). |
| 9 | Windows testing | **A Windows VM on the laptop**, used only for release checks. It never runs next to Gradle or an emulator. |

## What is shared (D150)

Measured on `otter-android` at M13 (Kotlin main sources):

| Part | ≈ lines | Shared how |
|---|---|---|
| `core:crypto`, `core:signal`, `core:network`, `core:proto` | 3,000 | Linked. Already plain JVM. |
| `core:database` (Room), `core:data` (engine: sync, mailbox, groups, files, backups, re-key) | 10,300 | Linked after the **DSK1 split**. |
| Screens (`core:ui`, `feature:*` except calls and location) | 8,900 | **Not linked.** The desktop has its own screens, copying code where it fits. |
| Phone only (`app`, `feature:calls`, map, Firebase, services) | 4,900 | Not used. |

Rule: anything that decides what goes on the wire, what is stored, or what is accepted from the network lives
only in the linked engine and is never copied. Copied UI code must not contain protocol logic.

### How the repos link (D151)

- `otter-desktop/settings.gradle.kts` uses `includeBuild("../otter-android")` and depends on the engine modules.
- Every desktop release records the exact `otter-android` commit it was built from, in its release log and in the
  app's «О программе» screen. A desktop release may only be built from an `otter-android` commit that is on `main`.
- Engine changes are always made, reviewed and tested in `otter-android`. Then a desktop change picks them up.

## DSK1 — engine split (otter-android only; next phone release with nothing new for users) (D152)

- No Kotlin Multiplatform. `core:database` and `core:data` keep their Android builds unchanged, but their sources are
  split: `src/main/kotlin` is shared and Android-free, and `src/android/kotlin` holds Android adapters, Hilt modules
  and the Android sides of the seams. New plain-JVM modules `core:database-jvm` and `core:data-jvm` compile the
  shared folder (plus their own `src/jvm/kotlin`) for desktop. The phone keeps its own compile, so its Room code
  generation and runtime are untouched, and the JVM build fails if shared code touches Android.
  `core:crypto`, `core:signal`, `core:network` and `core:proto` stay plain JVM and are used as they are.
- Transactions go through `OtterDatabase.tx { }`: Room's `withTransaction` on the phone (unchanged), and
  `useWriterConnection { immediateTransaction { } }` on desktop.
- Room allows blocking DAO functions only on Android. The one blocking DAO, `SignalKvDao` (libsignal store
  callbacks), therefore has two same-named versions: the phone's, unchanged, in `src/android/kotlin`, and a desktop
  one in `core:database-jvm` whose blocking calls wrap suspend queries.
- Platform seams: small interfaces in `src/main/kotlin`, with the Android implementations moved from today's code.

| Seam | Android (today's behaviour) | Desktop (DSK2) |
|---|---|---|
| `DbKeyWrapper` | Android Keystore | DPAPI · Secret Service |
| `EncryptedDriverFactory` | SQLCipher Android | see D154 |
| `Wake` | Firebase + 15-min saver check | connected while running |
| `JobScheduler` | WorkManager | in-process coroutine scheduler |
| `MediaIO` (files, pictures, EXIF) | Uri, MediaStore, Bitmap, ExifInterface | java.nio Path, Downloads folder, Skia/ImageIO |
| `Notifier` | NotificationManager | tray + OS notifications |
| `Clock`/`Platform` info | Build, Context | System properties |

- DI: shared classes keep plain `javax.inject` `@Inject` constructors. The phone keeps Hilt unchanged, and the
  desktop wires the same classes with plain Dagger.
- The phone's screens, `app` module and features are untouched except for imports and seam wiring.
- **Proof of "no change":**
  - all existing app tests and lint pass;
  - the M10–M13 emulator rows pass again;
  - the Room schema is unchanged (no migration);
  - an APK built from it upgrades 0.15.0 in place with data intact.
- Released to phones as the next phone version (0.16.0 if no phone milestone ships before it) with a one-line news
  («Внутренние улучшения») or no news, as the owner chooses at rollout. No Room schema change; the
  versionCode is the next free one.

## DSK2 — Otter Desktop 0.1.0 (new repo `otter-desktop`) (D153–D156)

### Platforms

Ubuntu 22.04+ (GNOME; tray via the AppIndicator extension Ubuntu ships) and Windows 10/11, **x86-64 only**.
Compose Multiplatform for Desktop with a bundled Java runtime. Russian and English, following the system language
with an override in settings, as on the phone.

### First task: encrypted database spike (D154)

This is a go/no-go before other DSK2 work. It is tried on Ubuntu and on the Windows VM, in this order:
1. A SQLCipher build for the JVM, plugged into Room's `SQLiteDriver` interface.
2. `sqlite-jdbc` with SQLCipher support (a community build), behind a small `SQLiteDriver` adapter.
3. Fallback if neither is sound: the standard bundled SQLite, with every sensitive column sealed by Tink using a
   key wrapped by `DbKeyWrapper`.

It passes when the database opens with the wrapped key, a wrong key fails cleanly, the file shows no plaintext
(`strings` check), and the engine test suite runs on it.

### Keys at rest (D153)

- On first run, a random 32-byte database key is generated and wrapped by the OS: DPAPI (`CryptProtectData`, current
  user) on Windows, or Secret Service (GNOME keyring, item labelled "Otter Desktop") on Ubuntu.
- Identity and Signal keys live in the encrypted database, as on the phone.
- **No key store available** (locked or missing Secret Service, e.g. a desktop without a keyring): the app asks the
  user to set a **start password** and derives the key from it (Argon2id). This is the only case with a password.
- App lock: the same PIN and idle timeout as the phone. Locking closes the conversation views, clears decrypted
  previews and deletes the temp folder (below).

### Main window

- Three panes:
  - **left:** search and chat list (pins, mute bell, unread, news chat);
  - **middle:** the conversation (bubbles, ticks, replies, photos, file bubbles with progress, the location card);
  - **right panel (toggle):** contact profile or group info, with the M13 tabs Фото / Файлы / Ссылки / Места and
    group members.
- Below ~900 px of width the right panel becomes an overlay. Below ~600 px the app shows one pane at a time.
- Input:
  - Enter sends, Shift+Enter adds a new line;
  - drag-and-drop files onto the conversation; Ctrl+V pastes an image;
  - the 📎 menu has Фото / Файл.
- Shortcuts: Ctrl+F search, Ctrl+K jump to a chat, Esc closes the panel or viewer, Ctrl+Q quits.

### Behaviour

- **Single instance:** a second launch brings the running window to the front.
- **Tray (D155):** closing the window hides it and the app stays connected. Tray menu: Открыть · Выйти. The icon
  shows an unread badge.
  - «Запускать при входе в систему» is off by default: an XDG autostart entry on Ubuntu, a per-user Run key on
    Windows.
  - With no tray available (Linux desktops without AppIndicator), closing quits.
- **Notifications:** OS notifications while the app runs. They follow the phone's privacy setting (sender and text,
  or «Новое сообщение» only) and per-chat mute (D146). Calls are not supported: an incoming call shows as a missed-call
  line, «Звонок — ответьте на телефоне» (the desktop account cannot answer).
- **No keep-alive problem:** the owner's no-keep-alive rule is about phones. The desktop holds one WSS connection
  only while it runs, with the phone's endpoint ranking and reconnect backoff.
- **Sign-up:** paste an invite link → name → register. The INSTALL record, prekeys and directory are the same as
  for a phone. Password backup to nodes works the same way, and restore works on desktop and phone alike.
- **Files (D156):**
  - Downloads are explicit, as on the phone (M13).
  - «Сохранить в Загрузки» writes to the OS Downloads folder (XDG `DOWNLOAD` dir, or the Windows Known Folder).
  - «Открыть» decrypts into a private temp folder: `~/.cache/otter-desktop/open` with mode 0700, or
    `%LOCALAPPDATA%\Otter\open` with a user-only ACL. It then opens the file with the system default app.
  - Temp files are deleted when the app locks or quits, and by a sweep at start and every 10 minutes for files
    older than 1 h.
  - Risky types ask first and name the sender: `.exe .msi .bat .cmd .ps1 .vbs .js .jar .lnk .scr .sh .deb .AppImage .run .desktop`.
  - Sending: up to 1 GB, the same parts and limits as M13. Photos are sent compressed by default, with «Без
    сжатия» available. EXIF is stripped by the shared `ExifStripper`.
- **Location:** received pins and live shares show as a static map drawn from the nodes' tiles (`tiles.get`). There
  is no MapLibre, and the desktop cannot share its own location.
- **News:** the news chat works as on the phone. Update offers arrive in DSK3.

### When things go wrong

- **No connection:** a header status line, reconnect with growing delays, and the outbox keeps messages until sent.
- **Disk full:** sending a file and downloading are refused with a message. The database stays consistent.
- **Crash or kill:** no loss. The database is transactional, the mailbox keeps unconfirmed messages, and partial
  file parts resume (M13).
- **Lost key store item** (e.g. the user reset the keyring): the database can't be opened. The app explains this and
  offers restore from the password backup.

### Testing

- The engine's tests run in `otter-android` (the phone build), plus a JVM-target run of the same tests from
  `otter-desktop`.
- Desktop unit tests for the seams (DPAPI and Secret Service behind fakes, temp-folder sweep, risky types, tray
  fallback).
- Compose desktop screenshot tests (Roborazzi desktop) of the main screens, light and dark.
- End to end on this laptop with throwaway loopback nodes, never the owner's servers: a phone emulator and the
  desktop app exchange text, a photo, a 300 MB file, a group message and news.
- A Windows VM (Microsoft evaluation image) for each release:
  - install, sign up, send and receive, tray, notification, autostart toggle, uninstall;
  - it runs alone (laptop load rules).
- Owner checks on the real laptop are listed as rows with "—".

## After DSK2: parity 0.2.0 (D159, D161, D162 on the desktop)

Otter Desktop 0.2.0 catches up with the phone 0.19.0 without engine changes (the engine already stores pins and
profile photos). The UI is the desktop's own Compose code mirroring the phone's pure logic and strings:

- **D159 photo editor:** in the photo sheet; the mouse drags the frame and handles, the wheel zooms 1–4×, Esc/Enter =
  «Отмена»/«Готово». `DesktopPhotoPrep` renders the edit from the full-resolution file. No «Сделать фото» (no camera).
- **D161 pinned messages:** right-click «Закрепить»/«Открепить» with the phone's dialogs, the strip under the header,
  «Закреплённые сообщения» (with «Открепить» per row) in the right panel, pin lines in the chat.
- **D162 profile photos:** in every person's avatar; Settings → Профиль «Выбрать фото» (file dialog → round 1:1 editor)
  and «Удалить фото»; a full-window viewer without save. Initials sized in dp (D160 rule 6).

Plan: `docs/superpowers/plans/2026-11-30-parity-pins-avatars-editor.md`; manual rows: `docs/parity-manual-test.md`.

## DSK3 — installers and updates (otter-desktop + small node change) (D157, D158)

- **Packages:** `.deb` (Ubuntu, installs to `/opt/otter-desktop`, with a menu entry) and `.msi` (Windows, per-user
  install, no admin needed), built with Compose's packaging (jpackage). About 120–150 MB each, with the Java
  runtime included.
- **Desktop release key (D157):** a new Ed25519 key, kept like `release.jks` and never in a repo. The update checker
  in the app pins the public key.
  - Each release has a signed manifest: version, file names, sha256, minimum OS.
  - The app installs only an installer whose sha256 is in a manifest signed by that key.
- **Nodes (D158):** serve `otter-desktop_<ver>.deb`, `.msi` and the signed manifest next to the APK, using the same
  directory rules (regular files only). A new RPC `desktop.latest` (members only) returns the manifest.
  This is the **only server change** in DSK1–DSK3, released as node 0.14.0.
- **`deploy/release-desktop.sh VERSION DEB MSI MANIFEST`:** copies the files to every node, then runs the news
  dialog with `dist/news/desktop-VERSION.md`. Claude builds the packages and the manifest; the owner signs the
  manifest with the desktop key (passphrase never in chat) and runs the script.
- **In the app:**
  - It checks at start and every 24 h.
  - It shows «Доступна версия X» with the news text and «Обновить».
  - It downloads, verifies the signature and the sha256, then opens the installer for the user to confirm.
- **First install:** the owner sends the file directly, or gives a node download link.
- Windows SmartScreen shows «Windows защитил ваш компьютер» once per version until a code-signing certificate is
  bought. This is documented for users in the news.

## Not in scope

- Calls on desktop, sharing location from desktop, multi-device (one account on two devices), macOS, Linux ARM,
  Flatpak/Snap/AppImage, a web version (rejected: a node-served page could be swapped to steal keys), Windows
  code-signing certificate (can be added later without other changes).

## Risks

1. **Encrypted SQLite on JVM:** the D154 spike decides it, with a Tink column-sealing fallback.
2. **DSK1 split touching the phone:** it ships alone as a phone release with the full proof list, before any desktop work.
3. **Decrypted temp files for «Открыть»:** they are short-lived, user-only and swept, and the residual risk is
   documented. «Сохранить» is the explicit way to keep a file.
4. **Secret Service variety on Linux:** tested on Ubuntu GNOME only. Other desktops fall back to the start password.
5. **Installer size and SmartScreen:** accepted.
6. **Laptop load:** Windows VM, emulator and Gradle never run at the same time.

## Order of work

DSK1 (phone release with the split, rollout and phone check) → DSK2 (desktop 0.1.0, installed by hand on the
owner's laptop) → DSK3 (node 0.14.0 + first signed desktop release through the nodes). Phone milestones (M14 …)
can run between them; DSK1 must merge into `otter-android` main before DSK2 starts.
