package app.ottermsg.desktop.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class DesktopDirsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun linuxDefaultsUnderHome() {
        val home = tmp.root
        val d = DesktopDirs.forThisUser(env = emptyMap(), home = home, windows = false)
        assertEquals(File(home, ".local/share/otter-desktop"), d.dataRoot)
        assertEquals(File(home, ".local/share/otter-desktop/files"), d.files)
        assertEquals(File(home, ".local/share/otter-desktop/no_backup"), d.noBackup)
        assertEquals(File(home, ".local/share/otter-desktop/keys"), d.keysDir)
        assertEquals(File(home, ".cache/otter-desktop/cache"), d.cache)
        listOf(d.dataRoot, d.files, d.noBackup, d.keysDir, d.cache).forEach {
            assertTrue(it.isDirectory)
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(it.toPath())))
        }
    }

    @Test fun missingParentsGetTheDefaultPermissionsOnlyOttersOwnAreOwnerOnly() {
        val home = tmp.root
        val d = DesktopDirs.forThisUser(env = emptyMap(), home = home, windows = false)
        fun perms(f: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
        val usual = perms(Files.createDirectory(File(home, "reference").toPath()).toFile()) // what the umask gives
        listOf(".local", ".local/share", ".cache").forEach { assertEquals(it, usual, perms(File(home, it))) }
        assertEquals("rwx------", perms(File(home, ".cache/otter-desktop")))
        assertEquals("rwx------", perms(d.dataRoot))
    }

    @Test fun linuxHonoursXdg() {
        val data = File(tmp.root, "xd"); val cache = File(tmp.root, "xc")
        val d = DesktopDirs.forThisUser(mapOf("XDG_DATA_HOME" to data.path, "XDG_CACHE_HOME" to cache.path), tmp.root, false)
        assertEquals(File(data, "otter-desktop/files"), d.files)
        assertEquals(File(cache, "otter-desktop/cache"), d.cache)
    }

    @Test fun windowsUsesLocalAppData() {
        val local = File(tmp.root, "Local")
        val d = DesktopDirs.forThisUser(mapOf("LOCALAPPDATA" to local.path), tmp.root, true)
        assertEquals(File(local, "Otter"), d.dataRoot)
        assertEquals(File(local, "Otter/files"), d.files)
        assertEquals(File(local, "Otter/no_backup"), d.noBackup)
        assertEquals(File(local, "Otter/cache"), d.cache)
        assertTrue(d.cache.isDirectory)
    }

    @Test fun windowsWithoutLocalAppDataFallsBackToHome() {
        val d = DesktopDirs.forThisUser(emptyMap(), tmp.root, true)
        assertEquals(File(tmp.root, "AppData/Local/Otter"), d.dataRoot)
    }
}
