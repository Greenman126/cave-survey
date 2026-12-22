plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Test helpers shared by the libraries: runs a stand-in program and kills it mid-save."

dependencies {
    implementation(kotlin("test"))
}

// Test helpers only: not published.
tasks.withType<AbstractPublishToMaven>().configureEach { enabled = false }
