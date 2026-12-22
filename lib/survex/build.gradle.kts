plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode for Java 17, so Android (minSdk 26) can use it.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

description = "Runs Survex cavern on a survey and reads its results (.3d positions, loop closures, messages)."

dependencies {
    api(project(":lib:survey-model"))
    api(project(":lib:plot"))
    api(project(":lib:survey-formats"))
    testImplementation(project(":lib:survey-store"))
}

// Survex's cavern built for this computer, so the tests can run the real program on real
// .svx files. If there is no C compiler the build step is skipped and those tests are too.
val hostCavernDir = layout.buildDirectory.dir("cavern-host")
tasks.register<Exec>("buildHostCavern") {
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
