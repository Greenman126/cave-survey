description = "Reads and writes survey files: Survex .svx, Compass .dat, Walls .srv, CSV, TopoDroid archives; LRUD estimates."

dependencies {
    api(project(":lib:survey-model"))
    testImplementation(project(":lib:survey-store"))
}
