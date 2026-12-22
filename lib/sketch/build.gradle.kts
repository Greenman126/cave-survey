plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Cave sketching: items, crash-safe stroke log, scraps, smooth-line fitting, line editing and joining, symbol catalog and renderer."

dependencies {
    api(project(":lib:survey-model"))
    api(project(":lib:geometry"))
    api(project(":lib:plot"))
    api(project(":lib:durable"))
    api(project(":lib:survex"))
    testImplementation(project(":lib:testkit"))
}
