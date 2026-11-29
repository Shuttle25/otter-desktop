package app.ottermsg.desktop.db

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.SQLException
import java.sql.Statement
import java.util.Properties

class JdbcConnectionTest {
    private inline fun <reified T> wrap(real: T, crossinline hook: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, args ->
            hook(m.name, args)?.let { return@newProxyInstance it }
            try { m.invoke(real, *(args ?: emptyArray())) } catch (e: InvocationTargetException) { throw e.targetException }
        } as T

    @Test fun aProbeWhoseRollbackFailsStillReportsATransaction() {
        val real = org.sqlite.JDBC.createConnection("jdbc:sqlite::memory:", Properties())
        var failRollback = false
        val conn = wrap<Connection>(real) { name, _ ->
            if (name != "createStatement") null
            else wrap<Statement>(real.createStatement()) { n, a ->
                if (n == "execute" && failRollback && a?.get(0) == "ROLLBACK") throw SQLException("rollback failed") else null
            }
        }
        JdbcConnection(conn).use { c ->
            fun exec(sql: String) = c.prepare(sql).use { it.step() }
            exec("CREATE TABLE u(x NOT NULL)")
            exec("BEGIN IMMEDIATE TRANSACTION")
            real.createStatement().use { it.execute("ROLLBACK") } // SQLite ended it by itself (as on SQLITE_FULL)
            failRollback = true
            try { exec("INSERT INTO u VALUES (NULL)"); fail() } catch (_: androidx.sqlite.SQLiteException) { } // fails at step
            // the probe's BEGIN DEFERRED is still open: never report idle
            assertTrue(c.inTransaction())
        }
    }
}
