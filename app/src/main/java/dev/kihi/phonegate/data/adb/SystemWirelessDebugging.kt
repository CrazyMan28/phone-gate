package dev.kihi.phonegate.data.adb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.kihi.phonegate.domain.WirelessDebugging
import javax.inject.Inject

class SystemWirelessDebugging @Inject constructor(@ApplicationContext private val context: Context) : WirelessDebugging {
    override val canToggle: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    // Never read this setting back: Android 17 can report debugging settings to apps as always off.
    override fun set(on: Boolean) {
        Settings.Global.putInt(context.contentResolver, "adb_wifi_enabled", if (on) 1 else 0)
    }
}
