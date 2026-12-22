plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17 so Android (minSdk 26) can use the module, built with any JDK 17+.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Survex's cavern built for this computer, so the tests can run the real program on real
// .svx files. If there is no C compiler the build step is skipped and those tests are too.
val hostCavernDir = layout.buildDirectory.dir("cavern-host")
val buildHostCavern by tasks.registering(Exec::class) {
    description = "Builds Survex's cavern for this computer, for the tests"
    val survex = rootProject.file("survex")
    inputs.dir(survex.resolve("src"))
    inputs.dir(survex.resolve("stub"))
    inputs.file(survex.resolve("config.h"))
    inputs.file(survex.resolve("build.sh"))
    outputs.dir(hostCavernDir)
    isIgnoreExitValue = true
    commandLine("sh", survex.resolve("build.sh").path, hostCavernDir.get().asFile.path, "host")
}

tasks.test {
    dependsOn(buildHostCavern)
    systemProperty("cavern.exe", hostCavernDir.get().asFile.resolve("cavern").path)
    systemProperty("survex.lib", rootProject.file("survex/assets/survex").path)
    useJUnitPlatform()
    // The crash tests start and kill child JVMs; give them room.
    maxHeapSize = "1g"
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    systemProperty("crash.rounds", System.getProperty("crash.rounds") ?: "40")
}
