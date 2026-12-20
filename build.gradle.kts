plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

// Keep volatile Gradle build intermediates outside OneDrive-protected folders on Windows
// to prevent directory-delete ACL locks during incremental AGP/KSP tasks.
val localAppData = System.getenv("LOCALAPPDATA")
if (!localAppData.isNullOrBlank()) {
    val externalBuildRoot = file("$localAppData/GradleBuilds/SmartMedicineDosing")
    layout.buildDirectory.set(externalBuildRoot.resolve("root"))
    subprojects {
        layout.buildDirectory.set(externalBuildRoot.resolve(name))
    }
}
