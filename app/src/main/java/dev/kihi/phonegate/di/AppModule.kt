package dev.kihi.phonegate.di

import android.content.Context
import android.os.SystemClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.kihi.phonegate.data.adb.AdbShellBackend
import dev.kihi.phonegate.data.adb.NsdPortFinder
import dev.kihi.phonegate.data.adb.SystemWirelessDebugging
import dev.kihi.phonegate.data.net.KtorGateServer
import dev.kihi.phonegate.data.net.VpnTailnetAddressSource
import dev.kihi.phonegate.domain.AppIdentity
import dev.kihi.phonegate.domain.GateServer
import dev.kihi.phonegate.domain.MonotonicClock
import dev.kihi.phonegate.domain.OwnScreen
import dev.kihi.phonegate.domain.PortFinder
import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.TailnetAddressSource
import dev.kihi.phonegate.domain.WirelessDebugging
import dev.kihi.phonegate.ui.ScreenGuard
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Outlives any screen or service, so shutting down always gets to finish. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {
    @Binds abstract fun shell(impl: AdbShellBackend): ShellBackend
    @Binds abstract fun ports(impl: NsdPortFinder): PortFinder
    @Binds abstract fun wireless(impl: SystemWirelessDebugging): WirelessDebugging
    @Binds abstract fun tailnet(impl: VpnTailnetAddressSource): TailnetAddressSource
    @Binds abstract fun server(impl: KtorGateServer): GateServer
    @Binds abstract fun ownScreen(impl: ScreenGuard): OwnScreen

    companion object {
        @Provides
        fun identity(@ApplicationContext context: Context) = AppIdentity(context.packageName)

        @Provides
        fun clock() = MonotonicClock { SystemClock.elapsedRealtime().milliseconds }

        @Provides
        @Singleton
        @AppScope
        fun scope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
