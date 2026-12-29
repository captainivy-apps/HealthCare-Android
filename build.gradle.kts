plugins {
    id("com.android.application") version "8.5.2" apply false
    id("com.android.library") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "1.9.24" apply false
    id("com.google.devtools.ksp") version "1.9.24-1.0.20" apply false
}

// Android Studio's Gradle sync asks for `prepareKotlinBuildScriptModel` in every
// module. Kotlin Gradle Plugin 1.9.24 does not register this IDE-only task, so we
// register a no-op fallback for any module (or future KGP version) that lacks it.
// Builds, Compose compiler and KSP are unaffected.
subprojects {
    afterEvaluate {
        if (tasks.findByName("prepareKotlinBuildScriptModel") == null) {
            tasks.register("prepareKotlinBuildScriptModel") {
                group = "ide"
                description = "Compatibility no-op task requested by Android Studio sync"
            }
        }
    }
}
