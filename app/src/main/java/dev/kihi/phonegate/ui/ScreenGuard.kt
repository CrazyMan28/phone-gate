package dev.kihi.phonegate.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dev.kihi.phonegate.domain.OwnScreen
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Knows when our screens are showing, so the agent cannot press buttons on them. */
@Singleton
class ScreenGuard @Inject constructor() : OwnScreen, Application.ActivityLifecycleCallbacks {
    private val showing = AtomicInteger()
    private val ownerChecks = AtomicInteger()

    override fun isVisible(): Boolean = showing.get() > 0 || ownerChecks.get() > 0

    /** The system's PIN screen can cover ours, so the check itself has to count as visible too. */
    fun ownerCheckStarted() { ownerChecks.incrementAndGet() }
    fun ownerCheckEnded() { ownerChecks.decrementAndGet() }

    override fun onActivityStarted(activity: Activity) { showing.incrementAndGet() }
    override fun onActivityStopped(activity: Activity) { showing.decrementAndGet() }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
