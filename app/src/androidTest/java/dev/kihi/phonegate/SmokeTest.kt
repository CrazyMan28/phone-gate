package dev.kihi.phonegate

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kihi.phonegate.data.adb.AdbIdentityStore
import dev.kihi.phonegate.data.adb.AdbShellBackend
import dev.kihi.phonegate.data.net.KtorGateServer
import dev.kihi.phonegate.data.net.TokenStore
import dev.kihi.phonegate.data.net.gateModule
import dev.kihi.phonegate.data.phone.AndroidApkReader
import dev.kihi.phonegate.data.phone.BitmapShrinker
import dev.kihi.phonegate.domain.RequestGuard
import dev.kihi.phonegate.domain.ShellProtocol
import dev.kihi.phonegate.domain.UiDump
import dev.kihi.phonegate.ui.MainActivity
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import java.io.File
import java.net.InetAddress
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Things that only break on a real Android runtime. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val phone by lazy { TestPhone(File(context.cacheDir, "test-apks")) }

    @Test fun appOpensSwitchedOff() {
        compose.onNodeWithText("Off").assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertIsDisplayed()
    }

    @Test fun appKnowsWhenItsOwnScreenIsShowing() {
        val guard = (context.applicationContext as PhoneGateApp).screenGuard
        assertTrue(guard.isVisible())
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(guard.isVisible())
    }

    @Test fun keyIsCreatedOnceAndReloaded() {
        val first = AdbIdentityStore(context).loadOrCreate()
        val second = AdbIdentityStore(context).loadOrCreate()
        assertArrayEquals(first.privateKey.encoded, second.privateKey.encoded)
        assertArrayEquals(first.certificate.encoded, second.certificate.encoded)
    }

    @Test fun serverRunsOnAndroidAndRefusesNonTailnetCallers() = runBlocking {
        // A raw socket avoids needing permission for unencrypted HTTP just for this test.
        val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") { gateModule(RequestGuard("t".repeat(43)), phone.mcp, phone.store) }
        server.start(wait = false)
        try {
            val port = server.engine.resolvedConnectors().first().port
            val status = java.net.Socket("127.0.0.1", port).use { socket ->
                socket.getOutputStream().write("GET /health HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray())
                socket.getInputStream().bufferedReader().readLine()
            }
            assertEquals("HTTP/1.1 403", status.take(12))
        } finally {
            server.stop(0, 1_000)
        }
    }

    @Test fun serverRefusesToListenOutsideTheTailnet() {
        listOf("127.0.0.1", "0.0.0.0", "192.168.0.5").forEach { address ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { KtorGateServer(TokenStore(context), phone.mcp, phone.store).start(InetAddress.getByName(address)) }
            }
        }
    }

    @Test fun androidShellReportsExitCodesAndStopsReadingByItself() {
        fun run(script: String, input: String = ""): Pair<String, Int?> {
            val process = ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start()
            process.outputStream.apply { write(input.toByteArray()); flush() } // Left open on purpose, like a debug stream.
            val output = process.inputStream.readBytes()
            val result = ShellProtocol.finished(output, output.size, "MARK")!!
            return result.bytes.decodeToString() to result.exitCode
        }
        assertEquals("hi\n" to 3, run(ShellProtocol.wrap("echo hi; exit 3", "MARK")))
        assertEquals("hi\n" to 3, run(ShellProtocol.wrapRaw("echo hi; exit 3", "MARK")))
        assertEquals("hello" to 0, run(ShellProtocol.wrapRaw("head -c 5", "MARK"), input = "hello"))
    }

    @Test fun readsTheScreenListWithAndroidsOwnParser() {
        val xml = "<hierarchy><node class=\"a.Button\" text=\"A &amp; B\" bounds=\"[0,0][10,20]\" clickable=\"true\"/></hierarchy>"
        assertEquals("Button \"A & B\" at 5,10 (clickable)", UiDump.parse(xml).single().toString())
    }

    @Test fun readsWhoSignedAnApk() {
        val summary = AndroidApkReader(context).read(File(context.applicationInfo.sourceDir))!!
        assertEquals(context.packageName, summary.packageName)
        assertEquals("Phone Gate", summary.label)
        assertEquals(64, summary.signer!!.length)
        val junk = File(context.cacheDir, "junk.apk").apply { writeText("not an apk") }
        assertEquals(null, AndroidApkReader(context).read(junk))
    }

    @Test fun shrinksScreenshots() {
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(1440, 3120, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val shot = BitmapShrinker().shrink(png.toByteArray())
        assertEquals(1_568, shot.height)
        assertEquals(1440 to 3120, shot.screenWidth to shot.screenHeight)
        assertEquals("image/jpeg", shot.mimeType)
    }

    @Test fun connectingToSomethingThatIsNotAdbFailsCleanly() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fake ->
            thread { runCatching { fake.accept().close() } }
            assertThrows(java.io.IOException::class.java) {
                runBlocking { AdbShellBackend(AdbIdentityStore(context)).connect(fake.localPort) }
            }
        }
    }
}
