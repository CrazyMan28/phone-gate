package dev.kihi.phonegate.data

import dev.kihi.phonegate.data.phone.ApkStore
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = Duration.ZERO
    private val store by lazy { ApkStore(folder.root.resolve("apks")) { now } }

    @Test fun `a link takes one file, once`() {
        val id = store.newUploadId()
        assertTrue(store.expects(id))
        assertTrue(store.receive(id, byteArrayOf(1, 2, 3).inputStream()))
        assertArrayEquals(byteArrayOf(1, 2, 3), store.find(id)!!.readBytes())
        assertFalse(store.expects(id))
        assertFalse(store.receive(id, byteArrayOf(9).inputStream()))
        assertArrayEquals("the first file is kept as it was", byteArrayOf(1, 2, 3), store.find(id)!!.readBytes())
    }

    @Test fun `a link stops working after five minutes`() {
        val id = store.newUploadId()
        now = 5.minutes
        assertFalse(store.expects(id))
        assertFalse(store.receive(id, byteArrayOf(1).inputStream()))
    }

    @Test fun `ids cannot point outside the folder`() {
        folder.root.resolve("secret.apk").writeText("x")
        listOf("../secret", "", "a", "/etc/passwd").forEach { assertNull(store.find(it)) }
    }

    @Test fun `does not fill up the phone, and clears everything at the end`() {
        val ids = List(8) { store.newUploadId().also { id -> store.receive(id, byteArrayOf(1).inputStream()) } }
        assertTrue(folder.root.resolve("apks").list()!!.size <= 4)
        assertNotNull(store.find(ids.last()))
        store.clear()
        assertNull(store.find(ids.last()))
    }
}
