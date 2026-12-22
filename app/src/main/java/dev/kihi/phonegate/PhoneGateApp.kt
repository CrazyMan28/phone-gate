package dev.kihi.phonegate

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.kihi.phonegate.ui.ScreenGuard
import javax.inject.Inject

@HiltAndroidApp
class PhoneGateApp : Application() {
    @Inject lateinit var screenGuard: ScreenGuard

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(screenGuard)
    }
}
