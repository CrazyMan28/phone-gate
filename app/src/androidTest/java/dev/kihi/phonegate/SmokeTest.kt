package dev.kihi.phonegate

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
import dev.kihi.phonegate.domain.RequestGuard
import dev.kihi.phonegate.ui.MainActivity
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import java.net.InetAddress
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
        val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") { gateModule(RequestGuard("t".repeat(43))) }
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
                runBlocking { KtorGateServer(TokenStore(context)).start(InetAddress.getByName(address)) }
            }
        }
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
