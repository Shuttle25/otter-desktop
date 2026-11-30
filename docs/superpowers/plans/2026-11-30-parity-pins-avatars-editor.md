# Desktop parity with the phone 0.19.0: pins, profile photos and the photo editor (Otter Desktop 0.2.0)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers-extended-cc:subagent-driven-development (recommended) or superpowers-extended-cc:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The desktop app gets what the phone gained after DSK2:
- M14 photo editor (D159);
- M15 pinned messages (D161);
- M16 profile photos (D162).

**Architecture:**
- **Engine:** nothing changes in the engine. `otter-android` main (813bab5) already has `PinRepository`/`PinStore`, `AvatarRepository`/`AvatarSender`, `PhotoEdit`/`CropGeometry`, the Room v15 tables and the receivers.
  - The desktop links that engine through `includeBuild`, and its Dagger graph already builds them.
  - Incoming pins and photos are **already stored** on the desktop today; only the UI is missing.
  - A `SYSTEM_PIN` row currently renders as an empty bubble.
- **Desktop:** adds its own Compose UI for these features plus one platform piece: `DesktopPhotoPrep` learns `prepare(source, maxEdge, edit, quality)`. The phone's UI code lives in Android modules, so it is re-implemented here, mirroring its pure logic.

**Tech Stack:**
- Kotlin 2.2.21, Compose Multiplatform desktop (Material 3);
- Skia (`org.jetbrains.skia.Image`) for decoding JPEGs to `ImageBitmap`;
- ImageIO for the editor render;
- JUnit 4 and Compose desktop UI tests.

**Phone sources to mirror** (read them, don't copy Android APIs):
- **Pins (`otter-android`):**
  - `feature/conversation/src/main/kotlin/app/ottermsg/feature/conversation/`: `Pins.kt`, `PinStrip.kt`, `PinDialogs.kt`, `PinnedListScreen.kt`, and `ConversationViewModel.kt` (pins and photoEdit parts);
  - `core/data/src/main/kotlin/app/ottermsg/core/data/pins/` (`PinRepository`, `PinStore`, `PinRules`).
- **Editor:**
  - `feature/conversation/.../PhotoEditorScreen.kt` and `PhotoPreview.kt`;
  - `core/data/.../media/CropGeometry.kt`, `PhotoEdit.kt` and `PhotoPrep.kt`;
  - `core/data/src/android/.../media/AndroidPhotoPrep.kt` (the edit render).
- **Avatars:**
  - `app/src/main/java/app/ottermsg/avatar/AvatarPhotoCache.kt`;
  - `core/ui/.../components/AvatarPhotos.kt` and `OtterAvatar.kt`;
  - `feature/settings/.../ProfileStore.kt` (`makeAvatar`), `ProfileScreen.kt` and `ProfileViewModel.kt`;
  - `feature/media/.../AvatarViewerScreen.kt`;
  - `core/data/.../avatar/`.
- **Strings:** the `values/strings.xml` (ru) and `values-en/strings.xml` of those features. Reuse their texts word for word.

**Decisions** (from `~/Documents/Projects/OttterMSG/docs/00-decisions.md` D159–D162, adapted to the desktop):
- **Editor:** the same editor and `PhotoEdit` as the phone. The mouse drags the frame and its handles, and the wheel zooms the view (1–4×).
  - Esc means «Отмена», Enter means «Готово».
  - The desktop never has «Сделать фото» (no camera).
- **Pins:**
  - Right-click menu «Закрепить» / «Открепить» with the phone's dialogs.
  - A strip under the conversation header.
  - «Все закреплённые» opens a «Закреплённые сообщения» view in the right panel, like Photos/Files.
  - A click on a pin anywhere uses the existing `ConversationModel.showInChat` jump + highlight.
- **Profile photos:**
  - `Avatar()` shows a person's photo when one is stored for its `seed` (user id); family/news art is unchanged.
  - Settings → Профиль: «Выбрать фото» opens a file chooser, then the round 1:1 editor. «Удалить фото» asks first.
  - A click on the big avatar opens a full-window viewer with no save; the contact panel's avatar works the same way.
- **Initials** are sized in dp (D160 rule 6), so the text never outgrows the circle. The other D160 alignment rules are phone-screen fixes with no desktop counterpart.

---

## Ground rules for every task

- **Repo:** `~/Documents/Projects/OttterMSG/otter-desktop`, branch `parity` (already checked out). Never edit `otter-android`. If the engine seems to need a change, stop and report.
- **Shell:** `source /tmp/claude-1000/-home-al-Documents-Projects-OttterMSG-otter-desktop/fc19c0be-5af7-47e2-ba1c-255088f5c93d/scratchpad/oc.sh`
  - It gives `oc` (commit dated `2026-11-30T12:00:NN+0000`) and `$G` (low-priority `./gradlew`).
  - It sets `JAVA_HOME` to Temurin 21. The system JDK 25.0.5.1 makes the Kotlin compiler fail with `IllegalArgumentException: 25.0.5.1`.
- **Gradle:** one Gradle job at a time on this laptop. Never two in parallel, never in the background while another runs.
  - Targeted tests: `$G :app:test --tests '<pattern>' -q`
  - Compile: `$G :app:compileKotlin -q`
- **Commits:**
  - `git add <files>` (never `-A`), then `oc -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - The repo is PUBLIC: NO `Claude-Session:` trailer, no absolute home-directory paths in files (write `~/`), never push.
- **Runs and data:** never run the app against the real data dir or keyring, and never contact real servers. Tests use temp dirs and fakes.
- **Style:**
  - Follow the existing desktop code. Concise KDoc on public things, with D-numbers (D159/D161/D162).
  - Strings go in `app/src/commonMain/composeResources/values/strings.xml` (English) and `values-ru/strings.xml` (Russian). Check the actual resource dir: `ls app/src`.
  - Use the existing `ui/theme/Menus.kt` components for menus. Dialogs follow existing desktop dialogs (`grep -rn "AlertDialog" app/src/main`).
- **Screenshots:** if a UI change alters existing baselines in `ScreenshotsTest`, inspect them. Re-record only intended changes (`-Dotter.recordScreenshots=true`) and say which ones changed.

---

### Task 1: Pins — mapping, model and graph

**Goal:** `ConversationModel` exposes the chat's visible pins and pin/unpin actions. `SYSTEM_PIN` rows map to pin lines instead of empty bubbles.

**Files:**
- Create: `app/src/main/kotlin/app/ottermsg/desktop/ui/main/Pins.kt` with:
  - `PinSnippet`, `PinUi`, `PinLineUi`;
  - `pinSnippet(m)`, `pinUis(...)`, `pinLine(...)`, `clipSnippet(...)`, `PIN_LINE_SNIPPET = 40`.

  Mirror the phone's `Pins.kt` pure functions. The composable text helpers come in Task 2.
- Modify `ui/main/ConversationModel.kt`:
  - `MessageUi` gets `pinLine: PinLineUi?` and `pinnable: Boolean`, and `isEvent` includes `pinLine`;
  - `conversationUi(...)` takes `pins: List<PinEntity> = emptyList()`;
  - `ConversationUi` gets `pins: List<PinUi>` and `canSharePins` (`!isNews && canWrite`);
  - `lastIncomingId` skips `SYSTEM_PIN`;
  - `pinnable = kind in PinRepository.PINNABLE && (kind != NEWS || isNews)`.
- Modify `ConversationModel`:
  - new constructor parameter `pins: PinStore = PinStore.NONE`, with `pins.observe(conversationId)` combined into the ui flow;
  - `fun pin(localId, shared)`, `fun unpin(localId, everyone)` (run in `work`, like sends);
  - `pinIndex: StateFlow<Int>`;
  - `fun onPinStripTap()`, which calls `showInChat(id)` for the current pin and advances to the next older one, cycling as on the phone.
- Modify `di/DesktopModule.kt`: `@Provides fun pinStore(r: PinRepository): PinStore = r`.
- Modify `di/DesktopComponent.kt`: `fun pins(): PinStore`.
- Modify: where `ConversationModel` is constructed (`grep -rn "ConversationModel(" app/src/main`), pass `component.pins()`.
- Test: `app/src/test/kotlin/app/ottermsg/desktop/ui/main/PinsTest.kt`. Look at existing `ConversationModelTest` for fakes.

**Acceptance Criteria:**
- [ ] `pinSnippet`:
  - text → Text;
  - photo → Photo(caption);
  - file → File(name) via `FileReaders.share`;
  - location → Location;
  - news → News(ru, en);
  - null → Gone.
- [ ] `pinUis` keeps the pin order, drops pins whose message is missing, and names the sender: "" for mine, the contact name in groups, the title in 1:1.
- [ ] `pinLine` parses `PinMessage` from `systemData`. Its actor is null for outgoing, and a target that isn't stored → Gone.
- [ ] `clipSnippet` never splits a surrogate pair and appends «…».
- [ ] A `SYSTEM_PIN` message gives a `MessageUi` with `pinLine != null`. It breaks bubble series (isEvent) and is never `lastIncomingId`.
- [ ] `ConversationModel` with a fake `PinStore`:
  - `ui.pins` follows the store;
  - `pin`/`unpin` call through;
  - `onPinStripTap` cycles 0→1→…→0 and sets `jumpTo`/`highlight` to that pin's localId.
- [ ] The Dagger graph compiles; existing tests stay green.

**Verify:** `$G :app:test --tests '*PinsTest' --tests '*ConversationModel*' -q` → pass

**Steps:**
- [ ] Write `PinsTest` (pure mapping + model with fake `PinStore`, `MessageEntity` built like other tests) → run → fails.
- [ ] Implement `Pins.kt` and the model/DI changes → run → passes; `$G :app:compileKotlin -q`.
- [ ] Commit `desktop: pins in the conversation model (D161)`.

---

### Task 2: Pins — menu, dialogs, strip, lines and the pinned list

**Goal:** A user can pin and unpin from the message menu, see the strip and the silent lines, and open «Закреплённые сообщения».

**Files:**
- Modify `ui/main/Pins.kt`: add the composables
  - `pinSnippetText(s, max)`: the language comes from the app's locale, the way the desktop picks the news language today;
  - `pinLineText(l)`.
- Create `ui/main/PinStrip.kt`:
  - `PinStrip(pins, index, onTap, onOpenList)`: the phone's look, adapted. A ≥ 48 dp row on the surface tone; the segmented 3 dp primary/outline bar (≤ 4 segments); the label «Закреплённое сообщение» or «Закреплено · 2 из 3»; a one-line snippet; and a list icon button «Все закреплённые» with a tooltip.
  - Pointer hand on hover; test tags `pin_strip` and `pin_strip_list`.
- Create `ui/main/PinDialogs.kt`:
  - `PinChoiceDialog(peerName, isGroup, onChoice, onDismiss)`: «Закрепить сообщение?» with «У обоих» (1:1) or «У всех» (group), then «Только у меня» and «Отмена», stacked;
  - `UnpinChoiceDialog`: «Открепить сообщение?» with «Открепить у всех», «Только у меня» and «Отмена».
- Modify `ui/main/Bubbles.kt` (message `ContextMenu`): «Закрепить» when `pinnable` and not pinned; «Открепить» when pinned (`ui.pins.any { it.localId == id }`). Test tags `menu_pin` and `menu_unpin`.
  - **Pin:** if `ui.canSharePins`, show the dialog; otherwise pin locally at once (`pin(id, false)`).
  - **Unpin:** if the pin is `shared` and `canSharePins`, show the unpin dialog; otherwise `unpin(id, false)`.
- Modify `ui/main/Conversation.kt`:
  - the strip sits under the header when `ui.pins` isn't empty;
  - `pinLine` items render through `SystemLine(pinLineText(...))`.
- Modify `ui/panel/PanelModel.kt`, `RightPanel.kt` and `SharedMediaTabs.kt` (whichever owns the Photos/Files views):
  - a «Закреплённые сообщения» view listing `ui.pins` newest first: sender («Вы» for mine), the snippet, and the time;
  - a click calls `onShowInChat(localId)`;
  - empty state «Нет закреплённых сообщений»;
  - the strip's list icon opens the panel on this view. Mirror how the profile panel opens a media tab.
- Strings (en + ru): every `pin_*`, `unpin_*` and `pins_*` string from the phone's `feature/conversation` strings.
- Tests:
  - `PinUiTest` (Compose desktop UI tests): the menu shows Pin/Unpin correctly; the 1:1 dialog says «У обоих» and the group dialog «У всех»; the strip label and cycling; a pin line's text;
  - the list click calls show-in-chat;
  - add a `pinStrip` screenshot to `ScreenshotsTest` (light + dark, like the others).

**Acceptance Criteria:**
- [ ] News chat: the menu pins locally with no dialog. A group I left: local only.
- [ ] The strip shows newest first; each click jumps to the message and moves to the next older pin.
- [ ] Lines read «Вы закрепили «…»» or «Анна закрепил(а) «…»» (clipped to 40) and never as a bubble.
- [ ] The Russian UI shows the Russian strings, the English UI the English ones.
- [ ] Existing screenshots unchanged unless intended; new baselines recorded and looked at.

**Verify:** `$G :app:test --tests '*Pin*' --tests '*ScreenshotsTest' -q` → pass

**Steps:** write UI tests → fail → implement → pass → commit `desktop: pin menu, dialogs, strip, lines and list (D161)`.

---

### Task 3: Photo edit render in DesktopPhotoPrep

**Goal:** `DesktopPhotoPrep.prepare(source, maxEdge, edit, quality)` applies crop, quarter turns and mirror at full resolution, like `AndroidPhotoPrep`.

**Files:**
- Modify: `app/src/main/kotlin/app/ottermsg/desktop/platform/DesktopPhotoPrep.kt`.
- Test: `app/src/test/kotlin/app/ottermsg/desktop/platform/DesktopPhotoPrepEditTest.kt`. See the existing `DesktopPhotoPrep` tests for how images and EXIF fixtures are made.

**Algorithm** (the phone's, on ImageIO):
1. `edit == null || edit.isIdentity` → the existing path at `quality` (refactor `prepare(source, maxEdge)` to call `prepareQuality(source, maxEdge, QUALITY)`).
2. Raw w×h from the reader. `degrees = ImageFiles.rotationDegrees(ImageFiles.orientation(source))`, then `turns = (CropGeometry.exifTurns(degrees) + edit.rotation) % 4`.
3. `s = CropGeometry.toSource(edit.crop, turns, edit.flipH)`, which gives the region in raw pixels. Clamp it as on the phone and throw `Unreadable` when it is empty.
4. Sample = largest power of 2 with `max(rw, rh) / (sample*2) >= maxEdge`. Read with `ImageReadParam.sourceRegion = rect` + subsampling, then `opaque()`. If region reading fails, decode the whole subsampled image and cut.
5. Apply `turns` CCW quarter turns, then a horizontal mirror when `flipH`. This matches Android's `Matrix().postRotate(-90f * turns); postScale(-1f, 1f)` order.
6. `scaleDown(maxEdge)`, `compress(quality)` (no metadata), and the thumbnail as before.

**Acceptance Criteria:**
- [ ] Identity edit → same output dimensions as `prepare(source, maxEdge)`.
- [ ] A 400×200 image with quadrants of distinct colours:
  - crop `NRect(0,0,.5,1)` → 200×200 showing the left half;
  - one CCW turn → 200×400 with the top-right quadrant now top-left;
  - `flipH` → left and right swapped.

  Check colours at the quadrant centres with a JPEG tolerance.
- [ ] A source with EXIF orientation 6 (90° CW) + identity crop → the same as the oriented image. With a crop, the crop applies to what the user saw (oriented).
- [ ] `ORIGINAL_EDIT_EDGE/QUALITY` honoured; output has no EXIF/APP1 segment.
- [ ] `MessageRepository.sendPhoto(..., edit)` path works: an existing send test with an edit succeeds instead of `Unreadable`, if such a test is easy to add; otherwise the unit tests above suffice.

**Verify:** `$G :app:test --tests '*PhotoPrep*' -q` → pass

**Steps:** tests → fail → implement → pass → commit `desktop: photo edits rendered at full resolution (D159)`.

---

### Task 4: Photo editor UI and the send flow

**Goal:** «Изменить» in the photo send sheet opens the editor. The edit is sent with the photo (compressed or «Без сжатия»).

**Files:**
- Create `ui/main/PhotoEditor.kt`: `PhotoEditor(preview: ImageBitmap, fullWidth, fullHeight, initial: PhotoEdit, onCancel, onDone, fixedRatio: Float? = null, round: Boolean = false)`. It mirrors the phone's `PhotoEditorScreen`:
  - Layout and controls:
    - black full-window overlay (above the main window content, like `PhotoViewer`);
    - top row «Отмена» · «Сбросить» · «Готово»;
    - canvas with dimmed outside, the frame, corner/edge handles and thirds while dragging, and round mode;
    - ratio chips (Свободно · Исходный · 1:1 · 4:3 · 3:4 · 16:9) unless `fixedRatio`;
    - «Повернуть» and «Отразить» buttons.
  - Input:
    - mouse drag on handles or inside the frame (`CropGeometry.drag`), with the hit radius at 12 dp;
    - the mouse wheel zooms the view 1–4× around the pointer; dragging outside the frame pans when zoomed;
    - Esc means cancel, Enter means done;
    - resize/move cursors on handles.
  - Test tags `photo_editor`, `photo_editor_canvas`, `photo_editor_frame`.
  - `preview` is the oriented image ≤ 2048 px; turning and mirroring of the preview are done in Compose (`graphicsLayer` or by drawing into an `ImageBitmap`).
- Modify `ui/main/ConversationModel.kt`:
  - `photoEdit: StateFlow<PhotoEdit?>` and `fun setPhotoEdit(e)` (identity → null);
  - reset on a new pick, a cancel or a send;
  - pass `edit` to `store.sendPhoto(...)` and `fileSender.sendOriginalPhoto(..., asIs, edit)`;
  - an edited photo that comes back null/`Unreadable` emits an `EditFailed` event (a snackbar «Не удалось изменить фото»), and the sheet stays open.
- Modify `ui/main/Attach.kt` (the photo send sheet):
  - an «Изменить» button (test tag `photo_edit`);
  - «Изменено» under the preview when an edit is set;
  - the preview shows the edit applied: render it with the same turn/mirror/crop in Compose, or show the edited crop via `CropGeometry`.
  - A helper decodes the oriented preview ≤ 2048 px (desktop `PhotoDecoder`/`ImageFiles`) along with the full oriented size.
- Strings: `photo_edit*`, `photo_ratio_*` and `photo_edited` from the phone (en + ru).
- Tests:
  - `PhotoEditorTest` (UI): dragging the bottom-right handle shrinks the frame; 1:1 makes the frame square; rotate swaps the frame; reset is disabled when unchanged; Esc cancels; Enter returns the edit;
  - `PhotoEditVmTest`: the edit is passed through on both send paths and cleared after a send or cancel;
  - a screenshot `photoEditor`.

**Acceptance Criteria:**
- [ ] Pick → «Изменить» → crop 1:1 → «Готово» → «Отправить» sends a square photo (verified via the fake store receiving the edit; Task 3 covers the pixels).
- [ ] «Без сжатия» + an edit calls `sendOriginalPhoto` with the edit and never shows the «Сжать / как есть» question for it.
- [ ] Cancelling the sheet drops the edit; a new photo starts unedited.

**Verify:** `$G :app:test --tests '*PhotoEdit*' --tests '*ScreenshotsTest' -q` → pass

**Steps:** tests → fail → implement → pass → commit `desktop: photo editor in the send sheet (D159)`.

---

### Task 5: Profile photos everywhere a person's avatar is drawn

**Goal:** Stored profile photos (mine and contacts') replace initials in every person avatar and update live.

**Files:**
- Create `ui/components/AvatarPhotos.kt` (or `ui/main/`, next to `Avatar`):
  - `interface AvatarPhotos { fun small(userId: ByteArray): ImageBitmap? }`, `NoAvatarPhotos`, `LocalAvatarPhotos` (`staticCompositionLocalOf`);
  - `DesktopAvatarPhotos(source: Flow<List<AvatarEntity>>, scope, decodeOn, applyOn)`, which mirrors the phone's `AvatarPhotoCache`:
    - a snapshot-state map keyed by lowercase hex;
    - decode only changed versions;
    - removals drop the entry;
    - decode = Skia `Image.makeFromEncoded(jpeg)`, scaled so the long edge is ≤ 256 px (never up), → `ImageBitmap`;
    - a failed decode gives no entry.
- Modify `ui/main/Common.kt` `Avatar(...)`:
  - if neither news nor family and `LocalAvatarPhotos.current.small(seed)` exists, draw it `ContentScale.Crop`, clipped to a circle (test tag `avatar_photo`);
  - initials get `fontSize` from dp (`with(LocalDensity.current) { (size * 0.38f).toSp() }`) and `lineHeight = TextUnit.Unspecified` (test tag `avatar_initials`).
- Modify `di/DesktopComponent.kt`: `fun avatars(): AvatarRepository`.
- Modify: the app root (`ui/AppRoot.kt` / `Main.kt`, where `OtterTheme` is provided after the engine starts) provides `LocalAvatarPhotos` with a `DesktopAvatarPhotos(component.avatars().observePhotos(), appScope, Dispatchers.Default, Dispatchers.Main)` created once per engine.
- Check: every `Avatar(` call site for a person passes the user id as `seed`. 1:1 chat rows/header use `peerUserId`; group rows use the group id, which never matches. Fix any person call site that passes something else.
- Tests:
  - `AvatarPhotosTest`: a decode of a real JPEG made with ImageIO; scaled ≤ 256; update/remove/version change; a bad JPEG gives no entry;
  - an `Avatar` UI test: photo shown when provided, initials otherwise, family/news art unaffected;
  - a screenshot of the chat list with one photo avatar.

**Acceptance Criteria:**
- [ ] A contact's photo shows in the chat list, conversation header, profile panel, group member lists, new chat/new group lists and settings profile. It changes live when the row changes.
- [ ] Groups, news and family chats keep their art or initials.
- [ ] Initials stay inside the circle at all sizes.

**Verify:** `$G :app:test --tests '*Avatar*' --tests '*ScreenshotsTest' -q` → pass

**Steps:** tests → fail → implement → pass → commit `desktop: profile photos in avatars (D162)`.

---

### Task 6: My profile photo (choose, edit round, remove) and the photo viewer

**Goal:** Settings → Профиль can set and remove my photo, and a click on a big avatar shows the photo full-window.

**Files:**
- Modify `ui/settings/SettingsModel.kt` (or the profile part of it):
  - `photo: StateFlow<ByteArray?>` (`avatars.observeMine()`);
  - `suspend fun setPhoto(file, edit): Boolean`, which runs `makeAvatar { q -> prep.prepare(file, AvatarRules.EDGE, edit, q).jpeg }` and then `avatars.setMine(jpeg)`;
  - `removePhoto()`;
  - events Saved/Failed for the snackbars «Фото обновлено» / «Не удалось сохранить фото».
  - `makeAvatar` is copied from the phone's `ProfileStore.kt` into a desktop file with the same KDoc: try `AvatarRules.QUALITIES` in order until `AvatarRules.valid`, null on an exception.
- Modify `ui/settings/SettingsScreens.kt` (profile page around the big avatar):
  - buttons «Выбрать фото» and, when a photo exists, «Удалить фото»;
  - «Выбрать фото» uses the same file chooser the attach button uses (images only), then the `PhotoEditor` in `fixedRatio = 1f, round = true` mode, then save;
  - «Удалить фото» confirms with «Удалить фото профиля?» (Удалить / Отмена);
  - a click on the big avatar opens the viewer when a photo exists.
- Create `ui/main/AvatarViewer.kt`: a full-window black overlay with the photo fitted (decoded from the full JPEG), a close button «Закрыть», and Esc/click to close. No save or share.
- Modify `ui/panel/ProfilePanel.kt`: a click on the contact's avatar opens the viewer when they have a photo (`component.avatars().jpeg(userId)`).
- Strings: `profile_photo_*` and `avatar_viewer_close` (en + ru).
- Tests:
  - `makeAvatar`: q85 too big → q75 used; all invalid → null; exception → null;
  - a model test with a fake/real-temp-file prep: a 1000×700 photo + 1:1 edit → a valid ≤ 640×640 JPEG passed to `setMine` (use the real `DesktopPhotoPrep` and a fake avatar sink);
  - UI test: «Удалить фото» appears only with a photo and confirms first; the viewer opens and closes with Esc.

**Acceptance Criteria:**
- [ ] Choosing a photo → round editor → «Готово» stores my photo: `AvatarRules.valid` holds, ≤ 640 px, and `fanOut` happens through the engine.
- [ ] Remove → confirm → my photo is gone and initials are back.
- [ ] Viewer for my and a contact's photo; no save action.

**Verify:** `$G :app:test --tests '*ProfilePhoto*' --tests '*AvatarViewer*' --tests '*MakeAvatar*' -q` → pass

**Steps:** tests → fail → implement → pass → commit `desktop: my profile photo and the photo viewer (D162)`.

---

### Task 7: Version, docs, full check

**Goal:** Otter Desktop 0.2.0 documented and fully tested.

**Files:**
- Modify `app/build.gradle.kts`: `appVersion = "0.2.0"`.
- Modify `CHANGELOG.md`: add a `## 0.2.0 — pins, profile photos, photo editor` section on top, in the style of 0.1.0. Remove «Not in scope» items that no longer apply, if any.
- Create `docs/parity-manual-test.md`: manual rows for pins (1:1 and group, with the phone), profile photos (set/remove, a contact's arriving from the phone), and the editor (crop/turn/mirror, «Без сжатия»). Same table style as `docs/dsk2-manual-test.md`.
- Modify the spec `docs/superpowers/specs/2026-11-29-dsk-desktop-design.md`: a short «After DSK2: parity 0.2.0» note listing D159/D161/D162 on the desktop.

**Verify:**
- `$G :app:test -q`: everything passes (report the counts);
- `$G :app:createDistributable -q` succeeds.

**Steps:** edit → full test run → distributable → commit `desktop 0.2.0: changelog, manual test rows`.
