package dev.kihi.phonegate.data.adb

import android.os.Build
import dev.kihi.phonegate.domain.RawResult
import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.ShellProtocol
import dev.kihi.phonegate.domain.ShellResult
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Talks to this phone's own debugging service over loopback. It never connects to another device. */
@Singleton
class AdbShellBackend @Inject constructor(identities: AdbIdentityStore) : ShellBackend {
    private val manager by lazy { Manager(identities.loadOrCreate()) }

    override val isConnected: Boolean get() = manager.isConnected

    override suspend fun pair(port: Int, code: String) = withContext(Dispatchers.IO) {
        try {
            manager.pair(LOOPBACK, port, code)
        } catch (e: Exception) {
            throw IOException("Pairing failed. Check the code and keep the pairing window open. (${e.describe()})", e)
        }
        Unit
    }

    override suspend fun connect(port: Int) = withContext(Dispatchers.IO) {
        manager.disconnect()
        val connected = try {
            manager.connect(LOOPBACK, port)
        } catch (e: AdbPairingRequiredException) {
            throw IOException("This app is not paired with the phone yet. Pair first.", e)
        } catch (e: Exception) {
            throw IOException("Could not connect to the phone's own wireless debugging. (${e.describe()})", e)
        }
        if (!connected) throw IOException("The phone's wireless debugging did not accept the connection.")
    }

    // "shell:" runs on a terminal, so closing the stream also stops the command.
    override suspend fun exec(command: String, timeout: Duration): ShellResult {
        val marker = newMarker()
        val raw = run("shell:${ShellProtocol.wrap(command, marker)}", marker, timeout, input = null)
        return ShellResult(raw.bytes.decodeToString().replace("\r\n", "\n"), raw.exitCode)
    }

    // "exec:" has no terminal in between, which would change the bytes.
    override suspend fun execRaw(command: String, timeout: Duration, input: InputStream?): RawResult {
        val marker = newMarker()
        return run("exec:${ShellProtocol.wrapRaw(command, marker)}", marker, timeout, input)
    }

    private suspend fun run(service: String, marker: String, timeout: Duration, input: InputStream?): RawResult =
        withContext(Dispatchers.IO) {
            val stream = manager.openStream(service)
            // Reads and writes block. Closing the stream is the only way to stop them, on a timeout
            // and also when the caller goes away. Undispatched, so the close is always in place.
            val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    delay(timeout)
                } finally {
                    runCatching { stream.close() }
                }
            }
            if (input != null) launch { runCatching { stream.feed(input) } }
            try {
                stream.readUntil(marker)
            } finally {
                closer.cancel()
            }
        }

    private fun newMarker() = "__pg_${UUID.randomUUID()}"

    override suspend fun disconnect() = withContext(Dispatchers.IO) { manager.disconnect() }

    private fun AdbStream.feed(input: InputStream) {
        val buffer = ByteArray(CHUNK)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            write(buffer, 0, count)
            flush()
        }
    }

    private fun AdbStream.readUntil(marker: String): RawResult {
        val out = Output()
        val buffer = ByteArray(CHUNK)
        while (out.size() < MAX_OUTPUT) {
            // The library throws instead of returning -1 when the stream closes with nothing left.
            val count = try {
                read(buffer, 0, buffer.size)
            } catch (e: IOException) {
                if (isClosed) -1 else throw e
            }
            if (count < 0) break
            out.write(buffer, 0, count)
            // Never wait for the stream to close: the library can miss that and hang.
            out.finished(marker)?.let { return it }
        }
        return RawResult(out.toByteArray(), exitCode = null)
    }

    private class Output : ByteArrayOutputStream() {
        fun finished(marker: String) = ShellProtocol.finished(buf, count, marker)
    }

    private fun Throwable.describe() = "${javaClass.simpleName}: ${message ?: "no details"}"

    private class Manager(private val identity: AdbIdentity) : AbsAdbConnectionManager() {
        init {
            api = Build.VERSION.SDK_INT
            setTimeout(15, TimeUnit.SECONDS)
            isThrowOnUnauthorised = true
        }

        override fun getPrivateKey(): PrivateKey = identity.privateKey
        override fun getCertificate(): Certificate = identity.certificate
        override fun getDeviceName(): String = "Phone Gate"
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
        const val CHUNK = 64 * 1024
        const val MAX_OUTPUT = 32 * 1024 * 1024
    }
}
