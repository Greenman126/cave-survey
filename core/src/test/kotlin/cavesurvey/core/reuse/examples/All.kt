// Written by ReuseGuideTest. Edit docs/REUSE.md, not this file.
package cavesurvey.core.reuse.examples

import cavesurvey.core.reuse.examples.example1.example as example1
import cavesurvey.core.reuse.examples.example2.example as example2
import cavesurvey.core.reuse.examples.example3.example as example3
import cavesurvey.core.reuse.examples.example4.example as example4
import cavesurvey.core.reuse.examples.example5.example as example5
import cavesurvey.core.reuse.examples.example6.example as example6
import cavesurvey.core.reuse.examples.example7.example as example7
import cavesurvey.core.reuse.examples.example8.example as example8
import cavesurvey.core.reuse.examples.example9.example as example9
import cavesurvey.core.reuse.examples.example10.example as example10
import cavesurvey.core.reuse.examples.example11.example as example11
import cavesurvey.core.reuse.examples.example12.example as example12
import cavesurvey.core.reuse.examples.example13.example as example13
import cavesurvey.core.reuse.examples.example14.example as example14

val all: List<Pair<String, (java.io.File) -> Unit>> = listOf(
    "durable: write files that survive a crash" to ::example1,
    "geometry: paths, transforms and bounds" to ::example2,
    "survey-model: shots, the shot log and station names" to ::example3,
    "survey-store: a survey on disk" to ::example4,
    "survey-formats: import and export" to ::example5,
    "plot: station positions and profiles" to ::example6,
    "survex: loop closure with Survex cavern" to ::example7,
    "stats: survey statistics" to ::example8,
    "pdf: write a PDF" to ::example9,
    "survey-sheet: printable notes sheet" to ::example10,
    "sketch: draw, store and render sketches" to ::example11,
    "export: sketch PDF and SVG, and everything at once" to ::example12,
    "instrument and live-shots: a BRIC4 into a survey" to ::example13,
    "backup: safe copies to a card or folder" to ::example14,
)
