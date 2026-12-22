plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "All the cave-survey libraries in one dependency (what the app uses). Its tests check the libraries together."

dependencies {
    api(project(":lib:durable"))
    api(project(":lib:survey-model"))
    api(project(":lib:geometry"))
    api(project(":lib:instrument"))
    api(project(":lib:plot"))
    api(project(":lib:survey-formats"))
    api(project(":lib:pdf"))
    api(project(":lib:survey-sheet"))
    api(project(":lib:survey-store"))
    api(project(":lib:survex"))
    api(project(":lib:stats"))
    api(project(":lib:sketch"))
    api(project(":lib:export"))
    api(project(":lib:live-shots"))
    api(project(":lib:backup"))
    testImplementation(project(":lib:testkit"))
}
