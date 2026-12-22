pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "8.11.1"
        id("org.jetbrains.kotlin.android") version "2.2.0"
        id("org.jetbrains.kotlin.plugin.compose") version "2.2.0"
        id("org.jetbrains.kotlin.jvm") version "2.2.0"
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "cave-survey"

// The libraries are plain Kotlin (JVM, no Android) and build anywhere with a JDK 17+.
// Each one lives in lib/<name> and can be lifted out on its own: see docs/REUSE.md.
val libraries = listOf(
    "durable", "survey-model", "geometry", "instrument", "testkit",
    "plot", "survey-formats", "pdf", "survey-sheet", "survey-store",
    "survex", "stats", "sketch", "export", "live-shots", "backup",
)
libraries.forEach { include(":lib:$it") }

// Everything above in one dependency, which is what the app uses.
include(":core")

// The Android app needs the Android SDK. It is left out when no SDK is found,
// so the core and its crash tests can still be built and run on any computer.
val sdkFromLocalProps = file("local.properties").takeIf { it.exists() }
    ?.readLines()?.any { it.trim().startsWith("sdk.dir=") } == true
val hasAndroidSdk = sdkFromLocalProps ||
    System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null
if (hasAndroidSdk || providers.gradleProperty("withApp").isPresent) {
    include(":app")
} else {
    logger.lifecycle("No Android SDK found: building the libraries only.")
}
