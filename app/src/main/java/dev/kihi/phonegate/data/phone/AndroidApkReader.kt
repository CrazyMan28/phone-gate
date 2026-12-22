package dev.kihi.phonegate.data.phone

import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.kihi.phonegate.data.mcp.ApkReader
import dev.kihi.phonegate.domain.ApkSummary
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

class AndroidApkReader @Inject constructor(@ApplicationContext private val context: Context) : ApkReader {
    override fun read(file: File): ApkSummary? {
        val packages = context.packageManager
        val info = packages.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return null
        val label = info.applicationInfo?.let {
            it.sourceDir = file.path
            it.publicSourceDir = file.path
            runCatching { it.loadLabel(packages).toString() }.getOrNull()
        }
        val signer = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        return ApkSummary(
            label = label ?: info.packageName,
            packageName = info.packageName,
            version = "${info.versionName ?: "?"} (${info.longVersionCode})",
            signer = signer?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { byte -> "%02x".format(byte) } },
        )
    }
}
