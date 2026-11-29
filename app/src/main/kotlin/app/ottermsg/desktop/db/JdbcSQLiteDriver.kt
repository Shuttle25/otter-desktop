package app.ottermsg.desktop.db

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.util.Properties

/**
 * D154: Room's [SQLiteDriver] over sqlite-jdbc (io.github.willena, SQLite3MultipleCiphers), so the engine's database is
 * encrypted on desktop. [props] carry the cipher config and key: never log them, nor bind values.
 * Room drives transactions with SQL (BEGIN/END/ROLLBACK/SAVEPOINT), so JDBC autocommit stays on.
 */
class JdbcSQLiteDriver(private val props: Properties) : SQLiteDriver {
    override fun open(fileName: String): SQLiteConnection = JdbcConnection(jdbc { org.sqlite.JDBC.createConnection("jdbc:sqlite:$fileName", props) })
}

/** SQLException → androidx [SQLiteException] with the SQLite result code and the original as cause; the message never holds bind values. */
internal inline fun <R> jdbc(block: () -> R): R = try { block() } catch (e: SQLException) {
    throw SQLiteException("Error code: ${e.errorCode}, message: ${e.message}").apply { initCause(e) }
}

internal class JdbcConnection(internal val conn: Connection) : SQLiteConnection {
    /**
     * sqlite-jdbc exposes no sqlite3_get_autocommit: tracked from the transaction SQL run on this connection, and
     * re-checked against SQLite after any error inside a transaction (SQLite may have rolled back by itself: SQLITE_FULL,
     * IOERR, NOMEM, INSERT OR ROLLBACK, RAISE(ROLLBACK)). Room rolls back a recycled connection that reports a transaction
     * with no error handling, so a stale `true` would make that ROLLBACK throw and lose the writer for good.
     */
    private var txDepth = 0 // 0 = autocommit; BEGIN opens 1; a SAVEPOINT outside a transaction opens one too

    override fun inTransaction(): Boolean = txDepth > 0

    override fun prepare(sql: String): SQLiteStatement =
        JdbcStatement(this, sql.trimStart().take(40).uppercase(), jdbc { conn.prepareStatement(sql) })

    /** [head]: the statement's first characters, uppercased. Called after it ran without error. */
    internal fun executed(head: String) {
        when {
            head.startsWith("BEGIN") -> txDepth = 1
            head.startsWith("COMMIT") || head.startsWith("END") -> txDepth = 0
            head.startsWith("ROLLBACK") -> if (!isRollbackTo(head)) txDepth = 0
            head.startsWith("SAVEPOINT") -> txDepth++
            head.startsWith("RELEASE") -> if (txDepth > 0) txDepth--
        }
        // BEGIN then SAVEPOINT counts 2, RELEASE back to 1, END to 0; a lone SAVEPOINT counts 1 and its RELEASE ends it
    }

    /** The statement failed. A plain ROLLBACK leaves no transaction either way; any other error may have ended one. */
    internal fun failed(head: String) {
        if (head.startsWith("ROLLBACK") && !isRollbackTo(head)) { txDepth = 0; return }
        if (txDepth > 0 && !transactionOpen()) txDepth = 0
    }

    /** BEGIN fails ("cannot start a transaction within a transaction") exactly when one is open; else it is undone. */
    private fun transactionOpen(): Boolean {
        try {
            conn.createStatement().use { it.execute("BEGIN DEFERRED") }
        } catch (_: SQLException) { return true } // within a transaction (or the connection is broken): keep the count
        try { conn.createStatement().use { it.execute("ROLLBACK") } } catch (_: SQLException) {
            txDepth = 1; return true // the probe's own (empty) transaction is still open: never report idle
        }
        return false
    }

    private fun isRollbackTo(head: String) = ROLLBACK_TO.containsMatchIn(head)

    override fun close() = jdbc { conn.close() }

    private companion object { val ROLLBACK_TO = Regex("^ROLLBACK\\s+(TRANSACTION\\s+)?TO\\b") }
}

internal class JdbcStatement(private val owner: JdbcConnection, private val head: String, private val ps: PreparedStatement) : SQLiteStatement {
    private var rs: ResultSet? = null
    private var executed = false
    private var hasRow = false

    /** Read once at prepare: sqlite-jdbc's metadata throws for zero-column statements and after the result set closed. */
    private val columns: List<String> = try {
        val md = ps.metaData
        (1..md.columnCount).map { md.getColumnLabel(it) }
    } catch (_: SQLException) { emptyList() } // INSERT, BEGIN, …: no result columns

    /** The current row's values, each read from JDBC at most once (a BLOB is not copied again per getter). */
    private val row = arrayOfNulls<Any?>(columns.size)
    private val loaded = BooleanArray(columns.size)

    override fun bindBlob(index: Int, value: ByteArray) = jdbc { ps.setBytes(index, value) }
    override fun bindDouble(index: Int, value: Double) = jdbc { ps.setDouble(index, value) }
    override fun bindLong(index: Int, value: Long) = jdbc { ps.setLong(index, value) }
    override fun bindText(index: Int, value: String) = jdbc { ps.setString(index, value) }
    override fun bindNull(index: Int) = jdbc { ps.setNull(index, java.sql.Types.NULL) }
    override fun clearBindings() = jdbc { ps.clearParameters() }

    private fun value(index: Int): Any? {
        val r = rs?.takeIf { hasRow } ?: throw SQLiteException("no row: step() did not return true")
        if (index !in columns.indices) throw SQLiteException("column index $index out of range [0, ${columns.size})")
        if (!loaded[index]) { row[index] = jdbc { r.getObject(index + 1) }; loaded[index] = true } // Room is 0-based, JDBC 1-based
        return row[index]
    }

    override fun getBlob(index: Int): ByteArray = when (val v = value(index)) {
        null -> ByteArray(0)
        is ByteArray -> v
        else -> v.toString().encodeToByteArray()
    }
    override fun getDouble(index: Int): Double = when (val v = value(index)) {
        null -> 0.0
        is Number -> v.toDouble()
        is ByteArray -> v.decodeToString().trim().toDoubleOrNull() ?: 0.0
        else -> v.toString().trim().toDoubleOrNull() ?: 0.0
    }
    override fun getLong(index: Int): Long = when (val v = value(index)) {
        null -> 0L
        is Number -> v.toLong()
        is Boolean -> if (v) 1L else 0L
        else -> (if (v is ByteArray) v.decodeToString() else v.toString()).trim()
            .let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() ?: 0L }
    }
    override fun getText(index: Int): String = when (val v = value(index)) {
        null -> ""
        is ByteArray -> v.decodeToString()
        else -> v.toString()
    }
    override fun isNull(index: Int): Boolean = value(index) == null
    override fun getColumnType(index: Int): Int = when (value(index)) {
        null -> SQLITE_DATA_NULL
        is Int, is Long, is Short, is Byte, is Boolean -> SQLITE_DATA_INTEGER
        is Double, is Float -> SQLITE_DATA_FLOAT
        is ByteArray -> SQLITE_DATA_BLOB
        else -> SQLITE_DATA_TEXT
    }

    override fun getColumnCount(): Int = columns.size
    override fun getColumnName(index: Int): String =
        columns.getOrNull(index) ?: throw SQLiteException("column index $index out of range [0, ${columns.size})")
    override fun getColumnNames(): List<String> = columns

    override fun step(): Boolean {
        row.fill(null); loaded.fill(false); hasRow = false
        try {
            if (!executed) {
                executed = true
                rs = if (ps.execute()) ps.resultSet else null
                owner.executed(head)
            }
            hasRow = rs?.next() ?: false
            return hasRow
        } catch (e: SQLException) {
            owner.failed(head)
            jdbc { throw e }
        }
    }

    override fun reset() = jdbc {
        hasRow = false; executed = false
        rs?.close(); rs = null
    }

    override fun close() = jdbc {
        try { rs?.close() } finally { rs = null; ps.close() }
        Unit
    }
}
