// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexMethod
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

object DexKitCache {
    private const val SCHEMA_VERSION = "v1"
    private val nativeLoaded = AtomicBoolean(false)
    private val nativeLoadFailed = AtomicBoolean(false)

    data class ScanResult(
        val buckets: Map<String, List<String>>,
        val probeLines: List<String>
    )

    fun ensureLoaded(): Boolean {
        if (nativeLoaded.get()) return true
        if (nativeLoadFailed.get()) return false
        return runCatching {
            System.loadLibrary("dexkit")
            nativeLoaded.set(true)
            true
        }.getOrElse { tr ->
            nativeLoadFailed.set(true)
            Logger.e("Failed to load libdexkit.so; DexKit dynamic search disabled", tr)
            false
        }
    }

    fun getOrScan(
        apkPath: String,
        dataDir: String?,
        cacheTag: String,
        cacheEpoch: Long,
        scanner: (DexKitBridge) -> ScanResult
    ): ScanResult? {
        val apkFile = File(apkPath)
        val header = "$apkPath|${apkFile.lastModified()}|${apkFile.length()}|epoch=$cacheEpoch|$SCHEMA_VERSION"
        val cacheFile = if (!dataDir.isNullOrBlank()) {
            File(File(dataDir, "cache"), "shennong_dexkit_${cacheTag}.cache")
        } else {
            null
        }

        if (cacheFile != null && cacheFile.isFile) {
            val cached = readCache(cacheFile, header)
            if (cached != null) {
                Logger.i("DexKit cache HIT [$cacheTag]: buckets=${cached.buckets.mapValues { it.value.size }}")
                return cached
            }
        }

        if (!ensureLoaded()) return null

        val startMs = System.currentTimeMillis()
        val result = runCatching {
            DexKitBridge.create(apkPath).use { bridge ->
                scanner(bridge)
            }
        }.onFailure { tr ->
            Logger.e("DexKit scan failed for $apkPath", tr)
        }.getOrNull() ?: return null

        val elapsed = System.currentTimeMillis() - startMs
        Logger.i("DexKit scan DONE [$cacheTag] in ${elapsed}ms: buckets=${result.buckets.mapValues { it.value.size }}")

        if (cacheFile != null) {
            writeCache(cacheFile, header, result)
        }
        return result
    }

    fun resolveMethod(serialized: String, classLoader: ClassLoader): Method? {
        return runCatching {
            DexMethod(serialized).getMethodInstance(classLoader)
        }.onFailure { tr ->
            Logger.w("Failed to resolve DexMethod: $serialized", tr)
        }.getOrNull()
    }

    private fun readCache(file: File, expectedHeader: String): ScanResult? {
        return runCatching {
            val lines = file.readLines()
            if (lines.isEmpty() || lines.first() != "HEADER=$expectedHeader") {
                return null
            }
            val buckets = linkedMapOf<String, MutableList<String>>()
            val probes = mutableListOf<String>()
            for (i in 1 until lines.size) {
                val line = lines[i]
                when {
                    line.startsWith("ENTRY=") -> {
                        val payload = line.removePrefix("ENTRY=")
                        val tab = payload.indexOf('\t')
                        if (tab > 0) {
                            val bucket = payload.substring(0, tab)
                            val desc = payload.substring(tab + 1)
                            buckets.getOrPut(bucket) { mutableListOf() }.add(desc)
                        }
                    }
                    line.startsWith("PROBE=") -> {
                        probes.add(line.removePrefix("PROBE="))
                    }
                }
            }
            ScanResult(buckets, probes)
        }.getOrNull()
    }

    private fun writeCache(file: File, header: String, result: ScanResult) {
        runCatching {
            file.parentFile?.mkdirs()
            val sb = StringBuilder()
            sb.append("HEADER=").append(header).append('\n')
            result.buckets.forEach { (bucket, descriptors) ->
                descriptors.forEach { desc ->
                    sb.append("ENTRY=").append(bucket).append('\t').append(desc).append('\n')
                }
            }
            result.probeLines.forEach { probe ->
                sb.append("PROBE=").append(probe.replace('\n', ' ')).append('\n')
            }
            file.writeText(sb.toString())
        }.onFailure { tr ->
            Logger.w("Could not persist DexKit cache to ${file.absolutePath}", tr)
        }
    }
}
