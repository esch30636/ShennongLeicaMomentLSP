// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import android.os.Build
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pkg = lpparam.packageName
        if (pkg != Config.PKG_CAMERA && pkg != Config.PKG_MEDIA_EDITOR) {
            return
        }

        val config = Config.read()
        Logger.initFileLog(lpparam.appInfo?.dataDir, pkg)
        Logger.i(
            "Loaded into $pkg (process=${lpparam.processName}) | " +
                "device=${Build.DEVICE}, model=${Build.MODEL}, sdk=${Build.VERSION.SDK_INT} | " +
                "enabled=${config.enabled}"
        )

        if (!config.enabled) {
            Logger.i("Module disabled in settings; skipping all hooks for $pkg")
            return
        }

        // Layer 1: Process-scoped SystemProperties hook (never modifies global system props)
        SystemPropHook.install(lpparam.classLoader, config, pkg)

        // Layer 2: Target-specific reflection + DexKit bytecode gate hooks
        when (pkg) {
            Config.PKG_CAMERA -> CameraHook.install(lpparam, config)
            Config.PKG_MEDIA_EDITOR -> MediaEditorHook.install(lpparam, config)
        }
    }
}
