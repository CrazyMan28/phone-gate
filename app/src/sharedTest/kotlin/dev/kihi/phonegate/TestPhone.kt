package dev.kihi.phonegate

import dev.kihi.phonegate.data.mcp.AppTools
import dev.kihi.phonegate.data.mcp.McpEndpoint
import dev.kihi.phonegate.data.mcp.Picture
import dev.kihi.phonegate.data.mcp.ScreenTools
import dev.kihi.phonegate.data.mcp.SystemTools
import dev.kihi.phonegate.data.mcp.ToolBox
import dev.kihi.phonegate.data.phone.ApkStore
import dev.kihi.phonegate.domain.ApkSummary
import dev.kihi.phonegate.domain.AppIdentity
import dev.kihi.phonegate.domain.ApprovalManager
import dev.kihi.phonegate.domain.LastUse
import dev.kihi.phonegate.domain.MonotonicClock
import dev.kihi.phonegate.domain.RawResult
import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.ShellResult
import dev.kihi.phonegate.domain.TailnetAddressSource
import dev.kihi.phonegate.domain.ToolGate
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import kotlin.time.Duration

/** The whole tool side of the app, with a shell that only remembers what it was asked to run. */
class TestPhone(folder: File, clock: MonotonicClock = MonotonicClock { Duration.ZERO }) {
    val commands = mutableListOf<String>()
    val inputs = mutableListOf<ByteArray>()
    var answer: (String) -> ShellResult = { ShellResult("", 0) }
    var rawAnswer: (String) -> RawResult = { RawResult(ByteArray(0), 0) }
    var apk: ApkSummary? = ApkSummary("My App", "com.example.app", "1.2 (3)", "ab".repeat(32))
    val downloads = mutableListOf<String>()

    private val shell = object : ShellBackend {
        override val isConnected = true
        override suspend fun pair(port: Int, code: String) = Unit
        override suspend fun connect(port: Int) = Unit
        override suspend fun disconnect() = Unit
        override suspend fun exec(command: String, timeout: Duration): ShellResult {
            commands += command
            return answer(command)
        }
        override suspend fun execRaw(command: String, timeout: Duration, input: InputStream?): RawResult {
            commands += command
            input?.let { inputs += it.readBytes() }
            return rawAnswer(command)
        }
    }
    private val app = AppIdentity("dev.kihi.phonegate", "0.1.9")
    private val tailnet = object : TailnetAddressSource {
        override fun current(): InetAddress = InetAddress.getByName("100.100.1.2")
    }

    val approvals = ApprovalManager(clock)
    val gate = ToolGate(approvals) { false }
    val lastUse = LastUse(clock)
    val store = ApkStore(folder, clock)
    val tools = ToolBox(
        gate,
        ScreenTools(shell) { png -> Picture(png, "image/png", 720, 1560, 1440, 3120) },
        AppTools(
            shell, app, store,
            reader = { apk },
            downloader = { url -> downloads += url; store.save("download", "apk from github".byteInputStream()) },
            tailnet,
        ),
        SystemTools(shell),
    )
    val mcp = McpEndpoint(tools, app, lastUse)
}
