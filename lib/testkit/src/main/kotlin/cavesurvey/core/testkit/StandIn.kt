package cavesurvey.core.testkit

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Starts a stand-in app for a kill-the-app test and returns every line it printed.
 *
 * The stand-in's output goes straight into a file, not through a pipe. With a pipe, the
 * JDK closes the stream as soon as it sees the program has died, and a thread still reading
 * it gets "Stream closed" and stops, so the last lines printed before a kill (often the very
 * ACK or UNDO the test is checking) never reached the test. That made the crash tests fail now
 * and then with a saved edit or stroke "lost" that was in fact on disk. A file keeps every line
 * the program wrote, whenever it was killed.
 */
object StandIn {
    /**
     * Runs [main] with [args]. With [killAfter] it waits until a line matches [ready], lets the
     * program run that many more milliseconds, then kills it with SIGKILL (no clean-up code
     * runs, as when Android ends the app). Without it, it waits for the program to finish.
     */
    fun run(main: Class<*>, args: List<String>, killAfter: Long?, ready: (String) -> Boolean = { it.startsWith("ACK") }): List<String> {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cmd = listOf(javaBin, "-cp", System.getProperty("java.class.path"), main.name) + args
        val outFile = Files.createTempFile("standin", ".out").toFile()
        try {
            val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).redirectOutput(outFile).start()
            if (killAfter == null) {
                assertTrue(p.waitFor(60, TimeUnit.SECONDS), "the stand-in app hung")
            } else {
                val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
                while (lines(outFile).none(ready)) {
                    if (!p.isAlive) fail("the stand-in app stopped before saving anything")
                    if (System.nanoTime() > until) { p.destroyForcibly(); fail("the stand-in app never saved anything") }
                    Thread.sleep(5)
                }
                Thread.sleep(killAfter)
                p.destroyForcibly()
                assertTrue(p.waitFor(10, TimeUnit.SECONDS), "the stand-in app did not stop")
            }
            return lines(outFile)
        } finally {
            outFile.delete()
        }
    }

    /** Whole lines only: a last line without its newline is still being written. */
    private fun lines(f: File): List<String> {
        val text = f.readText(Charsets.UTF_8)
        return text.substring(0, text.lastIndexOf('\n') + 1).lines().dropLast(1)
    }
}
