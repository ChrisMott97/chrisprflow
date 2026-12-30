import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The default base URL can be overridden in local.properties, which git ignores.
// The token is not built in: it is entered on the settings screen and stored encrypted.
val local = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.dictation"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.dictation"
        minSdk = 34
        targetSdk = 36
        // Set by .github/workflows/android.yml. A build on the Mac is "dev".
        versionCode = (System.getenv("VERSION_CODE") ?: "5").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "dev"
        val baseUrl = local.getProperty("dictation.baseUrl", "https://dictation.chrisamott97.workers.dev")
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
    }
    signingConfigs {
        // The app on the phone is signed with the debug key of Chris's Mac, and only the same key can update it.
        // On the Mac this is the default file. The GitHub build gets a copy from a repository secret.
        getByName("debug") {
            System.getenv("DICTATION_KEYSTORE")?.let { storeFile = file(it) }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            // The ONNX library is about 20 MB for each processor type. The phone needs only this one.
            ndk { abiFilters += "arm64-v8a" }
        }
    }
    // The unit tests run before every release instead.
    lint { checkReleaseBuilds = false }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Silero VAD (ONNX model bundled, runs on onnxruntime-android).
    implementation("com.github.gkonovalov.android-vad:silero:2.0.10")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // Android's own is an empty shell in unit tests.
}
