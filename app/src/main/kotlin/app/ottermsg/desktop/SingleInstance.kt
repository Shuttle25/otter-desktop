package app.ottermsg.desktop

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.util.logging.Logger

/**
 * One Otter per data folder. The first instance holds `<dataRoot>/instance.lock` ([FileChannel.tryLock]), listens on a
 * loopback port and writes it to `<dataRoot>/instance.port`; a later launch finds the lock taken, sends `show` to that
 * port and exits. The first instance then gets an item on [showRequests] and brings its window to the front.
 */
class SingleInstance private constructor(
    private val channel: FileChannel, private val lock: FileLock, private val server: ServerSocket, private val portFile: File,
) : Closeable {
    private val _show = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** A later launch asked this instance to show itself. */
    val showRequests: SharedFlow<Unit> = _show

    private val thread = Thread({ serve() }, "otter-single-instance").apply { isDaemon = true; start() }

    private fun serve() {
        while (!server.isClosed) {
            val s = try { server.accept() } catch (_: SocketException) { return } catch (_: IOException) { continue }
            s.use {
                it.soTimeout = 2_000
                if (readRequest(it) == SHOW) _show.tryEmit(Unit)
            }
        }
    }

    /** At most [MAX_REQUEST] bytes up to a newline; anything longer, or not a line, is no request. */
    private fun readRequest(s: Socket): String? = runCatching {
        val buf = ByteArray(MAX_REQUEST)
        var n = 0
        val input = s.getInputStream()
        while (n < buf.size) {
            val b = input.read()
            if (b < 0) break
            if (b == '\n'.code) return@runCatching String(buf, 0, n, Charsets.US_ASCII).trim()
            buf[n++] = b.toByte()
        }
        null
    }.getOrNull()

    override fun close() {
        runCatching { server.close() }
        runCatching { portFile.delete() }
        runCatching { lock.release() }
        runCatching { channel.close() }
        thread.join(1_000)
    }

    sealed interface Result {
        /** This is the only instance: keep [instance] open for as long as the app runs. */
        data class First(val instance: SingleInstance) : Result
        /** Another instance runs; [notified] when it got the `show` request. Exit. */
        data class Other(val notified: Boolean) : Result
    }

    companion object {
        private const val SHOW = "show"
        private const val MAX_REQUEST = 16
        private val log = Logger.getLogger("SingleInstance")

        /** Claims [dataRoot] for this process, or tells the instance that holds it to show itself. */
        fun claim(dataRoot: File, notifyTimeoutMs: Long = 3_000): Result {
            dataRoot.mkdirs()
            val portFile = File(dataRoot, "instance.port")
            val ch = FileChannel.open(File(dataRoot, "instance.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock = try { ch.tryLock() } catch (_: OverlappingFileLockException) { null } // held in this JVM (tests)
            if (lock == null) {
                ch.close()
                return Result.Other(notify(portFile, notifyTimeoutMs))
            }
            val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
            val tmp = File(dataRoot, "instance.port.tmp")
            tmp.writeText(server.localPort.toString())
            if (!tmp.renameTo(portFile)) { portFile.delete(); tmp.renameTo(portFile) }
            return Result.First(SingleInstance(ch, lock, server, portFile))
        }

        /** The first instance may still be starting (no port file yet): retry until [timeoutMs]. */
        private fun notify(portFile: File, timeoutMs: Long): Boolean {
            val end = System.currentTimeMillis() + timeoutMs
            while (true) {
                val port = runCatching { portFile.readText().trim().toInt() }.getOrNull()
                if (port != null) try {
                    Socket().use { s ->
                        s.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1_000)
                        s.getOutputStream().apply { write("$SHOW\n".toByteArray()); flush() }
                    }
                    return true
                } catch (_: IOException) { }
                if (System.currentTimeMillis() > end) { log.warning("the running instance did not answer"); return false }
                Thread.sleep(100)
            }
        }
    }
}
