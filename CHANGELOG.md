# Changelog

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
