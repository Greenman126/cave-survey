package cavesurvey.core.reuse

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

/**
 * Keeps docs/REUSE.md honest: every Kotlin block in it is copied into a source file under
 * `examples/` (so it must compile with the rest of the tests) and run here.
 *
 * After changing an example in the guide, run once with `-Dupdate.examples=true` to rewrite
 * the copies, then run again so they compile. A block after `<!-- not compiled -->` is left out.
 */
class ReuseGuideTest {
    private val repo = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "docs/REUSE.md").isFile }
    private val outDir = File(repo, "core/src/test/kotlin/cavesurvey/core/reuse/examples")

    data class Example(val name: String, val heading: String, val code: String)

    private fun examples(): List<Example> {
        val lines = File(repo, "docs/REUSE.md").readLines()
        val out = ArrayList<Example>()
        var heading = ""
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (l.startsWith("#")) heading = l.trimStart('#').trim()
            if (l.trim() == "```kotlin") {
                val skip = (1..2).any { lines.getOrNull(i - it)?.startsWith("<!-- not compiled") == true }
                val start = ++i
                while (lines[i].trim() != "```") i++
                if (!skip) out += Example("Example${out.size + 1}", heading, lines.subList(start, i).joinToString("\n"))
            }
            i++
        }
        return out
    }

    private fun source(e: Example): String {
        val (imports, body) = e.code.lines().partition { it.startsWith("import ") }
        return buildString {
            append("// Copied from docs/REUSE.md (\"${e.heading}\") by ReuseGuideTest. Edit the guide, not this file.\n")
            append("@file:Suppress(\"UNUSED_VARIABLE\", \"UNUSED_PARAMETER\", \"unused\", \"UnusedImport\")\n\n")
            append("package cavesurvey.core.reuse.examples.${e.name.lowercase()}\n\n")
            imports.forEach { append(it).append('\n') }
            append("\nfun example(dir: java.io.File) {\n")
            body.dropWhile { it.isBlank() }.forEach { append(if (it.isBlank()) "" else "    $it").append('\n') }
            append("}\n")
        }
    }

    private fun fileOf(e: Example) = File(outDir, "${e.name}.kt")

    @Test
    fun theExamplesInTheGuideAreTheOnesCompiled() {
        val all = examples()
        if (System.getProperty("update.examples") == "true") {
            outDir.deleteRecursively(); outDir.mkdirs()
            all.forEach { fileOf(it).writeText(source(it)) }
            File(outDir, "All.kt").writeText(buildString {
                append("// Written by ReuseGuideTest. Edit docs/REUSE.md, not this file.\n")
                append("package cavesurvey.core.reuse.examples\n\n")
                all.forEach { append("import cavesurvey.core.reuse.examples.${it.name.lowercase()}.example as ${it.name.lowercase()}\n") }
                append("\nval all: List<Pair<String, (java.io.File) -> Unit>> = listOf(\n")
                all.forEach { append("    \"${it.heading}\" to ::${it.name.lowercase()},\n") }
                append(")\n")
            })
        }
        val written = outDir.listFiles { f -> f.name.startsWith("Example") }?.map { it.name }?.sorted() ?: emptyList()
        assertEquals(all.map { fileOf(it).name }.sorted(), written,
            "docs/REUSE.md changed: run the tests once with -Dupdate.examples=true")
        for (e in all) assertEquals(source(e), fileOf(e).readText(),
            "docs/REUSE.md changed (${e.heading}): run the tests once with -Dupdate.examples=true")
    }

    @Test
    fun everyExampleRuns() {
        for ((heading, run) in cavesurvey.core.reuse.examples.all) {
            val dir = Files.createTempDirectory("reuse").toFile()
            try { run(dir) } catch (t: Throwable) { throw AssertionError("example \"$heading\" failed", t) }
            finally { dir.deleteRecursively() }
        }
    }
}
