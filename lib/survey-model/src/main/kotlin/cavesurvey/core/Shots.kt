package cavesurvey.core

import java.time.Instant

/** A shot as it stands now, worked out from its reading and every later edit. */
data class Shot(
    /** The sequence number of the original reading; stays the same through edits. */
    val id: Long,
    val time: Instant,
    val kind: ShotKind,
    val from: String?,
    val to: String?,
    val distance: Double,
    val azimuth: Double,
    val clino: Double,
    val roll: Double?,
    val source: String?,
    val index: Long?,
    val comment: String?,
    val flags: Set<ShotFlag>,
    val extend: String?,
    val deleted: Boolean,
    /** True while the reading is held in memory because it could not be saved yet. */
    val unsaved: Boolean = false,
    /** The instrument's packets as hex, as stored in shots.log; null for shots typed by hand. */
    val raw: String? = null,
) {
    /** A splay has a from-station and no to-station. Scan shots are always splays. */
    val isSplay: Boolean get() = from != null && to.isNullOrEmpty()
    val isLeg: Boolean get() = !from.isNullOrEmpty() && !to.isNullOrEmpty()
}

data class ReplayWarning(val seq: Long, val message: String)

/** Works out the current shot list from the log, oldest first. */
object ShotReducer {
    data class Result(
        val shots: List<Shot>,
        val warnings: List<ReplayWarning>,
        val dedupeKeys: Set<String>,
        /** Passage sizes typed in, by station. Sides not typed are null. */
        val lruds: Map<String, Lrud> = emptyMap(),
    )

    fun reduce(entries: List<LogEntry>, unsavedSeqs: Set<Long> = emptySet()): Result {
        val byId = LinkedHashMap<Long, Shot>()
        val warnings = ArrayList<ReplayWarning>()
        val keys = HashSet<String>()
        val lruds = LinkedHashMap<String, Lrud>()
        for (e in entries.sortedBy { it.seq }) {
            when (e) {
                is LogEntry.Reading -> {
                    val key = e.dedupeKey
                    if (key != null && !keys.add(key)) {
                        warnings += ReplayWarning(e.seq, "reading $key was sent twice; the second copy is ignored")
                        continue
                    }
                    byId[e.seq] = Shot(
                        id = e.seq, time = e.time, kind = e.kind,
                        from = e.from, to = if (e.kind == ShotKind.SCAN) null else e.to,
                        distance = e.distance, azimuth = e.azimuth, clino = e.clino, roll = e.roll,
                        source = e.source, index = e.index, comment = e.comment,
                        flags = emptySet(), extend = null, deleted = false,
                        unsaved = e.seq in unsavedSeqs, raw = e.raw,
                    )
                }
                is LogEntry.Edit -> {
                    val s = byId[e.target]
                    if (s == null) { warnings += ReplayWarning(e.seq, "edit of unknown shot ${e.target}"); continue }
                    byId[e.target] = applyEdit(s, e)
                }
                is LogEntry.Delete -> {
                    val s = byId[e.target]
                    if (s == null) warnings += ReplayWarning(e.seq, "delete of unknown shot ${e.target}")
                    else byId[e.target] = s.copy(deleted = true)
                }
                is LogEntry.Restore -> {
                    val s = byId[e.target]
                    if (s == null) warnings += ReplayWarning(e.seq, "restore of unknown shot ${e.target}")
                    else byId[e.target] = s.copy(deleted = false)
                }
                is LogEntry.StationLrud -> {
                    // A station with every side cleared goes back to splays alone.
                    val st = e.station.trim()
                    if (e.lrud.isEmpty) lruds.remove(st) else lruds[st] = e.lrud
                }
            }
        }
        return Result(byId.values.toList(), warnings, keys, lruds)
    }

    private fun applyEdit(s: Shot, e: LogEntry.Edit): Shot {
        var r = s
        for ((k, v) in e.changes) {
            r = when (k) {
                "from" -> r.copy(from = v)
                "to" -> r.copy(to = v)
                "dist" -> v?.fastDoubleOrNull()?.let { r.copy(distance = it) } ?: r
                "az" -> v?.fastDoubleOrNull()?.let { r.copy(azimuth = it) } ?: r
                "inc" -> v?.fastDoubleOrNull()?.let { r.copy(clino = it) } ?: r
                "comment" -> r.copy(comment = v)
                "flags" -> r.copy(flags = try { ShotFlag.parseSet(v ?: "") } catch (_: FormatException) { r.flags })
                "extend" -> r.copy(extend = v)
                else -> r
            }
        }
        return r
    }
}
