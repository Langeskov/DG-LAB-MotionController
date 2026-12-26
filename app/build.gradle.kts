plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Phase 7 ABI 预留：正式包默认只带 arm64-v8a；其它机型/验证包可按需追加 ABI，例如
//   .\gradlew.bat :app:assembleDebug -Pmc.extraAbis=x86_64
// 不要修改默认值；发布前必须确认正式 APK 仅含 arm64-v8a（见 docs/phase7-release-hardening.md）。
val supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
val extraAbis = (providers.gradleProperty("mc.extraAbis").orNull ?: "")
    .split(',')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
require(extraAbis.all { it in supportedAbis }) {
    "mc.extraAbis 仅支持 $supportedAbis，收到 $extraAbis"
}
val buildAbis = (listOf("arm64-v8a") + extraAbis).distinct()

android {
    namespace = "com.motioncontroller"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.motioncontroller"
        minSdk = 32
        targetSdk = 37
        // 版本以 Phase 7 为当前基线：versionName=1.7.0，versionCode=261226（YYMMDD 日期码）。
        versionCode = 261226
        versionName = "1.7.0"

        // Phase 7：正式构建默认仅 arm64-v8a（ONNX Runtime 多 ABI 会让 APK 增大到 ~90MB+）。
        // 需要其它手机架构/模拟器验证时用 -Pmc.extraAbis=... 追加，默认保持单 arm64。
        ndk {
            abiFilters += buildAbis
        }
    }

    buildTypes {
        release {
            // Phase 7：完整 R8（shrink + obfuscate + optimize + resource optimization）。
            // 不再使用实验性 packageScope 渐进优化；保留规则见 src/main/keepRules/*.keep。
            // AGP 9.5 的 optimization.enable 已同时启用代码裁剪与资源优化，无需再写 minifyEnabled。
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // V4 中继：纯 Java WebSocket 服务端，可在 JVM 单测中直接运行
    implementation(libs.java.websocket)
    // JSON：只用 runtime 的 JsonElement API，不需要 serialization 编译器插件
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    // 端上推理
    implementation(libs.onnxruntime.android)
    // 二维码
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.android)
}
