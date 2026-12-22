package dev.kihi.phonegate.ui.approval

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.kihi.phonegate.R
import dev.kihi.phonegate.domain.ApprovalManager
import dev.kihi.phonegate.domain.MonotonicClock
import dev.kihi.phonegate.ui.OwnerCheck
import dev.kihi.phonegate.ui.rememberTimeLeft
import dev.kihi.phonegate.ui.theme.PhoneGateTheme
import javax.inject.Inject

/** Shows one request in full. Closes itself when the request is answered or runs out. */
@AndroidEntryPoint
class ApprovalActivity : ComponentActivity() {
    @Inject lateinit var approvals: ApprovalManager
    @Inject lateinit var clock: MonotonicClock
    @Inject lateinit var ownerCheck: OwnerCheck

    private var checkingOwner by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Ignore touches while another app draws on top of this window.
        window.decorView.filterTouchesWhenObscured = true
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_ALLOW_ALL, false)) allowAll()
        setContent {
            val request by approvals.pending.collectAsStateWithLifecycle()
            val timeLeft by rememberTimeLeft(clock, request?.expiresAt)
            // Never close under the owner's finger. They may still want to allow everything.
            val done = request == null && !checkingOwner
            LaunchedEffect(done) { if (done) finish() }
            PhoneGateTheme {
                request?.let { current ->
                    ApprovalScreen(
                        request = current,
                        secondsLeft = timeLeft?.inWholeSeconds ?: 0,
                        onDeny = { approvals.answer(current.id, false) },
                        onAllow = { approvals.answer(current.id, true) },
                        onAllowAll = ::allowAll,
                    )
                }
            }
        }
    }

    private fun allowAll() {
        checkingOwner = true
        ownerCheck.ask(this, getString(R.string.allow_all_confirm)) { problem ->
            if (problem == null) approvals.startAllowAll() else Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            checkingOwner = false
        }
    }

    companion object {
        private const val EXTRA_ALLOW_ALL = "allow_all"

        fun open(context: Context, allowAll: Boolean): PendingIntent = PendingIntent.getActivity(
            context,
            if (allowAll) 11 else 10,
            Intent(context, ApprovalActivity::class.java)
                .putExtra(EXTRA_ALLOW_ALL, allowAll)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
