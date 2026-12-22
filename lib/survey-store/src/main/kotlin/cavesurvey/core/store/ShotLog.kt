package cavesurvey.core.store

import java.io.File
import cavesurvey.core.FormatException
import cavesurvey.core.LineCodec
import cavesurvey.core.LogEntry
import cavesurvey.core.durable.Durable

/** A line that could not be read, with its line number counted from 1. */
data class DamagedLine(val lineNumber: Int, val reason: String, val preview: String)

data class LogReadResult(
    val entries: List<LogEntry>,
    val damaged: List<DamagedLine>,
    /** True when the file did not end with a line break, as after a power cut mid-write. */
    val endsMidLine: Boolean,
    val lineCount: Int,
) {
    val maxSeq: Long get() = entries.maxOfOrNull { it.seq } ?: 0L
}

/**
 * `shots.log`: the record of every reading, edit, delete and restore, one checksummed line
 * each, only ever appended to.
 */
class ShotLog(val file: File) {
    companion object {
        const val HEADER = "# cave-survey shots.log v1"
    }

    fun exists() = file.exists()

    /** Creates the file with its header line if it does not exist. */
    fun create() {
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            Durable.append(file, (HEADER + "\n").toByteArray(Charsets.UTF_8))
        }
    }

    /**
     * Reads every line it can. A damaged line is reported and skipped; the lines around it
     * are read normally. Never throws for bad content, only for an unreadable file.
     */
    fun read(): LogReadResult {
        if (!file.exists()) return LogReadResult(emptyList(), emptyList(), false, 0)
        val bytes = file.readBytes()
        val entries = ArrayList<LogEntry>()
        val damaged = ArrayList<DamagedLine>()
        val seenSeq = HashSet<Long>()
        var start = 0
        var lineNo = 0
        val endsMidLine = bytes.isNotEmpty() && bytes.last() != '\n'.code.toByte()
        while (start < bytes.size) {
            var end = start
            while (end < bytes.size && bytes[end] != '\n'.code.toByte()) end++
            lineNo++
            val line = bytes.copyOfRange(start, end)
            start = end + 1
            if (line.isEmpty()) continue
            if (line[0] == '#'.code.toByte()) continue
            val body = LineCodec.unseal(trimCr(line))
            if (body == null) {
                damaged += DamagedLine(lineNo, "checksum does not match", preview(line))
                continue
            }
            try {
                val e = LogEntry.parse(body)
                if (!seenSeq.add(e.seq)) {
                    damaged += DamagedLine(lineNo, "repeated entry number ${e.seq}", preview(line))
                    continue
                }
                entries += e
            } catch (ex: FormatException) {
                damaged += DamagedLine(lineNo, ex.message ?: "unreadable", preview(line))
            }
        }
        return LogReadResult(entries, damaged, endsMidLine, lineNo)
    }

    /**
     * Appends one entry and syncs it to disk. When this returns, the entry survives a crash
     * or power cut. If the file ends mid-line (a torn write), a line break is written first
     * so the new entry starts on its own line.
     */
    fun append(entry: LogEntry) {
        val line = LineCodec.seal(entry.body()) + "\n"
        val prefix = if (needsLineBreak()) "\n" else ""
        Durable.append(file, (prefix + line).toByteArray(Charsets.UTF_8))
    }

    /** Appends several entries with one sync, for a survey being imported into a new folder. */
    fun appendAll(entries: List<LogEntry>) {
        if (entries.isEmpty()) return
        val sb = StringBuilder()
        if (needsLineBreak()) sb.append('\n')
        for (e in entries) sb.append(LineCodec.seal(e.body())).append('\n')
        Durable.append(file, sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun needsLineBreak(): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(raf.length() - 1)
            return raf.read() != '\n'.code
        }
    }

    private fun trimCr(line: ByteArray) =
        if (line.isNotEmpty() && line.last() == '\r'.code.toByte()) line.copyOf(line.size - 1) else line

    private fun preview(line: ByteArray): String {
        val s = String(line, Charsets.UTF_8).filter { it.code >= 0x20 }
        return if (s.length > 80) s.take(80) + "…" else s
    }
}
