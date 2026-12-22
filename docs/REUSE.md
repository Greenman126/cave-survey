# Reusing the cave-survey code

This guide is for people, and for AI coding assistants, who want to take parts of this app
and use them in their own project. Everything outside `app/` is plain Kotlin for the JVM with
no Android code, so it runs on a desktop, a server, in a command-line tool or in another
Android app.

Every code block in this guide is compiled and run by the test suite
(`core/src/test/.../reuse/ReuseGuideTest.kt`), so the examples match the code as it is.

## Licence

The code is under the **GNU General Public License v3.0** (see [LICENSE](../LICENSE)). In
short: you may use, change and share it, but a program you distribute that includes this code
must also be released under the GPL-3.0 (or a compatible licence) with its source code. Read
the licence itself for the exact terms.

The code is this app's own: nothing is copied from TopoDroid or SexyTopo. Two things come from
Survex, which is GPL-2.0-or-later: the `cavern` program in `survex/` (run as a separate
program, never linked in), and the `.3d` reader in `lib/survex`, which is adapted from Survex's
`img.c`.

## The modules

| Module | Package | What it does | Needs |
|---|---|---|---|
| [durable](../lib/durable) | `cavesurvey.core.durable` | Crash-safe file writes: append with fsync, atomic replace with backups | nothing |
| [geometry](../lib/geometry) | `cavesurvey.core.geom` | 2D points, transforms, paths with curves, bounds, flattening | nothing |
| [survey-model](../lib/survey-model) | `cavesurvey.core` | Shots, the shot log's lines, survey details, station naming, backsights, units | nothing |
| [instrument](../lib/instrument) | `cavesurvey.core.instrument` | BRIC4 Bluetooth LE protocol and driver, plus a simulated BRIC4 | nothing |
| [testkit](../lib/testkit) | `cavesurvey.core.testkit` | Kill a program at a random moment, for crash tests (tests only) | nothing |
| [plot](../lib/plot) | `cavesurvey.core.plot` | Station positions, extended and projected profiles | survey-model |
| [pdf](../lib/pdf) | `cavesurvey.core.pdf` | A small PDF writer: pages, paths, text | geometry |
| [survey-formats](../lib/survey-formats) | `cavesurvey.core.formats`, `cavesurvey.core.importer` | Import Survex, Compass, TopoDroid; export Survex, Compass, Walls, CSV | survey-model |
| [survey-sheet](../lib/survey-sheet) | `cavesurvey.core.sheet` | A printable survey notes sheet as PDF | survey-formats, pdf |
| [survey-store](../lib/survey-store) | `cavesurvey.core.store` | A survey as a folder of readable files, and a library of surveys | survey-model, durable, survey-formats |
| [survex](../lib/survex) | `cavesurvey.core.survex` | Run Survex `cavern`, read its `.3d` file and messages | survey-model, plot, survey-formats |
| [stats](../lib/stats) | `cavesurvey.core.stats` | Survey length, depth, extent, loop closures | survey-model, survey-store, plot, survex |
| [sketch](../lib/sketch) | `cavesurvey.core.sketch` | Sketch model, crash-safe sketch files, stroke smoothing, symbols, renderer | survey-model, geometry, plot, durable, survex |
| [export](../lib/export) | `cavesurvey.core.export` | Sketch PDF and SVG at paper scale; every export format at once | sketch, survey-formats, survey-sheet, pdf, survex, durable |
| [live-shots](../lib/live-shots) | `cavesurvey.core.live` | Instrument readings into a survey: splays, legs, backsights | instrument, survey-store, durable |
| [backup](../lib/backup) | `cavesurvey.core.backup` | Safe copies of surveys to an SD card or any folder | survey-store, durable |
| [core](../core) | all of the above | One module that pulls in every library | everything |

"Needs" is the full list of other modules a module uses directly; take those too, and what
they need in turn. For example `survey-store` needs `survey-model`, `durable` and
`survey-formats`, and `survey-formats` needs `survey-model`, so the set is those four.

Each module folder has a README with its main classes and gotchas.

## Three ways to use a module

All of them need Kotlin 2.x on Java 17 or newer (Android: minSdk 26). There are no third-party
libraries, only the Kotlin standard library.

### 1. Copy the source

Copy `lib/<module>/src/main/kotlin` of the module and of every module it needs into your
project's source folder. The packages stay as they are. Nothing else is needed. This is the
simplest way for a single file or two, for example only `durable/Durable.kt`, or only the
BRIC4 packet code in `instrument/Bric4.kt`.

### 2. Build them as Gradle modules

Copy the `lib/` folders you need into your build, plus `lib/testkit` (their build files name it
for their tests; or delete their `testImplementation(...)` lines). Keep the folder names,
because the build files refer to each other as `:lib:<name>`. Then:

```text
// settings.gradle.kts
pluginManagement {
    repositories { gradlePluginPortal(); mavenCentral() }
    plugins { id("org.jetbrains.kotlin.jvm") version "2.2.0" }
}
dependencyResolutionManagement { repositories { mavenCentral() } }
include(":lib:survey-model", ":lib:durable", ":lib:survey-formats", ":lib:survey-store", ":lib:testkit")

// build.gradle.kts at the top of your build: the libraries make Java 17 bytecode.
subprojects {
    if (!path.startsWith(":lib:")) return@subprojects
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
    }
}

// your module's build.gradle.kts
dependencies { implementation(project(":lib:survey-store")) }
```

To run the libraries' own tests in your build too, copy `configureLibrary` from this
repository's top `build.gradle.kts` (it adds JUnit 5 and the test settings).

### 3. Publish them to your local Maven repository

From this repository:

```text
./gradlew publishToMavenLocal          # every module, version 0.1.0, group "cavesurvey"
```

Then in your project (any Kotlin JVM or Android build):

```text
repositories { mavenLocal(); mavenCentral() }
dependencies { implementation("cavesurvey:survey-store:0.1.0") }   // brings survey-model, durable, survey-formats
```

## Examples

The examples are written as the body of a function that is given `dir: File`, an empty
folder it may write into. Copy the imports with them.

### durable: write files that survive a crash

```kotlin
import cavesurvey.core.durable.Durable
import java.io.File

val settings = File(dir, "settings.txt")
// Write a temporary file, sync it, then rename it over the old one: a power cut leaves
// the old file or the new one, never half of one. The old version goes to backups/.
Durable.replace(settings, "units=feet\n".toByteArray(), backupDir = File(dir, "backups"), keepBackups = 5)
Durable.replace(settings, "units=metres\n".toByteArray(), backupDir = File(dir, "backups"), keepBackups = 5)
check(Durable.backupsOf("settings.txt", File(dir, "backups")).size == 1)

// Append and sync before returning: once this returns, the line is on the storage chip.
Durable.append(File(dir, "events.log"), "started\n".toByteArray())
```

Gotchas: `append` is one write, so keep a record on one line and add a checksum if a torn last
line matters (`LineCodec.seal` does this). Temporary files contain `Durable.TMP_MARK`; delete
leftovers at start-up.

### geometry: paths, transforms and bounds

```kotlin
import cavesurvey.core.geom.*

val wall = Path2(listOf(Seg.MoveTo(P2(0.0, 0.0)), Seg.CubicTo(P2(1.0, 0.0), P2(1.0, 1.0), P2(2.0, 1.0))))
val box = wall.transform(Affine.translate(10.0, 0.0)).bounds()!!     // Box(left, top, right, bottom)
check(box.left == 10.0 && box.right == 12.0)

// Curves to polylines, then walk along one by distance.
val line = wall.flatten(tolerance = 0.001).single()
val along = Measure(line.points)
val (middle, direction) = along.posTan(along.length / 2)!!
println("length ${along.length}, middle $middle, heading ${Math.toDegrees(angleOf(direction))}°")
```

y grows downwards, as on a screen; `Path2.mirrorY()` flips it for y-up output.

### survey-model: shots, the shot log and station names

```kotlin
import cavesurvey.core.*
import java.time.Instant

// shots.log is a list of entries: readings, edits, deletes. Replaying them gives the shots.
val t = Instant.parse("2026-12-22T10:00:00Z")
val entries = listOf(
    LogEntry.Reading(1, t, ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "1", to = "2"),
    LogEntry.Reading(2, t, ShotKind.MANUAL, 4.33, 51.6, 12.4, from = "2", to = "1"),   // backsight
    LogEntry.Reading(3, t, ShotKind.SHOT, 1.20, 140.0, 0.0, from = "2"),                // splay
    LogEntry.Reading(4, t, ShotKind.MANUAL, 6.02, 198.0, -3.5, from = "2", to = "3"),
    LogEntry.Edit(5, t, 1, mapOf("comment" to "tight crawl")),
)
val shots = ShotReducer.reduce(entries).shots
check(shots[0].comment == "tight crawl")

// The next leg's station names (from the last leg's end), and a single name's successor.
check(Stations.next(shots) == ("3" to "4"))
check(Stations.nextName("A07", shots) == "A08")
check(Stations.nextName("A15a", shots) == "A15b")

// One shot-log line: the entry's text plus a CRC, so a damaged line is spotted.
val line = LineCodec.seal(entries[0].body())
check(LogEntry.parse(LineCodec.unseal(line.toByteArray())!!) == entries[0])

// Backsights: which shot read which leg backwards, and whether they agree.
val info = SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES)
val checks = Backsights.checks(shots, info)
check(checks.isNotEmpty() && Backsights.agree(checks.values.toList()) == true)

// survey.txt
val text = info.toText()
check(SurveyInfo.parse(text.toByteArray()) == info)
```

Gotchas: lengths are in the survey's unit (`SurveyInfo.lengthUnit`: `"metres"` or `"feet"`),
angles in degrees unless `angleUnit` is `"grads"`, clino negative for down. Deleted shots stay
in the list with `deleted = true` so they can be restored; filter them out before drawing.

### survey-store: a survey on disk

```kotlin
import cavesurvey.core.*
import cavesurvey.core.store.*
import java.io.File

val library = SurveyLibrary(File(dir, "CaveSurvey"))
val survey = library.create(SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES))

when (val r = survey.record(ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "1", to = "2")) {
    is RecordResult.Saved -> println("saved shot ${r.shot.id}")        // on disk and synced
    is RecordResult.Pending -> println("held in memory: ${r.error.message}; call retryPending()")
    is RecordResult.Duplicate -> println("an instrument sent ${r.key} twice")
}
survey.record(ShotKind.SHOT, 1.2, 140.0, 0.0, from = "2")             // a splay
survey.edit(survey.shots.first().id, mapOf("comment" to "tight crawl"))
survey.setLrud("2", Lrud(0.5, 1.0, 2.0, 0.3))

// Survey.svx is rewritten a moment after each change; flush before reading it yourself.
survey.flushSvx()
println(File(survey.folder, "survey.svx").readText())

// Open it again later, as after a restart.
val again = library.open(survey.folder)
check(again.shots.size == 2 && again.info.name == "Upper Passage")
check(library.list().single().name == "Upper Passage")
```

The folder holds plain text files you can read in any editor; [FILES.md](FILES.md) describes
each one. Gotchas: open one `SurveyFolder` per folder per process (it is thread-safe, not
process-safe). The shot log is never rewritten; edits and deletes are new lines.

### survey-formats: import and export

```kotlin
import cavesurvey.core.*
import cavesurvey.core.formats.*
import cavesurvey.core.importer.*

val svx = """
    *begin entrance
    *data normal from to tape compass clino
    1 2 4.31 231.4 -12.6
    2 3 6.02 198.0 -3.5
    *end entrance
""".trimIndent()

// Import: the format is found from the name and the contents.
val result = SurveyImport.read("cave.svx", svx.toByteArray())
val imported = result.surveys.single()
println("${result.format.label}: ${imported.legCount} legs; notes: ${imported.notes}")

// Exports work on shots, so make shots from the imported readings.
val t = java.time.Instant.now()
val shots = imported.shots.mapIndexed { i, s ->
    Shot(i.toLong() + 1, t, ShotKind.MANUAL, s.from, s.to, s.distance, s.azimuth, s.clino,
        roll = null, source = null, index = null, comment = s.comment, flags = s.flags,
        extend = s.extend, deleted = false)
}
val info = imported.info
val survex: String = SvxWriter.write(info, shots)
val csv: String = CsvExport.write(info, shots)
val data = ExportData(info, shots)                      // legs merged, LRUD from splays
val compass: String = CompassExport.write(data, appVersion = "1.0")
val walls: String = WallsExport.write(data, appVersion = "1.0")
check(data.legs.size == 2 && survex.contains("4.31"))
```

Gotchas: files that can't be read throw `ImportException` with a plain-words message; files over
`SurveyImport.LARGEST_FILE` (50 MB) are refused. Compass and Walls limit station names, so
`ExportData` renames stations when it must and the export lists the renames. Compass and Walls
expect Windows-1252 text when you save the string. [IMPORT.md](IMPORT.md) lists what each
importer reads.

### plot: station positions and profiles

```kotlin
import cavesurvey.core.*
import cavesurvey.core.plot.*

val t = java.time.Instant.now()
fun leg(id: Long, from: String, to: String, d: Double, az: Double, cl: Double) =
    Shot(id, t, ShotKind.MANUAL, from, to, d, az, cl, roll = null, source = null, index = null,
        comment = null, flags = emptySet(), extend = null, deleted = false)
val shots = listOf(leg(1, "1", "2", 10.0, 0.0, 0.0), leg(2, "2", "3", 10.0, 90.0, -30.0))
val info = SurveyInfo("Test", lengthUnit = Lengths.METRES)

val layout = SimpleTraverse.layout(info, shots)          // positions in metres: east, north, up
val p3 = layout.stations.getValue("3").at
check(Math.abs(p3.x - 8.66) < 0.01 && Math.abs(p3.y - 10.0) < 0.01 && Math.abs(p3.z + 5.0) < 0.01)

val extended = ExtendedProfile.unfold(layout, shots)     // unrolled profile
val facing = ProjectedProfile.bestFacing(layout)
val projected = ProjectedProfile.project(layout, facing) // seen from a bearing
println("extended ${extended.legs.size} legs, projected facing ${bearingLabel(facing)}")
```

[LINEPLOT.md](LINEPLOT.md) explains the views. `SimpleTraverse` doesn't adjust loops; the
`survex` module gives loop-closed positions in the same `Layout` type (`CavernLayout`).

### survex: loop closure with Survex cavern

```kotlin
import cavesurvey.core.*
import cavesurvey.core.survex.*
import java.io.File

// You need a cavern program and Survex's message files. This repository builds one for
// your computer with ./gradlew :lib:survex:buildHostCavern (lib/survex/build/cavern-host/cavern);
// the message files are in survex/assets/survex.
// (The guide's own test passes the built one in as the system property cavern.exe.)
val cavern = Cavern(File(System.getProperty("cavern.exe", "/usr/bin/cavern")),
    File(System.getProperty("survex.lib", "/usr/share/survex")), File(dir, "cavern-runs"))
val problem = cavern.unavailableReason()
if (problem != null) { println(problem); return }

val t = java.time.Instant.now()
fun leg(id: Long, from: String, to: String, d: Double, az: Double, cl: Double) =
    Shot(id, t, ShotKind.MANUAL, from, to, d, az, cl, roll = null, source = null, index = null,
        comment = null, flags = emptySet(), extend = null, deleted = false)
val shots = listOf(leg(1, "1", "2", 10.0, 0.0, 0.0), leg(2, "2", "3", 10.0, 90.0, 0.0),
    leg(3, "3", "1", 14.3, 225.0, 0.0))
val result = cavern.process(SurveyInfo("Loop", lengthUnit = Lengths.METRES), shots)
if (result.processed) result.loops.forEach { println("${it.stations}: ${it.percent}% misclosure") }
else println(result.problem ?: result.messages.joinToString())

// Positions with the loop closed, in the same form as plot's SimpleTraverse.
val layout = CavernLayout(result).layout(SurveyInfo("Loop"), shots)
```

Each run gets its own folder under `workRoot`, with a time limit, and two runs can share a
`workRoot`. `Img3d.read(bytes)` reads a `.3d` file from any Survex. [SURVEX.md](SURVEX.md) has
the details.

### stats: survey statistics

```kotlin
import cavesurvey.core.*
import cavesurvey.core.stats.*

val t = java.time.Instant.now()
fun leg(id: Long, from: String, to: String, d: Double, az: Double, cl: Double) =
    Shot(id, t, ShotKind.MANUAL, from, to, d, az, cl, roll = null, source = null, index = null,
        comment = null, flags = emptySet(), extend = null, deleted = false)
val info = SurveyInfo("Test", lengthUnit = Lengths.FEET)
val shots = listOf(leg(1, "1", "2", 30.0, 0.0, -10.0), leg(2, "2", "3", 25.0, 80.0, -40.0))

val s = SurveyStats.of(info, shots)          // pass a SurvexResult to use loop-closed positions
println("length ${StatsFormat.length(s.length, info.lengthUnit)}, ${s.legs} legs, ${s.stations} stations")
val total = StatsTotals.of(listOf(s, s))
```

Lengths in `SurveyStats` are metres; `StatsFormat` prints them in the survey's unit.

### pdf: write a PDF

```kotlin
import cavesurvey.core.geom.*
import cavesurvey.core.pdf.Pdf
import java.io.File

val pdf = Pdf()                                       // US Letter, in points, y down
val page = pdf.page()
page.text(72.0, 72.0, "Upper Passage", size = 18.0, font = Pdf.Font.BOLD)
val wall = Path2(listOf(Seg.MoveTo(P2(72.0, 120.0)), Seg.CubicTo(P2(150.0, 100.0), P2(250.0, 200.0), P2(320.0, 140.0))))
page.path(wall, stroke = Pdf.Colour(0.0, 0.0, 0.0), width = 1.0)
File(dir, "test.pdf").writeBytes(pdf.bytes(title = "Test", producer = "my app"))
```

Text must be Latin-1 (the 14 standard PDF fonts; no fonts are embedded).

### survey-sheet: printable notes sheet

```kotlin
import cavesurvey.core.*
import cavesurvey.core.formats.ExportData
import cavesurvey.core.sheet.SurveySheet
import java.io.File

val t = java.time.Instant.now()
val shots = listOf(Shot(1, t, ShotKind.MANUAL, "1", "2", 4.31, 231.4, -12.6, roll = null, source = null,
    index = null, comment = "start at the gate", flags = emptySet(), extend = null, deleted = false))
val info = SurveyInfo("Upper Passage", team = "A. Caver, B. Caver", lengthUnit = Lengths.METRES)
File(dir, "sheet.pdf").writeBytes(SurveySheet.write(ExportData(info, shots), appVersion = "1.0"))
```

### sketch: draw, store and render sketches

```kotlin
import cavesurvey.core.*
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.*
import cavesurvey.core.store.SurveyFolder
import java.io.File

val survey = SurveyFolder.create(File(dir, "upper"), SurveyInfo("Upper Passage"))
val store = SketchStore.open(survey.folder, SketchView.PLAN)    // sketches/plan-1.log and .svg

// A finger or pen stroke, in page metres (y down), turned into a smooth line.
val stroke = (0..40).map { i -> P2(i * 0.05, Math.sin(i / 6.0) * 0.4) }
val nodes = StrokeFilter.apply(stroke, LineStyle.SMOOTH) ?: return
store.commit(listOf(SketchOp.Add(LineItem(store.newId(), "wall", Ink(), nodes))))
store.commit(listOf(SketchOp.Add(PointItem(store.newId(), "stalactite", Ink(), Node(P2(1.0, 0.5))))))
store.undo()                                                    // takes the stalactite away

// Render to marks (filled and stroked paths, text) for any canvas.
val renderer = SketchRenderer()
for (item in store.all) for (mark in renderer.render(item)) when (mark) {
    is Mark.Stroke -> println("stroke ${mark.path.flatten().size} pieces, width ${mark.width}")
    is Mark.Fill -> println("fill")
    is Mark.Text -> println("text ${mark.text}")
}
store.snapshot(renderer)                                        // the SVG snapshot, viewable in a browser
```

Every change is synced to the `.log` file before `commit` returns; every 50 changes the whole
sketch is written as SVG and the log trimmed. Symbol names follow Therion (`wall`, `pit`,
`stalactite`...); `SymbolCatalog` lists them. [SKETCH.md](SKETCH.md) describes the files.
Gotchas: open one `SketchStore` per scrap file at a time; sketch coordinates are page metres at
the survey's drawing scale, y down.

### export: sketch PDF and SVG, and everything at once

```kotlin
import cavesurvey.core.*
import cavesurvey.core.export.*
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.*
import cavesurvey.core.store.SurveyFolder
import java.io.File

val survey = SurveyFolder.create(File(dir, "upper"), SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES))
survey.record(ShotKind.MANUAL, 10.0, 90.0, 0.0, from = "1", to = "2")
val store = SketchStore.open(survey.folder, SketchView.PLAN)
store.commit(listOf(SketchOp.Add(LineItem(store.newId(), "wall", Ink(), listOf(Node(P2(0.0, -1.0)), Node(P2(10.0, -1.0)))))))

// Every scrap of one view, on the survey's current station positions.
val drawing = SketchDrawing.load(survey.folder, SketchView.PLAN, survey.info, survey.shots, survex = null) ?: return
File(dir, "plan.pdf").writeBytes(SketchPdf.write(listOf(drawing), survey.info, appVersion = "1.0"))
File(dir, "plan.svg").writeText(SketchSvgExport.write(drawing, survey.info, appVersion = "1.0"))

// Or every format into the survey's exports/ folder.
val files = SurveyExport.writeAll(survey.folder, ExportFormat.entries.filter { !it.sketch },
    survey.info, survey.shots, appVersion = "1.0")
println(files.map { it.name })
```

The PDF is at true paper scale (`SketchDrawing.ratio`, 1:`ratio`), tiled over Letter pages with
a grid and page index. A drawing spread over an absurd area is refused with an `IOException`
in plain words, rather than running out of memory.

### instrument and live-shots: a BRIC4 into a survey

```kotlin
import cavesurvey.core.*
import cavesurvey.core.instrument.*
import cavesurvey.core.live.*
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

val survey = SurveyFolder.create(File(dir, "live"), SurveyInfo("Live", lengthUnit = Lengths.METRES))
val sim = SimulatedBric4()          // a pretend BRIC4; on Android use AndroidBleLink (below)
val loop = ExecutorLoop("bric4")    // the driver's own thread
val connected = CountDownLatch(1)
val saved = CountDownLatch(3)
val host = SurveyInstrumentHost(survey,
    onRecorded = { println("${it.outcome} ${it.shot?.distance} leg=${it.madeLeg}"); saved.countDown() },
    stateChanged = { println("link: $it"); if (it is LinkState.Connected) connected.countDown() },
    notice = { println(it) })
val driver = Bric4Driver(sim.name, sim, host, loop)
driver.connect()
check(connected.await(10, TimeUnit.SECONDS))
// Three shots that agree become a leg; a single shot is a splay.
repeat(3) { loop.post { sim.takeShot(distance = 4.2, azimuth = 120.0, clino = -10.0) } }
check(saved.await(10, TimeUnit.SECONDS))
loop.post { driver.disconnect() }
println(survey.shots.map { "${it.from}-${it.to} ${it.distance}" })
```

Each reading is synced to `shots.log` before the driver is told it was saved, so the BRIC4's
own memory fills any gap after a lost link or a crash. Shots taken before the first
connection to a new survey are treated as an earlier survey's and not fetched, so wait for
`LinkState.Connected` first. Write your own `InstrumentHost` to send
readings somewhere else. Gotchas: everything in a driver runs on its `DriverLoop`, so call it
from there (`loop.post`). [INSTRUMENTS.md](INSTRUMENTS.md) describes the protocol, reconnects
and known limits. Not yet tried with a real BRIC4.

### backup: safe copies to a card or folder

`CardBackup` writes through a small `CardFolder` interface, so it works with an SD card on
Android (the app's `SafCardFolder.kt`) or with any folder, such as a USB drive:

```kotlin
import cavesurvey.core.*
import cavesurvey.core.backup.*
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.io.IOException

// A CardFolder on plain files.
class FolderCard(private val root: File) : CardFolder {
    private fun f(path: String) = if (path.isEmpty()) root else File(root, path)
    override fun problem(): CardProblem? =
        if (root.isDirectory) null else CardProblem(CardTrouble.MISSING, "${root.path} is not there")
    override fun freeBytes(): Long? = root.usableSpace
    override fun dirs(path: String) = f(path).listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    override fun files(path: String) = f(path).listFiles()?.filter { it.isFile }?.map { CardFile(it.name, it.length()) } ?: emptyList()
    override fun exists(path: String) = f(path).exists()
    override fun read(path: String) = f(path).readBytes()
    override fun create(path: String, bytes: ByteArray) {
        val file = f(path)
        if (file.exists()) throw IOException("$path already exists")
        java.io.FileOutputStream(file).use { it.write(bytes); it.fd.sync() }
    }
    override fun delete(path: String) { f(path).delete() }
    override fun rename(path: String, newName: String) {
        val from = f(path)
        if (!from.renameTo(File(from.parentFile, newName))) throw IOException("could not rename $path")
    }
    override fun mkdirs(path: String) { f(path).mkdirs() }
}

val library = SurveyLibrary(File(dir, "CaveSurvey"))
val survey = library.create(SurveyInfo("Upper Passage"))
survey.record(ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "1", to = "2")

val card = File(dir, "card").apply { mkdirs() }
val backup = CardBackup(FolderCard(card))
when (val r = backup.backup(survey.folder)) {
    is CardBackup.Result.Done -> println("copied ${r.files} files to ${r.dir}")
    is CardBackup.Result.Failed -> println("not copied: ${r.problem.detail}")
    else -> println(r)
}
backup.list().forEach { println("${it.dir}: ${it.name}") }
```

Only files that changed are copied after the first time; new files go into a temporary folder
that is swapped in only when complete, so the card always holds one whole copy.
[CARD-BACKUP.md](CARD-BACKUP.md) has the details.

### testkit: test that nothing acknowledged is lost

`StandIn.run(mainClass, args, killAfter)` starts a small program of yours in a new JVM, lets it
print `ACK` lines as it saves things, kills it with SIGKILL, and returns what it printed. Reopen
the files and check every acknowledged record is there. See the `*CrashTest.kt` files in the
libraries for complete examples. It is for tests only and isn't published.

## Android pieces

Two files in `app/` are the Android side of interfaces above. Each is one file with no other app
dependencies, so it can be copied into another Android app:

- `app/src/main/kotlin/cavesurvey/app/instrument/AndroidBleLink.kt`: a `GattLink` on Android's
  Bluetooth LE (`BluetoothGatt`), using Android's automatic reconnect. Use it in place of `SimulatedBric4` in the
  example above. Your app needs the Bluetooth permissions listed in
  [INSTRUMENTS.md](INSTRUMENTS.md#permissions-and-android-versions).
- `app/src/main/kotlin/cavesurvey/app/backup/SafCardFolder.kt`: a `CardFolder` on a folder the
  person picked with the system file picker (Storage Access Framework), for SD cards.

<!-- not compiled: needs Android -->
```kotlin
import cavesurvey.app.instrument.AndroidBleLink   // or your own package after copying
import cavesurvey.app.backup.SafCardFolder
import cavesurvey.core.backup.CardBackup
import cavesurvey.core.instrument.*

val link = AndroidBleLink(context, bluetoothDevice)
val driver = Bric4Driver(bluetoothDevice.name, link, host, ExecutorLoop("bric4"))
val backup = CardBackup(SafCardFolder(context, pickedTreeUri))
```

The `cavern` program for Android is built from `survex/` with the NDK by the app's build
(`app/build.gradle.kts`), one binary per processor, and shipped as a native library.

## For AI assistants: picking what to copy

1. Find the module in the table above that does what you need, and read its README.
2. Take that module and the modules in its "Needs" column, recursively. Nothing else in the
   repository is needed, and nothing in `lib/` refers to `app/`.
3. Keep the package names, or rename them consistently in every copied file.
4. Use the example above as the starting point; it is known to compile and run.
5. Each module's tests (`lib/<module>/src/test`) show more uses, including edge cases and
   crash tests.
6. Keep the GPL-3.0 licence notice with the code.
