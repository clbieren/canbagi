package com.canbagi.app.platform

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.canbagi.app.domain.CrashEvidenceStore
import java.io.File

/**
 * Faz 14.4 M4 — API 30+ ApplicationExitInfo okuma + UncaughtExceptionHandler kurulumu.
 */
object AndroidExitDiagnostics {
    @Volatile
    private var handlerInstalled = false

    fun installCrashHandler(cacheDir: File) {
        if (handlerInstalled) return
        synchronized(this) {
            if (handlerInstalled) return
            val crashStore = CrashEvidenceStore(File(cacheDir, "session_reports/last_crash.txt"))
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                crashStore.saveCrash(throwable)
                prev?.uncaughtException(thread, throwable)
            }
            handlerInstalled = true
        }
    }

    fun consumeLastCrashSummary(cacheDir: File): String =
        CrashEvidenceStore(File(cacheDir, "session_reports/last_crash.txt")).readAndConsumeCrashSummary() ?: "yok"

    fun readLastExitInfoSummary(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "API<30_desteklenmiyor"
        }
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return "NA"
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 3)
            if (reasons.isEmpty()) return "ilk_veya_yok"
            reasons.take(2).joinToString(" | ") { info ->
                "${reasonName(info.reason)}(status=${info.status}, imp=${info.importance})"
            }
        }.getOrDefault("okunamadi")
    }

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERM_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEP_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "CODE_$reason"
    }
}
