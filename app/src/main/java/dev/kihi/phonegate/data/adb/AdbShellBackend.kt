package dev.kihi.phonegate.data.adb

import android.os.Build
import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.ShellProtocol
import dev.kihi.phonegate.domain.ShellResult
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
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

    override suspend fun exec(command: String, timeout: Duration): ShellResult = withContext(Dispatchers.IO) {
        val marker = "__pg_${UUID.randomUUID()}"
        val stream = manager.openStream("shell:${ShellProtocol.wrap(command, marker)}")
        // Reads block, so the only way to enforce a time limit is to close the stream.
        val watchdog = launch {
            delay(timeout)
            runCatching { stream.close() }
        }
        try {
            ShellProtocol.parse(stream.readToEnd().decodeToString(), marker)
        } finally {
            watchdog.cancel()
            runCatching { stream.close() }
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) { manager.disconnect() }

    private fun AdbStream.readToEnd(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < MAX_OUTPUT) {
            // The library throws instead of returning -1 when the stream closes with nothing left.
            val count = try {
                read(buffer, 0, buffer.size)
            } catch (e: IOException) {
                if (isClosed) -1 else throw e
            }
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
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
        const val MAX_OUTPUT = 8 * 1024 * 1024
    }
}
