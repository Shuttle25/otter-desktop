# Changelog

## 0.2.0 — pins, profile photos, photo editor

Parity with the phone app 0.19.0: pinned messages (D161), profile photos (D162) and the photo editor (D159). The engine
is unchanged; incoming pins and photos that 0.1.0 already stored now show.

### Features

- **Pinned messages (D161):**
  - right-click a message → «Закрепить» / «Открепить». Where pins can be shared, pinning asks «У обоих» (1:1) or «У всех»
    (group) / «Только у меня»; unpinning a shared pin asks «Открепить у всех» / «Только у меня». In the news chat and
    in a group you left, pins stay on this computer and nothing is asked;
  - a strip under the conversation header: a segmented bar, «Закреплено · 2 из 3» and one line of the message. A click
    jumps to the message (highlighted) and moves to the next older pin;
  - «Все закреплённые» opens «Закреплённые сообщения» in the right panel: sender, date and time, two lines, an
    «Открепить» button; a click shows the message in the chat;
  - pin and unpin lines in the chat («Анна закрепил(а) «…»», «Вы открепили «…»») instead of the empty bubble 0.1.0 drew.
- **Profile photos (D162):**
  - a person's photo replaces the initials wherever their avatar is drawn (chat list, header, members, panel); family
    and news art are unchanged. Photos from the phone appear as they arrive;
  - Settings → Профиль: «Выбрать фото» (the system's file dialog) opens the round 1:1 editor, «Готово» saves it;
    «Удалить фото» asks first. No «Сделать фото»: the desktop has no camera;
  - a click on my big avatar or on a contact's photo in the panel opens it full-window; Esc, a click or «Закрыть» closes
    it. No save.
  - Initials are sized in dp, so they never outgrow the circle (D160).
- **Photo editor (D159):** «Изменить» on the photo sheet opens a full-window editor:
  - crop with a frame the mouse drags by its edges and corners, ratios «Свободно», «Исходный», 1:1, 4:3, 3:4 and 16:9;
  - «Повернуть» (a quarter turn), «Отразить», «Сбросить»; the wheel zooms the view 1–4×, and dragging beside the frame
    then pans;
  - Esc = «Отмена», Enter = «Готово». The sheet then shows the edited picture with «Изменено»;
  - the edit is rendered from the full-resolution file, compressed or with «Без сжатия», still without EXIF. An edited
    photo that can't be rendered says «Не удалось изменить фото».

## 0.1.0 — first desktop version (DSK2)

The first Otter for Ubuntu and Windows. It has its own account and the same engine as the phone app. You install it by
hand from the app image (`createDistributable`).

### Features

- **Sign-up and restore:** paste an invite link, choose a name and a username, write down the recovery phrase.
  Restore works from the password backup on the nodes or from the recovery phrase.
- **Keys at rest:** the database is encrypted (SQLite3MultipleCiphers). Its key is protected by the GNOME keyring on
  Ubuntu or by DPAPI on Windows. Without a key store, the app asks for a start password (Argon2id). If the key is
  lost, the app explains it and offers a restore.
- **Main window:** three panes:
  - chat list with search, unread counts, mute and the news chat;
  - the conversation: bubbles, ticks, day separators, system lines;
  - a right panel with the contact profile or group info and members, and shared Photos, Files, Links and Places.
  Narrow windows show the panel as an overlay, then one pane at a time.
- **Messages:** Enter sends and Shift+Enter adds a new line. A new chat starts from a username, and groups (family or
  plain) are created and managed as on the phone. Messages wait in the outbox while offline.
- **Photos:** sent compressed or as the original, with EXIF stripped. Ctrl+V pastes an image and files can be
  dropped onto the conversation. Photos open in a viewer and can be saved to Downloads.
- **Files:** up to 1 GB in parts, with progress, cancel and resume. Downloads are explicit. «Open» uses a private
  temp folder that is swept. Risky types ask first and name the sender.
- **Menus:** right-click menus, menu buttons and the text fields' Cut/Copy/Paste menu look like GNOME's own popover
  menus: they open at the pointer, are keyboard-navigable, show shortcuts, and use Russian labels in the Russian UI.
- **Connections:** TLS goes through Conscrypt, the phone's TLS engine, pinned to each node's key (the JDK's own TLS
  cannot read the nodes' certificates).
- **Locations:** received pins and live shares show as a card.
- **Settings:** profile, theme, language (English/Russian), notifications and their privacy, photo auto-download,
  storage, password backup, recovery phrase, invites, network and nodes, app lock (PIN, idle timeout), «About».
- **Desktop shell:**
  - a single instance per data folder;
  - a tray icon with an unread badge, and closing the window hides it while a tray exists. On Linux it is a
    StatusNotifierItem, so the shell (GNOME's AppIndicator extension, KDE) draws its icon and menu like other apps';
    elsewhere Java's own tray;
  - notifications through `org.freedesktop.Notifications` on Linux or tray balloons, which follow mute and privacy;
  - «Start at login», off by default (XDG autostart on Ubuntu, HKCU Run on Windows).
- **Shortcuts:** Ctrl+F search, Ctrl+K jump to a chat, Ctrl+L lock, Esc closes the panel or viewer, Ctrl+Q quits.

### Not in scope

- Calls: an incoming call shows as a missed-call line, «answer on the phone».
- Sharing your own location from the desktop.
- Map pictures in location cards (no tiles are drawn yet).
- Installers (`.deb`, `.msi`), signed releases and in-app updates come in DSK3.
- Multi-device (one account on two devices), macOS, Linux ARM, Flatpak/Snap/AppImage and a web version.
