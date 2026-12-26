// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.util.concurrent.ConcurrentHashMap

object SystemPropHook {
    private val inHook = ThreadLocal.withInitial { false }
    private val seenProbeKeys = ConcurrentHashMap.newKeySet<String>()

    private val DEVICE_KEYS = setOf(
        "ro.product.device",
        "ro.product.vendor.device",
        "ro.product.odm.device",
        "ro.product.mod_device",
        "ro.product.name"
    )

    private val INTERESTING_PROP_TOKENS = listOf(
        "leica", "legend", "moment", "instant", "essential",
        "theme_customize", "lcc", "styletrans", "safe.check",
        "m9", "m3", "monopan", "miui.build.region", "camera.feature"
    )

    private val SAFE_STACK_ALLOW_TOKENS = listOf(
        "legend", "leica", "moment", "essential", "mediaeditor",
        "dataitemfeature", "com.mi.config", "featureparser"
    )

    private val HAL_STACK_DENY_TOKENS = listOf(
        "camera2", "hardware.camera", "sensor", "hal", "cameraid",
        "roleid", "capabilities", "camera2proxy", "sat", "lens", "deviceinfo"
    )

    fun install(classLoader: ClassLoader, config: Config.Snapshot, packageName: String) {
        val sysPropClass = XposedHelpers.findClassIfExists("android.os.SystemProperties", classLoader)
        if (sysPropClass == null) {
            Logger.w("[$packageName] android.os.SystemProperties not found")
            return
        }

        val hookStringGet = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (inHook.get() == true) return
                val key = param.args.firstOrNull() as? String ?: return
                inHook.set(true)
                try {
                    val overrideVal = resolveStringOverride(key, config, packageName)
                    if (overrideVal != null) {
                        param.result = overrideVal
                        logProbeOnce(packageName, "SystemProperties.get('$key') -> SPOOFED '$overrideVal'")
                    }
                } finally {
                    inHook.set(false)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (!config.diagnosticProbe || inHook.get() == true) return
                val key = param.args.firstOrNull() as? String ?: return
                if (!isInterestingKey(key)) return
                inHook.set(true)
                try {
                    logProbeOnce(packageName, "SystemProperties.get('$key') == '${param.result}'")
                } finally {
                    inHook.set(false)
                }
            }
        }

        val hookBooleanGet = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (inHook.get() == true) return
                val key = param.args.firstOrNull() as? String ?: return
                inHook.set(true)
                try {
                    val overrideVal = resolveBooleanOverride(key, config)
                    if (overrideVal != null) {
                        param.result = overrideVal
                        logProbeOnce(packageName, "SystemProperties.getBoolean('$key') -> SPOOFED $overrideVal")
                    }
                } finally {
                    inHook.set(false)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (!config.diagnosticProbe || inHook.get() == true) return
                val key = param.args.firstOrNull() as? String ?: return
                if (!isInterestingKey(key)) return
                inHook.set(true)
                try {
                    logProbeOnce(packageName, "SystemProperties.getBoolean('$key') == ${param.result}")
                } finally {
                    inHook.set(false)
                }
            }
        }

        runCatching {
            XposedHelpers.findAndHookMethod(sysPropClass, "get", String::class.java, hookStringGet)
            XposedHelpers.findAndHookMethod(sysPropClass, "get", String::class.java, String::class.java, hookStringGet)
            XposedHelpers.findAndHookMethod(
                sysPropClass,
                "getBoolean",
                String::class.java,
                Boolean::class.javaPrimitiveType,
                hookBooleanGet
            )
            Logger.i("[$packageName] SystemProperties hooks installed (LCC=${config.spoofLccProps}, SafeCheck=${config.disableSafeCheck}, ForceCN=${config.forceCnRegion}, StackDeviceSpoof=${config.stackDeviceSpoof})")
        }.onFailure { tr ->
            Logger.e("[$packageName] Failed to install SystemProperties hooks", tr)
        }
    }

    private fun resolveStringOverride(key: String, config: Config.Snapshot, packageName: String): String? {
        if (config.spoofLccProps) {
            when (key) {
                "ro.theme_customize" -> return "LCC"
                "ro.theme_leica" -> return "true"
            }
        }
        if (config.disableSafeCheck && key == "camera.debug.safe.check.disable") {
            return "true"
        }
        if (config.forceCnRegion && (key == "ro.miui.build.region" || key == "ro.miui.region")) {
            return if (key == "ro.miui.region") "CN" else "cn"
        }
        if (config.stackDeviceSpoof && key in DEVICE_KEYS) {
            if (isSafeFeatureGateCallStack(packageName)) {
                return config.spoofDeviceCodename
            }
        }
        return null
    }

    private fun resolveBooleanOverride(key: String, config: Config.Snapshot): Boolean? {
        if (config.spoofLccProps && key == "ro.theme_leica") {
            return true
        }
        if (config.disableSafeCheck && key == "camera.debug.safe.check.disable") {
            return true
        }
        return null
    }

    private fun isSafeFeatureGateCallStack(packageName: String): Boolean {
        val frames = Throwable().stackTrace
        var matchedAllow = false
        for (frame in frames) {
            val cls = frame.className.lowercase()
            if (cls.startsWith("io.github.shennong.leicamoment") ||
                cls.startsWith("de.robv.android.xposed") ||
                cls.startsWith("android.os.systemproperties")
            ) {
                continue
            }
            if (packageName == Config.PKG_CAMERA && HAL_STACK_DENY_TOKENS.any { cls.contains(it) }) {
                return false
            }
            if (SAFE_STACK_ALLOW_TOKENS.any { cls.contains(it) }) {
                matchedAllow = true
            }
        }
        return matchedAllow
    }

    private fun isInterestingKey(key: String): Boolean {
        val lower = key.lowercase()
        return INTERESTING_PROP_TOKENS.any { lower.contains(it) }
    }

    private fun logProbeOnce(packageName: String, message: String) {
        val token = "$packageName|$message"
        if (seenProbeKeys.add(token)) {
            Logger.i("[$packageName][PROP] $message")
        }
    }
}
