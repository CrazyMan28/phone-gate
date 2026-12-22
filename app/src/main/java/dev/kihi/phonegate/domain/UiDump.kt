package dev.kihi.phonegate.domain

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

data class UiNode(
    val kind: String,
    val text: String,
    val description: String,
    val id: String,
    val x: Int,
    val y: Int,
    val states: List<String>,
) {
    val label: String get() = text.ifEmpty { description }

    override fun toString(): String = buildString {
        append(kind)
        if (label.isNotEmpty()) append(" \"").append(label.replace("\n", " ")).append('"')
        append(" at ").append(x).append(',').append(y)
        if (id.isNotEmpty()) append(" id=").append(id)
        if (states.isNotEmpty()) append(" (").append(states.joinToString()).append(')')
    }
}

/** Reads what `uiautomator dump` writes, and keeps only the parts worth knowing about. */
object UiDump {
    private val bounds = Regex("""\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]""")
    private val flags = listOf("clickable", "scrollable", "checked", "selected", "focused")

    fun parse(xml: String): List<UiNode> {
        // The real tool never writes one. Refusing it rules out tricks with external files.
        require("<!DOCTYPE" !in xml) { "Unexpected screen data." }
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val nodes = document.getElementsByTagName("node")
        return (0 until nodes.length).mapNotNull { read(nodes.item(it) as Element) }
    }

    /** Exact matches win over partial ones. Case never matters. */
    fun find(nodes: List<UiNode>, text: String): List<UiNode> {
        val exact = nodes.filter { it.text.equals(text, true) || it.description.equals(text, true) }
        return exact.ifEmpty { nodes.filter { it.text.contains(text, true) || it.description.contains(text, true) } }
    }

    private fun read(node: Element): UiNode? {
        val (left, top, right, bottom) = bounds.matchEntire(node.getAttribute("bounds"))
            ?.destructured?.toList()?.map { it.toInt() } ?: return null
        if (right <= left || bottom <= top) return null
        val states = flags.filter { node.getAttribute(it) == "true" } +
            listOfNotNull("disabled".takeIf { node.getAttribute("enabled") == "false" })
        val result = UiNode(
            kind = node.getAttribute("class").substringAfterLast('.'),
            text = node.getAttribute("text"),
            description = node.getAttribute("content-desc"),
            id = node.getAttribute("resource-id").substringAfter(":id/"),
            x = (left + right) / 2,
            y = (top + bottom) / 2,
            states = states,
        )
        return result.takeIf { it.label.isNotEmpty() || states.any { state -> state == "clickable" || state == "scrollable" } }
    }
}
