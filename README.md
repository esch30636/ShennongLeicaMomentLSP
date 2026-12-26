# ShennongLeicaMomentLSP

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](./LICENSE)

面向 **小米 14 Pro (`shennong`) · HyperOS `OS4.0.2.0` · 小米相机 `6.7.000710.0`** 的「徕卡一瞬 / 传奇一瞬」LSPosed 解锁与字节码诊断模块。

## 功能架构

1. **进程级 `SystemProperties` 伪装（零全局 `resetprop` 副作用）**
   - 仅在 `com.android.camera` 与 `com.miui.mediaeditor` 进程内生效：
     - `ro.theme_customize` → `LCC`
     - `ro.theme_leica` → `true`
     - `camera.debug.safe.check.disable` → `true`
   - 可选（默认关闭）：**栈感知机型代号伪装**（仅在徕卡/一瞬/Feature 判定调用栈生效，主动避开底层 Camera2 / HAL / Sensor 初始化栈，防止破坏小米 14 Pro 物理镜头映射）。

2. **多层门禁解锁（反射 + DexKit 动态字节码定位）**
   - 反射直连 `com.android.camera.features.mode.legendary.LegendaryEnter#support()`（若未混淆）、`miui.util.FeatureParser`、`DataItemFeature`。
   - 集成 `org.luckypray:dexkit:2.0.7` 与磁盘缓存，在运行时动态搜索 `6.7.000710.0` 中经过 R8 混淆的 `ro.theme_customize` / `LCC` / `LegendaryEnter` / `support_legendary` / `support_leica_moment` 等门禁方法，避免写死混淆名导致失效。

3. **相册编辑（`com.miui.mediaeditor`）二次增强门禁 Hook**
   - 可选勾选 `com.miui.mediaeditor` 作用域，对相册端 LCC 与云端二次增强门禁执行 DexKit 扫描与解锁。

4. **内置体检面板 + 诊断探针**
   - 打开模块 App 即可检测：LSPosed 激活状态、相机/相册编辑版本、`/odm/etc/camera/styletrans` 端侧模型目录、`libmialgo_styletrans.so`、`com.xiaomi.plugin.legendST` 插件是否存在。
   - LSPosed 日志中自动输出 `[ShennongLeicaLSP]` 探针摘要，方便针对 `6.7.000710.0` 做 100% 精确二次校准。

## 重要技术边界说明（刷前必读）

- **版本与管线差异**：小米 18 标准版的「传奇一瞬」原生配套较新的端云大模型管线（通常见于 Camera 6.8 分支），而 `6.7.000710.0` 属于 6.7 分支，其内置代码可能是 `LegendaryModule`（Mode ID `256` / 徕卡一瞬 M9 & M3），也可能对部分入口做了裁剪。
- **纯 LSPosed 的能力边界**：LSPosed 仅能 Hook 应用层门禁、UI 与配置读取，**无法凭空向 `/odm` 分区写入缺失的端侧神经网络模型（`styletrans_*.minn`）与算法库（`libmialgo_styletrans.so` / `com.xiaomi.plugin.legendST`）**。如果体检面板显示端侧模型缺失，开启 UI 后拍照可能会出现无效果或报错，需要另外配合 Magisk/KernelSU 模块补齐底层模型库，或结合云端增强测试。

## 构建方式

### 方式 A：GitHub Actions 云端自动编译（推荐，无需本机装 Android SDK）
1. 将本目录推送到任意 GitHub 仓库（公开或私有均可）。
2. 打开仓库的 **Actions** → **Build LSPosed APK**，等待约 2 分钟编译完成。
3. 在 **Artifacts** 下载 `ShennongLeicaMomentLSP-APKs`，直接安装 `app-release.apk`（已默认使用 debug keystore 签名，可直接安装）。

### 方式 B：本机 Android Studio / Gradle 编译
- 用 Android Studio 打开 `ShennongLeicaMomentLSP` 目录（需要 Android SDK Platform 35 与 JDK 17），执行：
  ```bash
  ./gradlew assembleRelease
  ```

## 使用与二次精准适配

1. 安装 APK 后，在 **LSPosed 管理器** 中启用模块，勾选作用域：
   - `com.android.camera`（必选）
   - `com.miui.mediaeditor`（可选）
2. 强行停止「相机」和「相册编辑」，重新打开模块 App 确认顶部显示**绿色“已激活”**并查看本机体检结果。
3. 打开相机测试；如未出现入口或拍照异常，请在 LSPosed 日志导出包含 `ShennongLeicaLSP` 的日志，或用以下 `adb` 命令提取你手机上的原版相机包以便做精准反编译校准：
   ```powershell
   adb shell pm path com.android.camera
   # 将上面输出的路径替换到下方（例如 /system_ext/priv-app/MiuiCamera/MiuiCamera.apk）
   adb pull <apk_path> .\MiuiCamera_6.7.000710.0.apk
   adb shell ls -la /odm/etc/camera/styletrans /odm/lib64/libmialgo_styletrans.so
   ```

## 许可协议 (License)

本仓库全部源码、配置与文档均采用 **[MIT + NO CLAUDE License (`MITNC-1.0`)](./LICENSE)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`，上游协议模板见 [the-shop/mitnc](https://github.com/the-shop/mitnc/blob/main/versions/MITNC-1.0/LICENSE)）。

完整条款、除外主体（Excluded Party）及权利保留说明请参阅仓库根目录的 [LICENSE](./LICENSE) 文件。

