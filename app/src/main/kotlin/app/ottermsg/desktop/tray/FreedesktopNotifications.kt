package app.ottermsg.desktop.tray

import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

/** Runs a command (an argument array, no shell) and returns its stdout, or null when it failed. A fake in tests. */
fun interface CommandRunner {
    fun run(args: List<String>): String?

    companion object {
        val PROCESS = CommandRunner { args ->
            runCatching {
                val p = ProcessBuilder(args).redirectErrorStream(false).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                val out = p.inputStream.bufferedReader().readText() // until the process ends: gdbus calls carry --timeout
                if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroyForcibly(); null } else if (p.exitValue() == 0) out else null
            }.getOrNull()
        }
    }
}

/**
 * D155, Linux: notifications through the freedesktop notification service (`org.freedesktop.Notifications`, GNOME
 * Shell, KDE, …) with `gdbus` (part of GLib, on every GNOME/Ubuntu system): they work without a tray icon. Each chat's
 * notification replaces its previous one (`replaces_id`) and is closed by [close] (`CloseNotification`). A click
 * («default» action) is read from the service's `ActionInvoked` signal by one `gdbus monitor` process and calls
 * [onClick] with the chat. Calls run on one background thread: [show] and [close] never block the caller.
 */
class FreedesktopNotifications(
    private val appName: String,
    private val iconPath: String?,
    private val onClick: (Long) -> Unit,
    private val runner: CommandRunner = CommandRunner.PROCESS,
    private val monitor: Boolean = true,
    /** Whether the service reads bodies as markup; null = ask it once (`GetCapabilities`, `body-markup`). */
    private var markup: Boolean? = null,
) : NotificationSink, Closeable {
    /** Chat → the service's notification id. */
    private val ids = ConcurrentHashMap<Long, Long>()
    private val exec: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "otter-notify").apply { isDaemon = true } }
    @Volatile private var monitorProcess: Process? = null
    @Volatile private var closed = false

    init { if (monitor) startMonitor() }

    override fun show(key: Long, title: String, body: String) = submit {
        val m = markup ?: hasBodyMarkup(runner).also { markup = it }
        val out = runner.run(notifyArgs(appName, ids[key] ?: 0, iconPath.orEmpty(), title, body, m)) ?: run { log.warning("Notify failed"); return@submit }
        parseId(out)?.let { ids[key] = it }
    }

    override fun close(key: Long) = submit { ids.remove(key)?.let { runner.run(closeArgs(it)) } }

    override fun closeAll() = submit { ids.keys.toList().forEach { k -> ids.remove(k)?.let { runner.run(closeArgs(it)) } } }

    /** Runs what was queued (tests). */
    fun drain() { exec.submit {}.get(5, TimeUnit.SECONDS) }

    /** A line of `gdbus monitor` output: `ActionInvoked (uint32 7, 'default')` opens that chat, `NotificationClosed` forgets it. */
    fun onSignal(line: String) {
        ACTION.find(line)?.let { m ->
            val id = m.groupValues[1].toLong()
            val key = ids.entries.firstOrNull { it.value == id }?.key ?: return
            ids.remove(key, id)
            onClick(key)
            return
        }
        CLOSED.find(line)?.let { m -> val id = m.groupValues[1].toLong(); ids.entries.removeIf { it.value == id } }
    }

    private fun submit(block: () -> Unit) {
        if (closed) return
        runCatching { exec.execute { runCatching(block).onFailure { log.warning("notification call failed: ${it.javaClass.simpleName}") } } }
    }

    private fun startMonitor() {
        val t = Thread({
            try {
                val p = ProcessBuilder(listOf(GDBUS, "monitor", "--session", "--dest", DEST, "--object-path", PATH))
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start()
                monitorProcess = p
                if (closed) { p.destroy(); return@Thread }
                // the monitor never ends by itself: it goes with the JVM (a crash or SIGTERM too; after a SIGKILL it
                // dies of SIGPIPE at the next notification signal on the bus)
                runCatching { Runtime.getRuntime().addShutdownHook(Thread { p.destroy() }) }
                p.inputStream.bufferedReader().useLines { lines -> lines.forEach { runCatching { onSignal(it) } } }
            } catch (e: Exception) { log.warning("notification clicks not available: ${e.javaClass.simpleName}") }
        }, "otter-notify-monitor")
        t.isDaemon = true
        t.start()
    }

    override fun close() {
        closed = true
        monitorProcess?.destroy()
        // what is shown stays (the user may still read it); clicks just won't open anything after quit
        exec.shutdown()
        runCatching { exec.awaitTermination(2, TimeUnit.SECONDS) }
    }

    companion object {
        private val log = Logger.getLogger("FreedesktopNotifications")
        const val GDBUS = "gdbus"
        const val DEST = "org.freedesktop.Notifications"
        const val PATH = "/org/freedesktop/Notifications"
        private val ACTION = Regex("""\.ActionInvoked \(uint32 (\d+), 'default'\)""")
        private val CLOSED = Regex("""\.NotificationClosed \(uint32 (\d+),""")
        private val ID = Regex("""\(uint32 (\d+),\)""")

        /** `gdbus call` to the service; `--timeout`: a call never waits on a stuck service for long (the reader blocks until gdbus ends). */
        private fun call(method: String, vararg args: String) = listOf(GDBUS, "call", "--session", "--timeout", "$CALL_TIMEOUT_S",
            "--dest", DEST, "--object-path", PATH, "--method", "$DEST.$method") + args
        const val CALL_TIMEOUT_S = 5

        /** Whether the session bus has a notification service (and `gdbus` runs). Blocking. */
        fun available(runner: CommandRunner = CommandRunner.PROCESS): Boolean = runner.run(call("GetServerInformation")) != null

        /** `GetCapabilities` lists `body-markup` (GNOME, KDE): then a body's `<`, `>`, `&` must be escaped. Blocking. */
        fun hasBodyMarkup(runner: CommandRunner): Boolean = runner.run(call("GetCapabilities"))?.contains("'body-markup'") == true

        /** `Notify(app_name, replaces_id, app_icon, summary, body, actions, hints, expire_timeout)`; every text a GVariant literal. */
        fun notifyArgs(appName: String, replaces: Long, icon: String, title: String, body: String, markup: Boolean = true): List<String> =
            call("Notify", gvString(appName), replaces.toString(), gvString(icon), gvString(title),
                gvString(if (markup) markupEscape(body) else body),
                "['default', 'Open']", "{'category': <'im.received'>}", "int32 -1") // a bare -1 would read as an option

        fun closeArgs(id: Long) = call("CloseNotification", id.toString())

        /** `Notify` answers `(uint32 42,)`. */
        fun parseId(out: String): Long? = ID.find(out)?.groupValues?.get(1)?.toLongOrNull()

        /** A GVariant text-format string: single-quoted, `\` and `'` escaped, control characters as `\uXXXX`. */
        fun gvString(s: String): String = buildString {
            append('\'')
            for (c in s) when {
                c == '\\' -> append("\\\\")
                c == '\'' -> append("\\'")
                c == '\n' -> append("\\n")
                c < ' ' || c == '\u007f' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('\'')
        }

        /** Bodies may be markup (GNOME, KDE): a message's `<`, `>` and `&` are shown as typed, never as markup. */
        fun markupEscape(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        /** The icon file the service shows: copied once into [dir] from [png]. */
        fun iconFile(dir: File, png: ByteArray?): String? = png?.let {
            runCatching { File(dir, "otter-notify.png").apply { if (!isFile || length() != it.size.toLong()) writeBytes(it) }.absolutePath }.getOrNull()
        }
    }
}
