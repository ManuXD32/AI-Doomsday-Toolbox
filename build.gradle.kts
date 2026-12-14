// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.jetbrains.kotlin.android) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.jetbrains.kotlin.serialization) apply false
    id("com.chaquo.python") version "17.0.0" apply false
}

// Opt-in for validation runs: keeps build outputs on a fast local disk while the sources stay in the
// workspace. Release builds never set it. See docs/local-android-builds.md ("Fast validation").
providers.gradleProperty("adt.localBuildDir").orNull?.let { localBuildDir ->
    allprojects {
        val moduleDir = if (path == ":") "root" else path.removePrefix(":").replace(':', '/')
        layout.buildDirectory.set(File(localBuildDir, moduleDir))
    }
}
