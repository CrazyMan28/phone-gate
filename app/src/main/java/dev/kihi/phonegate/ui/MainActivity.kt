package dev.kihi.phonegate.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.kihi.phonegate.R
import dev.kihi.phonegate.domain.GateController
import dev.kihi.phonegate.service.GateService
import dev.kihi.phonegate.ui.home.HomeAction
import dev.kihi.phonegate.ui.home.HomeScreen
import dev.kihi.phonegate.ui.theme.PhoneGateTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var gate: GateController

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startPairing() else gate.problem(getString(R.string.need_notifications))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by gate.state.collectAsStateWithLifecycle()
            PhoneGateTheme { HomeScreen(state, ::onAction) }
        }
    }

    private fun onAction(action: HomeAction) {
        when (action) {
            HomeAction.Pair -> pair()
            HomeAction.TurnOn -> GateService.turnOn(this)
            HomeAction.TurnOff -> GateService.turnOff(this)
            HomeAction.CopyLog -> copyLog()
        }
    }

    private fun pair() {
        val needsAsking = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsking) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else startPairing()
    }

    private fun startPairing() {
        GateService.startPairing(this)
        // Ask Settings to jump to the Wireless debugging row. Phones that ignore the hint still open the right page.
        val highlight = Bundle().apply { putString(":settings:fragment_args_key", "toggle_adb_wireless") }
        val settings = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .putExtra(":settings:show_fragment_args", highlight)
        runCatching { startActivity(settings) }
            .onFailure { gate.problem(getString(R.string.open_developer_options)) }
    }

    private fun copyLog() {
        val text = gate.state.value.log.joinToString("\n") { (if (it.ok) "OK   " else "FAIL ") + it.text }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Phone Gate log", text))
    }
}
