package app.ottermsg.desktop

import app.ottermsg.desktop.ui.theme.SystemDarkMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LaunchOptionsTest {
    private fun opts(props: Map<String, String> = emptyMap(), env: Map<String, String> = emptyMap()) =
        LaunchOptions.from({ props[it] }, { env[it] })

    @Test fun defaultsAreTheUsers() = assertEquals(LaunchOptions(false, null, useOsKeyStore = true), opts())

    @Test fun plaintextFromPropertyOrEnv() {
        assertTrue(opts(mapOf("otter.allowPlaintext" to "true")).allowPlaintext)
        assertTrue(opts(env = mapOf("OTTER_ALLOW_PLAINTEXT" to "1")).allowPlaintext)
        assertFalse(opts(mapOf("otter.allowPlaintext" to "yes")).allowPlaintext)
    }

    @Test fun aDataDirOverrideKeepsAwayFromTheRealKeyring() {
        val o = opts(mapOf("otter.dataDir" to "/tmp/x"))
        assertEquals(File("/tmp/x"), o.dataDir); assertFalse(o.useOsKeyStore)
        assertTrue(opts(mapOf("otter.dataDir" to "/tmp/x", "otter.keyStore" to "os")).useOsKeyStore)
        assertFalse(opts(mapOf("otter.keyStore" to "none")).useOsKeyStore)
    }

    @Test fun systemDarkFromGsettings() {
        assertTrue(SystemDarkMode.detect { "'prefer-dark'\n" })
        assertFalse(SystemDarkMode.detect { "'default'\n" })
        assertFalse(SystemDarkMode.detect { null })
    }
}
