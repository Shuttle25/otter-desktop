# DSK2 manual test (desktop app ↔ Android phone)

Desktop app 0.1.0, the jpackage app image built from `5d5af25` (branch `dsk2`, `app/build/compose/binaries/main/app`);
phone: debug build 0.16.0 (20) of `otter-android` branch `dsk2-engine` (`233ee9d`, with the DSK2 engine changes). Both
built before the emulator was started; no Gradle ran while it was up. Rows 1–8 ran on 2026-11-29 on the development PC;
"—" = not run yet (owner: the real laptop and a Windows VM).

Note: every row ran on the app image built from `5d5af25`. The later `e31456c` (`jdk.localedata` bundled, the theme row
in appearance) was checked by the unit tests and by the runtime image's `release` modules list only; Russian dates on
the image must be re-checked in the owner's laptop row.

Setup: the DSK1 throwaway two-node network `x`/`y` in a scratch directory (dev passphrase, `--plain` endpoints on
**127.0.0.1**, `[mesh] allow_plain`, no FCM key), as in `otter-android/docs/dsk1-manual-test.md`. The phone reaches `x`
only through `adb reverse tcp:9381`; the desktop connects to `x` directly on loopback. Invites from the throwaway
`otter-admin` build with an in-memory keyring; news signed with the network's own throwaway news key. The owner's
servers were never contacted.

**Desktop**: the app image's launcher inside a nested X server (`Xephyr :5 -screen 1200x800`, no window manager),
driven with XTest (clicks, keys, `xwd` screenshots). Scratch data only, through `JAVA_TOOL_OPTIONS` (the launcher
ignores `JDK_JAVA_OPTIONS`): `-Dotter.dataDir=<scratch> -Dotter.keyStore=none -Dotter.allowPlaintext=true
-Dotter.downloadsDir=<scratch>/dl -Duser.language=ru -Dskiko.renderApi=SOFTWARE`. So the app asked for a start
password (`keyStore=none`), set at first launch. `~/.local/share/otter-desktop`, `~/.cache/otter-desktop` and
`~/.config/otter-desktop` were never created, and the login keyring was not written (its mtime is from before the run).
UI in Russian, account `dsk2desk` («DSK2 Desk»). The GTK file chooser opened by «Фото» / «Файл» needed an explicit
`XSetInputFocus` (no WM), then Ctrl+L and the full path.

**Phone**: emulator `m8_api34` (Android 14), headless, fresh install (`adb install -g`), app language English (Russian
originals in «»), account `dsk2phone` («DSK2 Phone»), joined with its own `invite bootstrap` link. Without FCM the phone
only gets messages while the app is in the foreground, so it stayed open unless the row says otherwise. Screens with
`uiautomator dump` and `screencap`; shade and service with `dumpsys notification --noredact` and `dumpsys activity
services app.ottermsg` every ~2 s.

Test files: a 640×480 JPEG with GPS (52°31′ N, 13°24′ E), Make `TestMake`, Model `TestModel` (Pillow, 155 970 B);
`d300.bin` and `p300.bin`, 300 MB each from `/dev/urandom`.

| # | Step | Expected | Result |
|---|------|----------|--------|
| 1 | Desktop: fresh data dir, start password, «Присоединиться по приглашению» → link → name/username → 24 words → check. Phone: fresh install, Join → link → name/username → words. Each finds the other by @username; text both ways | both sign up; found; texts arrive; ticks and «Read» | PASS 2026-11-29: desktop «Пароль запуска» → onboarding, «Код сети: 55177 18883 54404» (the phone showed the same code), 24 words, check of words 6/12/19 → list with «Новости Выдры». Phone: same flow → list. Phone «Write» → `@dsk2desk` → «Find @dsk2desk» → sheet «DSK2 Desk / @dsk2desk» → «Message»; «hello from phone» 09:26 → desktop list «DSK2 Phone, hello from phone, 1». Desktop ✎ → «@dsk2phone» → «DSK2 Phone @dsk2phone» → chat; «hello from desktop» → phone; desktop bubble ✓✓ (read), phone's own bubble «Delivered» → «Read» once the desktop opened the chat |
| 2 | Photo phone → desktop; photo desktop → phone (compressed); «Без сжатия» desktop → phone, phone downloads, «Сохранить в Загрузки», EXIF checked | photo in the bubble and the viewer; compressed photo arrives; original without GPS/Make/Model, pixels identical | PASS 2026-11-29: phone «Photo» → system picker → `dsk2gps.jpg` → «Send» → desktop bubble with the picture (list «Фото»); click → full-screen viewer with «Сохранить в Загрузки» and ✕. Desktop 📎 → «Фото» → GTK chooser → preview sheet «Фото / Подпись / Без сжатия (Оригинал как файл. Геометка и данные камеры будут удалены)» off → «Отправить» → phone «DSK2 Desk, Photo»; «Save to gallery» → 118 918 B, 640×480, no EXIF at all. Same file with «Без сжатия» on → desktop bubble «без сжатия / IMG_20261129_093006.jpg / 152 КБ · JPG»; phone «File, IMG_20261129_093006.jpg, 152 КБ, uncompressed, Download» → tap → «Open» → long-press «Save to Downloads»: 155 788 B, Pillow: EXIF empty, GPS IFD empty, no `TestMake`/`TestModel` bytes, pixels identical to the original |
| 3 | 300 MB file desktop → phone (phone downloads in the background, saves); phone → desktop (desktop downloads, «Сохранить в Загрузки») | phone «Загрузка файла · N %», gone at the end; desktop progress; sha256 equal both ways | PASS 2026-11-29: desktop 📎 → «Файл» → sheet «d300.bin / 300 МБ · BIN» → «Отправить» 09:31:08 → bubble ✓✓ by 09:31:42. Phone tapped «Download» and went Home: «Downloading file · 4 %» … «95 %» (channel `transfers`, name `d300.bin`) with FileTransferService 09:31:51–09:32:19, both gone at 09:32:21; «Save to Downloads» → sha256 `1a3103f2…eaef3d58` = original. Phone 📎 → «File» → `p300.bin` → «Send» 09:34:33: «Sending file · 1 %» … «97 %» 09:34:40–09:35:09, gone 09:35:11, «Read». Desktop bubble with ⤓ → click 09:35:47 → «Загрузка · 149 из 300 МБ» with ✕ → done within 34 s; right-click «Открыть / Сохранить в Загрузки / Удалить у меня» → «Сохранено в «Загрузки»: p300.bin» → `<scratch>/dl/p300.bin` sha256 `ab6b8dbf…41448edf61` = original |
| 4 | Desktop creates a group with the phone account; messages both ways; group info | both get the messages; panel lists both | PASS 2026-11-29: ✎ → «Новая группа» → «DSK2 Group», tick «DSK2 Phone» → «Создать» → «Вы создали группу «DSK2 Group»», «2 участника». «group hello from desktop» → phone list «DSK2 Group, DSK2 Desk: group hello from desktop, 1 unread»; «group reply from phone» → desktop bubble with the sender «DSK2 Phone». ⓘ → panel «Группа»: «DSK2 Group ✎», «2 участника», «Без звука», «Добавить участников», «Вы — админ», «DSK2 Phone», «Покинуть группу» |
| 5 | News announced | on both | PASS 2026-11-29: `announce --ru --en --allow-plain` 09:37:43 (x ok, y ok) → phone «Otter News, Test news DSK2 … 2 unread»; desktop «Новости Выдры, 09:37» on top, chat shows «Тестовая новость DSK2 / Проверка: телефон и компьютер.» under the earlier DSK1 item |
| 6 | Incoming call phone → desktop | desktop does not ring; «Звонок — ответьте на телефоне» line | PASS 2026-11-29: phone «Call» → dialog «The contact may not hear the call — their phone has no push notifications» (the desktop has no push token) → «Call anyway» 09:38:33 → «Ringing…» → «No answer» ~09:39:15. Desktop (chat open): no ringing, no dialog, no sound; at 09:39 a red line «📞 Звонок — ответьте на телефоне» in the chat and as the list preview. See note 2 |
| 7 | Desktop backup with a password, «Создать копию сейчас»; restore that account on the phone (reinstall, «Восстановить аккаунт» → username + password) | chats come back on the phone | PASS 2026-11-29: Settings → «Резервная копия» → «Включить» → password + repeat (strength meter «надёжный») → «Включить» → «Копия создана / Последняя копия: 2026 Nov 29 09:41» (see bug 1), «Создать сейчас» 09:41:54 → same. Phone `adb uninstall`, `adb install -g`, «Restore my account» → new bootstrap link → «Username and backup password» → `dsk2desk` + password → «Restore» 09:45:58 → list «DSK2 Phone», «Otter News», «DSK2 Group». The 1:1 chat has every text, photo and file row (media «Not in the backup» / «The file is not in the backup», as designed, D55); the group has both messages. See note 3 |
| 8 | Desktop: PIN on, Ctrl+L, a message arrives from the phone, unlock | nothing visible while locked; unlock shows it | PASS 2026-11-29: «Блокировка приложения» → «Включить» → PIN twice → «Через 1 минуту», lock icon in the list header. Chat with the phone open, Ctrl+L → full-window «Otter / Введите PIN» keypad, nothing else. Phone «secret while locked» 09:42:58 → desktop still only the keypad; the phone's bubble stayed «Delivered» (not read). PIN → list «DSK2 Phone, secret while locked, 09:42, 1», no chat open; open it → phone «Read». The notification text can't be checked in Xephyr (no notification daemon on `:5`) — owner row 12 |
| 9 | (owner) real laptop: sign up on the real nodes with an invite | onboarding, chats | — |
| 10 | (owner) real laptop: tray with the AppIndicator extension on | icon, menu, hide to tray, open from tray | — |
| 11 | (owner) real laptop: «Запускать при входе в систему» | starts after login, receives messages | — |
| 12 | (owner) real laptop: notifications, also while locked | sender and text when unlocked; no text while locked | — |
| 13 | (owner) Windows VM: install the MSI | installs, Start menu entry | — |
| 14 | (owner) Windows VM: sign up with an invite | onboarding, chats | — |
| 15 | (owner) Windows VM: send and receive text, photo, file | arrive, open | — |
| 16 | (owner) Windows VM: tray | icon, click opens, menu | — |
| 17 | (owner) Windows VM: notification | toast with sender and text | — |
| 18 | (owner) Windows VM: autostart | starts after login | — |
| 19 | (owner) Windows VM: uninstall | removed; data dir stays unless chosen | — |

No crash in the phone's logcat (`-b crash` empty, no `FATAL EXCEPTION`); no WARN or ERROR line in either node's log; the
desktop's stderr has only the expected «plaintext node connections allowed (testing only)» warning, no stack trace.

Bugs:

1. **Russian dates in English in the packaged app.** «Последняя копия: 2026 Nov 29 09:41» (row 7). The app image's
   runtime has no `jdk.localedata` (`lib/runtime/release`: `MODULES="java.base … jdk.unsupported"`;
   `nativeDistributions.modules(...)` in `app/build.gradle.kts` does not list it), so every `DateTimeFormatter` /
   `String.format` with `Locale("ru")` falls back to the root locale: English month names (also «d MMM» in
   `ChatListModel` for older chats). Not visible when running from Gradle (full JDK). Fix: add `"jdk.localedata"` to the
   modules (or `includeAllModules`). Not fixed here (no Gradle with the emulator up).

Notes:

1. The GTK file chooser (row 2–3) added two entries for the scratch test files to the owner's
   `~/.local/share/recently-used.xbel`; they were removed afterwards (copy of the file kept in the scratch directory).
2. Row 6: the desktop line appeared when the phone gave up (no answer), not while the phone was ringing; the phone's
   «Call anyway» warning is expected for an account without push.
3. Row 7 restored the desktop's account onto the phone while the desktop kept running. Afterwards the two installs of
   `dsk2desk` don't see each other's messages (the phone's «after restore on phone» in the group stayed «Sent», the
   desktop's «desktop after phone restore» stayed ✓; the former phone account `dsk2phone` is gone with the reinstall),
   and the desktop showed no notice for 20 s. Single-device accounts, so expected; noted for the owner.
4. The restored phone's list showed «DSK2 Phone, 📎 File, 09:39» although the last file was at 09:34; 09:39 is
   probably the call record from row 6, which the restored chat does not show. Cosmetic, not investigated.
