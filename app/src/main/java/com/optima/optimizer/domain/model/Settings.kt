package com.optima.optimizer.domain.model

data class AppSettings(
    val backgroundMonitoring: Boolean = true,
    val weeklyReport: Boolean = true,
    val overheatAlerts: Boolean = true,
    val tempAlertThresholdC: Int = 42,
    val largeFileThresholdMb: Int = 100,
    val oldDownloadsDays: Int = 60,
    val useTrash: Boolean = false,
    val designCapacityMah: Int = 0,
    val gameDnd: Boolean = true,
    val gameMaxBrightness: Boolean = false,
    /** Weekly automatic removal of regenerable junk (temp files, thumbnails, logs). Off by default. */
    val autoClean: Boolean = false,
)

/** Values saved before Game Mode changed system settings, so they can be restored. */
data class GameRestoreState(
    val interruptionFilter: Int = -1,
    val brightness: Int = -1,
    val brightnessMode: Int = -1,
)
