description = "A survey on disk: the crash-safe shot log, survey.txt, the survey folder and the library of surveys."

dependencies {
    api(project(":lib:survey-model"))
    api(project(":lib:durable"))
    api(project(":lib:survey-formats"))
    testImplementation(project(":lib:testkit"))
}
