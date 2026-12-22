package dev.kihi.phonegate.data.net

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** The secret every request must carry. App-private and never backed up. */
@Singleton
class TokenStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.noBackupFilesDir, "token")

    @Synchronized
    fun token(): String {
        if (file.exists()) file.readText().takeIf { it.length >= 43 }?.let { return it }
        return replace()
    }

    /** The old token stops working the next time the gate turns on. */
    @Synchronized
    fun replace(): String {
        val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).also(file::writeText)
    }
}
