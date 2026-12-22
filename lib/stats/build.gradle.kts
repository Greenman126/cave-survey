plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Survey statistics: length, depth, extent, loops and closures, per survey and in total."

dependencies {
    api(project(":lib:survey-model"))
    api(project(":lib:survey-store"))
    api(project(":lib:plot"))
    api(project(":lib:survex"))
}
