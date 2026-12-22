package dev.kihi.phonegate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UiDumpTest {
    private fun node(bounds: String, text: String = "", desc: String = "", extra: String = "") =
        """<node class="android.widget.Button" resource-id="com.example:id/ok" text="$text" content-desc="$desc" bounds="$bounds" $extra />"""

    private fun parse(vararg nodes: String) = UiDump.parse("<?xml version='1.0'?><hierarchy>${nodes.joinToString("")}</hierarchy>")

    @Test fun `gives the middle of each item`() {
        val found = parse(node("[100,200][300,400]", "Sign in", extra = "clickable=\"true\" enabled=\"false\"")).single()
        assertEquals("""Button "Sign in" at 200,300 id=ok (clickable, disabled)""", found.toString())
    }

    @Test fun `leaves out empty and invisible items`() {
        val nodes = parse(node("[0,0][10,10]"), node("[5,5][5,5]", "hidden"), node("nonsense", "bad"), node("[0,0][10,10]", desc = "Menu"))
        assertEquals(listOf("Menu"), nodes.map { it.label })
    }

    @Test fun `finds text inside nested items`() {
        val nodes = UiDump.parse("""<hierarchy><node bounds="[0,0][9,9]">${node("[0,0][4,4]", "Deep")}</node></hierarchy>""")
        assertEquals("Deep", nodes.single().text)
    }

    @Test fun `an exact match beats a partial one`() {
        val nodes = parse(node("[0,0][2,2]", "Save as"), node("[0,0][4,4]", "Save"), node("[0,0][6,6]", "Saved"))
        assertEquals(listOf("Save"), UiDump.find(nodes, "save").map { it.text })
    }

    @Test fun `refuses documents that could pull in other files`() {
        assertThrows(IllegalArgumentException::class.java) {
            UiDump.parse("""<!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><hierarchy/>""")
        }
    }
}
