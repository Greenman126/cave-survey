plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Survey instruments over Bluetooth LE: a GATT link interface, the BRIC4 protocol and driver, and a simulated BRIC4."

