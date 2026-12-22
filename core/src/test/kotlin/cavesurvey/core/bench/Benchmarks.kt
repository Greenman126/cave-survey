package cavesurvey.core.bench

import cavesurvey.core.Backsights
import cavesurvey.core.LogEntry
import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.ShotReducer
import cavesurvey.core.ShotRow
import cavesurvey.core.Stations
import cavesurvey.core.SurveyInfo
import cavesurvey.core.backup.CardBackup
import cavesurvey.core.backup.CardFile
import cavesurvey.core.backup.CardFolder
import cavesurvey.core.backup.CardProblem
import cavesurvey.core.export.SketchDrawing
import cavesurvey.core.export.SketchPdf
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.CsvExport
import cavesurvey.core.formats.ExportData
import cavesurvey.core.formats.SvxWriter
import cavesurvey.core.formats.WallsExport
import cavesurvey.core.geom.P2
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.plot.ProjectedProfile
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.sheet.SurveySheet
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LegFrame
import cavesurvey.core.sketch.LegFrames
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.LineStyle
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.Relayout
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.StrokeFilter
import cavesurvey.core.sketch.anchorItem
import cavesurvey.core.stats.SurveyStats
import cavesurvey.core.store.ShotLog
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test

/**
 * Speed measurements of the hot paths, on big surveys and sketches. Skipped unless run with
 * `./gradlew :core:test --tests '*Benchmarks*' -Dbench=true`; results go to the console and
 * core/build/bench.txt. Each figure is the median of several runs after warming up.
 */
class Benchmarks {
    private val on = System.getProperty("bench") == "true"
    private val out = StringBuilder()

    private fun time(name: String, runs: Int = 7, warm: Int = 3, block: () -> Any?) {
        repeat(warm) { block() }
        val ms = (1..runs).map { val t = System.nanoTime(); block(); (System.nanoTime() - t) / 1e6 }.sorted()
        val line = String.format(java.util.Locale.ROOT, "%-52s %10.2f ms", name, ms[ms.size / 2])
        println(line); out.append(line).append('\n')
    }

    companion object {
        val T0: Instant = Instant.parse("2026-12-21T10:00:00Z")

        /** A survey of [legs] legs in a long winding passage with side loops, 4 splays a station, a backsight every 10th leg. */
        fun bigSurvey(legs: Int, seed: Int = 1): List<LogEntry> {
            val r = Random(seed)
            val out = ArrayList<LogEntry>()
            var seq = 1L
            var az = 0.0
            fun reading(from: String, to: String?, d: Double, a: Double, c: Double) {
                out += LogEntry.Reading(seq++, T0.plusSeconds(seq), ShotKind.SHOT, d, (a % 360 + 360) % 360, c, from, to)
            }
            for (i in 0 until legs) {
                az += r.nextDouble(-30.0, 30.0)
                val d = r.nextDouble(1.0, 12.0); val c = r.nextDouble(-20.0, 20.0)
                val from = "$i"; val to = "${i + 1}"
                repeat(3) { reading(from, to, d + r.nextDouble(-0.01, 0.01), az + r.nextDouble(-0.3, 0.3), c) }
                if (i % 10 == 5) reading(to, from, d, az + 180, -c)
                if (i % 50 == 49 && i > 100) reading(to, "${i - 40}", r.nextDouble(5.0, 40.0), r.nextDouble(0.0, 360.0), 0.0)
                repeat(4) { k -> reading(to, null, r.nextDouble(0.5, 6.0), az + k * 90 + r.nextDouble(-10.0, 10.0), r.nextDouble(-60.0, 60.0)) }
            }
            return out
        }

        /** [lines] wall lines of 40 nodes and [points] point symbols spread over a 500 m page. */
        fun bigSketch(lines: Int, points: Int, seed: Int = 2): List<SketchItem> {
            val r = Random(seed)
            val items = ArrayList<SketchItem>()
            var id = 1L
            repeat(lines) {
                var p = P2(r.nextDouble(0.0, 500.0), r.nextDouble(0.0, 500.0)); var a = r.nextDouble(0.0, 6.28)
                val nodes = (0 until 40).map {
                    a += r.nextDouble(-0.4, 0.4); p = P2(p.x + 0.3 * cos(a), p.y + 0.3 * sin(a))
                    Node(p, c1 = P2(p.x - 0.1, p.y), c2 = P2(p.x + 0.1, p.y))
                }
                val sym = listOf("wall", "wall", "wall:pit", "rock-border", "contour", "slope")[it % 6]
                items += LineItem(id++, sym, Ink(), nodes)
            }
            val syms = listOf("stalactite", "stalagmite", "column", "water-flow", "boulder", "debris", "label")
            repeat(points) {
                val s = syms[it % syms.size]
                items += PointItem(id++, s, Ink(), Node(P2(r.nextDouble(0.0, 500.0), r.nextDouble(0.0, 500.0))),
                    angle = r.nextDouble(0.0, 360.0), text = if (s == "label") "Label $it" else null)
            }
            return items
        }
    }

    @Test
    fun benchmarks() {
        if (!on) return
        val info = SurveyInfo("Bench", LocalDate.parse("2026-12-21"), lengthUnit = "metres")
        val entries = bigSurvey(3000)
        val shots: List<Shot> = ShotReducer.reduce(entries).shots
        println("survey: ${shots.size} shots, ${shots.count { it.isLeg }} leg readings")
        out.append("survey: ${shots.size} shots\n")
        val dir = Files.createTempDirectory("bench").toFile()
        val folder = File(dir, "big")
        SurveyFolder.create(folder, info).also { ShotLog(File(folder, SurveyFolder.LOG)).appendAll(entries) }

        time("open a 3000-leg survey (read log, replay, check)") { SurveyFolder.open(folder) }
        time("replay the log (ShotReducer.reduce)") { ShotReducer.reduce(entries) }
        time("group shots into rows (ShotRow.of)") { ShotRow.of(shots) }
        time("find backsights (Backsights.checks)") { Backsights.checks(shots, info) }
        time("next station names x100") { repeat(100) { Stations.next(shots) } }
        val layout = SimpleTraverse.layout(info, shots)
        time("simple traverse layout") { SimpleTraverse.layout(info, shots) }
        time("extended profile") { ExtendedProfile.unfold(layout, shots) }
        time("projected profile (best facing + project)") { ProjectedProfile.project(layout, ProjectedProfile.bestFacing(layout)) }
        time("Survex text (SvxWriter.write)") { SvxWriter.write(info, shots) }
        time("export data with LRUD estimates") { ExportData(info, shots).lrud }
        val data = ExportData(info, shots)
        time("Compass export") { CompassExport.write(ExportData(info, shots), "bench") }
        time("Walls export") { WallsExport.write(ExportData(info, shots), "bench") }
        time("CSV export") { CsvExport.write(info, shots) }
        time("survey sheet PDF", runs = 3, warm = 1) { SurveySheet.write(data, "bench") }
        time("stats (lineplot positions)") { SurveyStats.of(info, shots) }
        val open = SurveyFolder.open(folder).also { it.svxDelayMs = 2000 }   // as the app sets it
        var k = 0
        time("record 20 shots into the big survey (svx after a pause, as the app)", runs = 5, warm = 1) {
            repeat(20) { open.record(ShotKind.MANUAL, 3.0, 10.0, 0.0, from = "${3000 + k}", to = "${3001 + k}"); k++ }
        }
        open.flushSvx()

        val exe = File(System.getProperty("cavern.exe") ?: "")
        if (exe.canExecute()) {
            val cavern = Cavern(exe, File(System.getProperty("survex.lib")), Files.createTempDirectory("cav").toFile())
            time("Survex cavern run (3000 legs)", runs = 3, warm = 1) { cavern.process(info, shots) }
        }

        // ---------------------------------------------------------------- sketch
        val items = bigSketch(3000, 1000)
        val renderer = SketchRenderer()
        time("render 4000 sketch items", runs = 5) { items.forEach { renderer.render(it) } }
        time("bounds of 4000 items (fit view)", runs = 5) { items.forEach { renderer.bounds(it) } }
        val taps = (0 until 20).map { P2(it * 25.0, it * 20.0) }
        time("20 taps: nearest of 4000 items (as the app does)", runs = 5, warm = 1) {
            for (p in taps) {
                val hit = items.asReversed().minByOrNull { renderer.distance(it, p) }
                hit?.let { renderer.distance(it, p) }
            }
        }
        time("20 taps: SketchRenderer.nearest", runs = 5, warm = 1) {
            for (p in taps) renderer.nearest(items.asReversed(), p, 0.5)
        }
        time("eraser over 4000 items, 20 touch points (isWithin)", runs = 5, warm = 1) {
            for (p in taps) items.count { renderer.isWithin(it, p, 0.3) }
        }
        time("tie a 40-point stroke to 2000 legs (anchorItem)", runs = 5) {
            anchorItem(items[0], LegFrames((0 until 2000).map { LegFrame(it.toLong(), P2(it * 0.25, 0.0), P2(it * 0.25 + 0.25, 0.1)) }))
        }
        val stroke = (0 until 600).map { i -> P2(i * 0.02, sin(i * 0.05) * 0.5 + (i % 7) * 0.001) }
        time("smooth a 600-point stroke") { StrokeFilter.apply(stroke, LineStyle.SMOOTH) }
        val svg = SketchSvg.write(SketchView.PLAN, items, renderer, 1, 9999)
        time("write sketch SVG snapshot (4000 items)", runs = 3, warm = 1) { SketchSvg.write(SketchView.PLAN, items, renderer, 1, 9999) }
        time("read sketch SVG (4000 items)", runs = 5) { SketchSvg.read(svg) }
        val sdir = File(dir, "sk").apply { mkdirs() }
        SketchStore.open(sdir, SketchView.PLAN).also { st ->
            items.chunked(1).forEach { st.commit(listOf(SketchOp.Add(it[0].withId(st.newId())))) }
        }
        time("open a sketch with 4000 logged changes", runs = 3, warm = 1) { SketchStore.read(sdir, SketchView.PLAN) }
        val frames = LegFrames((0 until 500).map { LegFrame(it.toLong(), P2(it.toDouble(), 0.0), P2(it + 1.0, 0.5)) })
        val anchored = items.take(1500).map { anchorItem(it, frames) }
        val moved = LegFrames(frames.frames.map { it.copy(b = P2(it.b.x + 0.2, it.b.y + 0.3)) })
        time("relayout 1500 anchored items after a survey change", runs = 5) { Relayout.compute(anchored, moved) }
        val drawing = SketchDrawing(SketchView.PLAN, items, SketchSvg.Centreline(emptyList(), emptyList(), emptyList()), 500, "metres")
        time("sketch PDF (4000 items, 1:500)", runs = 3, warm = 1) { SketchPdf.write(listOf(drawing), info, "bench") }

        // ---------------------------------------------------------------- backup
        val card = MemCard()
        time("back up the big survey to a card", runs = 5, warm = 1) { card.files.clear(); CardBackup(card).backup(folder) }

        File("build").mkdirs(); File("build/bench.txt").writeText(out.toString())
    }

    /** A card in memory, so backup timing measures the app's own work. */
    class MemCard : CardFolder {
        val files = LinkedHashMap<String, ByteArray>()
        val dirsMade = HashSet<String>()
        override fun problem(): CardProblem? = null
        override fun freeBytes(): Long? = null
        override fun dirs(path: String) = (files.keys + dirsMade).filter { it.startsWith(if (path.isEmpty()) "" else "$path/") }
            .map { it.removePrefix(if (path.isEmpty()) "" else "$path/") }.filter { '/' in it || it in dirsMade }.map { it.substringBefore('/') }.distinct()
        override fun files(path: String) = files.filterKeys { it.substringBeforeLast('/', "") == path }.map { CardFile(it.key.substringAfterLast('/'), it.value.size.toLong()) }
        override fun exists(path: String) = path in files || path in dirsMade || files.keys.any { it.startsWith("$path/") }
        override fun read(path: String) = files[path] ?: throw java.io.FileNotFoundException(path)
        override fun create(path: String, bytes: ByteArray) { files[path] = bytes }
        override fun delete(path: String) { files.remove(path); dirsMade.remove(path); files.keys.removeAll { it.startsWith("$path/") } }
        override fun rename(path: String, newName: String) {
            val parent = path.substringBeforeLast('/', ""); val to = if (parent.isEmpty()) newName else "$parent/$newName"
            files.remove(path)?.let { files[to] = it }
            for (k in files.keys.filter { it.startsWith("$path/") }) files["$to/${k.removePrefix("$path/")}"] = files.remove(k)!!
            if (dirsMade.remove(path)) dirsMade += to
        }
        override fun mkdirs(path: String) { dirsMade += path }
    }
}
