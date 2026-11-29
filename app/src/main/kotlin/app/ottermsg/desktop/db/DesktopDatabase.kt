package app.ottermsg.desktop.db

import androidx.room.Room
import app.ottermsg.core.database.OtterDatabase
import app.ottermsg.core.database.OtterDatabase_Impl
import java.io.File
import java.sql.SQLException
import kotlinx.coroutines.Dispatchers
import org.sqlite.mc.SQLiteMCSqlCipherConfig

/** The database file does not open with the given key (or is not a database at all). The file was not modified. */
class WrongDatabaseKey : Exception("the database does not open with this key")

/**
 * D154: the engine's database as an encrypted file. SQLite3MultipleCiphers in the SQLCipher v4 scheme, keyed with the
 * 32-byte [key] as a raw key (`x'…'`: no passphrase KDF), so the file is a regular SQLCipher 4 database.
 */
object DesktopDatabase {
    private const val SQLITE_NOTADB = 26

    fun open(file: File, key: ByteArray): OtterDatabase {
        require(key.size == 32) { "the database key must be 32 bytes" }
        // the props hold the key as hex (`key=x'…'`): never log them, never put them in an exception message
        val props = SQLiteMCSqlCipherConfig.getV4Defaults().withRawUnsaltedKey(key).build().toProperties()
        probe(file, props)
        return Room.databaseBuilder<OtterDatabase>(name = file.path, factory = { OtterDatabase_Impl() })
            .setDriver(JdbcSQLiteDriver(props))
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    /** Read-only check before Room touches the file: a wrong key fails here, with nothing written. */
    private fun probe(file: File, props: java.util.Properties) {
        try {
            org.sqlite.JDBC.createConnection("jdbc:sqlite:${file.path}", props).use { c ->
                c.createStatement().use { it.executeQuery("SELECT count(*) FROM sqlite_master").use { rs -> rs.next() } }
            }
        } catch (e: SQLException) {
            if (e.errorCode and 0xff == SQLITE_NOTADB) throw WrongDatabaseKey()
            throw e
        }
    }
}
