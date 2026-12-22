plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "A survey on disk: the crash-safe shot log, survey.txt, the survey folder and the library of surveys."

dependencies {
    api(project(":lib:survey-model"))
    api(project(":lib:durable"))
    api(project(":lib:survey-formats"))
    testImplementation(project(":lib:testkit"))
}
