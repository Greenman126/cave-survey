// Copied from docs/REUSE.md ("instrument and live-shots: a BRIC4 into a survey") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example13

import cavesurvey.core.*
import cavesurvey.core.instrument.*
import cavesurvey.core.live.*
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

fun example(dir: java.io.File) {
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
}
