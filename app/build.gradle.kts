import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Release signing secrets live in keystore.properties (gitignored), never in this file.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use(::load) }
val requiredSigningKeys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
val missingSigningKeys = requiredSigningKeys.filter { keystoreProps.getProperty(it).isNullOrBlank() }
val configuredStore = keystoreProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }?.let(rootProject::file)
val signingReady = keystoreFile.exists() && missingSigningKeys.isEmpty() && configuredStore?.isFile == true
// Built-in Sahu Cloud (server/sahu-cloud-worker) from local.properties; blank = not built in.
val localProps = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
fun localProp(name: String) = localProps.getProperty(name, "").replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "ai.sahu.heysahu"
    compileSdk = 36

    defaultConfig {
        applicationId = "ai.sahu.heysahu"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.9.1-test"
        // One universal APK, no ABI splits.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        // The app talks to <url>/v1/chat/completions; add /v1 when local.properties has the bare Worker URL.
        val sahuUrl = localProp("SAHU_CLOUD_URL").trim().trimEnd('/').let { if (it.isEmpty() || it.endsWith("/v1")) it else "$it/v1" }
        buildConfigField("String", "SAHU_CLOUD_URL", "\"$sahuUrl\"")
        buildConfigField("String", "SAHU_CLOUD_TOKEN", "\"${localProp("APP_TOKEN")}\"")
    }

    signingConfigs {
        if (signingReady) create("release") {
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
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    androidResources { noCompress += listOf("onnx", "litertlm", "bin") }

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

// Fail before release packaging. Never substitute debug signing or generate a key.
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    doLast {
        when {
            !keystoreFile.exists() -> throw GradleException("Release signing blocked: keystore.properties is absent. Supply your existing release signing configuration; no key was created.")
            missingSigningKeys.isNotEmpty() -> throw GradleException("Release signing blocked: missing properties: ${missingSigningKeys.joinToString()}. Values are not logged.")
            configuredStore?.isFile != true -> throw GradleException("Release signing blocked: configured keystore file is missing or unreadable. No credentials are logged.")
        }
    }
}
tasks.matching { it.name in setOf("packageRelease", "signReleaseBundle", "bundleRelease", "assembleRelease") }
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

    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.json:json:20260719") // real org.json for the SSE parser test (android.jar only has stubs)
}
