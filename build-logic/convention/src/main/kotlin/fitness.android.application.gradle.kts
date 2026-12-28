// The Android application module (:app): SDK levels (F23), Compose, Roborazzi (ANDROID.md 3.7, 5.2).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("io.github.takahirom.roborazzi")
}

android {
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("file.encoding", "UTF-8")
    // The Robolectric Compose screen tests ran out of the default 512 MB heap (OutOfMemoryError in TestDayScreensTest),
    // and the whole suite holds about 2.2 GB live at its end (OutOfMemoryError at 2 GB, 2026-12-28).
    maxHeapSize = "3g"
}
