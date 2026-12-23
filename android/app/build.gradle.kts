import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Signierdaten liegen nie im Repo: entweder in signierung.properties (siehe LIESMICH.md) oder in Umgebungsvariablen.
val signing = Properties().apply {
    rootProject.file("signierung.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun secret(name: String): String? = signing.getProperty(name) ?: System.getenv(name)
val keystore = secret("FRAMES_KEYSTORE")?.let { rootProject.file(it) }?.takeIf { it.exists() }

// Testfassung der Release-APK: mit Startoptionen und x86 für den Emulator. Nie ausliefern.
val isTest = providers.gradleProperty("framesTest").orNull == "true"

val version = providers.gradleProperty("framesVersion").getOrElse("0.8.0")

android {
    namespace = "app.frames"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 25
        targetSdk = 36
        // 1.2.3 wird zu 10203, damit jede neue Version als Aktualisierung gilt.
        versionCode = version.split(".").map { it.toInt() }.let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }
        versionName = version
    }

    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = keystore
                storePassword = secret("FRAMES_KEYSTORE_PASSWORD")
                keyAlias = secret("FRAMES_KEY_ALIAS")
                keyPassword = secret("FRAMES_KEY_PASSWORD") ?: secret("FRAMES_KEYSTORE_PASSWORD")
            }
        }
    }

    // Ein Code, zwei Apps: `mobile` entspricht der iPhone- und iPad-Fassung, `tv` der Apple-TV-Fassung.
    flavorDimensions += "device"
    productFlavors {
        create("mobile") {
            dimension = "device"
            applicationId = "app.frames.mobile"
            buildConfigField("boolean", "IS_TV", "false")
        }
        create("tv") {
            dimension = "device"
            applicationId = "app.frames.tv"
            buildConfigField("boolean", "IS_TV", "true")
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "HAS_PROBES", "true")
            // x86_64 nur zum Testen im Emulator.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
        }
        release {
            buildConfigField("boolean", "HAS_PROBES", "$isTest")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (isTest) signingConfigs.getByName("debug") else signingConfigs.findByName("release")
            // Handys sind 64 Bit, viele Fire-TV-Sticks laufen noch mit 32 Bit. Beide APKs tragen beides.
            ndk { abiFilters += if (isTest) listOf("x86", "x86_64") else listOf("arm64-v8a", "armeabi-v7a") }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    packaging { resources.excludes += listOf("META-INF/*.kotlin_module", "META-INF/LICENSE*", "META-INF/NOTICE*", "kotlin/**", "DebugProbesKt.bin") }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":decoder-ffmpeg"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.android)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.zxing)
    coreLibraryDesugaring(libs.desugar)
}
