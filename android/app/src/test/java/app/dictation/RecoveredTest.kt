package app.dictation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecoveredTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dir by lazy { File(tmp.root, "recovered") }
    private fun texts() = Recovered.list(dir).map { it.text }

    @Test
    fun theNewestRecordingComesFirst() {
        Recovered.add(dir, "1700000000200", "second")
        Recovered.add(dir, "1700000000100", "first, sent later\nwith two lines")
        assertEquals(listOf("second", "first, sent later\nwith two lines"), texts())
        assertEquals(1700000000200, Recovered.list(dir).first().at)
    }

    @Test
    fun onlyTheLastTwentyAreKept() {
        for (i in 101..125) Recovered.add(dir, "$i", "note $i")
        assertEquals((125 downTo 106).map { "note $it" }, texts())
        assertEquals(20, dir.list()!!.size)
    }

    @Test
    fun aHalfWrittenTextIsNotShown() {
        Recovered.add(dir, "5", "whole")
        File(dir, "6.tmp").writeText("ha")
        assertEquals(listOf("whole"), texts())
    }

    @Test
    fun withoutAFolderThereAreNone() = assertEquals(emptyList<String>(), texts())
}
