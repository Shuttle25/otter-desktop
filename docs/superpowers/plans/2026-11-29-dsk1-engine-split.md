# DSK1 — Engine Split Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers-extended-cc:subagent-driven-development (recommended) or superpowers-extended-cc:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Otter's engine (`core:database` and `core:data` in `otter-android`) compile for plain desktop JVM
without changing anything the phone does. Ship the result as a phone release with nothing new for users.

**Architecture:** No Kotlin Multiplatform. Each engine module keeps its Android build exactly as today but splits
its sources into two folders:
- `src/main/kotlin`: shared code. It must never touch Android.
- `src/android/kotlin`: Android adapters, Hilt modules and the Android sides of the seams.

A new plain-JVM module per engine module (`core:database-jvm`, `core:data-jvm`) compiles the same
`src/main/kotlin` folder, plus a small `src/jvm/kotlin` folder of its own, for the desktop. The phone keeps
compiling its own copy, so its Room code generation and runtime don't change. The JVM build is the guard: any
Android reference left in shared code fails it.

**Tech Stack:**
- Kotlin 2.2.21, Gradle (Kotlin DSL), KSP, Room 2.8.3 (the JVM artifact for `*-jvm`, `androidx.sqlite:sqlite-bundled` for JVM tests)
- Dagger/Hilt 2.57.2 (Hilt stays Android-only; shared code uses `javax.inject` only)
- JUnit 4, Robolectric (Android tests, unchanged)

**Spec:** `otter-desktop/docs/superpowers/specs/2026-11-29-dsk-desktop-design.md`, section DSK1 (D150–D152).
This plan replaces the spec's "Kotlin Multiplatform" wording with the source-set split above. The goal is the
same and the phone risk is lower. Task 1 updates the spec.

---

## Ground rules for every task

- **Repos:**
  - code: `~/Documents/Projects/OttterMSG/otter-android-dsk1` (git worktree of `otter-android`, branch `dsk1-split`);
  - plan and spec: `~/Documents/Projects/OttterMSG/otter-desktop` (local repo, `main`, no remote).
- **Shell setup in every command:** `source /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/oc.sh`.
  It defines `oc` (commit with UTC 12:00:SS dates) and `$G` (Gradle: `nice -n 15 ionice -c3 ./gradlew --max-workers=4`).
  If the scratchpad is gone, recreate `oc.sh` from the M9.0b plan lines 72–81 in otter-docs.
- **Commits:**
  - `git add <files>`, then `oc -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`;
  - no Claude-Session line, never push, never bare `git stash`;
  - never touch `release.jks`, `keystore.properties`, `google-services.json` or `fcm*.json`.
- **Laptop load rules:** Gradle only via `$G`, one Gradle job at a time, no Gradle while an emulator runs.
- **No behaviour change on the phone.** Moving code is fine; changing what it does is not. When a seam replaces a
  direct Android call, the Android implementation must be the old code moved verbatim.
- **Package names never change.** A class moved between folders keeps its package, so callers in `feature:*` and
  `app` keep their imports.
- **Shared folder rule:** nothing under `core/*/src/main/kotlin` may reference any of:
  - `android.*`;
  - `androidx.*`, except `androidx.room.*` annotations and types (no `androidx.room.withTransaction` / `Room`
    builders) and `androidx.sqlite.*`;
  - `dagger.hilt.*`, `@ApplicationContext`.

  The JVM modules enforce this by compiling.

---

### Task 0: Branch and baseline

**Goal:** A worktree on the latest `otter-android` main (with M13 merged), plus a recorded baseline to compare
against at the end.

**Files:**
- Create: `~/Documents/Projects/OttterMSG/otter-android-dsk1/docs/dsk1-baseline.md`

**Acceptance Criteria:**
- [ ] `otter-android` main contains the M13 merge. If not, stop and report: DSK1 must start after M13 is merged.
- [ ] Worktree `otter-android-dsk1` exists on new branch `dsk1-split`.
- [ ] Baseline file records:
  - unit test counts per module;
  - lint result;
  - the sha256 of `core/database/schemas/app.ottermsg.core.database.OtterDatabase/13.json`;
  - debug APK size;
  - `versionCode` and `versionName`.

**Verify:** `cat docs/dsk1-baseline.md` → all five items filled in.

**Steps:**

- [ ] **Step 1: Create the worktree**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android
git log --oneline -5 | grep -i "m13" || { echo "M13 not merged — stop"; exit 1; }
git worktree add -b dsk1-split ../otter-android-dsk1 main
```

- [ ] **Step 2: Record the baseline**

```bash
source /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/oc.sh
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1
$G testDebugUnitTest lintDebug assembleDebug --continue > /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/dsk1-baseline.log 2>&1; echo rc=$?
for d in */build/test-results/testDebugUnitTest */*/build/test-results/testDebugUnitTest; do
  [ -d "$d" ] && echo "$d $(grep -ho 'tests="[0-9]*"' $d/*.xml | grep -o '[0-9]*' | paste -sd+ | bc)"; done
sha256sum core/database/schemas/app.ottermsg.core.database.OtterDatabase/13.json
ls -l app/build/outputs/apk/debug/app-debug.apk
grep -n "versionCode\|versionName" app/build.gradle.kts
```

Write the numbers into `docs/dsk1-baseline.md` as a table. Note any test that fails in the baseline; the known
flake is `core:network` `NoCompressionTest`, which passes on a re-run. Re-run it once and record the result.

- [ ] **Step 3: Commit**

```bash
git add docs/dsk1-baseline.md
oc -m "docs: DSK1 baseline (tests, schema hash, APK size)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 1: `core:database` — Android folder, `tx` seam, JVM module

**Goal:** `core:database` builds for the phone exactly as before, and a new `core:database-jvm` module compiles the
same entities, DAOs and `OtterDatabase` for desktop JVM, proven by a JVM test on an in-memory database.

**Files:**
- Move: `core/database/src/main/kotlin/app/ottermsg/core/database/di/DatabaseModule.kt` → `core/database/src/android/kotlin/app/ottermsg/core/database/di/DatabaseModule.kt`
- Move: `core/database/src/main/kotlin/app/ottermsg/core/database/key/KeystoreKeyWrapper.kt` → `core/database/src/android/kotlin/app/ottermsg/core/database/key/KeystoreKeyWrapper.kt`
- Create: `core/database/src/android/kotlin/app/ottermsg/core/database/Tx.kt`
- Modify: `core/database/build.gradle.kts`
- Create: `core/database-jvm/build.gradle.kts`
- Create: `core/database-jvm/src/jvm/kotlin/app/ottermsg/core/database/Tx.kt`
- Create: `core/database-jvm/src/jvm/kotlin/app/ottermsg/core/database/JvmDatabases.kt`
- Test: `core/database-jvm/src/test/kotlin/app/ottermsg/core/database/JvmDatabaseTest.kt`
- Modify: `settings.gradle.kts` (include `:core:database-jvm`), `gradle/libs.versions.toml` (add `sqlite-bundled`)
- Modify: `~/Documents/Projects/OttterMSG/otter-desktop/docs/superpowers/specs/2026-11-29-dsk-desktop-design.md` (DSK1 section: source-set split instead of KMP)

**Acceptance Criteria:**
- [ ] `core/database/src/main/kotlin` has no file importing `android.*`, `androidx.room.Room`, `androidx.room.withTransaction`, `dagger.hilt.*` or `net.zetetic.*`.
- [ ] The phone's `core:database` unit tests pass unchanged, and the schema `13.json` sha256 equals the baseline.
- [ ] `:core:database-jvm:test` passes. It opens an in-memory `OtterDatabase` with the bundled SQLite driver,
      writes and reads through a DAO, sees a `Flow` emission, and proves `tx { }` rolls back when the block throws.
- [ ] The spec's DSK1 section describes the source-set split and no longer says Kotlin Multiplatform.

**Verify:** `$G :core:database:testDebugUnitTest :core:database-jvm:test :app:assembleDebug` → BUILD SUCCESSFUL

**Steps:**

- [ ] **Step 1: Write the failing JVM test** (`core/database-jvm/src/test/kotlin/app/ottermsg/core/database/JvmDatabaseTest.kt`)

Before writing, read the entity and DAO used below (`entity/SettingEntity.kt` or the smallest key/value entity, and
`dao/SettingsDao.kt`), and adjust the names to the real ones. The test shape must stay as shown:

```kotlin
package app.ottermsg.core.database

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** DSK1: the shared Room code runs on desktop JVM with the bundled SQLite driver. */
class JvmDatabaseTest {
    private val db = JvmDatabases.inMemory()
    @After fun close() = db.close()

    @Test fun writesReadsAndObserves() = runBlocking {
        val dao = db.settingsDao()
        dao.put(SettingEntity("k", "v"))           // use the real upsert/insert method name
        assertEquals("v", dao.get("k")?.value)
        assertEquals("v", dao.observe("k").first()?.value) // use the real Flow query
    }

    @Test fun txRollsBackOnFailure() = runBlocking {
        try {
            db.tx { db.settingsDao().put(SettingEntity("x", "1")); error("boom") }
            fail("tx must rethrow")
        } catch (e: IllegalStateException) { assertEquals("boom", e.message) }
        assertNull(db.settingsDao().get("x"))
    }
}
```

- [ ] **Step 2: Create the JVM module and see the test fail** (`core/database-jvm/build.gradle.kts`)

```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ksp)
}
kotlin { jvmToolchain(21) }
// DSK1: the phone's shared database sources, compiled for desktop JVM; plus JVM-only glue in src/jvm/kotlin
sourceSets["main"].kotlin.srcDirs("../database/src/main/kotlin", "src/jvm/kotlin")
ksp {
    arg("room.schemaLocation", layout.buildDirectory.dir("schemas").get().asFile.path) // never touches the phone's schemas
    arg("room.generateKotlin", "true")
}
dependencies {
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.sqlite.bundled)
    implementation(libs.coroutines.core)
    implementation("javax.inject:javax.inject:1")
    testImplementation(libs.junit)
}
```

Add to `gradle/libs.versions.toml`:
- under `[libraries]`: `sqlite-bundled = { module = "androidx.sqlite:sqlite-bundled", version.ref = "sqlite" }`;
- if there is no `sqlite` version, add `sqlite = "2.6.1"` under `[versions]` (the version Room 2.8.3 depends on;
  check with `$G :core:database:dependencies --configuration releaseRuntimeClasspath | grep androidx.sqlite`).

Use the existing coroutines alias. If `coroutines.core` does not exist, use the alias the other plain-JVM modules use.

Add `include(":core:database-jvm")` to `settings.gradle.kts` next to `:core:database`.

Run: `$G :core:database-jvm:test`
Expected: FAIL to compile. `DatabaseModule.kt` and `KeystoreKeyWrapper.kt` reference Android, and `JvmDatabases`
and `tx` don't exist yet.

- [ ] **Step 3: Move the Android files and add the Android folder**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1/core/database
mkdir -p src/android/kotlin/app/ottermsg/core/database/di src/android/kotlin/app/ottermsg/core/database/key
git mv src/main/kotlin/app/ottermsg/core/database/di/DatabaseModule.kt src/android/kotlin/app/ottermsg/core/database/di/
git mv src/main/kotlin/app/ottermsg/core/database/key/KeystoreKeyWrapper.kt src/android/kotlin/app/ottermsg/core/database/key/
```

In `core/database/build.gradle.kts`, inside `android { }`, add:

```kotlin
    // DSK1: src/main/kotlin is shared with core:database-jvm (desktop); Android-only code lives in src/android/kotlin
    sourceSets["main"].kotlin.srcDir("src/android/kotlin")
```

- [ ] **Step 4: Add the `tx` seam (two files, same signature)**

`core/database/src/android/kotlin/app/ottermsg/core/database/Tx.kt` (phone: exactly today's behaviour):

```kotlin
package app.ottermsg.core.database

import androidx.room.withTransaction

/** DSK1: one transaction API for shared code. On the phone it is Room's withTransaction, unchanged. */
suspend fun <R> OtterDatabase.tx(block: suspend () -> R): R = withTransaction(block)
```

`core/database-jvm/src/jvm/kotlin/app/ottermsg/core/database/Tx.kt` (desktop):

```kotlin
package app.ottermsg.core.database

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection

/** DSK1: desktop side of [tx]. DAO calls inside [block] join this transaction (Room binds the connection to the coroutine). */
suspend fun <R> OtterDatabase.tx(block: suspend () -> R): R =
    useWriterConnection { it.immediateTransaction { block() } }
```

`core/database-jvm/src/jvm/kotlin/app/ottermsg/core/database/JvmDatabases.kt`:

```kotlin
package app.ottermsg.core.database

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

/** DSK1: desktop builders. The encrypted file database comes in DSK2 (D154); this is for tests and the JVM proof. */
object JvmDatabases {
    fun inMemory(): OtterDatabase = Room.inMemoryDatabaseBuilder { OtterDatabase_Impl() }
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
}
```

If KSP generates the class under another name, use that name; check `core/database-jvm/build/generated/ksp/main/kotlin`.

- [ ] **Step 5: Run the tests**

Run: `$G :core:database-jvm:test`
Expected: PASS (2 tests).

If DAO calls inside `tx` deadlock or don't roll back on JVM, don't change the phone side. Report it with the
stack trace; the JVM `tx` is desktop-only and may need `withTransaction` from `room-runtime` JVM if it is present
there.

Run: `$G :core:database:testDebugUnitTest :app:assembleDebug && sha256sum core/database/schemas/app.ottermsg.core.database.OtterDatabase/13.json`
Expected: PASS. The sha256 equals the baseline in `docs/dsk1-baseline.md`.

- [ ] **Step 6: Update the spec's DSK1 section**

In `otter-desktop/docs/superpowers/specs/2026-11-29-dsk-desktop-design.md`, replace the first bullet of the DSK1
section ("Convert `core:database` and `core:data` to Kotlin Multiplatform modules …") with:

```markdown
- No Kotlin Multiplatform. `core:database` and `core:data` keep their Android builds unchanged, but their sources are
  split: `src/main/kotlin` is shared and Android-free, and `src/android/kotlin` holds Android adapters, Hilt modules
  and the Android sides of the seams. New plain-JVM modules `core:database-jvm` and `core:data-jvm` compile the
  shared folder (plus their own `src/jvm/kotlin`) for desktop. The phone keeps its own compile, so its Room code
  generation and runtime are untouched, and the JVM build fails if shared code touches Android.
```

In the same section, change "Room 2.8 KMP. Replace the Android-only `withTransaction` …" to:

```markdown
- Transactions go through `OtterDatabase.tx { }`: Room's `withTransaction` on the phone (unchanged), and
  `useWriterConnection { immediateTransaction { } }` on desktop.
```

Commit that file in `otter-desktop` separately:

```bash
cd ~/Documents/Projects/OttterMSG/otter-desktop && git add docs/superpowers/specs/2026-11-29-dsk-desktop-design.md
oc -m "DSK1 spec: source-set split instead of Kotlin Multiplatform" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

- [ ] **Step 7: Commit (otter-android-dsk1)**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1
git add settings.gradle.kts gradle/libs.versions.toml core/database core/database-jvm
oc -m "database: shared sources build for desktop JVM; tx seam (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 2: `core:data` — every transaction through `tx`

**Goal:** Shared engine code stops using Android-only `androidx.room.withTransaction`, with the same behaviour on the
phone (`tx` is `withTransaction` there).

**Files:**
- Modify: every file under `core/data/src/main/kotlin` that imports `androidx.room.withTransaction` (17 files at M13; list them with the grep below)

**Acceptance Criteria:**
- [ ] `grep -rl "androidx.room.withTransaction" core/data/src/main` prints nothing.
- [ ] Each `db.withTransaction {` became `db.tx {`, and each `import androidx.room.withTransaction` became `import app.ottermsg.core.database.tx`. Nothing else in those files changed (check with `git diff --stat` and `git diff -U0`).
- [ ] All `core:data` unit tests pass with the same count as the baseline.

**Verify:** `$G :core:data:testDebugUnitTest` → BUILD SUCCESSFUL, test count = baseline

**Steps:**

- [ ] **Step 1: List the files**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1
grep -rl "androidx.room.withTransaction" core/data/src/main | tee /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/dsk1-tx-files.txt
grep -rn "withTransaction" core/data/src/main | grep -v "import" | grep -v "\.withTransaction {" || true
```

The second grep must print nothing. If it prints a call written another way (for example
`withTransaction(db) {` or a function reference), convert that call by hand to `db.tx { … }` and list it in the
report.

- [ ] **Step 2: Replace**

```bash
for f in $(cat /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/dsk1-tx-files.txt); do
  sed -i 's/^import androidx\.room\.withTransaction$/import app.ottermsg.core.database.tx/; s/\.withTransaction {/.tx {/g' "$f"
done
git diff -U0 core/data/src/main | grep '^[-+]' | grep -v '^[-+][-+]' | sort | uniq -c | sort -rn | head
```

Expected: only the two kinds of changed lines. If a receiver is not an `OtterDatabase` (e.g. a `RoomDatabase`
variable), change that variable's type to `OtterDatabase` or report it.

- [ ] **Step 3: Test**

Run: `$G :core:data:testDebugUnitTest`
Expected: PASS, same test count as the baseline.

- [ ] **Step 4: Commit**

```bash
git add core/data/src/main
oc -m "data: transactions through the tx seam (no behaviour change) (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 3: `core:data` — Android folder, app directories, network and foreground seams

**Goal:** The engine stops using `Context`, `ConnectivityManager`, `TelephonyManager` and the lifecycle library
directly. Each becomes a small interface in shared code, whose Android implementation is today's code moved
verbatim to `src/android/kotlin`.

**Files:**
- Modify: `core/data/build.gradle.kts` (add `src/android/kotlin`)
- Create: `core/data/src/main/kotlin/app/ottermsg/core/data/platform/AppDirs.kt`
- Create: `core/data/src/android/kotlin/app/ottermsg/core/data/platform/AndroidAppDirs.kt`
- Modify: `core/data/src/main/kotlin/app/ottermsg/core/data/media/MediaFiles.kt` (inject `AppDirs`; the `resolver` property moves out in Task 5. Until then, keep it by adding it to `AndroidAppDirs`, see Step 3)
- Modify: `core/data/src/main/kotlin/app/ottermsg/core/data/backup/BackupManager.kt` (`context.cacheDir` → `dirs.cache`)
- Split: `media/NetworkInfo.kt` → interface stays in `src/main`, `AndroidNetworkInfo` moves to `src/android/kotlin/.../media/AndroidNetworkInfo.kt`
- Split: `network/CurrentNetwork.kt` → `interface CurrentNetwork` in `src/main`, `AndroidCurrentNetwork` in `src/android/kotlin/.../network/AndroidCurrentNetwork.kt`
- Split: `sync/NetworkMonitor.kt` → `interface NetworkMonitor` in `src/main`, `AndroidNetworkMonitor` in `src/android/kotlin/.../sync/AndroidNetworkMonitor.kt`
- Split: `sync/ForegroundSync.kt` → no lifecycle types in `src/main`; `ForegroundSyncObserver` in `src/android/kotlin/.../sync/ForegroundSyncObserver.kt`
- Move: `di/DataModule.kt` → `core/data/src/android/kotlin/app/ottermsg/core/data/di/DataModule.kt` (add the new bindings)
- Modify: `app/src/main/java/app/ottermsg/OtterApp.kt` (register `ForegroundSyncObserver`)
- Modify: tests in `core/data/src/test` that construct the changed classes (`TestGraph.kt`, `LiveClient.kt` and any test that compiles against `MediaFiles(context)`, `CurrentNetwork(ctx)`, `NetworkMonitor(ctx)` or `BackupManager(context, …)`)

**Acceptance Criteria:**
- [ ] None of these files under `core/data/src/main/kotlin` import `android.*`, `androidx.lifecycle.*` or `dagger.hilt.*`: `MediaFiles.kt`, `BackupManager.kt`, `NetworkInfo.kt`, `CurrentNetwork.kt`, `NetworkMonitor.kt`, `ForegroundSync.kt`.
- [ ] Each Android implementation's body is the old code moved verbatim. The review compares them with `git diff -M` and `git show main:<old path>`.
- [ ] `OtterApp` registers `ForegroundSyncObserver(foregroundSync)` where it registered `foregroundSync` before, and nothing else in `OtterApp` changes.
- [ ] All `core:data` and `app` unit tests pass with baseline counts, plus the new `ForegroundSyncObserverTest`.

**Verify:** `$G :core:data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug` → BUILD SUCCESSFUL

**Steps:**

- [ ] **Step 1: Add the Android folder**

In `core/data/build.gradle.kts`, inside `android { }`:

```kotlin
    // DSK1: src/main/kotlin is shared with core:data-jvm (desktop); Android-only code lives in src/android/kotlin
    sourceSets["main"].kotlin.srcDir("src/android/kotlin")
```

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1/core/data
mkdir -p src/android/kotlin/app/ottermsg/core/data/{di,platform,media,network,sync}
git mv src/main/kotlin/app/ottermsg/core/data/di/DataModule.kt src/android/kotlin/app/ottermsg/core/data/di/DataModule.kt
```

- [ ] **Step 2: Write the failing observer test** (`core/data/src/test/kotlin/app/ottermsg/core/data/ForegroundSyncObserverTest.kt`)

```kotlin
package app.ottermsg.core.data

import androidx.lifecycle.testing.TestLifecycleOwner
import androidx.lifecycle.Lifecycle
import app.ottermsg.core.data.sync.ForegroundSync
import app.ottermsg.core.data.sync.ForegroundSyncObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** DSK1: the lifecycle adapter forwards ON_START / ON_STOP to the shared ForegroundSync. */
@RunWith(RobolectricTestRunner::class)
class ForegroundSyncObserverTest {
    @Test fun startAndStopAreForwarded() {
        var starts = 0
        val sync = ForegroundSync({ starts++ }, {}, CoroutineScope(Dispatchers.Unconfined))
        val owner = TestLifecycleOwner(Lifecycle.State.CREATED)
        owner.lifecycle.addObserver(ForegroundSyncObserver(sync))
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals(1, starts)
        assertEquals(true, sync.isVisibleForTest())
        owner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        assertEquals(false, sync.isVisibleForTest())
    }
}
```

If `androidx.lifecycle:lifecycle-runtime-testing` is not a test dependency of `core:data` yet, add
`testImplementation("androidx.lifecycle:lifecycle-runtime-testing:<same version as lifecycle-process>")`.

Run: `$G :core:data:testDebugUnitTest --tests '*ForegroundSyncObserverTest'`
Expected: FAIL to compile (`ForegroundSyncObserver` and `isVisibleForTest` don't exist).

- [ ] **Step 3: App directories seam**

`core/data/src/main/kotlin/app/ottermsg/core/data/platform/AppDirs.kt`:

```kotlin
package app.ottermsg.core.data.platform

import java.io.File

/** DSK1: where the engine keeps files. Phone: Context dirs; desktop: per-user app data folders. */
interface AppDirs {
    /** Private, backed-up-excluded data (Context.filesDir on the phone). */
    val files: File
    /** Disposable cache (Context.cacheDir). */
    val cache: File
    /** Never in OS backups (Context.noBackupFilesDir). */
    val noBackup: File
}
```

`core/data/src/android/kotlin/app/ottermsg/core/data/platform/AndroidAppDirs.kt`:

```kotlin
package app.ottermsg.core.data.platform

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

class AndroidAppDirs @Inject constructor(@ApplicationContext private val context: Context) : AppDirs {
    override val files: File get() = context.filesDir
    override val cache: File get() = context.cacheDir
    override val noBackup: File get() = context.noBackupFilesDir
    /** Until Task 5 moves file picking out of the engine. */
    val resolver: android.content.ContentResolver get() = context.contentResolver
}
```

In `MediaFiles.kt`:
- the constructor becomes `open class MediaFiles @Inject constructor(private val dirs: AppDirs)`;
- every `context.filesDir` → `dirs.files`, `context.cacheDir` → `dirs.cache`, `context.noBackupFilesDir` → `dirs.noBackup`;
- drop the Android imports.

Keep `val resolver` working until Task 5 by temporarily changing it to
`val resolver: android.content.ContentResolver get() = (dirs as app.ottermsg.core.data.platform.AndroidAppDirs).resolver`.
Mark it with the comment `// DSK1 Task 5 removes this` (Task 5 deletes it; the JVM build in Task 6 would fail on it).

In `BackupManager.kt`, replace the `@param:ApplicationContext private val context: Context` parameter with
`private val dirs: AppDirs`, and `File(context.cacheDir, …)` with `File(dirs.cache, …)`. Drop the Android imports.

In `DataModule.kt` add `@Provides fun appDirs(d: AndroidAppDirs): AppDirs = d`.

- [ ] **Step 4: Network seams**

`NetworkInfo.kt` keeps only `fun interface NetworkInfo { fun unmetered(): Boolean }` and its KDoc. Move the class
`AndroidNetworkInfo` with its imports verbatim into `src/android/kotlin/app/ottermsg/core/data/media/AndroidNetworkInfo.kt`.

`network/CurrentNetwork.kt` in `src/main` becomes:

```kotlin
package app.ottermsg.core.data.network

/** The network type and operator for the connection log (D119): ("wifi"|"mobile"|"other"|"none", operator name). */
interface CurrentNetwork {
    fun current(): Pair<String, String>
}
```

Move the old class body verbatim to `src/android/kotlin/app/ottermsg/core/data/network/AndroidCurrentNetwork.kt` as
`open class AndroidCurrentNetwork @Inject constructor(@ApplicationContext private val ctx: Context) : CurrentNetwork`,
with `override` on `current()`. If tests subclass `CurrentNetwork` (`grep -rn "CurrentNetwork(" core/data/src/test`),
make them implement the interface instead.

`sync/NetworkMonitor.kt` in `src/main` becomes:

```kotlin
package app.ottermsg.core.data.sync

/** Calls back when the default network changes (phone: ConnectivityManager callback; desktop: none needed). */
interface NetworkMonitor {
    fun start(onChange: () -> Unit)
    fun stop()
}
```

Move the old class verbatim to `src/android/kotlin/app/ottermsg/core/data/sync/AndroidNetworkMonitor.kt` as
`class AndroidNetworkMonitor @Inject constructor(@ApplicationContext private val context: Context) : NetworkMonitor`,
with `override` on `start` and `stop`. Keep `@Singleton` if the old class had it.

Add to `DataModule.kt`:

```kotlin
    @Provides fun currentNetwork(n: app.ottermsg.core.data.network.AndroidCurrentNetwork): app.ottermsg.core.data.network.CurrentNetwork = n
    @Provides @Singleton fun networkMonitor(n: app.ottermsg.core.data.sync.AndroidNetworkMonitor): app.ottermsg.core.data.sync.NetworkMonitor = n
```

If `AndroidNetworkMonitor` is not `@Singleton`, drop `@Singleton` from the provider. The scoping must stay as it was.

- [ ] **Step 5: ForegroundSync without lifecycle**

In `sync/ForegroundSync.kt`:
- remove `: DefaultLifecycleObserver`, both lifecycle imports, and the two `override fun onStart/onStop` lines;
- add `internal fun isVisibleForTest(): Boolean = visibility.visible` (`visibility` is the existing `AppVisibility`);
- keep everything else byte-for-byte.

`core/data/src/android/kotlin/app/ottermsg/core/data/sync/ForegroundSyncObserver.kt`:

```kotlin
package app.ottermsg.core.data.sync

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** DSK1: the phone's process lifecycle drives the shared [ForegroundSync]. */
class ForegroundSyncObserver(private val sync: ForegroundSync) : DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) = sync.foreground()
    override fun onStop(owner: LifecycleOwner) = sync.background()
}
```

In `OtterApp.kt`, find the line that adds `foregroundSync` as a lifecycle observer
(`grep -n "foregroundSync" app/src/main/java/app/ottermsg/OtterApp.kt`). Change its argument from `foregroundSync`
to `ForegroundSyncObserver(foregroundSync)`, and add the import. If `isVisibleForTest` clashes with an existing
member, pick another name and use it in the test.

- [ ] **Step 6: Fix test construction sites**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1
grep -rn "MediaFiles(\|CurrentNetwork(\|NetworkMonitor(\|BackupManager(" core/data/src/test app/src/test
```

Change each:
- `MediaFiles(context)` → `MediaFiles(AndroidAppDirs(context))`;
- `BackupManager(context, …)` → `BackupManager(AndroidAppDirs(context), …)`;
- `CurrentNetwork(ctx)` → `AndroidCurrentNetwork(ctx)`;
- `NetworkMonitor(ctx)` → `AndroidNetworkMonitor(ctx)`.

Test logic must not change.

- [ ] **Step 7: Test**

Run: `$G :core:data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS. Counts are the baseline plus 1 (`ForegroundSyncObserverTest`).

- [ ] **Step 8: Commit**

```bash
git add core/data app/src/main/java/app/ottermsg/OtterApp.kt
oc -m "data: app dirs, network and foreground seams; Android sides moved verbatim (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 4: `core:data` — picture and metadata seams

**Goal:** The engine stops using `BitmapFactory`, `ExifInterface` and `MimeTypeMap` directly. Photo preparation,
metadata stripping, thumbnail checks and extension-to-MIME become interfaces with Android implementations moved
verbatim.

**Files:**
- Split: `media/PhotoPrep.kt` → `interface PhotoPrep` (with its nested `Prepared`, `Thumb`, `Unreadable` and constants) in `src/main`; `AndroidPhotoPrep` in `src/android/kotlin/.../media/AndroidPhotoPrep.kt`
- Split: `media/ExifStripper.kt` → `interface ExifStripper` (with nested `Result` and `SUPPORTED`/`cleanable` in its companion) in `src/main`; `object AndroidExifStripper : ExifStripper` in `src/android/kotlin/.../media/AndroidExifStripper.kt`
- Modify: `messaging/MessageRepository.kt` (inject `ExifStripper` instead of calling the object)
- Modify: `media/FileShareCheck.kt` and `media/IncomingAttachments.kt` (thumbnail decode check through `ThumbDecoder`)
- Create: `core/data/src/main/kotlin/app/ottermsg/core/data/media/ThumbDecoder.kt`; `core/data/src/android/kotlin/app/ottermsg/core/data/media/AndroidThumbDecoder.kt`
- Modify: `media/FileNames.kt` (`mimeFor` moves to `src/android/kotlin/.../media/FileMime.kt` as an extension `fun FileNames.mimeFor(name: String): String`)
- Modify: `di/DataModule.kt` (bindings) and the callers of `FileNames.mimeFor` (add the import)
- Modify: tests that construct `PhotoPrep()`, `FileShareCheck(...)` or call `ExifStripper.` (`grep -rn "PhotoPrep()\|FileShareCheck(\|ExifStripper\." core/data/src/test app/src/test feature/*/src/test`)

**Acceptance Criteria:**
- [ ] `grep -rn "android\.\|androidx\.exifinterface" core/data/src/main/kotlin/app/ottermsg/core/data/media/{PhotoPrep,ExifStripper,FileShareCheck,IncomingAttachments,FileNames}.kt` prints nothing.
- [ ] `AndroidPhotoPrep`, `AndroidExifStripper` and `AndroidThumbDecoder` contain the old method bodies verbatim. The review checks with `git diff -M` against `main`.
- [ ] Every place that used `FileShareCheck()` with defaults now gets the injected instance (Hilt `@Provides`). Call sites that are `object` functions take a `FileShareCheck` parameter without a default, and the callers pass the injected one.
- [ ] All `core:data`, `app` and `feature:*` unit tests pass with baseline counts (+1 from Task 3).

**Verify:** `$G testDebugUnitTest :app:assembleDebug` → BUILD SUCCESSFUL

**Steps:**

- [ ] **Step 1: ThumbDecoder**

`core/data/src/main/kotlin/app/ottermsg/core/data/media/ThumbDecoder.kt`:

```kotlin
package app.ottermsg.core.data.media

/** D147: true when a received thumbnail decodes as an image within the FileShareCheck limits (phone: BitmapFactory). */
fun interface ThumbDecoder { fun decodes(jpeg: ByteArray): Boolean }
```

Move the body of `IncomingAttachments.thumbOk` (the `runCatching { BitmapFactory … }` block) verbatim into
`src/android/kotlin/app/ottermsg/core/data/media/AndroidThumbDecoder.kt`:

```kotlin
package app.ottermsg.core.data.media

import android.graphics.BitmapFactory

object AndroidThumbDecoder : ThumbDecoder {
    override fun decodes(jpeg: ByteArray): Boolean = /* the old thumbOk body, verbatim, with t → jpeg */
}
```

- [ ] **Step 2: Move the thumbnail check into FileShareCheck**

Read `FileShareCheck.kt` and `IncomingAttachments.kt` (`thumbChecked`, `thumbOk`, `fileOrNull`, `restored`).
- Give `FileShareCheck` a constructor parameter `private val thumbs: ThumbDecoder`, placed last.
- Move `thumbChecked` into `FileShareCheck` as `fun withCheckedThumb(r: Result): Result`, calling `thumbs.decodes(t)`
  where `thumbOk(t)` was.
- In `IncomingAttachments`, make `fileOrNull(d, check)` and `restored(data, check)` call `check.withCheckedThumb(…)`
  where they called `thumbChecked(…)`, and remove the defaults `= FileShareCheck()` from their `check` parameters.
- Callers that relied on the default (`SnapshotCodec`, and any others the compiler names) receive a `FileShareCheck`
  through their `@Inject` constructor and pass it.
- In `DataModule.kt`, change the provider to
  `@Provides fun fileShareCheck(): FileShareCheck = FileShareCheck(thumbs = AndroidThumbDecoder)`, keeping any other
  arguments it passed.

Run: `$G :core:data:testDebugUnitTest`
Expected: compile errors only in tests that call `FileShareCheck(...)`. Add `thumbs = AndroidThumbDecoder` there;
the tests run under Robolectric, so the real decoder works. Then PASS with baseline counts.

- [ ] **Step 3: PhotoPrep interface**

Turn `class PhotoPrep @Inject constructor()` into `interface PhotoPrep` in `src/main`, keeping:
- the KDoc;
- nested types (`Prepared`, `Thumb`, `class Unreadable : Exception()` or whatever they are now);
- constants in `companion object`;
- `fun prepare(source: File, maxEdge: Int = MAX_EDGE): Prepared` and `fun thumb(source: File): Thumb`.

Move the implementation verbatim to `class AndroidPhotoPrep @Inject constructor() : PhotoPrep` in
`src/android/kotlin/app/ottermsg/core/data/media/AndroidPhotoPrep.kt` (`override` on both functions; private helpers
move with it; the default argument stays on the interface only). Add
`@Provides fun photoPrep(p: AndroidPhotoPrep): PhotoPrep = p` to `DataModule.kt`. In tests, `PhotoPrep()` →
`AndroidPhotoPrep()`.

- [ ] **Step 4: ExifStripper interface**

Turn `object ExifStripper` into `interface ExifStripper` in `src/main` with:

```kotlin
interface ExifStripper {
    fun mimeOf(file: File): String?
    fun strip(file: File, mime: String): Result
    // keep the existing Result type here, unchanged (sealed/enum exactly as now)
    companion object {
        // keep SUPPORTED and fun cleanable(mime: String) here, unchanged (they are pure)
    }
}
```

Move the rest verbatim (the KEEP list, the streaming container code, `mimeOf` and `strip` bodies) to
`object AndroidExifStripper : ExifStripper` in `src/android/kotlin/app/ottermsg/core/data/media/AndroidExifStripper.kt`.

**Desktop note (DSK2):** the container parsing is pure JVM. DSK2 may later move it back into shared code, keeping
only the `ExifInterface` tag write-back behind the seam. DSK1 does not split it, to keep the phone code verbatim.

In `MessageRepository`:
- add constructor parameter `private val stripper: ExifStripper`;
- replace `ExifStripper.mimeOf` → `stripper.mimeOf` and `ExifStripper.strip` → `stripper.strip`;
- keep `ExifStripper.cleanable(...)` (companion) and `ExifStripper.Result.*` as they are.

Add `@Provides fun exifStripper(): ExifStripper = AndroidExifStripper` to `DataModule.kt`. In tests that construct
`MessageRepository`, pass `AndroidExifStripper`. In `ExifStripperTest`, replace `ExifStripper.strip/mimeOf` with
`AndroidExifStripper.strip/mimeOf`.

- [ ] **Step 5: MIME from extension**

Remove `mimeFor` from `FileNames` in `src/main`. Create
`src/android/kotlin/app/ottermsg/core/data/media/FileMime.kt`:

```kotlin
package app.ottermsg.core.data.media

/** For «Открыть в…»: from the extension; unknown → octet-stream. (Moved verbatim from FileNames in DSK1.) */
fun FileNames.mimeFor(name: String): String =
    android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension(name)) ?: "application/octet-stream"
```

If `extension` is `private` in `FileNames`, make it `internal`. Then run
`grep -rn "FileNames.mimeFor\|mimeFor(" --include=*.kt . | grep -v /build/`. Callers in other modules keep the
same call text but need `import app.ottermsg.core.data.media.mimeFor`.

If a caller is in `core/data/src/main` (shared), stop and report it instead: shared code must not depend on it.

- [ ] **Step 6: Test everything**

Run: `$G testDebugUnitTest :app:assembleDebug`
Expected: PASS. Baseline counts +1.

- [ ] **Step 7: Commit**

```bash
git add -A core/data app feature
oc -m "data: photo, metadata, thumbnail and MIME seams; Android sides moved verbatim (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 5: `core:data` — picked files and the file/photo stores

**Goal:** The engine's file sending and file transfers stop using `Uri`, `ContentResolver`, `Bitmap` and MediaStore.
UI-facing stores that hand out Bitmaps and content Uris become Android adapters over shared engine classes, so
desktop gets the same download, cancel and save logic.

**Files:**
- Create: `core/data/src/main/kotlin/app/ottermsg/core/data/media/PickedFile.kt`
- Create: `core/data/src/android/kotlin/app/ottermsg/core/data/media/UriPickedFile.kt`
- Modify: `media/FileStore.kt` (split: shared `FileSender` takes `PickedFile`; `FileStore` interface (has `contentUri(): Uri`) moves to `src/android/kotlin/.../media/FileStore.kt`; shared types `SendFileResult`, `FreeSpace`, `DownloadResult`, `FileState`, `FileUi` stay in `src/main/kotlin/.../media/FileTypes.kt`)
- Modify: `messaging/MessageRepository.kt` (`sendFile(conversationId, file: PickedFile, caption)`; drop `queryNameAndSize` and `files.resolver`)
- Create: `core/data/src/main/kotlin/app/ottermsg/core/data/media/FileTransfers.kt` (shared: the non-Android parts of `MediaRepository`: `observeFile`, `observeFiles`, `downloadFile`, `cancel`, the reader used by `saveToDownloads`)
- Move: `media/MediaRepository.kt`, `media/PhotoLoader.kt`, `media/GallerySaver.kt`, `media/DownloadsSaver.kt` → `src/android/kotlin/.../media/` (`MediaRepository` delegates the moved methods to `FileTransfers`)
- Create: `core/data/src/main/kotlin/app/ottermsg/core/data/media/GallerySink.kt` (what `MediaTransfers` needs from `GallerySaver`)
- Modify: `media/MediaTransfers.kt` (`GallerySaver` → `GallerySink`)
- Modify: `media/MediaFiles.kt` (delete the temporary `resolver` from Task 3)
- Modify: the feature code that calls `FileSender.sendFile(…, uri, …)` (`grep -rn "sendFile(" feature app --include=*.kt`)
- Modify: `di/DataModule.kt`; tests that construct or fake these classes

**Acceptance Criteria:**
- [ ] After this task, `grep -rln "^import android\.\|^import androidx\.\(lifecycle\|exifinterface\|core\)\|android\.[a-z]*\.[A-Z]" core/data/src/main/kotlin` prints nothing.
- [ ] `MediaRepository`'s download, cancel and observe behaviour is the old code moved verbatim into `FileTransfers`, which `MediaRepository` calls. Reviewers diff the moved methods against `main`.
- [ ] `UriPickedFile` returns the same name and size as the old `queryNameAndSize`, with the same fallbacks, and opens the stream the same way.
- [ ] Features still call the `FileStore` / `PhotoStore` / `FileSender` APIs they used. The only feature change is
      wrapping the `Uri` with `UriPickedFile` (or an extension `FileSender.sendFile(conversationId, uri, caption, resolver)`, defined once in `src/android`).
- [ ] All unit tests pass with baseline counts (+1).

**Verify:** `$G testDebugUnitTest lintDebug :app:assembleDebug` → BUILD SUCCESSFUL

**Steps:**

- [ ] **Step 1: PickedFile**

`core/data/src/main/kotlin/app/ottermsg/core/data/media/PickedFile.kt`:

```kotlin
package app.ottermsg.core.data.media

import java.io.InputStream

/** DSK1: a file the user picked to send. Phone: a content Uri; desktop: a path. */
interface PickedFile {
    /** Display name and size in bytes; size -1 when unknown (the engine then measures while copying, as before). */
    fun nameAndSize(): Pair<String, Long>
    /** Opens the content, or null when it can't be read. */
    fun open(): InputStream?
}
```

`core/data/src/android/kotlin/app/ottermsg/core/data/media/UriPickedFile.kt`: move the body of
`MessageRepository.queryNameAndSize(uri)` verbatim into `nameAndSize()`, and the `resolver.openInputStream(uri)` call
into `open()`:

```kotlin
package app.ottermsg.core.data.media

import android.content.ContentResolver
import android.net.Uri

class UriPickedFile(private val resolver: ContentResolver, private val uri: Uri) : PickedFile {
    override fun nameAndSize(): Pair<String, Long> { /* old queryNameAndSize body, verbatim (resolver.query(uri, …)) */ }
    override fun open() = resolver.openInputStream(uri)
}
```

Keep the `runCatching { … }.getOrNull()` around `open()` at the call site in `MessageRepository`, exactly where it
was.

- [ ] **Step 2: FileSender takes PickedFile**

In shared `FileSender`, change `suspend fun sendFile(conversationId: Long, uri: Uri, caption: String)` to
`suspend fun sendFile(conversationId: Long, file: PickedFile, caption: String)` (same for `NONE`). In
`MessageRepository.sendFile`:
- `files.resolver.openInputStream(uri)` → `file.open()`;
- `queryNameAndSize(uri)` → `file.nameAndSize()`;
- delete `queryNameAndSize`;
- change nothing else.

Add once, in `src/android/kotlin/app/ottermsg/core/data/media/UriPickedFile.kt`:

```kotlin
/** The phone's call sites keep passing a Uri. */
suspend fun FileSender.sendFile(conversationId: Long, uri: Uri, caption: String, resolver: ContentResolver) =
    sendFile(conversationId, UriPickedFile(resolver, uri), caption)
```

Update each feature caller (`grep -rn "\.sendFile(" feature app --include=*.kt`) to pass
`context.contentResolver` (or `LocalContext.current.contentResolver` in Compose) as the last argument, and import the
extension. Delete the temporary `resolver` from `MediaFiles` (Task 3) and from `AndroidAppDirs`.

Run: `$G :core:data:testDebugUnitTest :feature:conversation:testDebugUnitTest`
Expected: compile errors in fakes of `FileSender` and in tests calling `sendFile(…, uri, …)`. Update the fakes to
the new signature. Tests that sent a `Uri` wrap it with `UriPickedFile(context.contentResolver, uri)`. Then PASS.

- [ ] **Step 3: Split the stores**

1. Create `src/main/kotlin/app/ottermsg/core/data/media/FileTypes.kt`. Move `SendFileResult`, `FileSender` (now
   Uri-free), `FreeSpace`, `DownloadResult`, `FileState` and `FileUi` into it verbatim from `FileStore.kt`.
2. Move what is left of `FileStore.kt` (the `FileStore` interface with `contentUri(): Uri?` and its `NONE`) to
   `src/android/kotlin/app/ottermsg/core/data/media/FileStore.kt`.
3. Create shared `FileTransfers` (`@Singleton class FileTransfers @Inject constructor(...)`). Move these
   `MediaRepository` members verbatim, including their private helpers and the constructor dependencies they use:
   - `observeFile`, `observeFiles`, `downloadFile` (with the free-space check), `cancel`;
   - the part of `saveToDownloads` that opens the reader: `FileReaders.share(…)` and `FileReaders.open(…)`, as
     `suspend fun openForSave(localId: Long): Pair<FileShare, FileReader>?`. Use the real reader type name.
   `MediaRepository` keeps the same public methods and calls `transfers.observeFile(id)` and so on.
   `saveToDownloads` calls `transfers.openForSave(id)`, then the `DownloadsSaver` part unchanged.
4. Create `GallerySink.kt`:

```kotlin
package app.ottermsg.core.data.media

/** What auto-save needs from the gallery (phone: MediaStore via GallerySaver; desktop: none). */
interface GallerySink {
    fun needsPermission(): Boolean
    suspend fun save(localId: Long): Boolean
}
```

   Make `GallerySaver` implement it (`override` on both; bodies unchanged). In `MediaTransfers`, change the
   constructor type `GallerySaver` → `GallerySink`. Add `@Provides fun gallerySink(g: GallerySaver): GallerySink = g`.
5. Move `MediaRepository.kt`, `PhotoLoader.kt`, `GallerySaver.kt` and `DownloadsSaver.kt` with `git mv` to
   `src/android/kotlin/app/ottermsg/core/data/media/`.

- [ ] **Step 4: Prove the shared folder is Android-free**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1
grep -rln "^import android\.\|^import androidx\.\(lifecycle\|exifinterface\|core\|work\)\|^import dagger\.hilt\|[^.a-z]android\.[a-z]*\.[A-Z]\|ApplicationContext" core/data/src/main/kotlin core/database/src/main/kotlin
```

Expected: no output. Anything printed is handled in this task with the same pattern: a shared interface plus the
old code moved verbatim to `src/android`.

- [ ] **Step 5: Test everything**

Run: `$G testDebugUnitTest lintDebug :app:assembleDebug`
Expected: PASS. Baseline counts +1; lint has no new issues compared with the baseline.

- [ ] **Step 6: Commit**

```bash
git add -A core/data feature app
oc -m "data: picked files and file transfers shared; stores become Android adapters (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 6: `core:data-jvm` — the engine builds and runs on desktop JVM

**Goal:** A plain-JVM module compiles all of `core/data/src/main/kotlin` against `core:database-jvm`, and runs the
engine's existing Android-free unit tests on plain JVM.

**Files:**
- Create: `core/data-jvm/build.gradle.kts`
- Create: `core/data-jvm/src/jvm/kotlin/app/ottermsg/core/data/platform/JvmAppDirs.kt` (a simple `AppDirs` over three folders, for tests and for DSK2)
- Create: `core/data-jvm/src/test/kotlin/app/ottermsg/core/data/JvmEngineSmokeTest.kt`
- Create: `core/data-jvm/jvm-tests.txt` (the list of shared test files that run on JVM)
- Modify: `settings.gradle.kts`

**Acceptance Criteria:**
- [ ] `:core:data-jvm:compileKotlin` succeeds. This proves the shared engine has no Android references.
- [ ] `:core:data-jvm:test` runs the smoke test and every `core/data/src/test` file listed in `jvm-tests.txt`. That list is every test file with no reference to Robolectric, `ApplicationProvider`, `android.` or `androidx.test`.
- [ ] The smoke test builds `MediaFiles(JvmAppDirs(tmp))` and an in-memory `OtterDatabase`, inserts the parts of a FILE message with `IncomingAttachments.insertParts`, and reads them back through `attachmentDao()`.

**Verify:** `$G :core:data-jvm:test` → BUILD SUCCESSFUL, tests > 1

**Steps:**

- [ ] **Step 1: Module**

`core/data-jvm/build.gradle.kts`:

```kotlin
plugins { alias(libs.plugins.kotlin.jvm) }
kotlin { jvmToolchain(21) }
// DSK1: the phone's shared engine sources, compiled for desktop JVM
sourceSets["main"].kotlin.srcDirs("../data/src/main/kotlin", "src/jvm/kotlin")
val jvmTests = file("jvm-tests.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
// only the listed shared tests are compiled for JVM: copied at build time from core:data, never committed twice
val syncJvmTests by tasks.registering(Sync::class) {
    from("../data/src/test/kotlin") { jvmTests.forEach { include(it) } }
    into(layout.buildDirectory.dir("jvmTests"))
}
sourceSets["test"].kotlin.srcDirs("src/test/kotlin", syncJvmTests)
dependencies {
    api(project(":core:signal")); api(project(":core:network")); api(project(":core:database-jvm"))
    implementation(libs.room.runtime)
    implementation(libs.zxcvbn)
    implementation("javax.inject:javax.inject:1")
    implementation(libs.coroutines.core)
    testImplementation(libs.junit); testImplementation(libs.coroutines.test)
}
```

Add `include(":core:data-jvm")` to `settings.gradle.kts`.

- [ ] **Step 2: Compile the shared engine**

Run: `$G :core:data-jvm:compileKotlin`
Expected: PASS. If it fails on an Android reference, that file was missed in Tasks 3–5. Fix it there, with the same
pattern, in this task's commit. If it fails on a library, add the JVM dependency: for example `tink` (JVM artifact
`com.google.crypto.tink:tink`) if shared code imports Tink directly and `core:crypto` doesn't export it with `api`.

- [ ] **Step 3: JvmAppDirs and the smoke test**

`core/data-jvm/src/jvm/kotlin/app/ottermsg/core/data/platform/JvmAppDirs.kt`:

```kotlin
package app.ottermsg.core.data.platform

import java.io.File

/** DSK1: AppDirs under one root (tests; DSK2 passes the per-user data folder). */
class JvmAppDirs(root: File) : AppDirs {
    override val files = File(root, "files").apply { mkdirs() }
    override val cache = File(root, "cache").apply { mkdirs() }
    override val noBackup = File(root, "no_backup").apply { mkdirs() }
}
```

`core/data-jvm/src/test/kotlin/app/ottermsg/core/data/JvmEngineSmokeTest.kt`. Before writing, read
`IncomingAttachments.insertParts(db, files, localId, f)` and what it needs: a message row first (look at how
`core/data/src/test` inserts a FILE message, e.g. in `TransferRows` or the M13 tests). Adapt the setup to the real
DAO method names, keeping this shape:

```kotlin
package app.ottermsg.core.data

import app.ottermsg.core.data.media.IncomingAttachments
import app.ottermsg.core.data.media.MediaFiles
import app.ottermsg.core.data.platform.JvmAppDirs
import app.ottermsg.core.database.JvmDatabases
import app.ottermsg.core.proto.FileShare   // use the real generated class/package
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** DSK1: shared engine code runs on desktop JVM against the JVM-built database. */
class JvmEngineSmokeTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun fileSharePartsAreStored() = runBlocking {
        val db = JvmDatabases.inMemory()
        val files = MediaFiles(JvmAppDirs(tmp.root))
        val localId = insertFileMessage(db)          // helper below: a FILE message row, as the M13 tests do it
        val share = FileShare.newBuilder().setName("a.pdf").setMime("application/pdf").setSize(3)
            .addParts(/* one part, built as the M13 receiver tests build it */).build()
        IncomingAttachments.insertParts(db, files, localId, share)
        assertEquals(1, db.attachmentDao().forMessageParts(localId).size) // use the real DAO query for a message's parts
        db.close()
    }
}
```

- [ ] **Step 4: The JVM test list**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1/core/data/src/test/kotlin
{ echo "# DSK1: shared engine tests that also run on plain JVM (no Robolectric/Android). Generated, then reviewed."
  grep -rL "Robolectric\|ApplicationProvider\|android\.\|androidx\.test" --include=*.kt . | sed 's|^\./||' | sort; } \
  > ../../../../data-jvm/jvm-tests.txt
cat ../../../../data-jvm/jvm-tests.txt
```

Some listed files are helpers used by Robolectric tests (fakes, fixtures). Keep a helper in the list if it compiles
on JVM. Remove any listed file that depends on an unlisted file, and note why in a `#` comment.

- [ ] **Step 5: Run**

Run: `$G :core:data-jvm:test`
Expected: PASS. Record in the report how many test classes and tests ran on JVM.

A shared test that passes on the phone but fails on JVM is a desktop finding, not a phone bug. Remove it from the
list with a `# fails on JVM: <reason>` comment and list it in the report. Don't change the phone code for it.

- [ ] **Step 6: Commit**

```bash
git add settings.gradle.kts core/data-jvm
oc -m "data-jvm: shared engine compiles and its Android-free tests run on desktop JVM (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 7: Version, full checks, and proof the phone did not change

**Goal:** Evidence that DSK1 changed nothing for phone users: full tests and lint, an unchanged schema, an in-place
upgrade from the M13 build with data intact, and the main emulator rows from M10–M13.

**Files:**
- Modify: `app/build.gradle.kts` (`versionCode` +1, `versionName` = next minor; 0.16.0 / 20 if M13's 0.15.0 / 19 is the latest)
- Create: `docs/dsk1-manual-test.md`
- Modify: `CHANGELOG.md` (new top entry, "Internal: engine split for the desktop app (DSK1); no visible change")

**Acceptance Criteria:**
- [ ] `$G testDebugUnitTest lintDebug :core:database-jvm:test :core:data-jvm:test --continue` succeeds. Counts are the baseline +1 (Robolectric), plus the JVM tests.
- [ ] The schema `13.json` sha256 equals the baseline, and no `14.json` exists.
- [ ] Emulator rows in `docs/dsk1-manual-test.md` all PASS:
  1. in-place upgrade on `m8_api34`: install the M13 debug APK, sign up `dsk1a_emu`, send text + photo + file to `dsk1b_emu`, then `adb install -r` the DSK1 debug APK. Chats, photos, the file, settings and the app lock are all still there, and new messages flow both ways;
  2. text, photo, «Без сжатия» photo, file 100 MB with notification, group message;
  3. backup to nodes, restore on a fresh install;
  4. location pin and a 15-min live share;
  5. audio call between the emulators;
  6. news delivered and shown;
  7. Android 11 (`m8_api30`) receive and download.
- [ ] No crash in `logcat -b crash`. No WARN/ERROR in the throwaway node logs related to the app.

**Verify:** `cat docs/dsk1-manual-test.md` → rows 1–7 PASS with dates; then owner rows 8–10 with "—"

**Steps:**

- [ ] **Step 1: Version and changelog**

Bump `versionCode` by 1 and `versionName` to the next minor in `app/build.gradle.kts`. Add the CHANGELOG entry
above the latest one, in the existing style.

- [ ] **Step 2: Full checks**

```bash
source /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/oc.sh
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1
$G testDebugUnitTest lintDebug :core:database-jvm:test :core:data-jvm:test assembleDebug --continue \
  > /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/dsk1-final.log 2>&1; echo rc=$?
sha256sum core/database/schemas/app.ottermsg.core.database.OtterDatabase/13.json; ls core/database/schemas/app.ottermsg.core.database.OtterDatabase/
```

Expected: rc=0 (re-run `NoCompressionTest` once if it is the only failure). The sha256 equals the baseline, and the
only schemas are `1.json` … `13.json`.

- [ ] **Step 3: Emulator acceptance (no Gradle from here until done)**

Reuse the M13 setup: `otter-android-m13/docs/m13-manual-test.md` (setup paragraph) and the scratch scripts in
`/tmp/claude-1000/-home-al-Documents-Projects-OttterMSG/804c241f-09cb-4e57-a773-235e8f324f5b/scratchpad/m13/emu/`
(nodes x/y on 127.0.0.1 with plain endpoints, `adb reverse`, throwaway devadmin). Build fresh nodes from
`otter-server` main with `nice -n 15 go build` only.

For row 1 the M13 debug APK is needed. Build it from the `otter-android` main checkout **before** booting any
emulator (`$G :app:assembleDebug` there), and copy it to the scratchpad. Never connect to the owner's servers.
Run the rows, writing `docs/dsk1-manual-test.md` as in M13 (numbered rows, PASS/FAIL, date, what was observed), and
add owner phone rows:
- 8: the update installs over 0.15.0 on a real phone, and chats are intact;
- 9: a file and a photo send and arrive;
- 10: a call works.

Shut the emulators down with `adb -s … emu kill` and kill the nodes.

- [ ] **Step 4: Commit**

```bash
git add app/build.gradle.kts CHANGELOG.md docs/dsk1-manual-test.md
oc -m "app <next version>: DSK1 engine split, no visible change; manual test (D152)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 8: Final review, release build, hand-over (do NOT stop to ask before the build)

**Goal:** A reviewed branch, a signed phone APK in `otter-server/dist`, a release log, and the rollout commands
for the owner. Merge only when the owner says "merge".

**Files:**
- Create: `~/Documents/Projects/OttterMSG/otter-server/dist/otter-app_<version>.apk`; append `dist/SHA256SUMS`
- Create (optional, owner choice at rollout): `~/Documents/Projects/OttterMSG/otter-server/dist/news/<version>.md`
- Create: `~/Documents/otter-private/releases/<date>-<version>.md`
- Modify: `otter-desktop/docs/superpowers/plans/2026-11-29-dsk1-engine-split.md.tasks.json` (all completed)

**Acceptance Criteria:**
- [ ] A whole-branch review (`git diff main...dsk1-split`) confirms every moved Android body is verbatim, and that
      no shared file references Android. Its findings are fixed and re-reviewed.
- [ ] The release APK is signed with the release certificate `bb8b806c…6153d`, arm64-v8a only, and has the new versionCode.
- [ ] The release log has the sha256, cert, commits, test counts and emulator results.
- [ ] Hand-over gives the APK path, the sha256 and the rollout commands. Nothing is merged or pushed.

**Verify:** `apksigner verify --print-certs dist/otter-app_<version>.apk | grep -m1 SHA-256` → `bb8b806c…6153d`

**Steps:**

- [ ] **Step 1: Whole-branch review** by a reviewer subagent with the diff, this plan and the spec. It checks
  verbatim moves (`git diff -M main...dsk1-split --stat` and per-file `git diff -M`) and the shared folder rule, then
  re-reviews after fixes.

- [ ] **Step 2: Release build**

```bash
cd ~/Documents/Projects/OttterMSG/otter-android-dsk1 && ln -s ../otter-android/release.jks release.jks && \
  JAVA_HOME=~/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 nice -n 15 ./gradlew --max-workers=4 \
  -PotterKeystore=../otter-android/keystore.properties assembleRelease; rm release.jks
V=$(grep -o 'versionName = "[^"]*"' app/build.gradle.kts | cut -d'"' -f2)
cp app/build/outputs/apk/release/app-release.apk ../otter-server/dist/otter-app_$V.apk
cd ../otter-server/dist && sha256sum otter-app_$V.apk | tee -a SHA256SUMS
AS=$(ls -d ~/Android/Sdk/build-tools/*/ | sort -V | tail -1)
${AS}apksigner verify --print-certs otter-app_$V.apk | grep -m1 SHA-256
${AS}aapt2 dump badging otter-app_$V.apk | grep -E "^package|native-code"
```

If the build asks for a passphrase, stop and give the owner the command. Never ask for the passphrase in chat.

- [ ] **Step 3: Release log and tasks file.** Write `~/Documents/otter-private/releases/<date>-<version>.md`
  (same layout as `2026-11-28-0.15.0.md`). Mark every task completed in the `.tasks.json` and commit it in
  `otter-desktop` with `oc`.

- [ ] **Step 4: Hand-over to the owner**
  - APK path and sha256.
  - Rollout:
    ```
    cd ~/Documents/Projects/OttterMSG/otter-server
    deploy/release-apk.sh <version> dist/otter-app_<version>.apk          # or add --no-news
    ```
    No node upgrade.
  - The news choice: one line «Внутренние улучшения», or `--no-news`.
  - Phone rows 8–10.
  - On "merge": `--no-ff` merge of `dsk1-split` into `otter-android` main through a temporary worktree, the
    secrets-check, then push. Same recipe as M13.

---

## Self-review notes

- **Spec coverage:**
  - DSK1 bullets: seams (Tasks 3–5), Hilt stays on the phone (Tasks 3–5), proof list (Task 7), release (Task 8).
  - "Engine tests run on JVM": the Android-free subset in Task 6. The Robolectric-backed rest is a DSK2 task, through a per-platform test database factory.
- **Deliberately not in DSK1:** the encrypted desktop database (D154, DSK2), splitting `ExifStripper`'s pure parser
  into shared code (DSK2), and Tink's JVM artifact choice for desktop (DSK2).
