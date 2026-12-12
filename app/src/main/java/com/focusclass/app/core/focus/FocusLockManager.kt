package com.focusclass.app.core.focus

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.WindowManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class LockActivationReport(
    val pinRequested: Boolean,
    val dndEnabled: Boolean,
    val previousDndFilter: Int
)

@Singleton
class FocusLockManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val notificationManager: NotificationManager?
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private val activityManager: ActivityManager?
        get() = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    fun hasDndPermission(): Boolean {
        return notificationManager?.isNotificationPolicyAccessGranted == true
    }

    fun createDndSettingsIntent(): Intent {
        return Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createSecuritySettingsIntent(): Intent {
        return Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun isScreenPinned(): Boolean {
        val state = activityManager?.lockTaskModeState ?: ActivityManager.LOCK_TASK_MODE_NONE
        return state != ActivityManager.LOCK_TASK_MODE_NONE
    }

    fun activateFocusMode(activity: Activity): LockActivationReport {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val previousFilter = getCurrentDndFilter()
        val dndEnabled = enableDoNotDisturb()
        val pinRequested = startScreenPinning(activity)

        vibrateShort()

        return LockActivationReport(
            pinRequested = pinRequested,
            dndEnabled = dndEnabled,
            previousDndFilter = previousFilter
        )
    }

    fun startScreenPinning(activity: Activity): Boolean {
        if (isScreenPinned()) return true
        return runCatching {
            activity.startLockTask()
            true
        }.getOrDefault(false)
    }

    fun deactivateFocusMode(activity: Activity, previousDndFilter: Int = -1) {
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (isScreenPinned()) {
            runCatching { activity.stopLockTask() }
        }

        restoreDoNotDisturb(previousDndFilter)
        vibrateSuccess()
    }

    fun getCurrentDndFilter(): Int {
        return runCatching {
            notificationManager?.currentInterruptionFilter
                ?: NotificationManager.INTERRUPTION_FILTER_ALL
        }.getOrDefault(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    private fun enableDoNotDisturb(): Boolean {
        val nm = notificationManager ?: return false
        if (!nm.isNotificationPolicyAccessGranted) return false
        return runCatching {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            true
        }.getOrDefault(false)
    }

    private fun restoreDoNotDisturb(previousFilter: Int) {
        val nm = notificationManager ?: return
        if (!nm.isNotificationPolicyAccessGranted) return
        val targetFilter = if (previousFilter > 0) {
            previousFilter
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        runCatching {
            nm.setInterruptionFilter(targetFilter)
        }
    }

    fun vibrateShort() = vibrate(durationMs = 80L)

    fun vibrateSuccess() = vibrate(durationMs = 180L)

    private fun vibrate(durationMs: Long) {
        runCatching {
            val effect = VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(effect)
            }
        }
    }
}
