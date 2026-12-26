// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

object MediaEditorHook {
    private const val BUCKET_LCC_STRICT = "me_lcc_strict"
    private const val BUCKET_LCC_PROP = "me_lcc_prop"
    private const val BUCKET_MOMENT_GATE = "me_moment_gate"
    private const val MAX_HOOKS = 8

    private val EXCLUDED_PACKAGES = arrayOf(
        "android", "androidx", "kotlin", "kotlinx", "java", "javax",
        "com.google", "org.apache", "okhttp3", "okio", "com.bumptech"
    )

    private val NEGATIVE_METHOD_PATTERN = Regex(
        "(?i).*(disable|not|deny|forbid|block|hide|close|destroy|release|empty|null|error|fail|unsupported).*"
    )

    private val hookedSignatures = ConcurrentHashMap.newKeySet<String>()

    fun install(lpparam: XC_LoadPackage.LoadPackageParam, config: Config.Snapshot) {
        if (!config.hookMediaEditor) return
        val apkPath = lpparam.appInfo?.sourceDir ?: return
        val dataDir = lpparam.appInfo?.dataDir
        val cl = lpparam.classLoader

        val scanResult = DexKitCache.getOrScan(
            apkPath = apkPath,
            dataDir = dataDir,
            cacheTag = "mediaeditor",
            cacheEpoch = config.cacheEpoch
        ) { bridge ->
            scanMediaEditorDex(bridge)
        } ?: return

        if (config.diagnosticProbe) {
            Logger.i("[MediaEditorProbe] === DexKit Summary ===")
            scanResult.probeLines.forEach { Logger.i("[MediaEditorProbe] $it") }
            Logger.i("[MediaEditorProbe] === End Summary ===")
        }

        val strict = scanResult.buckets[BUCKET_LCC_STRICT].orEmpty()
        val prop = scanResult.buckets[BUCKET_LCC_PROP].orEmpty()
        val moment = scanResult.buckets[BUCKET_MOMENT_GATE].orEmpty()

        var hooked = 0
        if (strict.isNotEmpty()) {
            hooked += applyHooks(strict, cl, BUCKET_LCC_STRICT)
        } else if (prop.isNotEmpty()) {
            hooked += applyHooks(prop, cl, BUCKET_LCC_PROP)
        }
        if (config.aggressiveDexKit) {
            hooked += applyHooks(moment, cl, BUCKET_MOMENT_GATE)
        }
        Logger.i("[MediaEditorHook] Active boolean gate hooks: $hooked")
    }

    private fun scanMediaEditorDex(bridge: DexKitBridge): DexKitCache.ScanResult {
        val buckets = linkedMapOf<String, MutableList<String>>()
        val probes = mutableListOf<String>()

        fun put(bucket: String, items: List<String>) {
            buckets[bucket] = items.distinct().take(MAX_HOOKS).toMutableList()
        }

        val strict = bridge.findMethod {
            excludePackages(*EXCLUDED_PACKAGES)
            matcher {
                returnType = "boolean"
                paramCount = 0
                usingStrings(listOf("ro.theme_customize", "LCC"), StringMatchType.Equals)
            }
        }.map { it.toDexMethod().serialize() }
        put(BUCKET_LCC_STRICT, strict)
        probes.add("me_lcc_strict count=${strict.size} -> ${strict.take(6)}")

        val prop = bridge.findMethod {
            excludePackages(*EXCLUDED_PACKAGES)
            matcher {
                returnType = "boolean"
                paramCount = 0
                usingStrings(listOf("ro.theme_customize"), StringMatchType.Equals)
            }
        }.map { it.toDexMethod().serialize() }
        put(BUCKET_LCC_PROP, prop)
        probes.add("me_lcc_prop count=${prop.size} -> ${prop.take(6)}")

        val momentGate = mutableListOf<String>()
        for (token in listOf("leica_moment", "leica_essential", "support_legendary", "nezha")) {
            val hits = bridge.findMethod {
                excludePackages(*EXCLUDED_PACKAGES)
                matcher {
                    returnType = "boolean"
                    paramCount = 0
                    usingStrings(listOf(token), StringMatchType.Contains)
                }
            }.map { it.toDexMethod().serialize() }
            if (hits.isNotEmpty()) {
                probes.add("me_bool('$token') count=${hits.size} -> ${hits.take(5)}")
                momentGate.addAll(hits)
            }
        }
        put(BUCKET_MOMENT_GATE, momentGate)

        for (marker in listOf("uploadFile: failed, not login", "leica_moment", "ro.theme_customize", "传奇一瞬", "徕卡一瞬")) {
            val total = bridge.findMethod {
                excludePackages(*EXCLUDED_PACKAGES)
                matcher {
                    usingStrings(listOf(marker), StringMatchType.Contains)
                }
            }
            probes.add("me_marker('$marker') total=${total.size} sample=${total.take(3).map { it.toDexMethod().serialize() }}")
        }

        return DexKitCache.ScanResult(buckets, probes)
    }

    private fun applyHooks(descriptors: List<String>, cl: ClassLoader, tag: String): Int {
        var count = 0
        for (desc in descriptors) {
            val method: Method = DexKitCache.resolveMethod(desc, cl) ?: continue
            if (method.returnType != Boolean::class.javaPrimitiveType || method.parameterCount != 0) continue
            if (NEGATIVE_METHOD_PATTERN.matches(method.name)) continue
            val sig = "${method.declaringClass.name}#${method.name}()"
            if (!hookedSignatures.add(sig)) continue
            runCatching {
                XposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(true))
                Logger.i("[MediaEditorHook][$tag] HOOKED -> true: $sig")
                count++
            }.onFailure { tr ->
                Logger.w("[MediaEditorHook][$tag] Failed hooking $sig", tr)
            }
        }
        return count
    }
}
