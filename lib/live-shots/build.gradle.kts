plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Turns instrument readings into shots in a survey: splays, legs from agreeing shots, backsights, and a ledger of downloaded shots."

dependencies {
    api(project(":lib:instrument"))
    api(project(":lib:survey-store"))
    api(project(":lib:durable"))
    testImplementation(project(":lib:testkit"))
}
