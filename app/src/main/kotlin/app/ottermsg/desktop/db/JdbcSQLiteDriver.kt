package app.ottermsg.desktop.db

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.throwSQLiteException
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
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

/** SQLException → androidx [androidx.sqlite.SQLiteException] with the SQLite result code; the message never holds bind values. */
internal inline fun <R> jdbc(block: () -> R): R = try { block() } catch (e: SQLException) {
    throwSQLiteException(e.errorCode, e.message ?: "SQLite error ${e.errorCode}")
}

internal class JdbcConnection(internal val conn: Connection) : SQLiteConnection {
    /** sqlite-jdbc exposes no sqlite3_get_autocommit: tracked from the transaction SQL that succeeded on this connection. */
    private var txDepth = 0 // 0 = autocommit; BEGIN opens 1; a SAVEPOINT outside a transaction opens one too

    override fun inTransaction(): Boolean = txDepth > 0

    override fun prepare(sql: String): SQLiteStatement = JdbcStatement(this, sql, jdbc { conn.prepareStatement(sql) })

    internal fun executed(sql: String) {
        val s = sql.trimStart().uppercase()
        when {
            s.startsWith("BEGIN") -> txDepth = 1
            s.startsWith("COMMIT") || s.startsWith("END") -> txDepth = 0
            s.startsWith("ROLLBACK") -> if (!Regex("^ROLLBACK\\s+(TRANSACTION\\s+)?TO\\b").containsMatchIn(s)) txDepth = 0
            s.startsWith("SAVEPOINT") -> txDepth++
            s.startsWith("RELEASE") -> if (txDepth > 0) txDepth--
        }
        // BEGIN then SAVEPOINT counts 2, RELEASE back to 1, END to 0; a lone SAVEPOINT counts 1 and its RELEASE ends it
    }

    override fun close() = jdbc { conn.close() }
}

internal class JdbcStatement(private val owner: JdbcConnection, private val sql: String, private val ps: PreparedStatement) : SQLiteStatement {
    private var rs: ResultSet? = null
    private var executed = false
    private var hasRow = false

    override fun bindBlob(index: Int, value: ByteArray) = jdbc { ps.setBytes(index, value) }
    override fun bindDouble(index: Int, value: Double) = jdbc { ps.setDouble(index, value) }
    override fun bindLong(index: Int, value: Long) = jdbc { ps.setLong(index, value) }
    override fun bindText(index: Int, value: String) = jdbc { ps.setString(index, value) }
    override fun bindNull(index: Int) = jdbc { ps.setNull(index, java.sql.Types.NULL) }
    override fun clearBindings() = jdbc { ps.clearParameters() }

    private fun row(): ResultSet = rs?.takeIf { hasRow } ?: throwSQLiteException(21, "no row: step() did not return true")
    private fun value(index: Int): Any? = jdbc { row().getObject(index + 1) } // Room's columns are 0-based, JDBC's 1-based

    override fun getBlob(index: Int): ByteArray = when (val v = value(index)) {
        null -> ByteArray(0)
        is ByteArray -> v
        else -> v.toString().encodeToByteArray()
    }
    override fun getDouble(index: Int): Double = jdbc { row().getDouble(index + 1) }
    override fun getLong(index: Int): Long = jdbc { row().getLong(index + 1) }
    override fun getText(index: Int): String = when (val v = value(index)) {
        null -> ""
        is ByteArray -> v.decodeToString()
        else -> jdbc { row().getString(index + 1) }
    }
    override fun isNull(index: Int): Boolean = value(index) == null
    override fun getColumnType(index: Int): Int = when (value(index)) {
        null -> SQLITE_DATA_NULL
        is Int, is Long, is Short, is Byte, is Boolean -> SQLITE_DATA_INTEGER
        is Double, is Float -> SQLITE_DATA_FLOAT
        is ByteArray -> SQLITE_DATA_BLOB
        else -> SQLITE_DATA_TEXT
    }

    private fun meta(): ResultSetMetaData? = jdbc { rs?.metaData ?: ps.metaData }
    override fun getColumnCount(): Int = jdbc { meta()?.columnCount ?: 0 }
    override fun getColumnName(index: Int): String = jdbc { meta()?.getColumnLabel(index + 1) } ?: throwSQLiteException(25, "column index out of range")

    override fun step(): Boolean = jdbc {
        if (!executed) {
            executed = true
            rs = if (ps.execute()) ps.resultSet else null
            owner.executed(sql)
        }
        hasRow = rs?.next() ?: false
        hasRow
    }

    override fun reset() = jdbc {
        rs?.close(); rs = null
        executed = false; hasRow = false
    }

    override fun close() = jdbc {
        try { rs?.close() } finally { rs = null; ps.close() }
        Unit
    }
}
