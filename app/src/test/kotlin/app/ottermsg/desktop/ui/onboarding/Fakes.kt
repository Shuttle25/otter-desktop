package app.ottermsg.desktop.ui.onboarding

import app.ottermsg.core.crypto.InviteLink
import app.ottermsg.core.data.backup.Restorer
import app.ottermsg.core.data.registration.Registrar
import app.ottermsg.proto.v1.InviteBundle
import app.ottermsg.proto.v1.Record
import com.google.protobuf.ByteString

/** A well-formed invite link (a signed INVITE present), as the onboarding sees it before the engine checks it. */
val TEST_LINK: String = InviteLink.encode(InviteBundle.newBuilder().setSecret(ByteString.copyFrom(ByteArray(32)))
    .setNetworkPub(ByteString.copyFrom(ByteArray(32) { it.toByte() })).setInviterName("Мама")
    .setInvite(Record.getDefaultInstance()).build())

/** A link made by 0.9.0 or older: no signed INVITE. */
val OLD_LINK: String = InviteLink.encode(InviteBundle.newBuilder().setSecret(ByteString.copyFrom(ByteArray(32))).build())

class FakeRegistrar(var result: Result<Unit> = Result.success(Unit)) : Registrar {
    val calls = mutableListOf<List<Any>>()
    override suspend fun register(link: String, displayName: String, username: String, seed: ByteArray): Result<Unit> {
        calls += listOf(link, displayName, username, seed.copyOf())
        return result
    }
}

class FakeRestorer(var result: Result<Unit> = Result.success(Unit), var history: Result<Unit> = Result.success(Unit)) : Restorer {
    val calls = mutableListOf<String>()
    override suspend fun withPassword(link: String, username: String, password: String): Result<Unit> {
        calls += "password:$username:$password"; return result
    }
    override suspend fun withWords(link: String, words: List<String>): Result<Unit> { calls += "words:${words.size}"; return result }
    override suspend fun addHistory(password: String): Result<Unit> { calls += "history:$password"; return history }
}
