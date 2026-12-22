// Plugin versions live in settings.gradle.kts (pluginManagement). Each library applies the Kotlin
// plugin itself rather than here: loading it into this root project would put it in a class loader
// that can't see the Android plugin, and the app's build would fail.

// Settings every library in lib/ shares: plain Kotlin for the JVM, bytecode for Java 17 so
// Android (minSdk 26) can use it, JUnit 5 tests, and a Maven publication so another project can
// depend on one library alone (./gradlew publishToMavenLocal, then "cavesurvey:<name>:<version>").
val libraryVersion = "0.1.0"

subprojects {
    if (!path.startsWith(":lib:") && path != ":core") return@subprojects
    plugins.withId("org.jetbrains.kotlin.jvm") { configureLibrary() }
}

fun Project.configureLibrary() {
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    group = "cavesurvey"
    version = libraryVersion

    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        withSourcesJar()
    }
    dependencies {
        "testImplementation"(kotlin("test"))
        "testImplementation"("org.junit.jupiter:junit-jupiter:5.11.4")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }
    extensions.configure<PublishingExtension> {
        publications.create<MavenPublication>("library") {
            artifactId = project.name
            from(components["java"])
            pom {
                description.set(project.description)
                licenses { license { name.set("GPL-3.0"); url.set("https://www.gnu.org/licenses/gpl-3.0.html") } }
            }
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        // Some tests run Survex's real cavern, built for this computer by :lib:survex. Without a
        // C compiler that build is skipped and those tests skip themselves.
        dependsOn(":lib:survex:buildHostCavern")
        systemProperty("cavern.exe", rootProject.file("lib/survex/build/cavern-host/cavern").path)
        systemProperty("survex.lib", rootProject.file("survex/assets/survex").path)
        // The crash tests start and kill child JVMs; give them room.
        maxHeapSize = "1g"
        systemProperty("crash.rounds", System.getProperty("crash.rounds") ?: "40")
        systemProperty("bench", System.getProperty("bench") ?: "false")
        // -Dupdate.examples=true rewrites the compiled copies of the docs/REUSE.md examples (core).
        System.getProperty("update.examples")?.let { systemProperty("update.examples", it) }
        System.getProperty("jfr")?.let { jvmArgs("-XX:StartFlightRecording=filename=$it,settings=profile") }
        testLogging {
            events("passed", "skipped", "failed")
            showStandardStreams = false
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

// Every library's tests and the cross-library tests in :core, in one task (what CI runs).
tasks.register("libraryTests") {
    description = "Runs the tests of every library in lib/ and of :core"
    group = "verification"
    dependsOn(subprojects.filter { it.path.startsWith(":lib:") || it.path == ":core" }.map { "${it.path}:test" })
}
