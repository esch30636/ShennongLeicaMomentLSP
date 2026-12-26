// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import de.robv.android.xposed.XSharedPreferences

object Config {
    const val MODULE_PACKAGE = BuildConfig.APPLICATION_ID
    const val PREFS_NAME = "shennong_leica_moment_prefs"

    const val PKG_CAMERA = "com.android.camera"
    const val PKG_MEDIA_EDITOR = "com.miui.mediaeditor"
    const val PKG_LEGEND_ST_PLUGIN = "com.xiaomi.plugin.legendST"

    const val TARGET_DEVICE = "shennong"
    const val TARGET_OS_HINT = "OS4.0.2.0"
    const val TARGET_CAMERA_HINT = "6.7.000710.0"

    const val KEY_ENABLED = "enabled"
    const val KEY_SPOOF_LCC_PROPS = "spoof_lcc_props"
    const val KEY_DISABLE_SAFE_CHECK = "disable_safe_check"
    const val KEY_FORCE_CN_REGION = "force_cn_region"
    const val KEY_HOOK_LEGENDARY_GATES = "hook_legendary_gates"
    const val KEY_HOOK_FEATURE_PARSER = "hook_feature_parser"
    const val KEY_HOOK_MEDIA_EDITOR = "hook_media_editor"
    const val KEY_DIAGNOSTIC_PROBE = "diagnostic_probe"
    const val KEY_AGGRESSIVE_DEXKIT = "aggressive_dexkit"
    const val KEY_STACK_DEVICE_SPOOF = "stack_device_spoof"
    const val KEY_SPOOF_DEVICE_CODENAME = "spoof_device_codename"
    const val KEY_CACHE_EPOCH = "dexkit_cache_epoch"

    const val DEFAULT_SPOOF_CODENAME = "nezha"

    data class Snapshot(
        val enabled: Boolean = true,
        val spoofLccProps: Boolean = true,
        val disableSafeCheck: Boolean = true,
        val forceCnRegion: Boolean = false,
        val hookLegendaryGates: Boolean = true,
        val hookFeatureParser: Boolean = true,
        val hookMediaEditor: Boolean = true,
        val diagnosticProbe: Boolean = true,
        val aggressiveDexKit: Boolean = false,
        val stackDeviceSpoof: Boolean = false,
        val spoofDeviceCodename: String = DEFAULT_SPOOF_CODENAME,
        val cacheEpoch: Long = 0L
    )

    @Volatile
    private var xPrefs: XSharedPreferences? = null

    fun read(): Snapshot {
        val prefs = xPrefs ?: XSharedPreferences(MODULE_PACKAGE, PREFS_NAME).also {
            it.makeWorldReadable()
            xPrefs = it
        }
        return runCatching {
            prefs.reload()
            Snapshot(
                enabled = prefs.getBoolean(KEY_ENABLED, true),
                spoofLccProps = prefs.getBoolean(KEY_SPOOF_LCC_PROPS, true),
                disableSafeCheck = prefs.getBoolean(KEY_DISABLE_SAFE_CHECK, true),
                forceCnRegion = prefs.getBoolean(KEY_FORCE_CN_REGION, false),
                hookLegendaryGates = prefs.getBoolean(KEY_HOOK_LEGENDARY_GATES, true),
                hookFeatureParser = prefs.getBoolean(KEY_HOOK_FEATURE_PARSER, true),
                hookMediaEditor = prefs.getBoolean(KEY_HOOK_MEDIA_EDITOR, true),
                diagnosticProbe = prefs.getBoolean(KEY_DIAGNOSTIC_PROBE, true),
                aggressiveDexKit = prefs.getBoolean(KEY_AGGRESSIVE_DEXKIT, false),
                stackDeviceSpoof = prefs.getBoolean(KEY_STACK_DEVICE_SPOOF, false),
                spoofDeviceCodename = prefs.getString(KEY_SPOOF_DEVICE_CODENAME, DEFAULT_SPOOF_CODENAME)
                    ?.trim()
                    .takeUnless { it.isNullOrEmpty() }
                    ?: DEFAULT_SPOOF_CODENAME,
                cacheEpoch = prefs.getLong(KEY_CACHE_EPOCH, 0L)
            )
        }.getOrElse {
            Snapshot()
        }
    }
}
