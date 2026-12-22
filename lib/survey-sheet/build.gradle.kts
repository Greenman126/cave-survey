plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "The printable survey sheet (shot table and notes) as a PDF."

dependencies {
    api(project(":lib:survey-formats"))
    api(project(":lib:pdf"))
}
