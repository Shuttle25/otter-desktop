package app.ottermsg.desktop.files

import app.ottermsg.core.data.media.FileNames

/**
 * DSK2 (D156): files that can run or install something on a computer. Opening one first asks «Открыть файл
 * приложения?». The desktop list plus everything the engine already calls risky ([FileNames.risky]).
 */
object RiskyTypes {
    val DESKTOP = setOf(
        "exe", "msi", "bat", "cmd", "ps1", "vbs", "js", "jar", "lnk", "scr", "sh", "deb", "appimage", "run", "desktop",
        "hta", "cpl", "msc", "msp", "pif", "wsf", "wsh", "scf", "url", "inf", "appref-ms", "py", "pyw", "dmg", "pkg", "command", "rpm",
    )

    /** By the (sanitized) name's extension, case-insensitive. */
    fun risky(name: String): Boolean = FileNames.risky(name) || FileNames.extension(name) in DESKTOP
}
