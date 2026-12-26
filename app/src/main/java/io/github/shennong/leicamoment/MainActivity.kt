// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

package io.github.shennong.leicamoment

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private var lsposedActive: Boolean = false
    private var envReportText: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val worldPrefs = openWorldReadablePrefs()
        lsposedActive = worldPrefs != null
        prefs = worldPrefs ?: getSharedPreferences(Config.PREFS_NAME, Context.MODE_PRIVATE)

        setContentView(buildContentView())
    }

    @Suppress("DEPRECATION")
    private fun openWorldReadablePrefs(): SharedPreferences? {
        return runCatching {
            getSharedPreferences(Config.PREFS_NAME, Context.MODE_WORLD_READABLE)
        }.getOrNull()
    }

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#111318"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, dp(20), pad, dp(32))
        }

        // Title header
        root.addView(TextView(this).apply {
            text = "Shennong 徕卡一瞬 LSP"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "目标环境：小米 14 Pro (shennong) · ${Config.TARGET_OS_HINT} · 相机 ${Config.TARGET_CAMERA_HINT}"
            setTextColor(Color.parseColor("#A4ACB9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(4), 0, dp(14))
        })

        // Status banner
        root.addView(buildStatusBanner())

        // Environment diagnostic card
        root.addView(buildEnvCard())

        // Core safe switches card
        root.addView(buildSectionCard("基础解锁选项（安全模式）") { card ->
            card.addView(makeSwitchRow(
                title = "启用模块总开关",
                desc = "关闭后完全跳过 com.android.camera 与 com.miui.mediaeditor 的全部 Hook。",
                key = Config.KEY_ENABLED,
                defaultVal = true
            ))
            card.addView(makeSwitchRow(
                title = "进程内 SystemProperties LCC 伪装",
                desc = "仅在目标进程内返回 ro.theme_customize=LCC、ro.theme_leica=true，不改全局系统属性。",
                key = Config.KEY_SPOOF_LCC_PROPS,
                defaultVal = true
            ))
            card.addView(makeSwitchRow(
                title = "绕过相机安全自检",
                desc = "在目标进程内返回 camera.debug.safe.check.disable=true，防止解锁 BL/修改特征触发安全拦截。",
                key = Config.KEY_DISABLE_SAFE_CHECK,
                defaultVal = true
            ))
            card.addView(makeSwitchRow(
                title = "Legendary / 一瞬门禁 Hook（反射 + DexKit）",
                desc = "反射 LegendaryEnter.support() 并通过 DexKit 定位 LCC 与一瞬布尔门禁（兼容 R8 混淆）。",
                key = Config.KEY_HOOK_LEGENDARY_GATES,
                defaultVal = true
            ))
            card.addView(makeSwitchRow(
                title = "FeatureParser / DataItemFeature 特性开关",
                desc = "放行明确匹配的徕卡一瞬 / Legendary 特性键，并在探针模式下记录所有相关键名。",
                key = Config.KEY_HOOK_FEATURE_PARSER,
                defaultVal = true
            ))
            card.addView(makeSwitchRow(
                title = "相册编辑（MediaEditor）二次增强门禁",
                desc = "勾选 com.miui.mediaeditor 作用域时，通过 DexKit 尝试解锁相册端 LCC / 二次增强门禁。",
                key = Config.KEY_HOOK_MEDIA_EDITOR,
                defaultVal = true
            ))
            card.addView(makeSwitchRow(
                title = "诊断探针日志模式（强烈建议首次开启）",
                desc = "将 6.7.000710.0 扫描到的类名、方法签名、特性键和模型文件状态输出到 LSPosed 日志。",
                key = Config.KEY_DIAGNOSTIC_PROBE,
                defaultVal = true
            ))
        })

        // Experimental switches card
        root.addView(buildSectionCard("实验性选项（安全模式无效时再逐项测试）") { card ->
            card.addView(makeSwitchRow(
                title = "强制国行区域标记（ro.miui.build.region=cn）",
                desc = "国行系统无需开启；若使用 Xiaomi.eu / 国际版底包可开启。",
                key = Config.KEY_FORCE_CN_REGION,
                defaultVal = false
            ))
            card.addView(makeSwitchRow(
                title = "实验性激进 DexKit 门禁解锁",
                desc = "额外 Hook 引用 legendST / styletrans / monopan / m9_snapshot 的无参布尔方法（可能影响稳定性）。",
                key = Config.KEY_AGGRESSIVE_DEXKIT,
                defaultVal = false
            ))
            card.addView(makeSwitchRow(
                title = "栈感知机型代号伪装（避开 Camera HAL）",
                desc = "仅在调用栈包含 leica/legend/moment/DataItemFeature 且避开底层传感器栈时伪装机型代号。",
                key = Config.KEY_STACK_DEVICE_SPOOF,
                defaultVal = false
            ))

            val codenameInput = EditText(this).apply {
                setText(prefs.getString(Config.KEY_SPOOF_DEVICE_CODENAME, Config.DEFAULT_SPOOF_CODENAME))
                hint = "伪装目标代号（默认 nezha）"
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#788190"))
                inputType = InputType.TYPE_CLASS_TEXT
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                background = makeRoundedBg("#1D222C", 8)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val saveCodeBtn = Button(this).apply {
                text = "保存伪装代号"
                setTextColor(Color.WHITE)
                background = makeRoundedBg("#2F5AF3", 8)
                setOnClickListener {
                    val value = codenameInput.text.toString().trim().ifEmpty { Config.DEFAULT_SPOOF_CODENAME }
                    prefs.edit().putString(Config.KEY_SPOOF_DEVICE_CODENAME, value).apply()
                    Toast.makeText(this@MainActivity, "已保存伪装代号：$value（请强行停止相机）", Toast.LENGTH_SHORT).show()
                }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(4))
                addView(codenameInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                })
                addView(saveCodeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            card.addView(row)
        })

        // Actions card
        root.addView(buildSectionCard("维护与排障工具") { card ->
            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
            }

            val copyBtn = Button(this).apply {
                text = "复制环境报告"
                setTextColor(Color.WHITE)
                background = makeRoundedBg("#273042", 8)
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("ShennongLeicaEnv", envReportText))
                    Toast.makeText(this@MainActivity, "已复制环境检测报告到剪贴板", Toast.LENGTH_SHORT).show()
                }
            }

            val clearCacheBtn = Button(this).apply {
                text = "清除 DexKit 缓存"
                setTextColor(Color.WHITE)
                background = makeRoundedBg("#6B3A2A", 8)
                setOnClickListener {
                    val nextEpoch = prefs.getLong(Config.KEY_CACHE_EPOCH, 0L) + 1L
                    prefs.edit().putLong(Config.KEY_CACHE_EPOCH, nextEpoch).apply()
                    Toast.makeText(
                        this@MainActivity,
                        "已标记缓存失效 (epoch=$nextEpoch)，请强行停止相机后重新打开",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }

            btnRow.addView(copyBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            })
            btnRow.addView(clearCacheBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(btnRow)

            card.addView(TextView(this).apply {
                text = "使用提醒：修改任意开关后，请先「强行停止」相机 / 相册编辑 App 再重新打开；可在 LSPosed 日志页搜索 ShennongLeicaLSP 查看完整命中与探针结果。"
                setTextColor(Color.parseColor("#9BA3B0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(8), 0, 0)
            })
        })

        scroll.addView(root)
        return scroll
    }

    private fun buildStatusBanner(): View {
        val bgColor = if (lsposedActive) "#153625" else "#3E1D21"
        val accent = if (lsposedActive) "#5CE094" else "#FF8585"
        val title = if (lsposedActive) {
            "LSPosed 模块已激活（New XSharedPreferences 可用）"
        } else {
            "未检测到 LSPosed 激活状态"
        }
        val subtitle = if (lsposedActive) {
            "请确认已在 LSPosed 中勾选作用域：相机 (com.android.camera) 与 相册编辑 (com.miui.mediaeditor)。"
        } else {
            "请前往 LSPosed 管理器启用本模块、勾选相机作用域后，彻底关闭并重新打开本页面。"
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeRoundedBg(bgColor, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }

            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(Color.parseColor(accent))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextColor(Color.parseColor("#D9E0EB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun buildEnvCard(): View {
        val osVer = readSystemProp("ro.mi.os.version.incremental").ifEmpty { Build.VERSION.INCREMENTAL }
        val themeCustomize = readSystemProp("ro.theme_customize").ifEmpty { "(空)" }
        val camInfo = getPkgInfo(Config.PKG_CAMERA)
        val meInfo = getPkgInfo(Config.PKG_MEDIA_EDITOR)
        val legendPlugin = getPkgInfo(Config.PKG_LEGEND_ST_PLUGIN)

        val styletransDir = File("/odm/etc/camera/styletrans")
        val styletransCount = runCatching {
            if (styletransDir.isDirectory) styletransDir.listFiles()?.size ?: 0 else -1
        }.getOrDefault(-1)

        val hasStyleLib = listOf(
            "/odm/lib64/libmialgo_styletrans.so",
            "/vendor/lib64/libmialgo_styletrans.so",
            "/system_ext/lib64/libmialgo_styletrans.so"
        ).any { File(it).exists() }

        val camVer = camInfo?.versionName ?: "未检测到"
        val camMatch = if (camVer == Config.TARGET_CAMERA_HINT) " [精确匹配]" else ""
        val meVer = meInfo?.versionName ?: "未检测到"
        val pluginStatus = if (legendPlugin != null) "已安装 (${legendPlugin.versionName})" else "未安装"
        val styleModelStatus = when {
            styletransCount > 0 -> "存在（$styletransCount 个文件）"
            styletransDir.exists() -> "目录存在但无法列出/为空"
            else -> "不存在（纯 LSPosed 无法补齐底层端侧模型）"
        }

        val lines = listOf(
            "设备代号: ${Build.DEVICE} (${Build.MODEL})",
            "系统版本: $osVer (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})",
            "当前 ro.theme_customize: $themeCustomize",
            "相机版本: $camVer$camMatch",
            "相册编辑: $meVer",
            "legendST 插件: $pluginStatus",
            "端侧 styletrans 模型: $styleModelStatus",
            "libmialgo_styletrans.so: ${if (hasStyleLib) "已存在" else "未检测到"}"
        )
        envReportText = lines.joinToString("\n")

        return buildSectionCard("本机环境与底层依赖体检") { card ->
            card.addView(TextView(this).apply {
                text = envReportText
                setTextColor(Color.parseColor("#D5DCE6"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setLineSpacing(dp(3).toFloat(), 1f)
            })
        }
    }

    private fun buildSectionCard(title: String, populate: (LinearLayout) -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeRoundedBg("#191D26", 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#8AB4F8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        populate(card)
        return card
    }

    private fun makeSwitchRow(
        title: String,
        desc: String,
        key: String,
        defaultVal: Boolean
    ): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })
            addView(TextView(this@MainActivity).apply {
                text = desc
                setTextColor(Color.parseColor("#9BA3B0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(2), dp(10), 0)
            })
        }

        val sw = Switch(this).apply {
            isChecked = prefs.getBoolean(key, defaultVal)
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(key, isChecked).apply()
            }
        }

        container.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(sw, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return container
    }

    @Suppress("DEPRECATION")
    private fun getPkgInfo(pkg: String): PackageInfo? {
        return runCatching {
            packageManager.getPackageInfo(pkg, 0)
        }.getOrNull()
    }

    private fun readSystemProp(key: String): String {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty()
        }.getOrDefault("")
    }

    private fun makeRoundedBg(hex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(hex))
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
