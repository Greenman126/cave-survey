package cavesurvey.core.sketch

import cavesurvey.core.Durable
import cavesurvey.core.LineCodec
import java.io.File

/** A toolbar slot: one symbol, by kind and Therion name. */
data class Slot(val kind: SymbolKind, val thName: String) {
    val key: String get() = "${kind.word}/$thName"

    companion object {
        fun parse(key: String): Slot? {
            val i = key.indexOf('/')
            if (i <= 0) return null
            val kind = SymbolKind.of(key.substring(0, i)) ?: return null
            return Slot(kind, key.substring(i + 1)).takeIf { it.thName.isNotEmpty() }
        }
    }
}

/**
 * The sketch toolbar: rows of symbol slots, the quick row, the presets and the weights, as in
 * topodroid-sketch's toolset profile and sketch preset/style settings. Kept as a small text
 * file in Documents/CaveSurvey so it survives the app being removed.
 */
data class Toolbar(
    val rows: List<List<Slot>>,
    val quick: List<Slot>,
    val presets: List<Preset>,
    val weights: List<WeightSlot>,
) {
    companion object {
        const val FILE = "sketch-toolbar.txt"
        const val ROW_CAPACITY = 16

        private fun l(t: String) = Slot(SymbolKind.LINE, t)
        private fun p(t: String) = Slot(SymbolKind.POINT, t)
        private fun a(t: String) = Slot(SymbolKind.AREA, t)

        /** topodroid-sketch's factory default profile (ToolsetProfile.freshDefault). */
        val DEFAULT = Toolbar(
            rows = listOf(
                listOf(l("wall"), l("u:user"), l("pit"), l("chimney"), l("slope"), l("dashed"), l("dotted"), l("water-flow")),
                listOf(p("blocks"), p("boulder"), p("pebbles"), p("sand"), a("clay"), a("water"), p("stalactite")),
            ),
            quick = listOf(p(SymbolLibrary.LABEL), p(SymbolLibrary.STATION), l("section"), p("passage-height"),
                p("u:pit-depth"), p("continuation"), p("air-draught"), p("anchor")),
            presets = Preset.DEFAULTS,
            weights = WeightSlot.DEFAULTS,
        )

        fun load(root: File): Toolbar {
            val f = File(root, FILE)
            if (!f.exists()) return DEFAULT
            return try { decode(f.readText(Charsets.UTF_8)) } catch (_: Exception) { DEFAULT }
        }

        fun decode(text: String): Toolbar {
            val rows = ArrayList<List<Slot>>()
            var quick: List<Slot>? = null
            val presets = ArrayList<Preset>()
            val weights = ArrayList<WeightSlot>()
            for (line in text.lines()) {
                val body = LineCodec.unseal(line.toByteArray(Charsets.UTF_8)) ?: continue
                val words = body.split(' ').filter { it.isNotEmpty() }
                if (words.isEmpty()) continue
                fun v(k: String) = words.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.let(LineCodec::decodeValue)
                when (words[0]) {
                    "row" -> rows += (v("slots") ?: "").split(',').mapNotNull { Slot.parse(it) }.take(ROW_CAPACITY)
                    "quick" -> quick = (v("slots") ?: "").split(',').mapNotNull { Slot.parse(it) }.take(ROW_CAPACITY)
                    "preset" -> {
                        val style = LineStyle.of(v("style") ?: "") ?: continue
                        presets += Preset(v("name") ?: style.label, style, v("segment")?.toIntOrNull()?.coerceIn(1, 100) ?: 1)
                    }
                    "weight" -> {
                        val w = v("weight")?.toDoubleOrNull()?.takeIf { it > 0 } ?: continue
                        weights += WeightSlot(v("name") ?: "W", w, v("pointscale")?.toDoubleOrNull() ?: 1.0,
                            v("opacity")?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 1.0,
                            v("color")?.toLongOrNull(16)?.toInt()?.let { it or (0xff shl 24) })
                    }
                }
            }
            return Toolbar(
                rows.ifEmpty { DEFAULT.rows }, quick ?: DEFAULT.quick,
                presets.ifEmpty { DEFAULT.presets }.take(8), weights.ifEmpty { DEFAULT.weights }.take(8),
            )
        }
    }

    fun encode(): String {
        val sb = StringBuilder("# cave-survey sketch toolbar v1\n")
        fun line(body: String) { sb.append(LineCodec.seal(body)).append('\n') }
        fun e(s: String) = LineCodec.encodeValue(s)
        for (r in rows) line("row slots=${e(r.joinToString(",") { it.key })}")
        line("quick slots=${e(quick.joinToString(",") { it.key })}")
        for (p in presets) line("preset name=${e(p.name)} style=${p.style.word} segment=${p.segmentDp}")
        for (w in weights) {
            val col = w.color?.let { " color=%06x".format(it and 0xffffff) } ?: ""
            line("weight name=${e(w.name)} weight=${ItemCodec.num(w.weight, 3)} pointscale=${ItemCodec.num(w.pointScale, 3)} opacity=${ItemCodec.num(w.opacity, 3)}$col")
        }
        return sb.toString()
    }

    fun save(root: File) = Durable.replace(File(root, FILE), encode().toByteArray(Charsets.UTF_8))

    fun withSlot(row: Int, index: Int, slot: Slot): Toolbar {
        val list = if (row < 0) quick else rows.getOrElse(row) { emptyList() }
        val updated = list.toMutableList()
        if (index < updated.size) updated[index] = slot else if (updated.size < ROW_CAPACITY) updated += slot
        return if (row < 0) copy(quick = updated)
        else copy(rows = rows.toMutableList().also { while (it.size <= row) it += emptyList<Slot>(); it[row] = updated })
    }

    fun withoutSlot(row: Int, index: Int): Toolbar {
        val list = (if (row < 0) quick else rows.getOrElse(row) { emptyList() }).toMutableList()
        if (index in list.indices) list.removeAt(index)
        return if (row < 0) copy(quick = list) else copy(rows = rows.toMutableList().also { it[row] = list })
    }
}
