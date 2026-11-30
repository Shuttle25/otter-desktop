# Parity 0.2.0 manual test (desktop app ↔ Android phone)

Desktop app 0.2.0 (branch `parity`, the jpackage app image from `createDistributable`, `app/build/compose/binaries/main/app`);
phone: a 0.19.0 build of `otter-android` main (pins, profile photos and the editor). Not run yet: "—" in every row
(owner: the development PC with the emulator, then the real laptop).

Setup: as in `docs/dsk2-manual-test.md` — the DSK1 throwaway two-node network `x`/`y` on 127.0.0.1, the desktop on a
scratch data dir through `JAVA_TOOL_OPTIONS` (`-Dotter.dataDir=<scratch> -Dotter.keyStore=none
-Dotter.allowPlaintext=true -Dotter.downloadsDir=<scratch>/dl -Duser.language=ru`), the phone on an emulator through
`adb reverse tcp:9381`. Never the owner's servers, data dir or keyring. No Gradle while the emulator is up.

Accounts: desktop `pardesk` («Par Desk»), phone `parphone` («Par Phone»), a 1:1 chat between them with a few texts, a
photo and a file, and a group «Par Group» with both. Test photo: a 4000×3000 JPEG with EXIF orientation 6 (portrait on
screen), GPS and Make/Model.

| # | Step | Expected | Result |
|---|------|----------|--------|
| 1 | 1:1, desktop: right-click a text → «Закрепить» → «У обоих» | dialog «Закрепить сообщение?» with «У обоих / Только у меня / Отмена»; strip «Закреплённое сообщение» + the text on both; line «Вы закрепили «…»» on the desktop, the phone's pin line naming «Par Desk» | — |
| 2 | 1:1, phone pins a photo for both; then the desktop pins a file «Только у меня» | desktop strip «Закреплено · 1 из 2» → «📷 Фото»; line «Par Phone закрепил(а) «📷 Фото»»; the local pin shows only on the desktop (phone still 1 pin), no line on the phone | — |
| 3 | Desktop: click the strip repeatedly | each click jumps to the shown pin's message (highlighted) and the strip moves to the next older pin, then wraps | — |
| 4 | Desktop: strip list button («Все закреплённые») | right panel «Закреплённые сообщения», subtitle = chat name: newest first, «Вы» for mine, date and time, two lines; click a row → the chat scrolls to it and highlights it | — |
| 5 | Desktop list: «Открепить» on the shared pin → «Открепить у всех»; on the local pin → nothing asked | shared pin gone on both, line «Вы открепили «…»» on the desktop, the unpin line on the phone; local pin gone at once on the desktop only | — |
| 6 | Group: phone pins «У всех»; desktop pins «У всех», then unpins the phone's pin «Только у меня» | both pins and lines on both sides; after «Только у меня» the desktop no longer shows the phone's pin, the phone still does | — |
| 7 | Group the desktop left; the news chat | «Закрепить» asks nothing (only here); the pin shows only on the desktop | — |
| 8 | Desktop: Settings → Профиль → «Выбрать фото» → the test photo → round editor: drag, zoom with the wheel, «Готово» | file dialog shows images; round 1:1 frame over the upright photo; «Фото обновлено»; my avatar in Settings and the phone's chat header/list shows the new photo | — |
| 9 | Desktop: click my big avatar | full-window viewer with the photo; Esc closes; no save/share | — |
| 10 | Desktop: «Удалить фото» → confirm | «Удалить фото профиля?»; initials again in Settings; the phone shows initials | — |
| 11 | Phone sets its own profile photo; desktop | the phone's photo appears in the desktop chat list, conversation header, group members and the panel; click it in the panel → viewer | — |
| 12 | Phone removes its photo | the desktop goes back to «PP» initials, centred and inside the circle | — |
| 13 | Desktop: 📎 → «Фото» → test photo → «Изменить» → crop 4:3, «Повернуть», «Отразить», «Готово» → «Отправить» | editor full-window; Esc = «Отмена», Enter = «Готово»; sheet shows the edited picture and «Изменено»; the phone receives exactly the edited picture (orientation, mirror, crop), no EXIF | — |
| 14 | Same with «Без сжатия» on; phone downloads and saves | the file is the edited picture (crop, turn, mirror), larger than the compressed one, no GPS/Make/Model | — |
| 15 | Editor: «Сбросить», ratio chips after a turn (4:3 ↔ 3:4, 16:9 → «Свободно»), zoom 4× and pan beside the frame | the frame and view behave like the phone's editor; «Сбросить» returns to the whole photo | — |
| 16 | Russian and English UI, light and dark theme: strip, list, dialogs, editor, viewer | the phone's texts word for word; readable in both themes | — |
| 17 | (owner) real laptop: rows 1, 4, 8, 13 against the real nodes | as above | — |
