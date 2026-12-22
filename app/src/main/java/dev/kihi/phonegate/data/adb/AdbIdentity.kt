package dev.kihi.phonegate.data.adb

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** The key this app uses to prove itself to the phone's wireless debugging after pairing. */
class AdbIdentity(val privateKey: PrivateKey, val certificate: X509Certificate) {
    companion object {
        fun generate(now: Instant = Instant.now()): AdbIdentity {
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=Phone Gate")
            val certificate = JcaX509v3CertificateBuilder(
                name,
                BigInteger(63, SecureRandom()).add(BigInteger.ONE),
                Date.from(now.minus(Duration.ofDays(1))),
                Date.from(now.plus(Duration.ofDays(365L * 30))),
                name,
                keys.public,
            ).build(JcaContentSignerBuilder("SHA256withRSA").build(keys.private))
            return AdbIdentity(keys.private, decodeCertificate(certificate.encoded))
        }

        fun decodeCertificate(bytes: ByteArray): X509Certificate =
            CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) as X509Certificate
    }
}

/** Keeps the key in app-private storage that is never backed up or moved to another phone. */
@Singleton
class AdbIdentityStore @Inject constructor(@ApplicationContext context: Context) {
    private val keyFile = AtomicFile(File(context.noBackupFilesDir, "adb_key.der"))
    private val certificateFile = AtomicFile(File(context.noBackupFilesDir, "adb_cert.der"))

    @Synchronized
    fun loadOrCreate(): AdbIdentity = load() ?: AdbIdentity.generate().also(::save)

    private fun load(): AdbIdentity? {
        if (!keyFile.baseFile.exists() || !certificateFile.baseFile.exists()) return null
        return AdbIdentity(
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readFully())),
            AdbIdentity.decodeCertificate(certificateFile.readFully()),
        )
    }

    private fun save(identity: AdbIdentity) {
        certificateFile.replaceWith(identity.certificate.encoded)
        keyFile.replaceWith(identity.privateKey.encoded)
    }

    private fun AtomicFile.replaceWith(bytes: ByteArray) {
        val out = startWrite()
        try {
            out.write(bytes)
            finishWrite(out)
        } catch (e: Exception) {
            failWrite(out)
            throw e
        }
    }
}
