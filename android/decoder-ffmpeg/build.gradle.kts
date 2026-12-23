plugins {
    alias(libs.plugins.android.library)
}

// FFmpeg-Tondecoder aus Media3 (Apache 2.0), unverändert übernommen aus libraries/decoder_ffmpeg, Version siehe media3.
// Die fertigen Bibliotheken baut baue-ffmpeg.sh. Ohne sie übersetzt das Projekt trotzdem, dann fehlen nur die Decoder.
android {
    namespace = "androidx.media3.decoder.ffmpeg"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 25
        consumerProguardFiles("proguard-rules.txt")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(libs.media3.decoder)
    implementation(libs.media3.exoplayer)
    compileOnly("androidx.annotation:annotation:1.9.1")
    compileOnly("org.checkerframework:checker-qual:3.43.0")
    compileOnly("com.google.errorprone:error_prone_annotations:2.36.0")
}
