plugins {
    id("fitness.android.library")
    id("fitness.room")
}

android {
    namespace = "dev.fitnessapp.data"
    // MigrationTestHelper reads the exported schemas as assets (ANDROID.md 8.5).
    // src/testShared is also compiled into the tests of :app (its build file).
    sourceSets { named("test") { assets.directories.add("$projectDir/schemas"); kotlin.directories.add("$projectDir/src/testShared/kotlin") } }
}

dependencies {
    api(project(":algo"))

    api(platform(libs.supabase.bom))
    api(libs.supabase.auth)
    api(libs.supabase.postgrest)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.datastore.preferences)
    api(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    api(libs.work.runtime.ktx)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.vintage)
    testImplementation(libs.junit4)
    testImplementation(libs.kotest.assertions)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.room.testing)
    testImplementation(libs.work.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.androidx.lifecycle.process)
}

// SyncEndToEndTest (ANDROID.md 21.6) talks to the local Supabase stack and is skipped without this property, which only
// supabase/tests/run_sync_e2e.sh passes. A run with it is never taken from a cache: the server is not a task input.
val syncE2eKey = providers.gradleProperty("syncE2eKey").getOrElse("")
tasks.withType<Test>().configureEach {
    systemProperty("fitness.syncE2eKey", syncE2eKey)
    if (syncE2eKey.isNotEmpty()) {
        outputs.upToDateWhen { false }
        outputs.doNotCacheIf("the test talks to the local Supabase stack") { true }
    }
}
