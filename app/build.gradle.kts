import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.taskwork"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.taskwork"
        minSdk = 30
        targetSdk = 36
        versionCode = 259
        versionName = "0.69.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // ONNX Runtime ships four ABIs; 32-bit x86 devices are extinct and its 40MB
        // libonnxruntime.so would be dead weight in every download.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // Release signing is read from keystore.properties (git-ignored). Without it the release
    // build is left unsigned instead of shipping a hard-coded, shared key.
    val keystoreFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) }
    }
    val hasReleaseSigning = keystoreFile.exists() &&
        !keystoreProps.getProperty("storeFile").isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // ONNX graphs are already compressed internally; re-compressing them only slows the
        // first model load and bloats the APK build.
        noCompress += listOf("onnx")
    }

    lint {
        // AGP's UnsafeIntentLaunch detector crashes on this Kotlin 2.4 FIR symbol when it
        // visits NewChatWidgetProvider. All launch intents in this app are explicit component
        // intents and the widget/tile paths use immutable PendingIntents, so the check has no
        // actionable findings here.
        disable += "UnsafeIntentLaunch"
        // BouncyCastle (a PDFBox dependency) ships test-only X509 helpers whose empty
        // trust methods are flagged as if they were used for app networking. TaskWork
        // never routes HTTP through BouncyCastle; its only TLS stack is OkHttp.
        disable += "TrustAllX509TrustManager"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)

    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    // Full-database encryption. The master passphrase is itself wrapped by an
    // Android Keystore key inside EncryptedSharedPreferences, so the SQLCipher key
    // never appears in a plain file.
    implementation(libs.androidx.security.crypto)
    implementation(libs.sqlcipher.android)
    implementation(libs.pdfbox.android)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    // MCP plugin host: official Kotlin SDK + Ktor OkHttp transport.
    implementation(libs.mcp.kotlin.sdk.client)
    implementation(libs.ktor.client.okhttp)

    // On-device PP-OCRv5 inference. Bundled as a local AAR so the build is reproducible and
    // does not depend on a Maven mirror at build time.
    implementation(files("libs/onnxruntime-android-1.31.1.aar"))

    // Offline speech recognition (Vosk) and the JNA bridge it depends on. Vendored AARs keep
    // the build reproducible; the Mandarin model itself lives in assets/models/asr.
    implementation(files("libs/vosk-android-0.3.47.aar"))
    implementation(files("libs/jna-5.13.0.aar"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

