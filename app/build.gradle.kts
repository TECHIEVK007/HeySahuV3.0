import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Release signing secrets live in keystore.properties (gitignored), never in this file.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use(::load) }

android {
    namespace = "ai.sahu.heysahu"
    compileSdk = 36

    defaultConfig {
        applicationId = "ai.sahu.heysahu"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.9.0-test"
        // One universal APK, no ABI splits.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    signingConfigs {
        if (keystoreFile.exists()) create("release") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isIncludeAndroidResources = true } // Robolectric (Room FTS test)
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Refuse to produce an unsigned release; only release tasks run this, so debug builds don't need a keystore.
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    val missing = !keystoreFile.exists()
    val path = keystoreFile.path
    doLast {
        if (missing) throw GradleException(
            "Release signing: $path is missing, refusing to build an unsigned release.\n" +
                "1) keytool -genkeypair -v -keystore heysahu-upload.jks -alias heysahu -keyalg RSA -keysize 4096 -validity 10000\n" +
                "2) Create keystore.properties with storeFile, storePassword, keyAlias, keyPassword (it is gitignored)."
        )
    }
}
tasks.matching { it.name == "signReleaseBundle" || it.name == "packageRelease" }
    .configureEach { dependsOn(checkReleaseSigning) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core:1.18.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Official sherpa-onnx 2.0.1 AAR (GitHub release), onnxruntime statically linked.
    // sha256 07e042d97f3a6bd5b7fe74d4eef0513dc01a714b16c15a903250095aba43a575
    implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.1.aar"))
    // On-device LLM runtime (arm64-v8a + x86_64 native code only).
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.json:json:20260719") // real org.json for the SSE parser test (android.jar only has stubs)
}
