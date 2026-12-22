plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Reads and writes survey files: Survex .svx, Compass .dat, Walls .srv, CSV, TopoDroid archives; LRUD estimates."

dependencies {
    api(project(":lib:survey-model"))
    testImplementation(project(":lib:survey-store"))
}
