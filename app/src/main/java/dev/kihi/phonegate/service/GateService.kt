package dev.kihi.phonegate.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.kihi.phonegate.R
import dev.kihi.phonegate.di.AppScope
import dev.kihi.phonegate.domain.AdbService
import dev.kihi.phonegate.domain.ApprovalManager
import dev.kihi.phonegate.domain.ApprovalRequest
import dev.kihi.phonegate.domain.DisplayText
import dev.kihi.phonegate.domain.GateController
import dev.kihi.phonegate.domain.PortFinder
import dev.kihi.phonegate.ui.MainActivity
import dev.kihi.phonegate.ui.approval.ApprovalActivity
import java.io.IOException
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Exists only while pairing or while the gate is on. Never restarts by itself. */
@AndroidEntryPoint
class GateService : Service() {
    @Inject lateinit var gate: GateController
    @Inject lateinit var ports: PortFinder
    @Inject lateinit var approvals: ApprovalManager
    @Inject @AppScope lateinit var scope: CoroutineScope

    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var job: Job? = null
    private var prompts: Job? = null
    private var pairingPort: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_SETUP, getString(R.string.channel_setup), NotificationManager.IMPORTANCE_HIGH),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ON, getString(R.string.channel_on), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ASK, getString(R.string.channel_ask), NotificationManager.IMPORTANCE_HIGH),
        )
        prompts = scope.launch {
            approvals.pending.collect { request ->
                if (request == null) notifications.cancel(ASK_ID) else notifications.notify(ASK_ID, askNotification(request))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ANSWER -> {
                approvals.answer(intent.getLongExtra(EXTRA_ID, -1), intent.getBooleanExtra(EXTRA_ALLOW, false))
                if (job == null) stopSelf()
            }
            ACTION_PAIR -> {
                showForeground(setupNotification(getString(R.string.pair_waiting)))
                switchTo(::waitForPairingWindow)
            }
            ACTION_CODE -> {
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.filter(Char::isDigit)?.toString()
                showForeground(setupNotification(getString(R.string.pair_working)))
                switchTo { finishPairing(code.orEmpty()) }
            }
            ACTION_ON -> {
                showForeground(onNotification())
                switchTo(::stayOn)
            }
            else -> {
                showForeground(onNotification())
                switchTo { gate.turnOff(); stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        prompts?.cancel()
        notifications.cancel(ASK_ID)
        val last = job
        scope.launch {
            last?.cancelAndJoin()
            gate.turnOff()
        }
        super.onDestroy()
    }

    /** One thing at a time: a new action always cancels and waits for the previous one. */
    private fun switchTo(action: suspend () -> Unit) {
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin()
            action()
        }
    }

    private suspend fun waitForPairingWindow() {
        // Catch only IOException: swallowing a cancellation here would stop the action that replaced this one.
        val port = try {
            ports.find(AdbService.PAIRING, PAIRING_WAIT)
        } catch (e: IOException) {
            gate.problem(e.message ?: "Search failed.")
            null
        }
        if (port == null) {
            gate.problem("No pairing window was found.")
            stopSelf()
            return
        }
        pairingPort = port
        gate.note("Found the pairing window. Enter the code in the notification.")
        notifications.notify(NOTIFICATION_ID, codeNotification())
        // Typing the code replaces this job, so reaching the end means nobody did.
        delay(PAIRING_WAIT)
        gate.problem("No code was entered in time. Start pairing again.")
        stopSelf()
    }

    private suspend fun finishPairing(code: String) {
        val port = pairingPort
        when {
            port == null -> gate.problem("The pairing window is gone. Start pairing again.")
            code.length != 6 -> gate.problem("The pairing code has 6 digits. Start pairing again.")
            else -> gate.pair(port, code)
        }
        pairingPort = null
        stopSelf()
    }

    private suspend fun stayOn() {
        if (gate.turnOn()) {
            val reason = gate.superviseUntilOff()
            gate.turnOff()
            gate.problem(reason)
        }
        stopSelf()
    }

    private fun showForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun base(channel: String, text: String) = Notification.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_gate)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )

    private fun setupNotification(text: String) = base(CHANNEL_SETUP, text).setOnlyAlertOnce(true).build()

    private fun codeNotification(): Notification {
        val input = RemoteInput.Builder(KEY_CODE).setLabel(getString(R.string.pair_code_label)).build()
        // Must be mutable so the system can add the typed code. The intent is explicit, so only we receive it.
        val reply = PendingIntent.getForegroundService(
            this, 1, intent(this, ACTION_CODE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val action = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_gate), getString(R.string.pair_enter_code), reply,
        ).addRemoteInput(input).build()
        return base(CHANNEL_SETUP, getString(R.string.pair_found)).addAction(action).build()
    }

    private fun askNotification(request: ApprovalRequest): Notification {
        val detail = DisplayText.reveal(request.detail)
        val open = ApprovalActivity.open(this, allowAll = false)
        val builder = Notification.Builder(this, CHANNEL_ASK)
            .setSmallIcon(R.drawable.ic_gate)
            .setContentTitle(getString(R.string.approval_title, request.tool))
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setTimeoutAfter(ApprovalManager.ANSWER_LIMIT.inWholeMilliseconds)
            .addAction(button(R.string.deny, answer(request.id, allow = false), needsUnlock = false))
        if (DisplayText.fitsInNotification(detail)) {
            builder.addAction(button(R.string.allow_once, answer(request.id, allow = true), needsUnlock = true))
        } else {
            builder.addAction(button(R.string.review, open, needsUnlock = true))
        }
        return builder.addAction(button(R.string.allow_all, ApprovalActivity.open(this, allowAll = true), needsUnlock = true)).build()
    }

    private fun answer(id: Long, allow: Boolean) = PendingIntent.getService(
        this,
        if (allow) 21 else 20,
        intent(this, ACTION_ANSWER).putExtra(EXTRA_ID, id).putExtra(EXTRA_ALLOW, allow),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun button(label: Int, intent: PendingIntent, needsUnlock: Boolean): Notification.Action {
        val builder = Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_gate), getString(label), intent)
        // Someone holding the locked phone may say no, but not yes.
        if (Build.VERSION.SDK_INT >= 31) builder.setAuthenticationRequired(needsUnlock)
        return builder.build()
    }

    private fun onNotification(): Notification {
        val off = PendingIntent.getForegroundService(this, 2, intent(this, ACTION_OFF), PendingIntent.FLAG_IMMUTABLE)
        val action = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_gate), getString(R.string.turn_off), off,
        ).build()
        return base(CHANNEL_ON, getString(R.string.gate_on_text)).addAction(action).build()
    }

    companion object {
        private const val ACTION_PAIR = "dev.kihi.phonegate.PAIR"
        private const val ACTION_CODE = "dev.kihi.phonegate.CODE"
        private const val ACTION_ON = "dev.kihi.phonegate.ON"
        private const val ACTION_OFF = "dev.kihi.phonegate.OFF"
        private const val CHANNEL_SETUP = "setup"
        private const val CHANNEL_ON = "on"
        private const val KEY_CODE = "code"
        private const val NOTIFICATION_ID = 1
        private const val ASK_ID = 2
        private const val CHANNEL_ASK = "ask"
        private const val ACTION_ANSWER = "dev.kihi.phonegate.ANSWER"
        private const val EXTRA_ID = "id"
        private const val EXTRA_ALLOW = "allow"
        private val PAIRING_WAIT = 5.minutes

        private fun intent(context: Context, action: String) = Intent(context, GateService::class.java).setAction(action)

        fun startPairing(context: Context) = ContextCompat.startForegroundService(context, intent(context, ACTION_PAIR))
        fun turnOn(context: Context) = ContextCompat.startForegroundService(context, intent(context, ACTION_ON))
        fun turnOff(context: Context) = ContextCompat.startForegroundService(context, intent(context, ACTION_OFF))
    }
}
