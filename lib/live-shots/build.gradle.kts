description = "Turns instrument readings into shots in a survey: splays, legs from agreeing shots, backsights, and a ledger of downloaded shots."

dependencies {
    api(project(":lib:instrument"))
    api(project(":lib:survey-store"))
    api(project(":lib:durable"))
    testImplementation(project(":lib:testkit"))
}
