// Top-level build file for CaptainSmartPro (root configuration)
buildscript {
    extra.apply {
        set("agpVersion", "8.6.0")
        set("kotlinVersion", "2.0.21")
        set("googleServicesVersion", "4.4.2")
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        // Managed via versioned plugins block below for AGP 8.6.0 + Kotlin 2.0.21
    }
}

plugins {
    id("com.android.application") version "8.6.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("com.google.gms.google-services") version "4.4.2" apply false
}

tasks.register("printBuildVersions") {
    group = "verification"
    description = "Prints configured Captain Smart Pro root build versions"
    doLast {
        println("AGP=8.6.0, Kotlin=2.0.21, Compose=2.0.21, GoogleServices=4.4.2")
    }
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}
