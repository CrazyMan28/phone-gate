package dev.kihi.phonegate.domain

/** What the owner is told about an APK. Everything but the signer is only what the file claims. */
data class ApkSummary(val label: String, val packageName: String, val version: String, val signer: String?) {
    fun describe(source: String): String = """
        |Install $packageName
        |Name: ${label.replace(Regex("\\s+"), " ").take(60)}
        |Version: ${version.replace(Regex("\\s+"), " ").take(60)}
        |Signed by: ${signer?.chunked(4)?.joinToString(" ") ?: "unknown"}
        |From: $source
    """.trimMargin()
}
