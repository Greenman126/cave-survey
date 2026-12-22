package cavesurvey.core.sketch

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import cavesurvey.core.geom.P2

class ScrapsTest {
    private fun folder(): File = Files.createTempDirectory("scraps").toFile()
    private fun line(id: Long, y: Double, sym: String = "wall") =
        LineItem(id, sym, Ink(), listOf(Node(P2(0.0, y)), Node(P2(3.0, y + 0.5))))

    @Test
    fun aSketchFromBeforeScrapsIsScrapOne() {
        val dir = folder()
        // Written the old way: no scrap given.
        val old = SketchStore.open(dir, SketchView.PLAN)
        old.commit(listOf(SketchOp.Add(line(old.newId(), 0.0))))
        old.snapshot(SketchRenderer())
        old.commit(listOf(SketchOp.Add(line(old.newId(), 1.0))))
        assertTrue(File(dir, "sketches/plan-1.svg").exists())
        assertEquals(listOf(1), SketchStore.scraps(dir, SketchView.PLAN))
        assertEquals(old.all.toSet(), SketchStore.open(dir, SketchView.PLAN, scrap = 1).all.toSet())
        assertEquals(old.all.toSet(), SketchStore.read(dir, SketchView.PLAN, 1)!!.toSet())
    }

    @Test
    fun scrapsKeepTheirOwnFilesItemsAndUndo() {
        val dir = folder()
        val one = SketchStore.open(dir, SketchView.PLAN, scrap = 1)
        val three = SketchStore.open(dir, SketchView.PLAN, scrap = 3)
        val a = line(one.newId(), 0.0)
        val b = line(three.newId(), 5.0, "pit")
        assertEquals(a.id, b.id, "items are numbered per scrap")
        one.commit(listOf(SketchOp.Add(a)))
        three.commit(listOf(SketchOp.Add(b)))
        three.commit(listOf(SketchOp.Add(line(three.newId(), 6.0))))
        // Undo in scrap 3 takes back scrap 3's last change only.
        three.undo()
        assertEquals(listOf(a), one.all)
        assertEquals(listOf(b), three.all)
        assertTrue(one.canUndo)
        assertTrue(File(dir, "sketches/plan-3.log").exists())
        assertEquals(listOf(1, 3), SketchStore.scraps(dir, SketchView.PLAN))
        assertEquals(emptyList(), SketchStore.scraps(dir, SketchView.PROFILE))
        // A fresh scrap has no files until it is drawn in.
        val four = SketchStore.open(dir, SketchView.PLAN, scrap = 4)
        assertFalse(four.hasFiles)
        assertEquals(listOf(1, 3), SketchStore.scraps(dir, SketchView.PLAN))
        assertNull(SketchStore.read(dir, SketchView.PLAN, 4))
        // Reopened, each scrap reads back on its own.
        assertEquals(listOf(a), SketchStore.open(dir, SketchView.PLAN, scrap = 1).all)
        assertEquals(listOf(b), SketchStore.open(dir, SketchView.PLAN, scrap = 3).all)
        assertEquals(5, Scraps.next(listOf(1, 3, 4)))
        assertEquals(1, Scraps.next(emptyList()))
    }

    @Test
    fun otherFilesInTheFolderAreNotScraps() {
        val dir = File(folder(), "sketches").apply { mkdirs() }
        for (n in listOf("plan-2.svg", "plan-2.svg.tmp-1", "drawing-scale.txt", "plan-x.log", "profile-7.log", "plan-0.svg", "plan-1.png"))
            File(dir, n).writeText("")
        assertEquals(listOf(2), SketchStore.scraps(dir.parentFile, SketchView.PLAN))
        assertEquals(listOf(7), SketchStore.scraps(dir.parentFile, SketchView.PROFILE))
    }

    @Test
    fun wallsShowBehindByDefault() {
        val items = listOf(line(1, 0.0), line(2, 1.0, "wall:presumed"), line(3, 2.0, "pit"),
            PointItem(4, "boulder", Ink(), Node(P2(1.0, 1.0))))
        assertEquals(listOf(1L, 2L), Scraps.behind(items, Scraps.Behind.WALLS).map { it.id })
        assertEquals(4, Scraps.behind(items, Scraps.Behind.ALL).size)
        assertTrue(Scraps.behind(items, Scraps.Behind.NONE).isEmpty())
        assertFalse(Scraps.isWall(line(5, 0.0, "gypsum-wall-crust")))
        assertEquals(Scraps.Behind.WALLS, Scraps.Behind.NONE.next())
    }

    @Test
    fun reshapeKeepsScrapsApartThoughTheirItemsShareNumbers() {
        // One leg, tied, then moved a metre east: both scraps' item 1 move, each its own way.
        val before = LegFrames(listOf(LegFrame(11, P2(0.0, 0.0), P2(10.0, 0.0))))
        val after = LegFrames(listOf(LegFrame(11, P2(1.0, 0.0), P2(11.0, 0.0))))
        val s1 = listOf(anchorItem(line(1, 1.0), before))
        val s2 = listOf(anchorItem(line(1, -2.0, "pit"), before))
        val r = Reshape.compute(mapOf(1 to s1, 2 to s2), after)
        assertEquals(2, r.scrapsMoving)
        assertEquals(2, r.moving)
        assertEquals("wall", r.of(1)!!.changes.single().second.symbol)
        assertEquals("pit", r.of(2)!!.changes.single().second.symbol)
        assertEquals(1.0, r.maxShift, 1e-6)
        assertTrue(Reshape.compute(mapOf(1 to s1), before).isEmpty)
    }

    @Test
    fun namesAreKeptTidyAndReadBack() {
        assertEquals("Upper passage", Scraps.cleanName("  Upper \n passage\t"))
        assertNull(Scraps.cleanName("   "))
        assertNull(Scraps.cleanName(null))
        assertEquals(Scraps.NAME_MAX, Scraps.cleanName("x".repeat(100))!!.length)
        val dir = folder()
        val index = ScrapIndex.EMPTY.withName(SketchView.PLAN, 2, "Upper passage = crawl").withName(SketchView.PROFILE, 1, "Pit")
            .withDeleted(SketchView.PROJECTED, 2, true)
        index.save(dir)
        val back = ScrapIndex.load(dir)
        assertEquals(index, back)
        assertEquals("Upper passage = crawl", back.name(SketchView.PLAN, 2))
        assertEquals("Scrap 2", back.name(SketchView.PROFILE, 2))
        assertEquals("Pit", back.name(SketchView.PROFILE, 1))
        assertTrue(back.isDeleted(SketchView.PROJECTED, 2), "every view, the projected profile too")
        // A blank name goes back to the number, and leaves nothing in the file.
        assertEquals(ScrapIndex.EMPTY, ScrapIndex.EMPTY.withName(SketchView.PLAN, 2, "x").withName(SketchView.PLAN, 2, " "))
        // Lines it can't read are skipped; the rest still read.
        val odd = ScrapIndex.parse("# cave-survey scraps v1\nnonsense\nplan 0 name=zero\ncave 2 deleted\nplan 3 deleted into=1 name=Crawl\n")
        assertTrue(odd.isDeleted(SketchView.PLAN, 3))
        assertEquals(1, odd.joinedInto(SketchView.PLAN, 3))
        assertEquals("Crawl", odd.name(SketchView.PLAN, 3))
        assertEquals(setOf(3), odd.numbers(SketchView.PLAN))
    }

    @Test
    fun aDeletedScrapIsHiddenButItsFilesStayAndItsNumberIsNotReused() {
        val dir = folder()
        for (n in 1..2) SketchStore.open(dir, SketchView.PLAN, scrap = n).let { s -> s.commit(listOf(SketchOp.Add(line(s.newId(), n.toDouble())))) }
        val before = SketchStore.read(dir, SketchView.PLAN, 2)!!
        ScrapIndex.load(dir).withDeleted(SketchView.PLAN, 2, true).save(dir)
        assertEquals(listOf(1), SketchStore.scraps(dir, SketchView.PLAN))
        assertEquals(listOf(1, 2), SketchStore.withFiles(dir, SketchView.PLAN))
        assertTrue(File(dir, "sketches/plan-2.log").exists(), "a delete keeps the files")
        assertEquals(3, SketchStore.nextScrap(dir, SketchView.PLAN))
        assertEquals(1, SketchStore.nextScrap(dir, SketchView.PROFILE))
        // A named scrap that was never drawn in still keeps its number from a new scrap.
        ScrapIndex.load(dir).withName(SketchView.PLAN, 3, "Later").save(dir)
        assertEquals(4, SketchStore.nextScrap(dir, SketchView.PLAN))
        assertEquals(listOf(2), ScrapIndex.load(dir).deleted(SketchView.PLAN))
        // Brought back, it reads exactly as it was.
        ScrapIndex.load(dir).withDeleted(SketchView.PLAN, 2, false).save(dir)
        assertEquals(listOf(1, 2), SketchStore.scraps(dir, SketchView.PLAN))
        assertEquals(before, SketchStore.read(dir, SketchView.PLAN, 2))
    }

    @Test
    fun joiningCopiesEveryItemWithNewNumbersAndItsTies() {
        val dir = folder()
        val legs = LegFrames(listOf(LegFrame(11, P2(0.0, 0.0), P2(10.0, 0.0))))
        val one = SketchStore.open(dir, SketchView.PLAN, scrap = 1)
        val two = SketchStore.open(dir, SketchView.PLAN, scrap = 2)
        one.commit(listOf(SketchOp.Add(anchorItem(line(one.newId(), 1.0), legs))))
        two.commit(listOf(SketchOp.Add(anchorItem(line(two.newId(), 2.0, "pit"), legs)),
            SketchOp.Add(anchorItem(PointItem(two.newId(), "boulder", Ink(), Node(P2(4.0, 1.0))), legs))))
        val ops = Scraps.joinOps(two.all, one::newId)
        one.commit(ops, undoable = false)
        assertEquals(3, one.all.size)
        assertEquals(3, one.all.map { it.id }.toSet().size, "item numbers don't repeat")
        val copied = one.all.drop(1)
        assertEquals(two.all.map { it.withId(0) }, copied.map { it.withId(0) }, "copied as drawn, ties and all")
        // The join is not on the scrap's own Undo list: Undo takes back the step before it.
        one.undo()
        assertEquals(2, one.all.size)
        assertEquals(copied, one.all)
        // And it is in the log, so it is there after a reopen.
        assertEquals(one.all.toSet(), SketchStore.open(dir, SketchView.PLAN, scrap = 1).all.toSet())
    }
}
