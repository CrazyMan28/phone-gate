package dev.kihi.phonegate.data.mcp

import dev.kihi.phonegate.domain.Access
import dev.kihi.phonegate.domain.ToolGate
import dev.kihi.phonegate.domain.ToolPolicy
import dev.kihi.phonegate.domain.ToolRefused
import java.io.IOException
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class ToolOutput(val content: List<Content>, val isError: Boolean = false)

/** Every tool there is, and the only way to call one. */
@Singleton
class ToolBox @Inject constructor(
    private val gate: ToolGate,
    screen: ScreenTools,
    apps: AppTools,
    system: SystemTools,
) {
    val tools: List<Tool> = screen.tools + apps.tools + system.tools
    private val byName = tools.associateBy { it.name }

    operator fun contains(name: String) = name in byName

    suspend fun call(name: String, arguments: JsonObject): ToolOutput {
        val tool = byName.getValue(name)
        return try {
            val fields = fieldsOf(tool).map { it.name }
            (arguments.keys - fields.toSet()).firstOrNull()?.let {
                throw BadInput("$name has no \"$it\". It takes: ${fields.joinToString().ifEmpty { "nothing" }}.")
            }
            val args = Args(arguments)
            val reason = if (asks(tool)) args.text(REASON, max = 300) else null
            val plan = tool.plan(args)
            ToolOutput(gate.run(name, plan.detail, reason, plan.run))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val expected = e is ToolRefused || e is BadInput || e is IOException
            val message = e.message ?: "No details."
            ToolOutput(words(if (expected) message else "Phone Gate had a problem. ${e.javaClass.simpleName}: $message"), isError = true)
        }
    }

    fun definitions() = buildJsonArray {
        tools.forEach { tool ->
            val asks = asks(tool)
            addJsonObject {
                put("name", tool.name)
                put("title", tool.title)
                put("description", if (asks) "${tool.description} $ASKS_FIRST" else tool.description)
                putJsonObject("inputSchema") {
                    put("type", "object")
                    putJsonObject("properties") { fieldsOf(tool).forEach { put(it.name, it.schema) } }
                    putJsonArray("required") { fieldsOf(tool).filter { it.required }.forEach { add(it.name) } }
                    put("additionalProperties", false)
                }
                putJsonObject("annotations") {
                    put("readOnlyHint", tool.readOnly)
                    put("destructiveHint", asks && !tool.readOnly)
                }
            }
        }
    }

    private fun asks(tool: Tool) = ToolPolicy.accessFor(tool.name) == Access.ASK

    private fun fieldsOf(tool: Tool) = if (asks(tool)) tool.fields + reasonField else tool.fields

    private companion object {
        const val REASON = "reason"
        const val ASKS_FIRST = "The owner has to allow this on the phone, which can take up to 45 seconds."
        val reasonField = text(REASON, "Why you need this, in one short sentence. The owner sees it when deciding.")
    }
}

fun ToolOutput.toJson(): JsonObject = buildJsonObject {
    putJsonArray("content") {
        content.forEach { part ->
            addJsonObject {
                when (part) {
                    is Content.Text -> { put("type", "text"); put("text", part.text) }
                    is Content.Image -> {
                        put("type", "image")
                        put("data", Base64.getEncoder().encodeToString(part.bytes))
                        put("mimeType", part.mimeType)
                    }
                }
            }
        }
    }
    put("isError", isError)
}
