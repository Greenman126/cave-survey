package cavesurvey.core

import java.time.Instant

/** How a reading was taken. Scan shots from the BRIC4 are always splays. */
enum class ShotKind(val code: String) {
    SHOT("shot"), SCAN("scan"), MANUAL("manual");

    companion object {
        fun of(code: String) = entries.firstOrNull { it.code == code }
            ?: throw FormatException("unknown kind $code")
    }
}

enum class ShotFlag(val code: String) {
    DUPLICATE("dup"), SURFACE("surf"), EXCLUDED("excl");

    companion object {
        fun parseSet(text: String): Set<ShotFlag> =
            if (text.isEmpty()) emptySet()
            else text.split(',').map { c ->
                entries.firstOrNull { it.code == c } ?: throw FormatException("unknown flag $c")
            }.toSet()

        fun format(flags: Set<ShotFlag>) = entries.filter { it in flags }.joinToString(",") { it.code }
    }
}

/**
 * One line of `shots.log`. Entries are only ever added: a reading is stored once and never
 * changed, and edits, deletes and restores are new entries that point at it by [seq].
 */
sealed class LogEntry {
    abstract val seq: Long
    abstract val time: Instant

    /** A measurement, from an instrument or typed in by hand. */
    data class Reading(
        override val seq: Long,
        override val time: Instant,
        val kind: ShotKind,
        val distance: Double,
        val azimuth: Double,
        val clino: Double,
        val from: String? = null,
        val to: String? = null,
        /** Which device sent it, e.g. "bric4-1234"; null for readings typed by hand. */
        val source: String? = null,
        /** The device's own shot number, used to skip readings it sends twice. */
        val index: Long? = null,
        val roll: Double? = null,
        val dip: Double? = null,
        val comment: String? = null,
        /** The packet bytes as hex, kept so readings can be reprocessed later. */
        val raw: String? = null,
    ) : LogEntry() {
        val dedupeKey: String? get() = if (source != null && index != null) "$source#$index" else null
    }

    /** Changes to a reading. A key mapped to null clears that field. */
    data class Edit(
        override val seq: Long,
        override val time: Instant,
        val target: Long,
        val changes: Map<String, String?>,
    ) : LogEntry() {
        companion object {
            val KEYS = setOf("from", "to", "dist", "az", "inc", "comment", "flags", "extend")
        }
    }

    data class Delete(override val seq: Long, override val time: Instant, val target: Long) : LogEntry()

    data class Restore(override val seq: Long, override val time: Instant, val target: Long) : LogEntry()

    /**
     * Passage size typed in for a station. The newest one for a station replaces any before it;
     * a side left null was not typed, so it is worked out from the splays.
     */
    data class StationLrud(override val seq: Long, override val time: Instant, val station: String, val lrud: Lrud) : LogEntry()

    /** Writes the line body (no checksum, no line break). */
    fun body(): String {
        val f = LinkedHashMap<String, String>()
        val type: String
        when (this) {
            is Reading -> {
                type = "reading"
                f["kind"] = kind.code
                from?.let { f["from"] = it }
                to?.let { f["to"] = it }
                f["dist"] = LineCodec.num(distance)
                f["az"] = LineCodec.num(azimuth)
                f["inc"] = LineCodec.num(clino)
                roll?.let { f["roll"] = LineCodec.num(it) }
                dip?.let { f["dip"] = LineCodec.num(it) }
                source?.let { f["src"] = it }
                index?.let { f["idx"] = it.toString() }
                comment?.let { f["comment"] = it }
                raw?.let { f["raw"] = it }
            }
            is Edit -> {
                type = "edit"
                f["shot"] = target.toString()
                for ((k, v) in changes) {
                    require(k in Edit.KEYS) { "cannot edit $k" }
                    // An empty value means "cleared"; "-" alone would be ambiguous.
                    f[k] = v ?: ""
                }
            }
            is Delete -> { type = "delete"; f["shot"] = target.toString() }
            is Restore -> { type = "restore"; f["shot"] = target.toString() }
            is StationLrud -> {
                type = "lrud"
                f["station"] = station
                // An empty side was not typed.
                for ((k, v) in LRUD_KEYS.zip(lrud.sides)) f[k] = v?.let { LineCodec.num(it) } ?: ""
            }
        }
        val sb = StringBuilder()
        sb.append(seq).append(' ').append(time.toString()).append(' ').append(type)
        for ((k, v) in f) sb.append(' ').append(k).append('=').append(LineCodec.encodeValue(v))
        return sb.toString()
    }

    companion object {
        private val LRUD_KEYS = listOf("l", "r", "u", "d")

        fun parse(body: String): LogEntry {
            val tokens = body.split(' ')
            if (tokens.size < 3) throw FormatException("too few fields")
            val seq = tokens[0].toLongOrNull() ?: throw FormatException("bad sequence number")
            val time = try { Instant.parse(tokens[1]) } catch (e: Exception) { throw FormatException("bad time") }
            val f = LinkedHashMap<String, String>()
            for (t in tokens.drop(3)) {
                val eq = t.indexOf('=')
                if (eq <= 0) throw FormatException("bad field $t")
                f[t.substring(0, eq)] = LineCodec.decodeValue(t.substring(eq + 1))
            }
            fun req(k: String) = f[k] ?: throw FormatException("missing $k")
            fun dbl(k: String) = req(k).fastDoubleOrNull()?.takeIf { it.isFinite() } ?: throw FormatException("bad $k")
            fun optDbl(k: String) = f[k]?.let { it.fastDoubleOrNull()?.takeIf { v -> v.isFinite() } ?: throw FormatException("bad $k") }
            fun target() = req("shot").toLongOrNull() ?: throw FormatException("bad shot")
            return when (tokens[2]) {
                "reading" -> Reading(
                    seq = seq, time = time, kind = ShotKind.of(req("kind")),
                    distance = dbl("dist"), azimuth = dbl("az"), clino = dbl("inc"),
                    from = f["from"], to = f["to"], source = f["src"],
                    index = f["idx"]?.let { it.toLongOrNull() ?: throw FormatException("bad idx") },
                    roll = optDbl("roll"), dip = optDbl("dip"), comment = f["comment"], raw = f["raw"],
                )
                "edit" -> Edit(seq, time, target(),
                    f.filterKeys { it != "shot" }.mapValues { (_, v) -> v.ifEmpty { null } })
                "delete" -> Delete(seq, time, target())
                "restore" -> Restore(seq, time, target())
                "lrud" -> StationLrud(seq, time, req("station").ifEmpty { throw FormatException("bad station") },
                    Lrud.of(LRUD_KEYS.map { k ->
                        f[k]?.takeIf { it.isNotEmpty() }?.let { v ->
                            v.fastDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: throw FormatException("bad $k")
                        }
                    }))
                else -> throw FormatException("unknown entry ${tokens[2]}")
            }
        }
    }
}
