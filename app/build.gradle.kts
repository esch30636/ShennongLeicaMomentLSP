// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.shennong.leicamoment"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.shennong.leicamoment"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-shennong-6.7.000710"

        ndk {
            // Xiaomi 14 Pro (shennong, Snapdragon 8 Gen 3) is 64-bit arm64-v8a
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            // Sign with debug key by default so CI/local release builds are directly installable
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            // Required so LSPosed target processes can load libdexkit.so reliably
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    // Legacy Xposed API (supported by LSPosed / LSPosed_mod / JingMatrix)
    compileOnly("de.robv.android.xposed:api:82")

    // Runtime DEX bytecode search to survive R8 obfuscation in MiuiCamera 6.7.000710.0
    implementation("org.luckypray:dexkit:2.0.7")
}
