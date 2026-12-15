import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// 簽章密碼放在 android/keystore.properties（不進 git）；沒有這個檔就不簽章
val ks: Properties? = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f ->
    Properties().also { p -> f.inputStream().use { p.load(it) } }
}

android {
    namespace = "tw.v2t.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "tw.v2t.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 16
        versionName = "1.0.1"
        // 將來上架 Google Play 用 -Pplay 建置：關掉下載核心自我更新（Play 不允許 App 自己下載可執行程式碼）
        buildConfigField("boolean", "SELF_UPDATE", if (project.hasProperty("play")) "false" else "true")
        // 開發用：調「也查影片畫面」準確度時，在手機上傾印取樣畫面（src/androidTest/.../FrameDump.kt）
        testInstrumentationRunner = "tw.v2t.app.FrameDump"
    }
    buildFeatures { buildConfig = true }
    // 長的 AI 提問只翻了中、英、日、韓，其他語言用英文
    lint { disable += "MissingTranslation" }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")   // 2.9.1 起不出 32 位元版；x86_64 給模擬器測試用
            isUniversalApk = false
        }
    }
    signingConfigs {
        if (ks != null) create("rel") {
            storeFile = rootProject.file(ks.getProperty("storeFile"))
            storePassword = ks.getProperty("storePassword")
            keyAlias = ks.getProperty("keyAlias")
            keyPassword = ks.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("rel")
        }
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    // 手機本地語音辨識（k2-fsa/sherpa-onnx v2.0.4，Apache-2.0）
    implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"))
    // 影片畫面文字辨識（Google ML Kit 中文＋英文，模型內建、離線，不需要 Google Play 服務）
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
