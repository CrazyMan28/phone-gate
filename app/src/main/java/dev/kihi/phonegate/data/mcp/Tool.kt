package dev.kihi.phonegate.data.mcp

import dev.kihi.phonegate.domain.ShellBackend
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The message goes back to the agent, so it says what to change. */
class BadInput(message: String) : Exception(message)

sealed interface Content {
    data class Text(val text: String) : Content
    class Image(val bytes: ByteArray, val mimeType: String) : Content
}

/** A call that has been checked and worked out, but not run. [detail] is what the owner gets to see. */
class Plan(val detail: String, val run: suspend () -> List<Content>)

class Tool(
    val name: String,
    val title: String,
    val description: String,
    val fields: List<Field> = emptyList(),
    val readOnly: Boolean = false,
    val plan: suspend (Args) -> Plan,
)

class Field(val name: String, val required: Boolean, val schema: JsonObject)

fun text(name: String, description: String, required: Boolean = true) = field(name, "string", description, required)

fun flag(name: String, description: String) = field(name, "boolean", description, required = false)

fun number(name: String, description: String, range: IntRange, required: Boolean = true) =
    Field(name, required, buildJsonObject {
        put("type", "integer")
        put("description", description)
        put("minimum", range.first)
        put("maximum", range.last)
    })

fun choice(name: String, description: String, options: Collection<String>, required: Boolean = true) =
    Field(name, required, buildJsonObject {
        put("type", "string")
        put("description", description)
        putJsonArray("enum") { options.forEach { add(it) } }
    })

private fun field(name: String, type: String, description: String, required: Boolean) =
    Field(name, required, buildJsonObject {
        put("type", type)
        put("description", description)
    })

/** Reads a call's arguments. Every value a tool uses has been through one of these checks. */
class Args(private val values: JsonObject) {
    fun optionalText(name: String, max: Int = 1_000): String? {
        val value = values[name] ?: return null
        if (value is JsonNull) return null
        val text = (value as? JsonPrimitive)?.contentOrNull ?: throw BadInput("$name must be text.")
        if (text.length > max) throw BadInput("$name is too long. The limit is $max characters.")
        if ('\u0000' in text) throw BadInput("$name cannot contain a zero byte.")
        return text.ifEmpty { null }
    }

    fun text(name: String, max: Int = 1_000): String = optionalText(name, max) ?: throw BadInput("$name is required.")

    fun optionalNumber(name: String, range: IntRange): Int? {
        val text = optionalText(name) ?: return null
        val number = text.toDoubleOrNull()?.takeIf { it.isFinite() && it in -1e9..1e9 }?.roundToInt()
        if (number == null || number !in range) throw BadInput("$name must be a number from ${range.first} to ${range.last}.")
        return number
    }

    fun number(name: String, range: IntRange): Int = optionalNumber(name, range) ?: throw BadInput("$name is required.")

    fun flag(name: String): Boolean {
        val value = values[name]
        if (value == null || value is JsonNull) return false
        return (value as? JsonPrimitive)?.booleanOrNull ?: throw BadInput("$name must be true or false.")
    }

    fun optionalChoice(name: String, options: Collection<String>): String? =
        optionalText(name)?.also { if (it !in options) throw BadInput("$name must be one of: ${options.joinToString()}.") }

    fun choice(name: String, options: Collection<String>): String =
        optionalChoice(name, options) ?: throw BadInput("$name is required.")

    fun optionalApp(name: String = "package"): String? = optionalText(name, max = 255)?.also {
        if (!APP_ID.matches(it)) throw BadInput("$name must be an app id such as com.example.app.")
    }

    fun app(name: String = "package"): String = optionalApp(name) ?: throw BadInput("$name is required.")

    fun path(name: String = "path"): String = text(name).also {
        if (!it.startsWith("/")) throw BadInput("$name must start with /.")
    }

    private companion object {
        val APP_ID = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    }
}

/** Runs a command that is expected to work, and returns what it printed. */
suspend fun ShellBackend.output(command: String, timeout: Duration = 20.seconds): String {
    val result = exec(command, timeout)
    val text = result.output.trim()
    if (result.exitCode == null) throw IOException("The phone did not finish this in time.")
    if (!result.succeeded) throw IOException(clip(text).ifEmpty { "It failed with exit code ${result.exitCode}." })
    return text
}

/** Keeps the start and the end, which is where the useful parts of long output usually are. */
fun clip(text: String, max: Int = 40_000): String {
    if (text.length <= max) return text
    val half = max / 2
    return text.take(half) + "\n\n[… ${text.length - 2 * half} characters left out …]\n\n" + text.takeLast(half)
}

fun words(text: String): List<Content> = listOf(Content.Text(text))
