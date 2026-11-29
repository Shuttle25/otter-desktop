# DSK2 — Otter Desktop 0.1.0 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers-extended-cc:subagent-driven-development (recommended) or superpowers-extended-cc:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A desktop Otter app (Ubuntu now; Windows code paths behind tests, VM check later) with its own account:
sign-up/restore, chats, groups, text, photos, files, news, settings, tray and notifications, on the phone's engine.

**Architecture:** New Gradle build in `otter-desktop` with one Compose Multiplatform desktop module `app`. It links
the engine with `includeBuild` of `otter-android` (`:core:data-jvm`, `:core:database-jvm` and the plain-JVM core
modules). The desktop supplies its own implementations of the engine seams (DSK1), an encrypted database driver, OS
key protection, a plain Dagger graph, and its own screens. Engine changes are made in `otter-android` (branch
`dsk2-engine`) and must reach `otter-android` main before a desktop release (D151).

**Tech Stack:**
- Kotlin 2.2.21 (same as `otter-android`), Gradle 8.14.3, KSP 2.3.0, JDK 21 (Gradle toolchain)
- Compose Multiplatform 1.9.3 (desktop), Material 3, Compose resources for ru/en strings
- Room 2.8.3 JVM (from `core:database-jvm`) on `io.github.willena:sqlite-jdbc` 3.53.x (SQLite3MultipleCiphers,
  SQLCipher v4 scheme) behind a small `androidx.sqlite.SQLiteDriver` adapter
- Dagger 2.57.2 (plain, KSP), JNA 5.x (libsecret on Linux, DPAPI on Windows), BouncyCastle Argon2id
- TwelveMonkeys ImageIO (WebP read), metadata-extractor (orientation)
- JUnit 4, Compose desktop UI tests, kotlinx-coroutines-test

**Spec:** `otter-desktop/docs/superpowers/specs/2026-11-29-dsk-desktop-design.md`, DSK2 (D153–D156).

---

## Ground rules for every task

- **Repos and paths:**
  - desktop: `~/Documents/Projects/OttterMSG/otter-desktop`, branch `dsk2` (local repo, no remote);
  - engine changes: `~/Documents/Projects/OttterMSG/otter-android-dsk2`, a worktree of `otter-android` on
    branch `dsk2-engine` (copy `local.properties` from `otter-android` into it first);
  - the desktop build links the engine through Gradle property `otter.android.dir` (default `../otter-android`).
    During DSK2 set `otter.android.dir=../otter-android-dsk2` in `otter-desktop/gradle.properties`
    (**reset it to `../otter-android` before the release build**, after `dsk2-engine` is merged to main).
- **Shell:** `source /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/oc.sh`
  gives `oc` (commit with UTC 12:00:SS dates) and `$G` (`nice -n 15 ionice -c3 ./gradlew --max-workers=4`), used
  in both repos.
- **Commits:** `git add <files>`; `oc -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`;
  never push; never touch `release.jks`, `keystore.properties`, `google-services.json`, `fcm*.json`.
- **Laptop load:** Gradle only via `$G`, one Gradle job at a time; no Gradle while an emulator runs.
- **Engine rule (D150):** anything that decides what goes on the wire, what is stored, or what is accepted from the
  network stays in the linked engine. Desktop code may only call engine APIs and implement seams. No protocol
  logic is copied into `otter-desktop`.
- **Phone safety:** engine changes in `otter-android-dsk2` keep the phone's behaviour; the phone's
  `testDebugUnitTest` must pass with the same counts plus any new tests.
- **Never the owner's servers:** end-to-end tests use throwaway loopback nodes in the scratchpad.
- **Package:** desktop code lives in `app.ottermsg.desktop.*`.

---

### Task 0: Workspace

**Goal:** Branches, worktree and a recorded starting point.

**Files:**
- Create: `~/Documents/Projects/OttterMSG/otter-android-dsk2` (worktree), `local.properties` copied

**Acceptance Criteria:**
- [ ] `otter-desktop` is on branch `dsk2`; `otter-android-dsk2` is a worktree on `dsk2-engine` from `otter-android`
      main (`d4da003` or later) with `local.properties`.

**Verify:** `git -C ../otter-android-dsk2 log --oneline -1` → main's tip; `git branch --show-current` → `dsk2`.

**Steps:**
- [ ] **Step 1:**
```bash
cd ~/Documents/Projects/OttterMSG/otter-desktop && git checkout -b dsk2
cd ../otter-android && git worktree add -b dsk2-engine ../otter-android-dsk2 main
cp local.properties ../otter-android-dsk2/
```

---

### Task 1: Desktop Gradle build linked to the engine

**Goal:** `otter-desktop` builds a Compose desktop app that has the shared engine on its classpath.

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`,
  `gradlew`, `gradlew.bat`, `gradle/wrapper/*` (copied from `otter-android`), `.gitignore`
- Create: `app/build.gradle.kts`, `app/src/main/kotlin/app/ottermsg/desktop/Main.kt`
- Test: `app/src/test/kotlin/app/ottermsg/desktop/EngineLinkTest.kt`

**Acceptance Criteria:**
- [ ] `$G :app:test` passes; `EngineLinkTest` builds `MediaFiles(JvmAppDirs(tmp))` and an in-memory
      `OtterDatabase` from the linked engine.
- [ ] `$G :app:run` opens a window titled «Otter» (closed by hand).
- [ ] The engine comes from `otter.android.dir` through `includeBuild` with dependency substitution; nothing from
      `otter-android` is copied.

**Verify:** `$G :app:test` → BUILD SUCCESSFUL

**Steps:**
- [ ] **Step 1: settings.gradle.kts**
```kotlin
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0" }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        maven("https://build-artifacts.signal.org/libraries/maven/") { content { includeGroup("org.signal") } }
    }
}
rootProject.name = "otter-desktop"
include(":app")
// D151: the engine is built from otter-android, never copied
val engineDir = providers.gradleProperty("otter.android.dir").getOrElse("../otter-android")
includeBuild(engineDir) {
    dependencySubstitution {
        substitute(module("app.ottermsg.engine:data-jvm")).using(project(":core:data-jvm"))
        substitute(module("app.ottermsg.engine:database-jvm")).using(project(":core:database-jvm"))
    }
}
```
- [ ] **Step 2: catalog** `gradle/libs.versions.toml` with versions: kotlin 2.2.21, ksp 2.3.0, compose 1.9.3,
  dagger 2.57.2, room 2.8.3, sqlite 2.6.1, sqlite-jdbc 3.53.4.0 (`io.github.willena:sqlite-jdbc`), jna 5.17.0,
  bouncycastle 1.80, twelvemonkeys 3.12.0, metadata-extractor 2.19.0, coroutines 1.10.2, junit 4.13.2; plugins
  `kotlin-jvm`, `kotlin-compose`, `compose` (`org.jetbrains.compose`), `ksp`.
- [ ] **Step 3: app/build.gradle.kts**
```kotlin
plugins { alias(libs.plugins.kotlin.jvm); alias(libs.plugins.kotlin.compose); alias(libs.plugins.compose); alias(libs.plugins.ksp) }
kotlin { jvmToolchain(21) }
dependencies {
    implementation("app.ottermsg.engine:data-jvm"); implementation("app.ottermsg.engine:database-jvm")
    implementation(compose.desktop.currentOs); implementation(compose.material3); implementation(compose.materialIconsExtended)
    implementation(compose.components.resources)
    implementation(libs.room.runtime); implementation(libs.coroutines.swing)
    implementation(libs.dagger); ksp(libs.dagger.compiler)
    testImplementation(libs.junit); testImplementation(libs.coroutines.test); testImplementation(compose.desktop.uiTestJUnit4)
}
compose.desktop { application { mainClass = "app.ottermsg.desktop.MainKt"; nativeDistributions { packageName = "otter-desktop"; packageVersion = "0.1.0" } } }
```
- [ ] **Step 4: Main.kt** — `fun main() = application { Window(onCloseRequest = ::exitApplication, title = "Otter") { Text("Otter") } }`.
- [ ] **Step 5: EngineLinkTest** — as in `JvmEngineSmokeTest` of `core:data-jvm`: `JvmDatabases.inMemory()`,
  `MediaFiles(JvmAppDirs(tmp.root))`, insert a FILE message, `insertParts` with `MimeTypes { "application/pdf" }`,
  assert one part. Run `$G :app:test` → PASS. Commit `desktop: Gradle build linked to the otter-android engine (D151)`.

---

### Task 2: Encrypted database spike — go/no-go (D154)

**Goal:** Room's `OtterDatabase` on an encrypted file through SQLite3MultipleCiphers (SQLCipher v4 scheme).

**Files:**
- Create: `app/src/main/kotlin/app/ottermsg/desktop/db/JdbcSQLiteDriver.kt` (driver, connection, statement)
- Create: `app/src/main/kotlin/app/ottermsg/desktop/db/DesktopDatabase.kt` (`open(file, key): OtterDatabase`)
- Test: `app/src/test/kotlin/app/ottermsg/desktop/db/EncryptedDatabaseTest.kt`

**Acceptance Criteria:**
- [ ] Opens with the right 32-byte key; writes, reads, `Flow` emits, `tx {}` rolls back on throw (same checks as
      `JvmDatabaseTest`), and the `JvmEngineSmokeTest` flow passes on the encrypted file.
- [ ] Reopening with a wrong key fails with `WrongDatabaseKey` (no partial open, file untouched).
- [ ] The file has no plaintext: a written marker string `otter-plain-marker` is not in the file bytes, and the
      header is not `SQLite format 3`.
- [ ] **Go/no-go:** if any criterion can't be met, STOP and report (fallback 3, Tink column sealing, is a separate
      design decision for the owner).

**Verify:** `$G :app:test --tests '*EncryptedDatabaseTest'` → PASS

**Steps:**
- [ ] **Step 1: tests first** (`EncryptedDatabaseTest`): `writesReadsObservesAndRollsBack`, `wrongKeyFails`,
  `noPlaintextOnDisk`, `engineSmokeOnEncryptedFile`. Run → FAIL to compile.
- [ ] **Step 2: driver.** `JdbcSQLiteDriver(props: Properties) : SQLiteDriver` with
  `open(fileName) = JdbcConnection(DriverManager.getConnection("jdbc:sqlite:$fileName", props))`.
  `JdbcConnection.prepare(sql)` returns `JdbcStatement(conn.prepareStatement(sql))`:
  - bind: `bindLong/bindDouble/bindText/bindBlob/bindNull(index)` → `setLong/…/setNull` (1-based, same as Room);
  - `step()`: first call `execute()`; when it produced a `ResultSet` keep it and return `rs.next()`, else return
    `false`; later calls `rs.next()`;
  - getters read the current row (`getLong/getDouble/getString/getBytes`, `isNull` via `getObject == null`),
    `getColumnCount/getColumnName` from `ResultSetMetaData` (also before the first `next()` via `metaData`),
    `getColumnType` maps the value's class to `SQLITE_DATA_INTEGER/FLOAT/TEXT/BLOB/NULL`;
  - `reset()` closes the result set and lets the next `step()` execute again; `clearBindings()` → `clearParameters()`;
  - `close()` closes statement and result set; `inTransaction()` on the connection: `!conn.autoCommit || <tracked BEGIN>`
    — keep JDBC autocommit on and track `BEGIN`/`COMMIT`/`ROLLBACK` by prefix in `prepare` (Room issues them as SQL).
- [ ] **Step 3: key properties.** `SQLiteMCSqlCipherConfig.getV4Defaults().withKey(hexKey)`; the key is passed as a
  raw hex key (`x'…'`), never logged. `DesktopDatabase.open(file, key)`:
```kotlin
fun open(file: File, key: ByteArray): OtterDatabase {
    val driver = JdbcSQLiteDriver(cipherProperties(key))
    probe(driver, file) // SELECT count(*) FROM sqlite_master; SQLiteException "file is not a database" → WrongDatabaseKey
    return Room.databaseBuilder<OtterDatabase>(name = file.path, factory = { OtterDatabase_Impl() })
        .setDriver(driver).setQueryCoroutineContext(Dispatchers.IO).build()
}
```
- [ ] **Step 4:** run → PASS. Record in the commit message which checks passed. Commit
  `desktop: encrypted database on SQLite3MultipleCiphers, spike passes (D154)`.

---

### Task 3: Engine — shared EXIF container stripping (otter-android-dsk2)

**Goal:** The pure JPEG/PNG/WebP container allow-list moves from `AndroidExifStripper` into shared code, so the desktop
uses the same stripping; the phone keeps `ExifInterface` for the KEEP tags.

**Files (in `otter-android-dsk2`):**
- Create: `core/data/src/main/kotlin/app/ottermsg/core/data/media/ExifContainers.kt` (`object ExifContainers { fun bare(src: File, dst: File, mime: String): Boolean }` — the old `Src`, `jpegBare`, `pngBare`, `webpBare`, `Malformed` moved verbatim; returns false when the input is malformed)
- Modify: `core/data/src/android/kotlin/app/ottermsg/core/data/media/AndroidExifStripper.kt` (calls `ExifContainers.bare`; KEEP read/write unchanged)
- Test: `core/data/src/test/kotlin/app/ottermsg/core/data/media/ExifContainersTest.kt` (pure JVM: a JPEG with an APP1 Exif and a COM segment keeps only JFIF/DQT/SOF/SOS/EOI; a PNG loses `tEXt`/`eXIf`; a WebP loses `EXIF`; truncated input → false)
- Modify: `core/data-jvm/jvm-tests.txt` (add the new test)

**Acceptance Criteria:**
- [ ] Phone `ExifStripperTest` passes unchanged; `$G :core:data:testDebugUnitTest :core:data-jvm:test` pass.
- [ ] `git diff` shows the container code moved without changes (only `private` → `internal` where needed).

**Verify:** `$G :core:data:testDebugUnitTest :core:data-jvm:test` → BUILD SUCCESSFUL

**Steps:** write `ExifContainersTest` (fails), move the code, wire `AndroidExifStripper.strip` to
`ExifContainers.bare(file, tmp, mime)` (same temp-file, RIFF patch and rename logic), run, commit
`data: EXIF container stripping shared for the desktop (D156)`.

---

### Task 4: Keys at rest (D153)

**Goal:** The database key and the seed are protected by the OS key store, with a start-password fallback.

**Files:**
- Create: `app/src/main/kotlin/app/ottermsg/desktop/keys/SecretStore.kt` — `interface SecretStore { fun load(name: String): ByteArray?; fun save(name: String, value: ByteArray); fun available(): Boolean }`
- Create: `.../keys/LibsecretStore.kt` (JNA → `libsecret-1.so.0`: `secret_password_store_sync` / `secret_password_lookup_sync`, schema `app.ottermsg.desktop`, attribute `name`, label «Otter Desktop», base64 value)
- Create: `.../keys/DpapiStore.kt` (JNA `Crypt32Util.cryptProtectData/cryptUnprotectData`, blobs in `%LOCALAPPDATA%\Otter\keys\<name>.dpapi`)
- Create: `.../keys/KekWrapper.kt` — `class KekWrapper(kek: () -> ByteArray) : KeyWrapper` (AES-256-GCM, random 12-byte nonce, `nonce‖ct`)
- Create: `.../keys/StartPasswordKek.kt` (Argon2id m=64 MiB, t=3, p=1 via BouncyCastle; salt file `keys/start.salt`; verifier = HMAC of a constant)
- Create: `.../keys/DesktopKeys.kt` — picks the store (`DpapiStore` on Windows, `LibsecretStore` when `available()`, else start password), creates a random 32-byte KEK on first run, exposes `dbKey(): ByteArray` (through the engine's `DatabaseKeyProvider(File(noBackup,"db.key"), wrapper)`) and `seedVault(): SeedVault`; `KeyStoreLost` when `db.key` exists but the KEK is gone
- Test: `app/src/test/kotlin/app/ottermsg/desktop/keys/DesktopKeysTest.kt` (fake `SecretStore`: first run creates; second run returns the same db key; lost KEK → `KeyStoreLost`; start password: right password opens, wrong fails), `LibsecretStoreIT.kt` (runs only when `OTTER_IT_KEYRING=1`: save/load/delete a throwaway item)

**Acceptance Criteria:**
- [ ] Unit tests pass; the keyring IT passes on this laptop with the GNOME keyring and leaves no item behind.
- [ ] Keys never appear in logs, exceptions or files in plaintext.

**Verify:** `$G :app:test --tests '*keys*'` and `OTTER_IT_KEYRING=1 $G :app:test --tests '*LibsecretStoreIT'` → PASS

---

### Task 5: Desktop seams

**Goal:** JVM implementations of every engine seam and host interface.

**Files (`app/src/main/kotlin/app/ottermsg/desktop/platform/`):**
- `DesktopDirs.kt` — `AppDirs` under `$XDG_DATA_HOME/otter-desktop` (files, no_backup) and `$XDG_CACHE_HOME/otter-desktop` (cache); Windows `%LOCALAPPDATA%\Otter\{data,no_backup,cache}`; dirs 0700 on Linux
- `DesktopPhotoPrep.kt` — `PhotoPrep` with ImageIO (+ TwelveMonkeys WebP), orientation from metadata-extractor, same constants and algorithm as `AndroidPhotoPrep` (sample-decode, rotate, scale ≤ 2560, JPEG q85, ≤ 4 KiB 64 px thumbnail; JPEG writer adds no EXIF)
- `DesktopThumbDecoder.kt` — `ThumbDecoder`: JPEG reader, header size check ≤ `IncomingAttachments.MAX_THUMB_SIDE`, then full decode
- `DesktopMimeTypes.kt` — `MimeTypes` table (pdf, txt, zip, doc(x), xls(x), ppt(x), odt, jpg/jpeg, png, webp, gif, heic, mp4, mov, mp3, m4a, ogg, apk, exe, msi, deb, …) else `application/octet-stream`; a test pins agreement with the phone's common types
- `DesktopExifStripper.kt` — `ExifStripper`: `mimeOf` from ImageIO reader format; `strip` = `ExifContainers.bare` into a temp file next to the original, then for JPEG re-insert only Orientation (a minimal APP1 TIFF with one SHORT tag) when it was not 1; rename over
- `Hosts.kt` — `NetworkInfo { true }`, `CurrentNetwork` → `"other" to ""`, `NetworkMonitor` no-op, `GallerySink` none,
  `FreeSpace { dirs.files.usableSpace }`, `InstalledVersion`, `UpdateInstaller`/`UpdateDownloader` no-op (DSK3),
  `PushTokenSource` none, `PositionSource` none, `LiveLocationStarter`/`LiveShareStopper` no-op,
  `MediaEngine.Factory` that throws `UnsupportedOperationException` (calls unsupported), `CallAlerts` that records
  missed calls only
- Tests: `DesktopPhotoPrepTest` (2560 cap, rotation 90 from an EXIF orientation 6 JPEG, output has no APP1),
  `DesktopExifStripperTest` (GPS/Make/Model gone, pixels identical, orientation kept), `DesktopMimeTypesTest`,
  `DesktopThumbDecoderTest`

**Verify:** `$G :app:test` → BUILD SUCCESSFUL

---

### Task 6: Engine graph and headless end-to-end

**Goal:** A plain Dagger component builds the whole engine; two desktop engines talk through a throwaway node.

**Files:**
- Create: `app/src/main/kotlin/app/ottermsg/desktop/di/DesktopComponent.kt` (`@Singleton @Component(modules = [DesktopModule::class])`, exposes the stores the screens use: `ConversationStore`, `PersonFinder`, `GroupStore`, `Registrar`, `Restorer`, `SharedMediaSource`, `FileTransfers`, `MessageRepository` (as `PickedFileSender`), `SyncEngine`, `ForegroundSync`, `AccountRepository`, `Settings`, `AppLock`, `NewsRepository`, `BackupManager`, `MediaTransfers`, `ActiveConversation`, `AppVisibility`)
- Create: `.../di/DesktopModule.kt` — the same bindings as the phone's `DataModule` + `AppModule` + `DatabaseModule`, with Task 4/5 implementations; `@AllowPlaintext` from system property `otter.allowPlaintext` (debug runs only)
- Create: `.../engine/EngineHost.kt` — boots: dirs → keys → `DesktopDatabase.open` → component; `start()` = `ForegroundSync.foreground()` while the app runs; `stop()` on quit
- Test: `app/src/test/kotlin/app/ottermsg/desktop/e2e/TwoDesktopsIT.kt` (runs when `OTTER_IT_NODE` points to an `otter-node` binary and `OTTER_IT_NET` to a scratch network: starts one node, two engines register with bootstrap invites, exchange text both ways, a photo, a 3 MB file, and a group message)

**Acceptance Criteria:**
- [ ] The component compiles (Dagger generates factories for engine classes); `$G :app:test` passes.
- [ ] `TwoDesktopsIT` passes against a throwaway loopback node.

**Verify:** `$G :app:test` and `OTTER_IT_NODE=… OTTER_IT_NET=… $G :app:test --tests '*TwoDesktopsIT'` → PASS

---

### Task 7: App shell, onboarding and restore

**Goal:** Launch → unlock/boot → onboarding or main window; sign-up and restore work from the UI.

**Files (`app/src/main/kotlin/app/ottermsg/desktop/ui/`):**
- `theme/Theme.kt` (Otter colors light/dark from the phone's `core:ui` palette, system/light/dark), `strings` in
  `app/src/main/composeResources/values/strings.xml` (en) and `values-ru/strings.xml` (ru; the phone's Russian
  texts reused), language override in settings
- `AppRoot.kt` (state machine: `Booting → KeyStoreLost | Locked | Onboarding | Main`), `SingleInstance.kt`
  (lock file + loopback socket in the data dir; a second launch sends «show» and exits)
- `onboarding/*` — Welcome («Вступить по приглашению» / «Восстановить аккаунт»), invite link field (paste),
  network code, name + username (3–32, `[A-Za-z0-9_]`), recovery words, check 3 words; restore: link → password or
  24 words (`Restorer`)
- `KeyStoreLostScreen.kt` — explains, offers restore from the password backup after moving the old database aside

**Acceptance Criteria:**
- [ ] UI tests (`runComposeUiTest`) for the onboarding happy path with a fake `Registrar`, username validation, and
      the KeyStoreLost screen.
- [ ] Manual: sign-up against the scratch node from `$G :app:run -Potter.allowPlaintext=true` reaches the main window.

---

### Task 8: Main window — chats and conversation

**Goal:** Three-pane window with chat list, text conversation, new chat and new group.

**Files (`app/src/main/kotlin/app/ottermsg/desktop/ui/main/`):**
- `MainWindow.kt` (three panes; < 900 px right panel overlays; < 600 px one pane), shortcuts Ctrl+F, Ctrl+K, Esc,
  Ctrl+Q; header status line «Нет соединения…» from `SyncEngine.connection`
- `ChatList.kt` + `ChatListModel.kt` (conversations, mute 🔕, unread badge grey when muted, news chat, search)
- `Conversation.kt` + `ConversationModel.kt` (bubbles, day separators, ticks, system lines, missed/incoming calls as
  «Звонок — ответьте на телефоне», draft save, `markConversationRead` when visible, retry/delete menu, Enter sends,
  Shift+Enter newline, `ActiveConversation` set while shown)
- `NewChat.kt` (find `@username`, «Написать»), `NewGroup.kt`

**Acceptance Criteria:**
- [ ] UI tests with fake stores: list shows unread/muted, Enter sends, Shift+Enter adds a line, Esc closes panel.
- [ ] Manual against the scratch node and a phone emulator: text both ways, group message.

---

### Task 9: Photos, files, locations in the conversation (D156)

**Goal:** Media send/receive with the desktop's file handling.

**Files (`app/src/main/kotlin/app/ottermsg/desktop/`):**
- `files/PathPickedFile.kt` (`PickedFile` over a `Path`), `files/OpenFolder.kt` (`~/.cache/otter-desktop/open`
  0700 / `%LOCALAPPDATA%\Otter\open`; decrypt via `FileTransfers.openForSave` reader; open with `Desktop.open`;
  sweep at start, every 10 min (> 1 h) and on lock/quit), `files/Downloads.kt` (XDG `DOWNLOAD` via `xdg-user-dir`,
  else `~/Downloads`; Windows Known Folder; unique names), `files/RiskyTypes.kt` (the spec's list)
- `ui/main/PhotoBubble.kt`, `ui/main/PhotoViewer.kt` (decrypted by the engine's photo reader; Esc closes),
  `ui/main/FileBubble.kt` (Download / progress / Cancel / Open / Save / risky dialog naming the sender),
  `ui/main/LocationCard.kt` (static map from `tiles.get` through the engine; no own-location sharing),
  attach menu Фото / Файл (AWT `FileDialog`), drag-and-drop files, Ctrl+V image (clipboard → temp PNG → photo),
  «Без сжатия» switch for photos
- Tests: `OpenFolderTest` (0700, sweep by age, cleared on lock), `RiskyTypesTest`, `DownloadsTest` (unique names)

**Acceptance Criteria:**
- [ ] Unit tests pass. Manual with the phone emulator: photo both ways, original photo stripped (Pillow check),
      300 MB file both ways with matching sha256, risky `.sh` asks first.

---

### Task 10: Right panel

**Goal:** Profile / group info with shared media tabs and members.

**Files:** `ui/panel/ProfilePanel.kt`, `ui/panel/GroupPanel.kt` (members, admin actions as on the phone), `ui/panel/SharedMediaTabs.kt`
(Фото / Файлы / Ссылки / Места via `SharedMediaSource`, «Показать в чате»).

**Acceptance Criteria:** UI tests with a fake `SharedMediaSource` (counts, tabs); manual check with real chats.

---

### Task 11: Settings and app lock

**Goal:** Settings screen and the PIN lock.

**Files:** `ui/settings/*` — profile (name), notifications (privacy: sender and text / «Новое сообщение» only),
appearance, language, app lock (PIN + timeout via the engine's `AppLock`), backup (password, back up now, change),
recovery phrase (after PIN), «Запускать при входе в систему», «О программе» (desktop 0.1.0, engine commit from a
build-time `otter-android` `git rev-parse` stamped into a resource); lock screen; locking closes conversations,
clears decrypted previews and the open folder.

**Acceptance Criteria:** UI tests for lock/unlock with a fake `AppLock`; manual: backup made on desktop restores on the
phone emulator.

---

### Task 12: Tray, notifications, autostart (D155)

**Goal:** Close to tray, OS notifications, autostart toggle.

**Files:** `tray/TrayController.kt` (Compose `Tray` with Открыть / Выйти, unread badge drawn on the icon; when
`SystemTray.isSupported()` is false closing quits), `tray/Notifier.kt` (`MessageAlerts`: `notify-send`-free
`TrayState.sendNotification`; privacy setting; per-chat mute; not for the active visible chat), `tray/Autostart.kt`
(XDG `~/.config/autostart/otter-desktop.desktop`; Windows `HKCU\…\Run` via `reg.exe`).
Tests: `AutostartTest` (file contents, removal), `NotifierTest` (privacy and mute rules with fakes).

**Acceptance Criteria:** tests pass; manual on Ubuntu: close hides to tray, message notification appears, Выйти quits.

---

### Task 13: Screenshots, end-to-end, hand-over

**Goal:** Evidence and a runnable build for the owner.

**Files:** `app/src/test/.../screens/ScreenshotsTest.kt` (main screens light/dark as PNG baselines),
`docs/dsk2-manual-test.md`, `CHANGELOG.md`, `README.md` (run/build instructions).

**Acceptance Criteria:**
- [ ] All tests pass; screenshots committed.
- [ ] End to end on this laptop (throwaway loopback nodes, phone emulator + desktop): text, photo, 300 MB file, group
      message and news, all PASS in `docs/dsk2-manual-test.md`.
- [ ] `$G :app:createDistributable` produces `app/build/compose/binaries/main/app/otter-desktop`; the owner runs it by
      hand (installers are DSK3).
- [ ] Windows VM rows and owner laptop rows listed with "—".
- [ ] `dsk2-engine` is reviewed, phone tests pass, and it is ready to merge to `otter-android` main (merge only on
      the owner's "merge").

---

## Self-review notes

- Spec coverage: platforms (Ubuntu; Windows code + VM rows), D154 spike (Task 2), D153 keys (Task 4), main window
  (8, 10), behaviour: single instance (7), tray (12), notifications (12), sign-up/backup/restore (7, 11), files D156
  (9), location receive-only (9), news (8 — the news chat is a conversation), errors: no connection (8), disk full
  (engine `FreeSpace`, 5), lost key store (4, 7); testing (2, 4, 5, 6, 13).
- Calls: `MediaEngine.Factory` refuses; incoming calls end as missed lines shown as «Звонок — ответьте на телефоне».
- Deliberately not here: installers, update offers, desktop release key (DSK3).
