plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Sketch export to PDF and SVG at a paper scale, and the export of a survey to every format at once."

dependencies {
    api(project(":lib:sketch"))
    api(project(":lib:survey-formats"))
    api(project(":lib:survey-sheet"))
    api(project(":lib:pdf"))
    api(project(":lib:survex"))
    api(project(":lib:durable"))
    testImplementation(project(":lib:survey-store"))
}
