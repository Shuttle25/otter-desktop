package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import java.awt.KeyboardFocusManager
import java.beans.PropertyChangeListener
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.ottermsg.core.data.directory.PersonFinder
import app.ottermsg.core.data.media.SharedMediaSource
import app.ottermsg.desktop.ui.panel.PanelModel
import app.ottermsg.desktop.ui.panel.PanelPage
import app.ottermsg.desktop.ui.panel.RightPanel
import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.pins.PinStore
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.data.push.AppVisibility
import app.ottermsg.core.database.model.ConversationSummary
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.files.OpenFiles
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.tray.AppShell
import app.ottermsg.desktop.tray.ChatOpener
import app.ottermsg.desktop.tray.DatabaseAlertData
import app.ottermsg.desktop.tray.Notifier
import app.ottermsg.desktop.tray.TrayBadge
import kotlinx.coroutines.flow.filterNotNull
import app.ottermsg.desktop.ui.lock.LockGate
import app.ottermsg.desktop.ui.lock.LockModel
import app.ottermsg.desktop.ui.settings.SettingsDeps
import app.ottermsg.desktop.ui.settings.SettingsModel
import app.ottermsg.desktop.ui.settings.SettingsPage
import app.ottermsg.desktop.ui.settings.SettingsPane
import app.ottermsg.desktop.ui.LocalSettingsMemory
import app.ottermsg.desktop.ui.SettingsMemory
import app.ottermsg.desktop.platform.NativeDialogs
import app.ottermsg.desktop.ui.settings.settingsDeps
import app.ottermsg.desktop.ui.theme.ThemeMode
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Everything the main window takes from the engine (fakes in UI tests). */
class MainDeps(
    val chats: ChatSource, val store: ConversationStore, val people: PersonFinder, val groups: GroupStore,
    val active: ActiveConversation = ActiveConversation(), val visibility: AppVisibility = AppVisibility(),
    val io: CoroutineDispatcher = Dispatchers.IO,
    /** D156: photos and files of the open conversation. */
    val media: ConversationMedia = NoMedia,
    /** D149: the right panel's attachments (counts, previews, the tabs). */
    val shared: SharedMediaSource = SharedMediaSource.NONE,
    /** Task 11: Settings (the ⚙ button shows only with them). */
    val settings: SettingsDeps? = null,
    /** D161: pinned messages. */
    val pins: PinStore = PinStore.NONE,
)

/** [ChatSource] over the engine graph. */
class EngineChatSource(private val c: DesktopComponent) : ChatSource {
    override fun summaries(): Flow<List<ConversationSummary>> = c.messages().observeSummaries()
    override fun names(): Flow<Map<String, String>> = c.conversations().observeContacts().map { cs -> cs.associate { it.userId.hex() to it.displayName } }
    override val directorySynced: Flow<Boolean> get() = c.directorySync().synced
    override val connection: StateFlow<ConnectionState> get() = c.syncEngine().connection
    override suspend fun myId(): ByteArray = c.conversations().myId()
    override suspend fun setMuted(conversationId: Long, muted: Boolean) = c.conversations().setMuted(conversationId, muted)
}

fun mainDeps(c: DesktopComponent, prefs: DesktopPrefs): MainDeps {
    val media = EngineMedia.of(c)
    return MainDeps(EngineChatSource(c), c.conversations(), c.personFinder(), c.groups(), c.activeConversation(), c.appVisibility(),
        media = media, shared = c.sharedMedia(), settings = settingsDeps(c, media, prefs), pins = c.pins())
}

const val CONNECTING_GRACE_MS = 2_000L

/** The phone's banner rule: offline → calm strip; connecting only when it takes noticeably long; online → nothing. */
fun bannerFor(state: ConnectionState, connectingSinceMs: Long, nowMs: Long): StringResource? = when (state) {
    is ConnectionState.Online -> null
    is ConnectionState.Waiting, ConnectionState.Offline -> Res.string.main_offline
    ConnectionState.Connecting -> if (nowMs - connectingSinceMs >= CONNECTING_GRACE_MS) Res.string.main_connecting else null
}

/** What the left pane shows. */
sealed interface LeftPane {
    data object Chats : LeftPane
    data class NewChat(val model: NewChatModel) : LeftPane
    data class NewGroup(val model: NewGroupModel) : LeftPane
}

/** Window widths: below [OVERLAY_BELOW] the right panel overlays the conversation; below [SINGLE_BELOW] one pane at a time. */
val OVERLAY_BELOW = 900.dp
val SINGLE_BELOW = 600.dp
val LIST_WIDTH = 320.dp
val PANEL_WIDTH = 360.dp

/**
 * The signed-in app (DSK2 Task 8) behind the app lock (Task 11). [work] outlives the window (sends, drafts; drained on
 * quit). On lock the chats are not composed at all (the open chat and its dialogs go), and the decoded pictures and the
 * decrypted open-file copies are dropped. The engine's `theme_mode` is mirrored into [prefs] (the window's theme).
 */
@Composable
fun MainWindow(component: DesktopComponent, work: AppWork, onQuit: () -> Unit, prefs: DesktopPrefs, shell: AppShell? = null) {
    val deps = remember(component) { mainDeps(component, prefs) }
    if (shell != null) Notifications(component, prefs, shell)
    // D156: opened files older than an hour go, at start and every 10 minutes
    LaunchedEffect(deps) { (deps.media as? EngineMedia)?.openFolder?.sweepForever() }
    LaunchedEffect(component) {
        component.settings().observeThemeMode().collect { prefs.setTheme(ThemeMode.entries.getOrElse(it) { ThemeMode.SYSTEM }) }
    }
    val lockScope = rememberCoroutineScope()
    val memory = LocalSettingsMemory.current
    val lock = remember(component) {
        LockModel(component.appLock(), lockScope, onLocked = { dropOnLock(deps.media, memory) }, lockAfterMs = LockModel.testTimeout())
    }
    DisposableEffect(lock) { onDispose { lock.close() } }
    // a language change rebuilds this window (new deps): the old decoded pictures go with it
    DisposableEffect(deps) { onDispose { deps.media.clearDecoded() } }
    val focused = rememberAppFocused()
    val focusedNow by rememberUpdatedState(focused)
    // D155: hidden in the tray = away (the lock's timeout runs), at once and without a frame
    if (shell != null) LaunchedEffect(lock, shell) { shell.shown.collect { lock.setVisible(it && focusedNow) } }
    // D162: profile photos for every person avatar, decoded off the UI thread and applied on it
    val photos = remember(component) {
        DesktopAvatarPhotos(component.avatars().observePhotos(), component.appScope(), Dispatchers.Default, Dispatchers.Main,
            load = { id -> withContext(Dispatchers.IO) { component.avatars().jpeg(id) } })
    }
    DisposableEffect(photos) { onDispose { photos.close() } }
    CompositionLocalProvider(LocalAvatarPhotos provides photos) {
        LockGate(lock, focused, onQuit) { onLock ->
            MainContent(deps, work.scope, onQuit, focused = focused, work = work, onLock = onLock, opener = shell?.opener, shown = shell?.shown)
        }
    }
}

/**
 * D155: while the signed-in app runs, the engine's message alerts go to a [Notifier] posting through [shell]; the unread
 * count of the chats that are not muted goes to the tray icon and the window title. Turning the app lock on takes back
 * the notifications already shown (they may carry names and text).
 */
@Composable
private fun Notifications(component: DesktopComponent, prefs: DesktopPrefs, shell: AppShell) {
    val notifier = remember(component) {
        Notifier(DatabaseAlertData(component.database()), shell,
            enabled = { component.settings().notificationsEnabled() }, preview = { prefs.preview.value },
            lockOn = { component.appLock().enabled.value }, active = component.activeConversation(), visibility = component.appVisibility())
    }
    DisposableEffect(notifier) {
        val alerts = component.messageAlerts()
        alerts.listener = notifier
        onDispose { if (alerts.listener === notifier) alerts.listener = null; shell.unread.value = 0 }
    }
    LaunchedEffect(notifier) { component.appLock().enabled.collect { if (it) notifier.hideAll() } }
    LaunchedEffect(component) { component.messages().observeSummaries().collect { shell.unread.value = TrayBadge.total(it) } }
}

/**
 * The window's key handlers, installed by [MainContent]: [preview] (Ctrl shortcuts) runs before anything in the window,
 * so they work with nothing focused; [key] (Esc) only when nothing inside used the key (an open menu closes first).
 */
class WindowKeys {
    var preview: ((KeyEvent) -> Boolean)? = null
    var key: ((KeyEvent) -> Boolean)? = null
    fun onPreview(e: KeyEvent): Boolean = preview?.invoke(e) ?: false
    fun onKey(e: KeyEvent): Boolean = key?.invoke(e) ?: false
}

/**
 * On lock (the chats are no longer composed, so the open chat closes with them): Settings do not reopen behind the
 * lock, the decoded pictures and the decrypted open-file copies go.
 */
fun dropOnLock(media: ConversationMedia, memory: SettingsMemory?, openFiles: () -> Unit = OpenFiles::clear) {
    memory?.page = null
    media.clearDecoded()
    openFiles()
}

/** The main window's [WindowKeys]; null (tests) = the shortcuts sit on [MainContent]'s root instead. */
val LocalWindowKeys = staticCompositionLocalOf<WindowKeys?> { null }

/** D155: false while the main window is hidden in the tray (the chats are then unseen, whatever the focus says). */
val LocalWindowShown = compositionLocalOf { true }

/** Gaps shorter than this between two of the app's windows being active (main window → a dialog) don't count. */
const val FOCUS_GAP_MS = 250L

/**
 * True while any of the app's windows is active: the main window or one of its dialogs (Ctrl+K, confirmations and the
 * send sheets are windows of their own), so opening a dialog doesn't make the open chat «unseen».
 */
@Composable
fun rememberAppFocused(): Boolean {
    val kfm = remember { KeyboardFocusManager.getCurrentKeyboardFocusManager() }
    var active by remember { mutableStateOf(kfm.activeWindow != null) }
    DisposableEffect(kfm) {
        val l = PropertyChangeListener { active = it.newValue != null }
        kfm.addPropertyChangeListener("activeWindow", l)
        onDispose { kfm.removePropertyChangeListener("activeWindow", l) }
    }
    // a native dialog (the file picker) leaves the app without an active window on GTK: still here
    val native by NativeDialogs.open.collectAsState()
    val here = active || native
    var focused by remember { mutableStateOf(here) }
    LaunchedEffect(here) {
        if (!here) delay(FOCUS_GAP_MS)
        focused = here
    }
    return focused && LocalWindowShown.current
}

/**
 * Three panes: the chat list (search on top), the conversation (or «Выберите чат») and the right panel (profile / group
 * info and «Вложения», D149; overlaid below [OVERLAY_BELOW], in place of the conversation below [SINGLE_BELOW]).
 * Ctrl+F search, Ctrl+K quick switcher, Esc steps back in the panel / closes it / goes back, Ctrl+Q quits. The window's
 * focus is [AppVisibility]; the open conversation is the [ActiveConversation] while the window is focused.
 */
@Composable
fun MainContent(
    deps: MainDeps, scope: CoroutineScope, onQuit: () -> Unit,
    focused: Boolean = rememberAppFocused(),
    work: AppWork = remember(scope) { AppWork(scope) },
    /** «Заблокировать» / Ctrl+L; null while the app lock is off. */
    onLock: (() -> Unit)? = null,
    /** D155: a clicked notification's chat. */
    opener: ChatOpener? = null,
    /** D155: false while the window is hidden in the tray ([AppShell.shown]). */
    shown: StateFlow<Boolean>? = null,
) {
    val quit by rememberUpdatedState(onQuit)
    val listScope = rememberCoroutineScope()
    val chats = remember(deps) { ChatListModel(deps.chats, listScope, deps.io) }
    var left by remember { mutableStateOf<LeftPane>(LeftPane.Chats) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var panelOpen by remember { mutableStateOf(false) }
    var quick by remember { mutableStateOf(false) }
    var searchFocusTick by remember { mutableIntStateOf(0) }
    /** The window's last laid-out width class (the key handler reads it). */
    var single by remember { mutableStateOf(false) }
    val search = remember { FocusRequester() }
    // created with the selection (no «Выберите чат» frame in between); its coroutines start in the effect, not during
    // composition, and stop when the selection changes
    val conv = remember(selected, deps) {
        selected?.let { ConversationModel(it, deps.store, scope, deps.active, deps.io, media = deps.media, work = work, autoStart = false,
            pins = deps.pins) }
    }
    DisposableEffect(conv) {
        conv?.start()
        onDispose { conv?.close() }
    }
    var panelModel by remember { mutableStateOf<PanelModel?>(null) }
    /** The page the next panel opens on (the pin strip's list button: «Закреплённые сообщения»). */
    var panelStart by remember { mutableStateOf<PanelPage>(PanelPage.Info) }
    DisposableEffect(conv, panelOpen) {
        val c = conv
        val m = if (panelOpen && c != null) PanelModel(c.conversationId, deps.store, deps.groups, deps.shared, deps.media, scope, deps.io, work,
            start = panelStart) else null
        panelStart = PanelPage.Info
        panelModel = m
        onDispose { m?.close(); if (panelModel === m) panelModel = null }
    }
    val memory = LocalSettingsMemory.current
    var settingsOpen by remember { mutableStateOf(deps.settings != null && memory?.page != null) }
    var settings by remember { mutableStateOf<SettingsModel?>(null) }
    DisposableEffect(settingsOpen, deps) {
        val m = deps.settings?.takeIf { settingsOpen }?.let { SettingsModel(it, scope, work, deps.io, start = memory?.page ?: SettingsPage.ROOT) }
        settings = m
        if (m == null) memory?.page = null
        onDispose { m?.close(); if (settings === m) settings = null }
    }
    LaunchedEffect(settings) { settings?.page?.collect { memory?.page = it } }
    LaunchedEffect(focused) { deps.visibility.visible = focused }
    // the open chat is seen only while it is on screen: Settings in its place cover it (not read, notified)
    val chatSeen = focused && settings == null
    LaunchedEffect(conv, chatSeen) { conv?.setVisible(chatSeen) }
    // a hidden window composes no frames: the effects above won't run, so the tray's hide is followed here
    val focusedNow by rememberUpdatedState(focused)
    val chatSeenNow by rememberUpdatedState(chatSeen)
    LaunchedEffect(conv, shown) {
        shown?.collect { s -> deps.visibility.visible = s && focusedNow; conv?.setVisible(s && chatSeenNow) }
    }
    LaunchedEffect(settings, focused) { if (!focused) settings?.onHidden() }
    val lock by rememberUpdatedState(onLock)

    fun open(id: Long) { left = LeftPane.Chats; selected = id; settingsOpen = false }
    /** D161: the strip's «Все закреплённые» — the panel on «Закреплённые сообщения» (opened if closed). */
    fun openPins() {
        val pm = panelModel
        if (panelOpen && pm != null) pm.openPins() else { panelStart = PanelPage.Pins; panelOpen = true }
    }
    fun openSettings() { if (deps.settings != null) { panelOpen = false; settingsOpen = true } }
    fun back(): Boolean {
        when {
            settingsOpen -> if (settings?.back() != true) settingsOpen = false
            panelOpen -> if (panelModel?.back() != true) panelOpen = false
            left is LeftPane.NewGroup -> left = LeftPane.NewChat(NewChatModel(deps.groups.observeContacts(), deps.people, deps.io))
            left is LeftPane.NewChat -> left = LeftPane.Chats
            selected != null -> selected = null
            else -> return false
        }
        return true
    }
    fun shortcut(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
        return when (e.key) {
            Key.Q -> { quit(); true }
            Key.K -> { quick = true; true }
            Key.F -> { left = LeftPane.Chats; if (single) { selected = null; settingsOpen = false }; searchFocusTick++; true }
            Key.L -> lock?.let { it(); true } ?: false
            Key.Comma -> { openSettings(); deps.settings != null }
            else -> false
        }
    }
    fun escape(e: KeyEvent): Boolean = e.type == KeyEventType.KeyDown && e.key == Key.Escape && back()
    val windowKeys = LocalWindowKeys.current
    DisposableEffect(windowKeys) {
        windowKeys?.preview = ::shortcut
        windowKeys?.key = ::escape
        onDispose { windowKeys?.preview = null; windowKeys?.key = null }
    }
    val rootKeys = if (windowKeys == null) Modifier.onPreviewKeyEvent { shortcut(it) || escape(it) } else Modifier

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).then(rootKeys)
        .testTag("main_window")) {
        val singlePane = maxWidth < SINGLE_BELOW
        SideEffect { single = singlePane }
        val overlay = maxWidth < OVERLAY_BELOW
        val panel: @Composable () -> Unit = {
            val c = conv; val pm = panelModel
            if (c != null && pm != null && pm.conversationId == c.conversationId) key(c.conversationId) {
                RightPanel(c, pm, single = singlePane, onClose = { panelOpen = false }, onShowInChat = { id ->
                    c.showInChat(id)
                    if (overlay) panelOpen = false // the message must be visible: the panel covers it
                })
            }
        }
        val leftPane: @Composable () -> Unit = {
            when (val l = left) {
                LeftPane.Chats -> ChatsPane(chats, selected, search, ::open,
                    onNewChat = { left = LeftPane.NewChat(NewChatModel(deps.groups.observeContacts(), deps.people, deps.io)) },
                    onToggleMute = { id, m -> scope.launch { runCatching { chats.setMuted(id, m) } } },
                    onSettings = if (deps.settings != null) ({ openSettings() }) else null, onLock = onLock)
                is LeftPane.NewChat -> NewChat(l.model, scope, onBack = { left = LeftPane.Chats }, onOpen = ::open,
                    onNewGroup = { left = LeftPane.NewGroup(NewGroupModel(deps.groups, deps.io)) })
                is LeftPane.NewGroup -> NewGroup(l.model, scope, onBack = { back() }, onCreated = ::open)
            }
        }
        val middle: @Composable () -> Unit = {
            val c = conv
            val sm = settings
            if (sm != null) key(sm) { SettingsPane(sm, onClose = { settingsOpen = false }) } else
            // one composition per chat: scroll position, dialogs and focus never carry over to the next one
            if (c != null) key(c.conversationId) {
                Conversation(c, onBack = if (singlePane) ({ selected = null }) else null, panelOpen = panelOpen,
                    onTogglePanel = { panelOpen = !panelOpen }, onOpenPins = ::openPins)
            }
            else EmptyState(stringResource(Res.string.main_select_chat), stringResource(Res.string.main_select_chat_text))
        }
        if (singlePane) {
            Box(Modifier.fillMaxSize()) {
                when {
                    settings != null -> middle()
                    conv == null -> leftPane()
                    panelOpen -> Box(Modifier.fillMaxSize().testTag("right_panel")) { panel() }
                    else -> middle()
                }
            }
        } else Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(LIST_WIDTH).fillMaxHeight().testTag("left_pane")) { leftPane() }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).fillMaxHeight()) { middle() }
            if (panelOpen && conv != null && !overlay && settings == null) {
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.width(PANEL_WIDTH).fillMaxHeight().testTag("right_panel")) { panel() }
            }
        }
        if (panelOpen && conv != null && overlay && !singlePane && settings == null) {
            Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.background,
                modifier = Modifier.align(Alignment.CenterEnd).widthIn(max = PANEL_WIDTH).fillMaxWidth().fillMaxHeight().testTag("right_panel")) {
                Row {
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.weight(1f)) { panel() }
                }
            }
        }
    }
    LaunchedEffect(opener) { opener?.pending?.filterNotNull()?.collect { id -> open(id); opener.consume(id) } }
    LaunchedEffect(searchFocusTick) { if (searchFocusTick > 0) { delay(50); runCatching { search.requestFocus() } } }
    if (quick) QuickSwitcher(chats, onDismiss = { quick = false }, onOpen = { quick = false; open(it) })
}

@Composable
private fun ChatsPane(model: ChatListModel, selected: Long?, search: FocusRequester, onOpen: (Long) -> Unit,
                      onNewChat: () -> Unit, onToggleMute: (Long, Boolean) -> Unit, onSettings: (() -> Unit)?, onLock: (() -> Unit)?) {
    val state by model.shown.collectAsState()
    val query by model.query.collectAsState()
    val names by model.names.collectAsState()
    val me by model.me.collectAsState()
    val connection by model.connection.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.topBarHeight).padding(start = Dimens.s16, end = Dimens.s4),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.main_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() })
            if (onLock != null) IconButton(onClick = onLock, modifier = Modifier.testTag("lock_now")) {
                Icon(Icons.Outlined.Lock, contentDescription = stringResource(Res.string.lock_now_hint))
            }
            IconButton(onClick = onNewChat, modifier = Modifier.testTag("new_chat")) {
                Icon(Icons.Outlined.Edit, contentDescription = stringResource(Res.string.main_write))
            }
            if (onSettings != null) IconButton(onClick = onSettings, modifier = Modifier.testTag("open_settings")) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(Res.string.settings_title))
            }
        }
        ConnectionBanner(connection)
        OutlinedTextField(query, model::onQuery, singleLine = true,
            placeholder = { Text(stringResource(Res.string.main_search)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) ({
                IconButton(onClick = { model.onQuery("") }) { Icon(Icons.Outlined.Close, stringResource(Res.string.main_panel_close)) }
            }) else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8).focusRequester(search)
                .testTag("chat_search").onPreviewKeyEvent { e ->
                    val first = (state as? ChatListState.Content)?.rows?.firstOrNull()
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && first != null) { onOpen(first.id); true } else false
                })
        ChatList(state, selected, me, names, onOpen, onToggleMute, Modifier.weight(1f), searching = query.isNotBlank())
    }
}

@Composable
private fun ConnectionBanner(state: ConnectionState) {
    var since by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state is ConnectionState.Connecting) {
        since = System.currentTimeMillis(); now = since
        if (state is ConnectionState.Connecting) { delay(CONNECTING_GRACE_MS); now = System.currentTimeMillis() }
    }
    bannerFor(state, since, now)?.let { StatusBanner(stringResource(it)) }
}

/** Ctrl+K: type to filter the chats, ↑/↓ to pick, Enter opens, Esc closes. */
@Composable
fun QuickSwitcher(model: ChatListModel, onDismiss: () -> Unit, onOpen: (Long) -> Unit) {
    val state by model.state.collectAsState()
    val names by model.names.collectAsState()
    val me by model.me.collectAsState()
    var query by remember { mutableStateOf("") }
    var index by remember { mutableIntStateOf(0) }
    val all = (state as? ChatListState.Content)?.rows.orEmpty()
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().testTag("quick_switcher")) {
            Column(Modifier.padding(vertical = Dimens.s12)) {
                Text(stringResource(Res.string.main_quick_title), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = Dimens.s16))
                val matches = filterRows(all, query).take(8)
                OutlinedTextField(query, { query = it; index = 0 }, singleLine = true,
                    placeholder = { Text(stringResource(Res.string.main_quick_hint)) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8).focusRequester(focus)
                        .testTag("quick_query").onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.Escape -> { onDismiss(); true }
                                Key.Enter, Key.NumPadEnter -> { matches.getOrNull(index)?.let { onOpen(it.id) }; true }
                                Key.DirectionDown -> { if (matches.isNotEmpty()) index = (index + 1) % matches.size; true }
                                Key.DirectionUp -> { if (matches.isNotEmpty()) index = (index - 1 + matches.size) % matches.size; true }
                                else -> false
                            }
                        })
                if (matches.isEmpty()) Text(stringResource(Res.string.main_no_matches), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Dimens.s16, vertical = Dimens.s8))
                LazyColumn {
                    itemsIndexed(matches, key = { _, r -> r.id }) { i, r ->
                        Row(Modifier.fillMaxWidth().background(if (i == index) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                            .clickable { onOpen(r.id) }.padding(horizontal = Dimens.s16, vertical = Dimens.s8).testTag("quick_${r.id}"),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(chatTitle(r), r.seed, Dimens.avatarTopBar, family = r.family, news = r.news)
                            Spacer(Modifier.width(Dimens.s12))
                            Column(Modifier.weight(1f)) {
                                Text(chatTitle(r), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(previewText(r, me, names), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(50); runCatching { focus.requestFocus() } }
}
