// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object CameraHook {
    private const val BUCKET_LCC_STRICT = "lcc_strict"
    private const val BUCKET_LCC_PROP = "lcc_prop"
    private const val BUCKET_LEGEND_SUPPORT = "legend_support"
    private const val BUCKET_AGGRESSIVE = "aggressive_legend"

    private const val MAX_HOOKS_PER_BUCKET = 12

    private val EXCLUDED_PACKAGES = arrayOf(
        "android", "androidx", "kotlin", "kotlinx", "java", "javax",
        "com.google", "org.apache", "okhttp3", "okio", "com.bumptech"
    )

    private val NEGATIVE_METHOD_PATTERN = Regex(
        "(?i).*(disable|not|deny|forbid|block|hide|close|destroy|release|empty|null|error|fail|cancel|stop|pause|finish|unsupported).*"
    )

    private val POSITIVE_LEGEND_METHOD_PATTERN = Regex(
        "(?i)^(is)?support.*(legend|leica.*moment|leica.*instant|leica.*essential|lcc|styletrans|monopan|m9|chuanqi).*"
    )

    private val FEATURE_KEY_WHITELIST = Regex(
        "(?i).*(support_?legend|is_?support_?legend|support_?leica_?(moment|instant|essential|m9|m3|lcc)|legendary_?mode|leica_?essential|leica_?moment|legend_?instant|support_?lcc).*"
    )

    private val FEATURE_PROBE_PATTERN = Regex(
        "(?i).*(leica|legend|moment|instant|essential|lcc|m9|m3|monopan|styletrans|film|ccd).*"
    )

    private val hookedSignatures = ConcurrentHashMap.newKeySet<String>()
    private val loggedFeatureKeys = ConcurrentHashMap.newKeySet<String>()

    fun install(lpparam: XC_LoadPackage.LoadPackageParam, config: Config.Snapshot) {
        val cl = lpparam.classLoader
        val apkPath = lpparam.appInfo?.sourceDir
        val dataDir = lpparam.appInfo?.dataDir

        logRuntimeEnvironment(apkPath)

        if (config.hookLegendaryGates) {
            hookDirectLegendaryClasses(cl)
        }

        if (config.hookFeatureParser) {
            hookFeatureParserAndDataItem(cl, config)
        }

        if ((config.hookLegendaryGates || config.diagnosticProbe) && !apkPath.isNullOrBlank()) {
            runDexKitHooks(apkPath, dataDir, cl, config)
        }
    }

    private fun logRuntimeEnvironment(apkPath: String?) {
        val styletransDir = File("/odm/etc/camera/styletrans")
        val styletransFiles = runCatching {
            if (styletransDir.isDirectory) styletransDir.list()?.joinToString(",") else null
        }.getOrNull()

        val libCandidates = listOf(
            "/odm/lib64/libmialgo_styletrans.so",
            "/vendor/lib64/libmialgo_styletrans.so",
            "/system_ext/lib64/libmialgo_styletrans.so"
        )
        val foundLibs = libCandidates.filter { File(it).exists() }

        Logger.i(
            "[CameraEnv] apk=$apkPath | styletransDirExists=${styletransDir.exists()} " +
                "files=[${styletransFiles ?: "NONE"}] | styletransLibs=$foundLibs"
        )
    }

    private fun hookDirectLegendaryClasses(cl: ClassLoader) {
        val legendaryEnterCandidates = listOf(
            "com.android.camera.features.mode.legendary.LegendaryEnter",
            "com.android.camera.features.mode.leicamoment.LeicaMomentEnter",
            "com.android.camera.features.mode.leicaessential.LeicaEssentialEnter"
        )

        var directHits = 0
        for (className in legendaryEnterCandidates) {
            val clazz = XposedHelpers.findClassIfExists(className, cl) ?: continue
            Logger.i("[CameraHook] Direct class HIT: $className")
            for (method in clazz.declaredMethods) {
                if (method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0 &&
                    !Modifier.isAbstract(method.modifiers)
                ) {
                    val name = method.name
                    if (name == "support" ||
                        name == "isSupport" ||
                        name == "isAvailable" ||
                        POSITIVE_LEGEND_METHOD_PATTERN.matches(name)
                    ) {
                        if (hookBooleanReturnTrue(method, "DirectReflection")) {
                            directHits++
                        }
                    }
                }
            }
        }
        if (directHits == 0) {
            Logger.i("[CameraHook] No unobfuscated LegendaryEnter class found (expected if R8-obfuscated); relying on DexKit")
        }
    }

    private fun hookFeatureParserAndDataItem(cl: ClassLoader, config: Config.Snapshot) {
        // 1. miui.util.FeatureParser
        val featureParser = XposedHelpers.findClassIfExists("miui.util.FeatureParser", cl)
        if (featureParser != null) {
            runCatching {
                XposedHelpers.findAndHookMethod(
                    featureParser,
                    "getBoolean",
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val key = param.args[0] as? String ?: return
                            if (FEATURE_KEY_WHITELIST.matches(key)) {
                                param.result = true
                                logFeatureOnce("FeatureParser.getBoolean('$key') -> SPOOFED true")
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!config.diagnosticProbe) return
                            val key = param.args[0] as? String ?: return
                            if (FEATURE_PROBE_PATTERN.matches(key)) {
                                logFeatureOnce("FeatureParser.getBoolean('$key') == ${param.result}")
                            }
                        }
                    }
                )
                Logger.i("[CameraHook] Hooked miui.util.FeatureParser.getBoolean")
            }.onFailure { tr ->
                Logger.w("[CameraHook] FeatureParser hook skipped", tr)
            }
        }

        // 2. DataItemFeature (unobfuscated or partially unobfuscated builds)
        val dataItemCandidates = listOf(
            "com.mi.config.DataItemFeature",
            "com.android.camera.data.data.global.DataItemFeature"
        )
        for (className in dataItemCandidates) {
            val clazz = XposedHelpers.findClassIfExists(className, cl) ?: continue
            Logger.i("[CameraHook] Direct DataItemFeature HIT: $className")

            runCatching {
                XposedHelpers.findAndHookMethod(
                    clazz,
                    "getBoolean",
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val key = param.args[0] as? String ?: return
                            if (FEATURE_KEY_WHITELIST.matches(key)) {
                                param.result = true
                                logFeatureOnce("$className.getBoolean('$key') -> SPOOFED true")
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!config.diagnosticProbe) return
                            val key = param.args[0] as? String ?: return
                            if (FEATURE_PROBE_PATTERN.matches(key)) {
                                logFeatureOnce("$className.getBoolean('$key') == ${param.result}")
                            }
                        }
                    }
                )
            }

            var methodHits = 0
            for (method in clazz.declaredMethods) {
                if (method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0 &&
                    !Modifier.isAbstract(method.modifiers) &&
                    POSITIVE_LEGEND_METHOD_PATTERN.matches(method.name) &&
                    !NEGATIVE_METHOD_PATTERN.matches(method.name)
                ) {
                    if (hookBooleanReturnTrue(method, "DataItemFeature")) {
                        methodHits++
                    }
                }
            }
            Logger.i("[CameraHook] DataItemFeature boolean method hooks installed: $methodHits")
        }
    }

    private fun runDexKitHooks(
        apkPath: String,
        dataDir: String?,
        cl: ClassLoader,
        config: Config.Snapshot
    ) {
        val scanResult = DexKitCache.getOrScan(
            apkPath = apkPath,
            dataDir = dataDir,
            cacheTag = "camera",
            cacheEpoch = config.cacheEpoch
        ) { bridge ->
            scanCameraDex(bridge)
        } ?: return

        if (config.diagnosticProbe) {
            Logger.i("[CameraProbe] === DexKit Diagnostic Summary (target ${Config.TARGET_CAMERA_HINT}) ===")
            scanResult.probeLines.forEach { line ->
                Logger.i("[CameraProbe] $line")
            }
            Logger.i("[CameraProbe] === End Diagnostic Summary ===")
        }

        if (!config.hookLegendaryGates) return

        val lccStrict = scanResult.buckets[BUCKET_LCC_STRICT].orEmpty()
        val lccProp = scanResult.buckets[BUCKET_LCC_PROP].orEmpty()
        val legendSupport = scanResult.buckets[BUCKET_LEGEND_SUPPORT].orEmpty()
        val aggressive = scanResult.buckets[BUCKET_AGGRESSIVE].orEmpty()

        var hookedCount = 0
        if (lccStrict.isNotEmpty()) {
            hookedCount += applyDescriptorHooks(lccStrict, cl, BUCKET_LCC_STRICT)
        } else if (lccProp.isNotEmpty()) {
            hookedCount += applyDescriptorHooks(lccProp, cl, BUCKET_LCC_PROP)
        }

        hookedCount += applyDescriptorHooks(legendSupport, cl, BUCKET_LEGEND_SUPPORT)

        if (config.aggressiveDexKit) {
            hookedCount += applyDescriptorHooks(aggressive, cl, BUCKET_AGGRESSIVE)
        } else if (aggressive.isNotEmpty()) {
            Logger.i(
                "[CameraHook] ${aggressive.size} experimental candidates found (not hooked in Safe Mode; " +
                    "enable '实验性激进 DexKit' in module UI to test): ${aggressive.take(5)}"
            )
        }

        Logger.i("[CameraHook] Total DexKit boolean gate hooks active: $hookedCount")
    }

    private fun scanCameraDex(bridge: DexKitBridge): DexKitCache.ScanResult {
        val buckets = linkedMapOf<String, MutableList<String>>()
        val probes = mutableListOf<String>()

        fun addBucket(bucket: String, descriptors: Collection<String>) {
            val list = buckets.getOrPut(bucket) { mutableListOf() }
            descriptors.distinct().take(MAX_HOOKS_PER_BUCKET).forEach { desc ->
                if (!list.contains(desc)) list.add(desc)
            }
        }

        // 1. Strict LCC gate: 0-arg boolean method referencing BOTH "ro.theme_customize" AND "LCC"
        val lccStrict = bridge.findMethod {
            excludePackages(*EXCLUDED_PACKAGES)
            matcher {
                returnType = "boolean"
                paramCount = 0
                usingStrings(listOf("ro.theme_customize", "LCC"), StringMatchType.Equals)
            }
        }.map { it.toDexMethod().serialize() }
        addBucket(BUCKET_LCC_STRICT, lccStrict)
        probes.add("lcc_strict(ro.theme_customize+LCC) count=${lccStrict.size} -> ${lccStrict.take(8)}")

        // 2. Fallback LCC gate: 0-arg boolean method referencing "ro.theme_customize"
        val lccProp = bridge.findMethod {
            excludePackages(*EXCLUDED_PACKAGES)
            matcher {
                returnType = "boolean"
                paramCount = 0
                usingStrings(listOf("ro.theme_customize"), StringMatchType.Equals)
            }
        }.map { it.toDexMethod().serialize() }
        addBucket(BUCKET_LCC_PROP, lccProp)
        probes.add("lcc_prop(ro.theme_customize) count=${lccProp.size} -> ${lccProp.take(8)}")

        // 3. High-confidence Legendary / Leica Moment support gates
        val highConfidenceStrings = listOf(
            "LegendaryEnter",
            "support_legendary",
            "support_leica_moment",
            "support_leica_essential",
            "support_leica_instant",
            "support_legend_instant",
            "isSupportLegendary"
        )
        val legendSupport = mutableListOf<String>()
        for (token in highConfidenceStrings) {
            val hits = bridge.findMethod {
                excludePackages(*EXCLUDED_PACKAGES)
                matcher {
                    returnType = "boolean"
                    paramCount = 0
                    usingStrings(listOf(token), StringMatchType.Contains)
                }
            }.map { it.toDexMethod().serialize() }
            if (hits.isNotEmpty()) {
                probes.add("high_conf('$token') count=${hits.size} -> ${hits.take(5)}")
                legendSupport.addAll(hits)
            }
        }
        addBucket(BUCKET_LEGEND_SUPPORT, legendSupport)

        // 4. Experimental single-token candidates (only hooked if user enables aggressive mode)
        val experimentalStrings = listOf(
            "LegendaryModule",
            "legendST",
            "styletrans",
            "leica_moment",
            "leica_essential",
            "LeicaMoment",
            "LeicaEssential",
            "m9_snapshot",
            "monopan"
        )
        val aggressive = mutableListOf<String>()
        for (token in experimentalStrings) {
            val hits = bridge.findMethod {
                excludePackages(*EXCLUDED_PACKAGES)
                matcher {
                    returnType = "boolean"
                    paramCount = 0
                    usingStrings(listOf(token), StringMatchType.Contains)
                }
            }.map { it.toDexMethod().serialize() }
            if (hits.isNotEmpty()) {
                probes.add("exp_bool('$token') count=${hits.size} -> ${hits.take(5)}")
                aggressive.addAll(hits)
            }
        }
        addBucket(BUCKET_AGGRESSIVE, aggressive)

        // 5. Diagnostic-only probes across ALL methods (any return type) to confirm what 6.7.000710.0 actually contains
        val diagnosticMarkers = listOf(
            "LegendaryEnter",
            "LegendaryModule",
            "com.xiaomi.plugin.legendST",
            "styletrans",
            "ro.theme_customize",
            "camera.debug.safe.check.disable",
            "leica_filter_param_m9",
            "leica_filter_param_m3",
            "monopan",
            "传奇一瞬",
            "徕卡一瞬",
            "传奇CCD"
        )
        for (marker in diagnosticMarkers) {
            val methods = bridge.findMethod {
                excludePackages(*EXCLUDED_PACKAGES)
                matcher {
                    usingStrings(listOf(marker), StringMatchType.Contains)
                }
            }
            if (methods.isNotEmpty()) {
                val sample = methods.take(4).map { it.toDexMethod().serialize() }
                probes.add("marker('$marker') total=${methods.size} sample=$sample")
            } else {
                probes.add("marker('$marker') total=0")
            }
        }

        // 6. Probe mode ID 256 (0x100) combined with "legend" / "Legendary"
        val mode256Hits = bridge.findMethod {
            excludePackages(*EXCLUDED_PACKAGES)
            matcher {
                usingNumbers(256)
                usingStrings(listOf("legend"), StringMatchType.Contains)
            }
        }.map { it.toDexMethod().serialize() }
        probes.add("mode256+legend count=${mode256Hits.size} -> ${mode256Hits.take(6)}")

        return DexKitCache.ScanResult(buckets, probes)
    }

    private fun applyDescriptorHooks(
        descriptors: List<String>,
        cl: ClassLoader,
        sourceTag: String
    ): Int {
        var count = 0
        for (desc in descriptors) {
            val method = DexKitCache.resolveMethod(desc, cl) ?: continue
            if (method.returnType != Boolean::class.javaPrimitiveType || method.parameterCount != 0) {
                continue
            }
            if (NEGATIVE_METHOD_PATTERN.matches(method.name)) {
                Logger.i("[CameraHook][$sourceTag] Skip negative-looking method: $desc")
                continue
            }
            if (hookBooleanReturnTrue(method, sourceTag)) {
                count++
            }
        }
        return count
    }

    private fun hookBooleanReturnTrue(method: Method, sourceTag: String): Boolean {
        val sig = "${method.declaringClass.name}#${method.name}()"
        if (!hookedSignatures.add(sig)) return false
        return runCatching {
            XposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(true))
            Logger.i("[CameraHook][$sourceTag] HOOKED -> true: $sig")
            true
        }.getOrElse { tr ->
            Logger.w("[CameraHook][$sourceTag] Failed hooking $sig", tr)
            false
        }
    }

    private fun logFeatureOnce(msg: String) {
        if (loggedFeatureKeys.add(msg)) {
            Logger.i("[CameraHook][FEAT] $msg")
        }
    }
}
