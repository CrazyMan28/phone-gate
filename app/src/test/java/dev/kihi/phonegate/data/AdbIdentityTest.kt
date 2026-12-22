package dev.kihi.phonegate.data

import dev.kihi.phonegate.data.adb.AdbIdentity
import java.time.Duration
import java.time.Instant
import org.junit.Test

class AdbIdentityTest {
    @Test fun `certificate matches its key and lasts for years`() {
        val identity = AdbIdentity.generate()
        identity.certificate.verify(identity.certificate.publicKey)
        identity.certificate.checkValidity()
        identity.certificate.checkValidity(java.util.Date.from(Instant.now().plus(Duration.ofDays(3650))))
    }
}
