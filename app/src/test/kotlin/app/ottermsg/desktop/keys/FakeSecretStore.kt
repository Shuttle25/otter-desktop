package app.ottermsg.desktop.keys

class FakeSecretStore : SecretStore {
    val items = HashMap<String, ByteArray>()
    override fun available() = true
    override fun load(name: String) = items[name]?.copyOf()
    override fun save(name: String, value: ByteArray) { items[name] = value.copyOf() }
    override fun delete(name: String) { items.remove(name) }
}
