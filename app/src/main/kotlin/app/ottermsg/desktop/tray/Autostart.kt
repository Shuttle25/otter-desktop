package app.ottermsg.desktop.tray

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * «Запускать при входе в систему» (D155, off by default). Only an installed Otter can be started at login: the launcher
 * jpackage made (`jpackage.app-path`, i.e. `<app>/bin/otter-desktop` or `Otter.exe`); run from Gradle or an IDE there is
 * none and the switch is disabled with a hint. The state is the system's own (the autostart file, the Run value), so
 * a user who removes it by hand sees the switch off.
 */
interface Autostart {
    /** False when this run cannot be started at login (no installed launcher, or an OS we have no way for). */
    val available: Boolean
    /** Blocking (file or registry read). */
    fun isEnabled(): Boolean
    /** Blocking; throws when the file or the registry value cannot be written. */
    fun setEnabled(on: Boolean)
    /** At start, when on: rewrites the entry if it names another launcher (the app was moved or reinstalled elsewhere). */
    fun refresh() {}

    companion object {
        val NONE: Autostart = object : Autostart {
            override val available = false
            override fun isEnabled() = false
            override fun setEnabled(on: Boolean) {}
        }

        /** This OS's [Autostart] for the running launcher. */
        fun forThisSystem(
            props: (String) -> String? = System::getProperty,
            env: (String) -> String? = System::getenv,
        ): Autostart {
            val os = props("os.name").orEmpty()
            val launcher = props("jpackage.app-path")?.takeIf { it.isNotBlank() && '\n' !in it && '\r' !in it }
            return when {
                os.startsWith("Windows", ignoreCase = true) -> WindowsAutostart(launcher, JnaRunKey)
                os.startsWith("Linux", ignoreCase = true) ->
                    LinuxAutostart(LinuxAutostart.configHome(env("XDG_CONFIG_HOME"), File(props("user.home") ?: ".")), launcher)
                else -> NONE
            }
        }
    }
}

/** XDG autostart: `${XDG_CONFIG_HOME:-~/.config}/autostart/otter-desktop.desktop`. */
class LinuxAutostart(configHome: File, private val launcher: String?) : Autostart {
    val file = File(File(configHome, "autostart"), FILE_NAME)
    override val available: Boolean get() = launcher != null
    override fun isEnabled() = file.isFile

    override fun refresh() {
        val exe = launcher ?: return
        if (file.isFile && runCatching { file.readText() }.getOrNull() != desktopEntry(exe)) setEnabled(true)
    }

    override fun setEnabled(on: Boolean) {
        if (!on) { Files.deleteIfExists(file.toPath()); return }
        val exe = launcher ?: error("no installed launcher")
        file.parentFile.mkdirs()
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(desktopEntry(exe))
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val FILE_NAME = "otter-desktop.desktop"

        /** XDG: a relative or empty `XDG_CONFIG_HOME` is ignored. */
        fun configHome(xdg: String?, home: File): File =
            xdg?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isAbsolute } ?: File(home, ".config")

        fun desktopEntry(launcher: String): String = buildString {
            append("[Desktop Entry]\n")
            append("Type=Application\n")
            append("Name=Otter\n")
            append("Exec=").append(execValue(launcher)).append('\n')
            append("Terminal=false\n")
            append("X-GNOME-Autostart-enabled=true\n")
        }

        /**
         * The Desktop Entry spec's Exec quoting: an argument with a reserved character goes in double quotes with `"`,
         * `` ` ``, `$` and `\` backslash-escaped; `%` is doubled (field codes); then the value's own string escaping
         * doubles every backslash.
         */
        fun execValue(arg: String): String {
            val quoted = if (arg.isNotEmpty() && arg.none { it in RESERVED }) arg
                else "\"" + arg.map { if (it in IN_QUOTES) "\\$it" else "$it" }.joinToString("") + "\""
            return quoted.replace("%", "%%").replace("\\", "\\\\")
        }

        private const val RESERVED = " \t\n\"'\\><~|&;$*?#()`"
        private const val IN_QUOTES = "\"`$\\"
    }
}

/** `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`, value [VALUE] = the quoted launcher path. */
class WindowsAutostart(private val launcher: String?, private val key: RunKey) : Autostart {
    override val available: Boolean get() = launcher != null
    override fun isEnabled() = key.get(VALUE) != null
    override fun refresh() {
        val exe = launcher ?: return
        val v = key.get(VALUE) ?: return
        if (v != runValue(exe)) key.set(VALUE, runValue(exe))
    }
    override fun setEnabled(on: Boolean) {
        if (on) key.set(VALUE, runValue(launcher ?: error("no installed launcher"))) else key.delete(VALUE)
    }

    companion object {
        const val VALUE = "Otter"
        const val RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
        /** Quoted, so a path with spaces (`C:\Program Files\…`) is one program, not a program and arguments. */
        fun runValue(launcher: String) = "\"$launcher\""
    }
}

/** The Run key's string values (a fake in tests). */
interface RunKey {
    fun get(name: String): String?
    fun set(name: String, value: String)
    fun delete(name: String)
}

/**
 * The Run key through the registry API (jna-platform) rather than `reg.exe`: no command line to quote, so a path with
 * spaces or quotes reaches the registry exactly.
 */
object JnaRunKey : RunKey {
    private val hkcu = WinReg.HKEY_CURRENT_USER
    override fun get(name: String): String? =
        if (Advapi32Util.registryValueExists(hkcu, WindowsAutostart.RUN, name)) Advapi32Util.registryGetStringValue(hkcu, WindowsAutostart.RUN, name) else null
    override fun set(name: String, value: String) = Advapi32Util.registrySetStringValue(hkcu, WindowsAutostart.RUN, name, value)
    override fun delete(name: String) {
        if (Advapi32Util.registryValueExists(hkcu, WindowsAutostart.RUN, name)) Advapi32Util.registryDeleteValue(hkcu, WindowsAutostart.RUN, name)
    }
}
