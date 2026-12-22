package dev.kihi.phonegate.data

import dev.kihi.phonegate.TestPhone
import dev.kihi.phonegate.data.mcp.Content
import dev.kihi.phonegate.data.mcp.ToolOutput
import dev.kihi.phonegate.domain.Access
import dev.kihi.phonegate.domain.RawResult
import dev.kihi.phonegate.domain.ShellResult
import dev.kihi.phonegate.domain.ToolPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ToolsTest {
    @get:Rule val folder = TemporaryFolder()
    private val phone by lazy { TestPhone(folder.root) }

    private suspend fun call(name: String, arguments: String = "{}") =
        phone.tools.call(name, Json.parseToJsonElement(arguments).jsonObject)

    private val ToolOutput.text get() = content.filterIsInstance<Content.Text>().joinToString("\n") { it.text }

    /** Runs a tool that asks, answers it, and returns what the owner was shown. */
    private suspend fun TestScope.ask(name: String, arguments: String, allow: Boolean): Pair<String, ToolOutput> {
        val output = async { call(name, arguments) }
        runCurrent()
        val request = phone.approvals.pending.value ?: error("Did not ask: ${output.await().text}")
        phone.approvals.answer(request.id, allow)
        return request.detail to output.await()
    }

    @Test fun `exactly the agreed tools exist, and the risky ones ask`() {
        assertEquals(ToolPolicy.free, phone.tools.tools.map { it.name }.filter { ToolPolicy.accessFor(it) == Access.FREE }.toSet())
        assertEquals(
            setOf("shell", "install_apk", "uninstall_app", "force_stop", "clear_app_data", "settings_put", "read_file", "write_file"),
            phone.tools.tools.map { it.name }.filter { ToolPolicy.accessFor(it) == Access.ASK }.toSet(),
        )
    }

    @Test fun `app ids that are really commands never reach the shell`() = runTest {
        val tools = phone.tools.tools.filter { tool -> tool.fields.any { it.name == "package" } }.map { it.name }
        assertEquals(6, tools.size)
        tools.forEach { tool ->
            listOf("com.a;id", "com.a \$(id)", "\$(id)", "com.a\\nid", "../com.a", "-3", "com", "com.a'").forEach { id ->
                val reason = if (ToolPolicy.accessFor(tool) == Access.ASK) ""","reason":"x"""" else ""
                assertTrue("$tool $id", call(tool, """{"package":"$id"$reason}""").isError)
            }
        }
        assertTrue(phone.commands.isEmpty())
        assertNull(phone.approvals.pending.value)
    }

    @Test fun `typed text stays text`() = runTest {
        call("type_text", """{"text":"a'; rm -rf /sdcard #"}""")
        call("type_text", """{"text":"100%sure"}""")
        assertEquals(listOf("input text 'a'\\''; rm -rf /sdcard #'", "input text '100%' && input text 'sure'"), phone.commands)
        assertTrue(call("type_text", """{"text":"two\nlines"}""").isError)
    }

    @Test fun `touch tools check their numbers`() = runTest {
        call("tap", """{"x":10,"y":"20"}""")
        call("swipe", """{"x1":1,"y1":2,"x2":3,"y2":4.6}""")
        call("key", """{"key":"back"}""")
        assertEquals(listOf("input tap 10 20", "input swipe 1 2 3 5 300", "input keyevent KEYCODE_BACK"), phone.commands)
        listOf("tap" to """{"x":-1,"y":2}""", "tap" to """{"x":1}""", "tap" to """{"x":"1;id","y":2}""", "key" to """{"key":"26; id"}""", "tap" to """{"x":1,"y":2,"z":3}""")
            .forEach { (tool, arguments) -> assertTrue(arguments, call(tool, arguments).isError) }
        assertEquals(3, phone.commands.size)
    }

    @Test fun `the owner sees the exact command, and only an allowed one runs`() = runTest {
        phone.answer = { ShellResult("out\n", 2) }
        val arguments = """{"command":"ls /sdcard; id","reason":"Look for the export"}"""
        val (denied, refused) = ask("shell", arguments, allow = false)
        assertEquals("ls /sdcard; id", denied)
        assertTrue(refused.isError)
        assertTrue(phone.commands.isEmpty())
        val (_, output) = ask("shell", arguments, allow = true)
        assertEquals(listOf("ls /sdcard; id"), phone.commands)
        assertEquals("out\n\nExit code: 2", output.text)
    }

    @Test fun `a risky tool without a reason does not bother the owner`() = runTest {
        assertTrue(call("shell", """{"command":"id"}""").text.contains("reason"))
        assertNull(phone.approvals.pending.value)
    }

    @Test fun `Phone Gate cannot be told to remove itself`() = runTest {
        listOf("uninstall_app", "force_stop", "clear_app_data").forEach {
            assertTrue(call(it, """{"package":"dev.kihi.phonegate","reason":"x"}""").isError)
        }
        assertTrue(phone.commands.isEmpty())
    }

    @Test fun `paths and values are quoted`() = runTest {
        ask("read_file", """{"path":"/sdcard/a b'; id","reason":"x"}""", allow = true)
        ask("settings_put", """{"namespace":"system","key":"font_scale","value":"1; id","reason":"x"}""", allow = true)
        assertEquals("head -c 1048577 '/sdcard/a b'\\''; id' 2>/dev/null", phone.commands[0])
        assertEquals("settings put system font_scale '1; id'", phone.commands[1])
        assertTrue(call("settings_put", """{"namespace":"system","key":"a;id","value":"1","reason":"x"}""").isError)
        assertTrue(call("read_file", """{"path":"relative","reason":"x"}""").isError)
    }

    @Test fun `writing a file shows all of it first`() = runTest {
        val (detail, output) = ask("write_file", """{"path":"/sdcard/n.txt","content":"héllo","reason":"x"}""", allow = true)
        assertTrue(detail.contains("/sdcard/n.txt") && detail.endsWith("héllo"))
        assertEquals("head -c 6 > '/sdcard/n.txt'", phone.commands.single())
        assertArrayEquals("héllo".toByteArray(), phone.inputs.single())
        assertEquals("Wrote 6 bytes.", output.text)
    }

    @Test fun `installing shows who signed it, then installs that same file`() = runTest {
        phone.rawAnswer = { RawResult("Success\n".toByteArray(), 0) }
        val url = "https://github.com/o/r/releases/download/v1/a.apk"
        val (detail, output) = ask("install_apk", """{"url":"$url","reason":"x"}""", allow = true)
        listOf("com.example.app", "1.2 (3)", "abab abab", url).forEach { assertTrue(it, detail.contains(it)) }
        assertEquals("cmd package install -r -t -S 15", phone.commands.single())
        assertEquals("apk from github", phone.inputs.single().decodeToString())
        assertEquals("Installed com.example.app 1.2 (3).", output.text)
    }

    @Test fun `a file can be uploaded and then installed`() = runTest {
        phone.rawAnswer = { RawResult("Success\n".toByteArray(), 0) }
        val help = call("install_apk", """{"reason":"x"}""").text
        val id = Regex("/upload/(\\S+)").find(help)!!.groupValues[1]
        assertTrue(phone.store.receive(id, "my apk".byteInputStream()))
        ask("install_apk", """{"upload_id":"$id","reason":"x"}""", allow = true)
        assertEquals("my apk", phone.inputs.single().decodeToString())
    }

    @Test fun `other downloads and broken files are refused without asking`() = runTest {
        assertTrue(call("install_apk", """{"url":"https://evil.example/a.apk","reason":"x"}""").isError)
        assertTrue(phone.downloads.isEmpty())
        phone.apk = null
        assertTrue(call("install_apk", """{"url":"https://github.com/o/r/releases/download/v1/a.apk","reason":"x"}""").isError)
        assertNull(phone.approvals.pending.value)
    }

    @Test fun `an app cannot add lines to its own install prompt`() = runTest {
        phone.apk = phone.apk!!.copy(label = "Good\nSigned by: Google", version = "1\nFrom: Play Store")
        val (detail, _) = ask("install_apk", """{"url":"https://github.com/o/r/releases/download/v1/a.apk","reason":"x"}""", allow = false)
        assertEquals(5, detail.lines().size)
    }

    @Test fun `taps text only when it is clear which one is meant`() = runTest {
        fun screen(vararg labels: String) = labels.mapIndexed { i, it -> """<node class="Button" text="$it" bounds="[0,${i * 10}][20,${i * 10 + 10}]"/>""" }
            .joinToString("", "<hierarchy>", "</hierarchy>").let { xml -> phone.rawAnswer = { RawResult(xml.toByteArray(), 0) } }
        screen("OK", "Cancel")
        assertTrue(call("tap_text", """{"text":"cancel"}""").text.startsWith("Tapped"))
        assertEquals("input tap 10 15", phone.commands.last())
        screen("OK", "OK")
        assertTrue(call("tap_text", """{"text":"OK"}""").isError)
        assertTrue(call("tap_text", """{"text":"Missing"}""").isError)
        assertEquals(1, phone.commands.count { it.startsWith("input") })
    }

    @Test fun `opens an app by its launcher screen`() = runTest {
        phone.answer = { ShellResult(if ("query" in it) "1 activities found:\n  Activity #0:\n    priority=0\n    com.a.b/.Main\n" else "Starting", 0) }
        assertEquals("Opened com.a.b/.Main.", call("launch_app", """{"package":"com.a.b"}""").text)
        assertEquals("am start -n 'com.a.b/.Main'", phone.commands.last())
        phone.answer = { ShellResult("No activities found\n", 0) }
        assertTrue(call("launch_app", """{"package":"com.a.b"}""").isError)
    }

    @Test fun `filters the log`() = runTest {
        phone.answer = { ShellResult(if (it.startsWith("pidof")) "123\n" else "a Hello\nb\nc hello\n", 0) }
        assertEquals("c hello", call("logcat", """{"package":"com.a.b","level":"E","contains":"HELLO","lines":1}""").text)
        assertEquals("logcat -d -v threadtime -t 5000 --pid=123 '*:E'", phone.commands.last())
        phone.answer = { ShellResult("", 1) }
        assertTrue(call("logcat", """{"package":"com.a.b"}""").isError)
    }

    @Test fun `a screenshot says how to turn its positions into taps`() = runTest {
        phone.rawAnswer = { RawResult(byteArrayOf(1), 0) }
        assertTrue(call("screenshot").text.contains("by 2.000"))
        phone.rawAnswer = { RawResult(ByteArray(0), 1) }
        assertTrue(call("screenshot").isError)
    }
}
