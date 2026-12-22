description = "Sketch export to PDF and SVG at a paper scale, and the export of a survey to every format at once."

dependencies {
    api(project(":lib:sketch"))
    api(project(":lib:survey-formats"))
    api(project(":lib:survey-sheet"))
    api(project(":lib:pdf"))
    api(project(":lib:survex"))
    api(project(":lib:durable"))
    testImplementation(project(":lib:survey-store"))
}
