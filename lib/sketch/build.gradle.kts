description = "Cave sketching: items, crash-safe stroke log, scraps, smooth-line fitting, line editing and joining, symbol catalog and renderer."

dependencies {
    api(project(":lib:survey-model"))
    api(project(":lib:geometry"))
    api(project(":lib:plot"))
    api(project(":lib:durable"))
    api(project(":lib:survex"))
    testImplementation(project(":lib:testkit"))
}
