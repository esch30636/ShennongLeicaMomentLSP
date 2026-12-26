// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import android.util.Log
import de.robv.android.xposed.XposedBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Logger {
    private const val TAG = "ShennongLeicaLSP"
    private const val MAX_FILE_BYTES = 256 * 1024L

    @Volatile
    private var logFile: File? = null

    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    fun initFileLog(dataDir: String?, packageName: String) {
        if (dataDir.isNullOrBlank()) return
        runCatching {
            val cacheDir = File(dataDir, "cache")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val target = File(cacheDir, "shennong_leica_diag_${packageName.replace('.', '_')}.log")
            target.writeText("=== ShennongLeicaMomentLSP Session (${Date()}) pkg=$packageName ===\n")
            logFile = target
        }
    }

    fun i(msg: String) {
        val line = "[$TAG] $msg"
        runCatching { XposedBridge.log(line) }
        runCatching { Log.i(TAG, msg) }
        appendFile("I", msg)
    }

    fun w(msg: String, tr: Throwable? = null) {
        val text = if (tr != null) "$msg | ${tr.javaClass.simpleName}: ${tr.message}" else msg
        val line = "[$TAG][WARN] $text"
        runCatching { XposedBridge.log(line) }
        runCatching { Log.w(TAG, text, tr) }
        appendFile("W", text)
    }

    fun e(msg: String, tr: Throwable? = null) {
        val text = if (tr != null) "$msg | ${tr.javaClass.simpleName}: ${tr.message}" else msg
        val line = "[$TAG][ERR] $text"
        runCatching { XposedBridge.log(line) }
        runCatching { Log.e(TAG, text, tr) }
        appendFile("E", text)
    }

    private fun appendFile(level: String, msg: String) {
        val f = logFile ?: return
        runCatching {
            if (f.length() < MAX_FILE_BYTES) {
                val ts = timeFormat.get()?.format(Date()) ?: ""
                f.appendText("$ts [$level] $msg\n")
            }
        }
    }
}
