package dev.kihi.phonegate.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.kihi.phonegate.R
import dev.kihi.phonegate.data.net.TokenStore
import dev.kihi.phonegate.domain.ApprovalManager
import dev.kihi.phonegate.domain.GateController
import dev.kihi.phonegate.domain.GateUrl
import dev.kihi.phonegate.domain.MonotonicClock
import dev.kihi.phonegate.domain.TailnetAddressSource
import dev.kihi.phonegate.domain.ToolGate
import dev.kihi.phonegate.service.GateService
import dev.kihi.phonegate.ui.home.HomeAction
import dev.kihi.phonegate.ui.home.HomeScreen
import dev.kihi.phonegate.ui.home.HomeUiState
import dev.kihi.phonegate.ui.theme.PhoneGateTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var gate: GateController
    @Inject lateinit var approvals: ApprovalManager
    @Inject lateinit var tools: ToolGate
    @Inject lateinit var clock: MonotonicClock
    @Inject lateinit var ownerCheck: OwnerCheck
    @Inject lateinit var tokens: TokenStore
    @Inject lateinit var tailnet: TailnetAddressSource

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startPairing() else gate.problem(getString(R.string.need_notifications))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.filterTouchesWhenObscured = true
        enableEdgeToEdge()
        setContent {
            val state by gate.state.collectAsStateWithLifecycle()
            val recent by tools.recent.collectAsStateWithLifecycle()
            val allowAllUntil by approvals.allowAllUntil.collectAsStateWithLifecycle()
            val allowAllLeft by rememberTimeLeft(clock, allowAllUntil)
            PhoneGateTheme { HomeScreen(HomeUiState(state.phase, state.log, allowAllLeft, recent), ::onAction) }
        }
    }

    private fun onAction(action: HomeAction) {
        when (action) {
            HomeAction.Pair -> pair()
            HomeAction.TurnOn -> confirmed(R.string.turn_on_confirm) { GateService.turnOn(this) }
            HomeAction.AllowAll -> confirmed(R.string.allow_all_confirm) { approvals.startAllowAll() }
            HomeAction.StopAllowAll -> approvals.stopAllowAll()
            HomeAction.TurnOff -> GateService.turnOff(this)
            HomeAction.CopyLog -> copyLog()
            HomeAction.CopyCommand -> connectCommand()?.let(::copySecret)
            HomeAction.ShareCommand -> connectCommand()?.let(::share)
            HomeAction.NewToken -> confirmed(R.string.connect_new_token) {
                tokens.replace()
                GateService.turnOff(this)
                gate.note(getString(R.string.connect_token_replaced))
            }
        }
    }

    private fun confirmed(title: Int, action: () -> Unit) = ownerCheck.ask(this, getString(title)) { problem ->
        if (problem == null) action() else gate.problem(problem)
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

    private fun connectCommand(): String? {
        val address = tailnet.current()
        if (address == null) gate.problem(getString(R.string.need_tailscale))
        return address?.let { GateUrl.connectCommand(it, tokens.token()) }
    }

    private fun copySecret(command: String) {
        val clip = ClipData.newPlainText("Phone Gate", command)
        // Keeps the token out of the clipboard preview.
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        gate.note(getString(R.string.connect_copied))
    }

    private fun share(command: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, command)
        startActivity(Intent.createChooser(send, null))
    }

    private fun copyLog() {
        val text = gate.state.value.log.joinToString("\n") { (if (it.ok) "OK   " else "FAIL ") + it.text }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Phone Gate log", text))
    }
}
