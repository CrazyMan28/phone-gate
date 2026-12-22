package dev.kihi.phonegate.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseUrlTest {
    @Test fun `accepts release APKs`() {
        listOf(
            "https://github.com/owner/repo/releases/download/v1.0/app-release.apk",
            "https://github.com/owner/my.repo/releases/latest/download/app.apk",
        ).forEach { assertTrue(it, ReleaseUrl.isRelease(it)) }
    }

    @Test fun `refuses everything else`() {
        listOf(
            "http://github.com/o/r/releases/download/v1/a.apk",
            "https://github.com@evil.example/o/r/releases/download/v1/a.apk",
            "https://github.com.evil.example/o/r/releases/download/v1/a.apk",
            "https://evil.example/github.com/o/r/releases/download/v1/a.apk",
            "https://github.com:444/o/r/releases/download/v1/a.apk",
            "https://github.com/o/r/raw/main/a.apk",
            "https://github.com/o/r/releases/download/v1/a.zip",
            "file:///sdcard/a.apk", "https://127.0.0.1/a.apk", "not a url", "",
        ).forEach { assertFalse(it, ReleaseUrl.isRelease(it)) }
    }

    @Test fun `only follows GitHub to its own storage`() {
        assertTrue(ReleaseUrl.mayRedirectTo("https://release-assets.githubusercontent.com/x?sig=1"))
        listOf("http://objects.githubusercontent.com/x", "https://evilgithubusercontent.com/x", "https://10.0.0.1/x", "https://100.100.1.1/")
            .forEach { assertFalse(it, ReleaseUrl.mayRedirectTo(it)) }
    }
}
