package app.dictation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StylesTest {
    private val shade = "com.android.systemui"

    @Test
    fun aPickWinsOverTheLastOne() {
        assertEquals(Style.SHORT, Styles.choose(picked = Style.SHORT, remembered = Style.VERY_SHORT))
        assertEquals(Style.NORMAL, Styles.choose(picked = Style.NORMAL, remembered = Style.VERY_SHORT))
    }

    @Test
    fun theLastOneInThisAppIsUsed() {
        assertEquals(Style.VERY_SHORT, Styles.choose(picked = null, remembered = Style.VERY_SHORT))
    }

    @Test
    fun otherwiseNormal() {
        assertEquals(Style.NORMAL, Styles.choose(picked = null, remembered = null))
    }

    @Test
    fun theAppWithTheTextFieldCounts() {
        assertEquals("notes", Styles.appAfter(front = "notes", field = "notes", before = "chat"))
        assertEquals("chat", Styles.appAfter(front = null, field = "chat", before = null))
    }

    @Test
    fun leavingTheAppForgetsIt() {
        assertNull(Styles.appAfter(front = "home", field = null, before = "chat"))
        assertNull(Styles.appAfter(front = null, field = null, before = "chat"))
        assertNull(Styles.appAfter(front = null, field = null, before = null))
    }

    @Test
    fun theShadeDoesNotCountAsLeavingTheApp() {
        assertEquals("chat", Styles.appAfter(front = shade, field = null, before = "chat"))
        assertNull(Styles.appAfter(front = shade, field = null, before = null))
    }

    @Test
    fun closingTheKeyboardDoesNotCountAsLeavingTheApp() {
        assertEquals("chat", Styles.appAfter(front = "chat", field = null, before = "chat"))
    }
}
