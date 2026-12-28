package io.betterstremio.tv.core

import io.betterstremio.tv.ui.placesOnTop
import io.betterstremio.tv.ui.styleCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleCodesTest {
    private fun plain(text: String) = StringBuilder(text).apply { styleCodes(text).forEach { delete(it.range.first, it.range.last + 1) } }.toString()

    @Test fun codesAreTakenOut() {
        assertEquals("Hello there", plain("""{\an8}Hello {\i1}there{\i0}"""))
        assertEquals("{sigh} fine", plain("{sigh} fine"))
    }

    @Test fun top() {
        assertTrue(placesOnTop("""{\an8}"""))
        assertTrue(placesOnTop("""{\fs20\an7}"""))
        assertFalse(placesOnTop("""{\an2}"""))
    }
}
