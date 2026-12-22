description = "Test helpers shared by the libraries: runs a stand-in program and kills it mid-save."

dependencies {
    implementation(kotlin("test"))
}

// Test helpers only: not published.
tasks.withType<PublishToMavenRepository>().configureEach { enabled = false }
