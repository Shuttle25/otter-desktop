package app.ottermsg.desktop.keys

class FakeSecretStore : SecretStore {
    val items = HashMap<String, ByteArray>()
    /** When set, every operation fails like a locked keyring / D-Bus timeout. */
    var failure: (() -> Throwable)? = null
    var loads = 0
    private fun fail() { failure?.let { throw it() } }
    override fun available() = failure == null
    @Synchronized override fun load(name: String): ByteArray? { fail(); loads++; return items[name]?.copyOf() }
    @Synchronized override fun save(name: String, value: ByteArray) { fail(); items[name] = value.copyOf() }
    @Synchronized override fun delete(name: String) { fail(); items.remove(name) }
}
