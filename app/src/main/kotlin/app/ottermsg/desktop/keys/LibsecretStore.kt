package app.ottermsg.desktop.keys

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Secret Service failed (locked/missing keyring, D-Bus error). Carries libsecret's message, never secret content. */
class SecretStoreException(message: String) : Exception(message)

/**
 * D153, Linux: secrets in the Secret Service (GNOME keyring) via libsecret's simple password API, bound with JNA.
 * Schema `app.ottermsg.desktop` with string attributes `name` and `root` (the data folder's [rootId], so every data folder
 * has its own items); item label `Otter Desktop (<name>, <root>)`; default collection; the value is stored
 * base64-encoded (libsecret passwords are NUL-terminated strings).
 *
 * Items without `root` (from development builds before it was added) are never read or removed: no release ever wrote
 * them (0.1.0 did not ship), so there is no migration or cleanup for them; a developer's keyring may still hold some.
 */
class LibsecretStore(dataRoot: File) : SecretStore {
    private val root = rootId(dataRoot)

    @Suppress("FunctionName")
    private interface Secret : Library {
        // the attribute varargs are (key, value, ..., NULL); Kotlin vararg → Java varargs → JNA calls it as variadic
        fun secret_password_store_sync(schema: Pointer, collection: String?, label: String, password: Pointer,
                                       cancellable: Pointer?, error: PointerByReference, vararg attrs: Any?): Int
        fun secret_password_lookup_sync(schema: Pointer, cancellable: Pointer?, error: PointerByReference, vararg attrs: Any?): Pointer?
        fun secret_password_clear_sync(schema: Pointer, cancellable: Pointer?, error: PointerByReference, vararg attrs: Any?): Int
        fun secret_password_free(password: Pointer?) // wipes, then frees
        fun secret_service_get_sync(flags: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
        fun secret_collection_for_alias_sync(service: Pointer, alias: String, flags: Int, cancellable: Pointer?,
                                             error: PointerByReference): Pointer?
        fun secret_collection_get_locked(collection: Pointer): Int
    }

    @Suppress("FunctionName")
    private interface GLib : Library { fun g_error_free(error: Pointer) }

    @Suppress("FunctionName")
    private interface GObject : Library { fun g_object_unref(obj: Pointer) }

    private class Native_(val secret: Secret, val glib: GLib, val gobject: GObject, val schema: Memory, val keep: List<Memory>)

    private val native: Native_ by lazy {
        val secret = Native.load("secret-1", Secret::class.java) // libsecret-1.so.0
        val glib = Native.load("glib-2.0", GLib::class.java)
        val gobject = Native.load("gobject-2.0", GObject::class.java)
        val schemaName = cString(SCHEMA)
        val attrName = cString(ATTR)
        val attrRoot = cString(ATTR_ROOT)
        // SecretSchema (LP64): const gchar *name @0; SecretSchemaFlags flags @8 (+4 pad);
        // SecretSchemaAttribute attributes[32] @16, each {const gchar *name @0; SecretSchemaAttributeType type @8; pad} = 16 B;
        // gint reserved @528 (+4 pad); gpointer reserved1..7 @536..584 → 592 B. An attribute with a NULL name ends the list.
        val schema = Memory(SCHEMA_SIZE).apply {
            clear()
            setPointer(0, schemaName)
            setInt(8, 0) // SECRET_SCHEMA_NONE: the schema name is stored and matched as xdg:schema
            setPointer(16, attrName)
            setInt(24, 0) // SECRET_SCHEMA_ATTRIBUTE_STRING
            setPointer(32, attrRoot)
            setInt(40, 0) // SECRET_SCHEMA_ATTRIBUTE_STRING
        }
        Native_(secret, glib, gobject, schema, listOf(schemaName, attrName, attrRoot))
    }

    private val probe: Boolean by lazy {
        try {
            val v = ByteArray(16).also(SecureRandom()::nextBytes)
            save(PROBE, v)
            val ok = load(PROBE)?.contentEquals(v) == true
            delete(PROBE)
            ok && load(PROBE) == null
        } catch (_: Throwable) { // UnsatisfiedLinkError, D-Bus/keyring errors
            false
        }
    }

    override fun available(): Boolean = probe

    override fun save(name: String, value: ByteArray) {
        requireSecretName(name)
        val b64 = Base64.getEncoder().encode(value)
        val pw = Memory(b64.size + 1L).apply { write(0, b64, 0, b64.size); setByte(b64.size.toLong(), 0) }
        b64.fill(0)
        try {
            val n = native
            val err = PointerByReference()
            val ok = n.secret.secret_password_store_sync(n.schema, COLLECTION_DEFAULT, "Otter Desktop ($name, $root)", pw, null, err,
                ATTR, name, ATTR_ROOT, root, null)
            raise(err, "store")
            if (ok == 0) throw SecretStoreException("Secret Service: store failed")
        } finally {
            pw.clear()
        }
    }

    override fun load(name: String): ByteArray? {
        requireSecretName(name)
        val n = native
        val err = PointerByReference()
        val p = n.secret.secret_password_lookup_sync(n.schema, null, err, ATTR, name, ATTR_ROOT, root, null)
        raise(err, "lookup")
        if (p == null) {
            // NULL without a GError is both "no such item" and "unlock prompt dismissed" (the item stays hidden in a
            // locked collection). Only an unlocked default collection, where we store, makes it a real "absent".
            if (defaultCollectionLocked()) throw SecretStoreException("Secret Service: the keyring is locked")
            return null
        }
        try {
            var len = 0L
            while (p.getByte(len) != 0.toByte()) len++
            val b64 = p.getByteArray(0, len.toInt())
            try {
                return Base64.getDecoder().decode(b64)
            } catch (_: IllegalArgumentException) {
                throw SecretStoreException("Secret Service: item $name is damaged")
            } finally {
                b64.fill(0)
            }
        } finally {
            n.secret.secret_password_free(p)
        }
    }

    override fun delete(name: String) {
        requireSecretName(name)
        val n = native
        val err = PointerByReference()
        n.secret.secret_password_clear_sync(n.schema, null, err, ATTR, name, ATTR_ROOT, root, null) // FALSE = nothing to delete
        raise(err, "clear")
    }

    /** Whether the `default` alias collection is locked; false when there is no default collection (nothing stored). */
    private fun defaultCollectionLocked(): Boolean {
        val n = native
        val err = PointerByReference()
        val service = n.secret.secret_service_get_sync(SERVICE_NONE, null, err)
        raise(err, "connect")
        if (service == null) throw SecretStoreException("Secret Service: no service")
        try {
            val coll = n.secret.secret_collection_for_alias_sync(service, COLLECTION_DEFAULT, COLLECTION_NONE, null, err)
            raise(err, "collection")
            if (coll == null) return false
            try { return n.secret.secret_collection_get_locked(coll) != 0 } finally { n.gobject.g_object_unref(coll) }
        } finally {
            n.gobject.g_object_unref(service)
        }
    }

    /** GError { GQuark domain @0; gint code @4; gchar *message @8 } → exception; the GError is freed. */
    private fun raise(err: PointerByReference, op: String) {
        val e = err.value ?: return
        val msg = try { e.getPointer(8)?.getString(0) ?: "?" } finally { native.glib.g_error_free(e) }
        throw SecretStoreException("Secret Service $op failed: $msg")
    }

    companion object {
        private const val SCHEMA = "app.ottermsg.desktop"
        private const val ATTR = "name"
        private const val ATTR_ROOT = "root"

        /** The first 16 hex digits of SHA-256 of the data folder's canonical path. */
        fun rootId(dataRoot: File): String =
            MessageDigest.getInstance("SHA-256").digest(dataRoot.canonicalPath.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

        private const val PROBE = "probe"
        private const val COLLECTION_DEFAULT = "default" // SECRET_COLLECTION_DEFAULT
        private const val SCHEMA_SIZE = 592L
        private const val SERVICE_NONE = 0 // SECRET_SERVICE_NONE
        private const val COLLECTION_NONE = 0 // SECRET_COLLECTION_NONE

        private fun cString(s: String) = s.toByteArray().let { b -> Memory(b.size + 1L).apply { write(0, b, 0, b.size); setByte(b.size.toLong(), 0) } }
    }
}
