package dev.kihi.phonegate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellProtocolTest {
    @Test fun `splits output from the exit code`() {
        assertEquals(ShellResult("hello\n", 0), ShellProtocol.parse("hello\nMARK:0\n", "MARK"))
        assertEquals(ShellResult("", 127), ShellProtocol.parse("MARK:127\n", "MARK"))
    }

    @Test fun `a command that never finished is not a success`() {
        val result = ShellProtocol.parse("partial", "MARK")
        assertNull(result.exitCode)
        assertFalse(result.succeeded)
        assertEquals("partial", result.output)
    }

    @Test fun `uses the last marker, not one printed by the command`() {
        assertEquals(ShellResult("MARK:0\n", 1), ShellProtocol.parse("MARK:0\nMARK:1\n", "MARK"))
    }

    @Test fun `a trailing comment cannot swallow the marker`() {
        assertTrue(ShellProtocol.wrap("echo hi # note", "MARK").contains("# note\n) 2>&1\necho \"MARK:$?\""))
    }
}
