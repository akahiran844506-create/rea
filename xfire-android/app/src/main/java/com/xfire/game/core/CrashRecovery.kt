package com.xfire.game.core

import android.content.Context
import com.google.gson.Gson
import java.io.File

data class CrashReportSummary(
    val timestampEpochMs: Long,
    val threadName: String,
    val exceptionType: String,
    val message: String,
    val topFrame: String,
    val recoveredMode: String,
)

class CrashRecoveryManager(
    private val crashFile: File,
    private val gson: Gson = Gson(),
) {
    private var previousCrash: CrashReportSummary? = null

    fun consumePendingCrashReport(): CrashReportSummary? {
        previousCrash?.let {
            previousCrash = null
            return it
        }
        if (!crashFile.exists()) return null
        return try {
            val raw = crashFile.readText()
            crashFile.delete()
            gson.fromJson(raw, CrashReportSummary::class.java)
        } catch (_: Exception) {
            crashFile.delete()
            null
        }
    }

    fun recordException(threadName: String, throwable: Throwable, recoveredMode: String = "SAFE_GRAPHICS") {
        try {
            crashFile.parentFile?.mkdirs()
            val topFrame = throwable.stackTrace.firstOrNull()?.toString() ?: "unknown"
            val summary = CrashReportSummary(
                timestampEpochMs = System.currentTimeMillis(),
                threadName = threadName.take(48),
                exceptionType = throwable::class.java.simpleName.ifEmpty { "Throwable" },
                message = (throwable.message ?: "Unexpected runtime failure").take(240),
                topFrame = topFrame.take(180),
                recoveredMode = recoveredMode,
            )
            crashFile.writeText(gson.toJson(summary))
        } catch (_: Exception) {
        }
    }

    fun installUncaughtHandler(activeModeProvider: () -> String) {
        val delegate = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            recordException(
                threadName = thread.name,
                throwable = throwable,
                recoveredMode = activeModeProvider(),
            )
            delegate?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        fun forContext(context: Context): CrashRecoveryManager =
            CrashRecoveryManager(File(context.filesDir, "xfire_crash_log.json"))
    }
}
