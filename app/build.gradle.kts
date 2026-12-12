import java.util.Properties

/**
 * 版本号规范：versionCode 从 versionName 推导，避免两者脱节、手改出错。
 *
 * versionName 固定为 MAJOR.MINOR.PATCH 三段，versionCode = MAJOR * 10000 + MINOR * 100 + PATCH。
 * 例：0.1.1 → 101，0.2.0 → 200，1.0.0 → 10000。PATCH 预留 0-99，MINOR 0-99。
 * 每次发版只改下面三个数字；versionCode 会自动严格递增（只要版本号语义递增）。
 */
val versionMajor = 0
val versionMinor = 1
val versionPatch = 2
val appVersionName = "$versionMajor.$versionMinor.$versionPatch"
val appVersionCode = versionMajor * 10000 + versionMinor * 100 + versionPatch

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.folia.player"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.folia.player"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        // 只保留 arm64-v8a。32 位 armeabi-v7a 设备已基本绝迹（Google Play 2021 起强制 64 位），
        // 去掉后能省约 11 MB 的 ONNX Runtime so。x86/x86_64 只有模拟器会用，同样不打包。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    packaging {
        jniLibs {
            // 压缩 so 以控制下载体积，保留 useLegacyPackaging 以维持既有安装行为。
            useLegacyPackaging = true
            // 只打包 onnxruntime-android AAR 自带的完整版 libonnxruntime.so。
            //
            // 曾经为了省体积，把 libonnxruntime.so 用 `--include_ops_by_config` 裁到 7 MB
            // 放到 jniLibs 里，再用 pickFirst 盖掉 AAR 的完整版。这条路有两个坑，
            // 而且都是「静默失败」，非常难从日志反推：
            //
            // 1. 裁剪版只按 SCNet 的算子表生成，缺 Beat This! 所需的 int8 量化算子
            //    （ConvInteger / MatMulInteger / DynamicQuantizeLinear / ReduceL2 等），
            //    建会话时报 "Failed to find kernel for ..."。
            // 2. 更彻底的一种：如果裁剪时带了 `--minimal_build`，产出的 so 是 ORT 最小构建，
            //    它**根本不解析 .onnx 文件**，只认预转换过的 .ort 格式。设备上表现为
            //    "ONNX format model is not supported in this build"——看起来像模型文件坏了，
            //    实际上是运行库能力问题。
            //
            // 设备端实测结论：用完整版。体积 +9 MB 换「换模型不用重新裁剪 so」，
            // 这笔交易划算；真要省体积，正确做法是把模型转成 .ort 并用与之匹配的
            // minimal build，两件事必须成对做，不能只做一半。
            // 所以这里不再声明 pickFirsts，让 AAR 的 so 正常参与合并。
            pickFirsts += listOf("lib/arm64-v8a/libc++_shared.so")
        }
    }

    buildFeatures {
        compose = true
        // 只为 TUI 套件的 debug/release 分流（`BuildConfig.DEBUG`）开这一项；
        // AGP 8 默认不生成 BuildConfig，不开就引用不到。
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 签名来源优先级：环境变量（CI 从 secrets 注入）> 仓库根 keystore.properties（本地）
    // > 回退 debug。两条路径都取自同一份 jks，换机器只需放对应材料，无需改构建脚本。
    // 回退 debug 保证 `assembleRelease` 的产物始终可安装，而不是装不上的 unsigned 包。
    val localKeystoreProps = rootProject.file("keystore.properties").takeIf { it.isFile }
        ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    val envKeystore = System.getenv("FOLIA_KEYSTORE_PATH")
    val (storeFileValue, storePassValue, aliasValue, keyPassValue) = when {
        envKeystore != null -> arrayOf(
            envKeystore,
            System.getenv("FOLIA_KEYSTORE_PASSWORD"),
            System.getenv("FOLIA_KEY_ALIAS"),
            System.getenv("FOLIA_KEY_PASSWORD"),
        )
        localKeystoreProps != null -> arrayOf(
            localKeystoreProps.getProperty("storeFile"),
            localKeystoreProps.getProperty("storePassword"),
            localKeystoreProps.getProperty("keyAlias"),
            localKeystoreProps.getProperty("keyPassword"),
        )
        else -> arrayOf<String?>(null, null, null, null)
    }
    val hasReleaseSigning = !storeFileValue.isNullOrBlank()
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                // storeFile 按 app 模块解析，与 keystore.properties 里 `../folia-release.jks` 的约定一致。
                storeFile = file(storeFileValue)
                storePassword = storePassValue
                keyAlias = aliasValue
                keyPassword = keyPassValue
            }
        }
    }

    buildTypes {
        release {
            // 开启 R8 与资源压缩：material-icons-extended 提供 1.1 万个图标类，
            // 本应用实际只用 51 个，不混淆会把整库打进 dex。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
        }
        debug {
            // 联动读取靠 signature 级权限：debug 包也用同一份 release keystore，
            // 否则开发时装的 debug 版永远读不到 Lite 那侧（表现为「签名不一致」）。
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
        }
    }
}

android {
    testOptions {
        // Robolectric 要读 res / theme，单测里才能渲染 Compose。
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 唯一知道"具体实现是谁"的模块：组装 domain 契约 + data/engine 实现。
// 其余模块之间只认接口。
dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))
    implementation(project(":engine"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    // 图标风格对齐 sonnet：原版用 lucide（线性、stroke 2），这里引同一套路径数据。
    implementation(libs.lucide.icons)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    // 扫码登录：把 qrUrl 编成二维码位图。
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    // 界面出图：Robolectric 原生图形 + Compose 测试规则，把关键屏渲染成 PNG 做视觉校对。
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Robolectric 跑测试时会自己拿 HttpURLConnection 去 repo1.maven.org 下 android-all jar：
// 没有重试、共用 runner IP 时很容易吃 429，CI 上 23 个界面/DataStore 测试会一起红
// （见 PR #30）。改由 Gradle 解析这两份 jar（有仓库镜像、缓存与重试），再交给
// Robolectric 从本地目录读。升级 Robolectric 或 @Config(sdk) 时同步这里。
// 两个版本必须各放一个 configuration：同一个 configuration 里 Gradle 会按坐标
// 做冲突解析，只留版本较高的那份，SDK 34 的测试就找不到 jar 了。
val robolectricSdk34 by configurations.creating
val robolectricSdk35 by configurations.creating
dependencies {
    add("robolectricSdk34", "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7") // @Config(sdk = 34)
    add("robolectricSdk35", "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7") // @Config(sdk = 35)
}
val prepareRobolectricSdk by tasks.registering(org.gradle.api.tasks.Sync::class) {
    from(configurations.named("robolectricSdk34"))
    from(configurations.named("robolectricSdk35"))
    into(layout.buildDirectory.dir("robolectric-sdk"))
}
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(prepareRobolectricSdk)
    systemProperty(
        "robolectric.dependency.dir",
        layout.buildDirectory.dir("robolectric-sdk").get().asFile.absolutePath,
    )
    // NATIVE 图形模式的 native runtime 是「每个 sandbox 类加载器一份」的静态状态，
    // 而 @GraphicsMode(NATIVE) 的测试分散在 sdk 34 / sdk 35 两个 sandbox 里。同一个
    // JVM 内两套类加载器先后加载时，第二个会在 DefaultNativeRuntimeLoader 里重复挂载
    // 同一个 jar 的 zipfs，抛 FileSystemAlreadyExistsException，随后整个 sandbox 的
    // RenderNode 都拿不到 nativeBinding（UnsatisfiedLinkError）。按类 fork 让每个测试
    // 类从干净的 JVM 开始，代价是启动开销，换来的是本地与 CI 都能一次跑绿。
    forkEvery = 1
}
