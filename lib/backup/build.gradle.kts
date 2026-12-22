plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Backs survey folders up to a removable card (or any folder) and restores them, with a manifest and checks."

dependencies {
    api(project(":lib:survey-store"))
    api(project(":lib:durable"))
}
