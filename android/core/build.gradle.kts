plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Der Kern ohne Oberfläche, übertragen aus Sources/FramesCore. Reines Kotlin, die Tests laufen ohne Gerät.
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(libs.serialization.json)
    api(libs.coroutines.core)
    api(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}

// Dieselben Beispieldaten wie die Swift-Tests.
sourceSets["test"].resources.srcDir(rootProject.file("../Tests/FramesCoreTests/Fixtures"))
