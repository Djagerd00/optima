package com.optima.optimizer

import android.app.Application
import com.optima.optimizer.core.Notifications
import com.optima.optimizer.data.work.WorkScheduler
import com.optima.optimizer.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class OptimaApp : Application() {

    lateinit var container: AppContainer
        private set

    /** Application-wide scope for work that must outlive a screen (e.g. recording a cleanup). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
        // Keep background jobs in sync with the user's settings.
        appScope.launch {
            container.settingsRepository.settings
                .map { Triple(it.backgroundMonitoring, it.weeklyReport, it.autoClean) }
                .distinctUntilChanged()
                .collect { WorkScheduler.apply(this@OptimaApp, container.settingsRepository.current()) }
        }
    }
}
